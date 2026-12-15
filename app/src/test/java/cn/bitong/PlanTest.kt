package cn.bitong

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

private fun m(value: String) = BigDecimal(value)
private fun m(value: Int) = BigDecimal(value)
private fun assertMoney(expected: String, actual: Money) =
    assertTrue("expected $expected but was ${actual.toPlainString()}", m(expected).compareTo(actual) == 0)

class PlanTest {
    private val p = Plan("Test","USDT",m(1000),LocalDate.of(2024,1,31),
        Period.MONTH,3,Mode.COMPOUND,50,m(10),m(1210))
    private val day = LocalDate.of(2024,3,1)

    @Test fun calendarAnchors() {
        assertEquals("2024-02-29", p.date(1).toString())
        assertEquals("2024-03-31", p.date(2).toString())
        assertEquals("2025-02-28", p.date(13).toString())
        for ((unit,n) in listOf(Period.DAY to 1L, Period.DAYS to 3L, Period.WEEK to 7L)) {
            assertEquals(p.start.plusDays(2*n), p.copy(period = unit).date(2))
        }
        assertEquals(1, p.indexOf(LocalDate.of(2024,3,30)))
        assertEquals(2, p.indexOf(LocalDate.of(2024,3,31)))
        assertEquals(-1, p.indexOf(LocalDate.of(2024,1,30)))
        assertEquals(4, p.copy(period = Period.DAYS).indexOf(p.start.plusDays(14)))
    }
    @Test fun missedTargetRaisesRate() {
        assertEquals(.1,p.report().next!!.rate,1e-12)
        val result = p.record(0,Entry(m(-100))).report()
        assertEquals(310.0/900,result.next!!.rate,1e-12)
        assertMoney("1210",result.next!!.after.total)
    }
    @Test fun shortfallIsSpreadAndCapped() {
        val spread = p.copy(spread = 2).record(0,Entry(m(-100))).report()
        assertMoney("210", spread.next!!.pnl)
        val capped = p.copy(cap = m("1.5")).record(0,Entry(m(-100))).report()
        assertMoney("135", capped.next!!.pnl)
        assertTrue(capped.next!!.capped)
        // The remaining shortfall carries on to the following period.
        assertMoney("155.25", capped.row(2)!!.pnl)
        assertMoney("200", capped.gap)
    }
    @Test fun fixedUsesPrincipalEvenAfterLoss() {
        val r = p.copy(mode = Mode.FIXED).record(0,Entry(m(-100))).report()
        assertEquals(.3,r.next!!.rate,1e-12)
        assertMoney("400",r.row(2)!!.after.locked)
        assertMoney("900",r.row(2)!!.after.active)
    }
    @Test fun onlyPositiveProfitIsSplit() {
        val plan = p.copy(mode = Mode.MIXED)
        assertMoney("205",plan.report().row(1)!!.after.profit)
        val r = plan.record(0,Entry(m(100))).record(1,Entry(m(-75))).report()
        assertMoney("50",r.balance.locked)
        assertMoney("975",r.balance.active)
        assertNotNull(r.next)
    }
    @Test fun legacyRateMatchesGrowth() {
        for (f in listOf(0,1,30,50,99,100)) for (count in listOf(1,5,100,1000)) {
            val profit = money(1000 * growth(count.toDouble(), f, .001))
            assertEquals(.1, legacyRate(p.initial, p.initial + profit, count, f).toDouble(), 1e-5)
        }
    }
    @Test fun overrideRespectedAndNextUnpinnedPeriodCatchesUp() {
        for ((mode, expected) in listOf(Mode.COMPOUND to "210", Mode.FIXED to "200", Mode.MIXED to "205")) {
            val r = p.copy(mode = mode,overrides = mapOf(0 to m(5))).report()
            assertEquals(.05,r.next!!.rate,1e-12)
            assertMoney(expected,r.row(1)!!.after.profit)
        }
    }
    @Test fun continuesBeyondMilestone() {
        val r = p.record(0,Entry(m(220))).report()
        assertEquals(0.0,r.next!!.rate,0.0)
        assertMoney("1220",r.next!!.after.total)
        assertMoney("111",r.row(2)!!.pnl)
    }
    @Test fun decimalAmountsAreExact() {
        val after = Balance(m("0.7")).apply(m("-0.4"),50).apply(m("-0.3"),50)
        assertEquals(0, after.active.signum())
        assertFalse(Balance(m("0.3")).apply(m("-0.31"),50).valid)
        val big = p.copy(initial = m("123456789.12345678"), mode = Mode.FIXED)
            .record(0, Entry(m("0.00000001"))).report()
        assertMoney("123456789.12345679", big.balance.total)
    }
    @Test fun noRateWhenDepleted() {
        assertNull(p.record(0,Entry(m(-1000))).report().next)
    }
    @Test fun lossBeyondBalanceIsInvalid() {
        assertFalse(p.record(0,Entry(m(-1001))).report().valid)
    }
    @Test fun editingReplaysHistory() {
        val plan = p.copy(auto = false).record(0,Entry(m(-20)))
        assertMoney("98",plan.report().next!!.pnl)
        assertMoney("110",plan.record(0,Entry(m(100))).report().next!!.pnl)
    }
    @Test fun depositsMoveTheBaselineToo() {
        val r = p.copy(flows = listOf(Flow(0, FlowKind.DEPOSIT, m(500), day))).report()
        assertMoney("1500", r.balance.active)
        assertMoney("150", r.next!!.pnl)
        assertMoney("1500", r.balance.capital)
        assertMoney("500", r.balance.deposits)
        assertEquals(0, r.balance.profit.signum())
    }
    @Test fun withdrawalLocksMoneyAndKeepsProfit() {
        val plan = p.record(0, Entry(m(100))).copy(flows = listOf(Flow(1, FlowKind.WITHDRAW, m(300), day)))
        val r = plan.report()
        assertMoney("800", r.balance.active)
        assertMoney("300", r.balance.locked)
        assertMoney("300", r.balance.withdrawn)
        assertMoney("100", r.balance.profit)
        assertMoney("1100", r.balance.total)
        assertMoney("800", r.balance.held)
        assertMoney("80", r.next!!.pnl)
        assertTrue(r.valid)
        assertFalse(p.copy(flows = listOf(Flow(0, FlowKind.WITHDRAW, m(1001), day))).report().valid)
    }
    @Test fun withdrawalLowersFixedPrincipal() {
        val r = p.copy(mode = Mode.FIXED, flows = listOf(Flow(0, FlowKind.WITHDRAW, m(200), day))).report()
        assertMoney("80", r.next!!.pnl)
    }
    @Test fun cashoutOnlyFromLockedProfit() {
        val plan = p.copy(mode = Mode.FIXED).record(0, Entry(m(100)))
        val ok = plan.copy(flows = listOf(Flow(1, FlowKind.CASHOUT, m(60), day))).report()
        assertTrue(ok.valid)
        assertMoney("1000", ok.balance.active)
        assertMoney("40", ok.balance.held - ok.balance.active)
        assertFalse(plan.copy(flows = listOf(Flow(1, FlowKind.CASHOUT, m(150), day))).report().valid)
    }
    @Test fun depositRevivesDepletedPlan() {
        val plan = p.record(0, Entry(m(-1000)))
        assertNull(plan.report().next)
        assertNotNull(plan.copy(flows = listOf(Flow(1, FlowKind.DEPOSIT, m(100), day))).report().next)
    }
    @Test fun continuationStartsFromActiveBalance() {
        val r = p.record(0, Entry(m(150))).report()
        val next = p.continuation(r.balance, day)
        assertMoney("1150", next.initial)
        assertTrue(next.entries.isEmpty())
        assertEquals(day, next.start)
    }
    @Test fun onlyDisplayIsRounded() {
        val actual = p.record(0,Entry(m("0.00123"))).report().balance
        assertMoney("0.00123",actual.profit)
        assertEquals("0.00",actual.profit.fmt(true))
        assertEquals("0.00",m("-0.00499").fmt(true))
        assertEquals("+1.24",m("1.235").fmt(true))
        assertEquals("-0.01",m("-0.005").fmt())
        assertEquals("1.00%",pct(.01))
        assertNull(number("1e9"))
        assertNull(number("-50"))
        assertEquals("12.5", number("12.50")!!.inputText())
    }
    @Test fun farFutureRows() {
        val r = p.copy(mode = Mode.FIXED,goal = null,auto = false,
            overrides = mapOf(1500 to m(2))).report()
        assertMoney("20",r.row(1500)!!.pnl)
        assertMoney("100",r.row(1501)!!.pnl)
        assertMoney("150120",r.row(1501)!!.after.profit)
        assertEquals(30,r.preview.size)
    }
    @Test fun compoundingStopsAtCeiling() {
        val r = p.copy(ratePercent = m(100), goal = null).report()
        assertNotNull(r.row(80))
        assertNull(r.row(95))
    }
    @Test fun unlimitedHistory() {
        val list = List(1250) { Entry(m("0.01")) }
        val r = p.copy(entries = list,mode = Mode.FIXED).record(1250,Entry(m(5))).report()
        assertEquals(1251,r.next!!.index)
        assertMoney("17.5",r.balance.profit)
    }
    @Test fun annualEstimate() {
        val daily = p.copy(period = Period.DAY, ratePercent = m(1))
        assertEquals(Math.pow(1.01, 365.0) - 1, daily.annual(), 1e-9)
        assertEquals(3.65, daily.copy(mode = Mode.FIXED).annual(), 1e-9)
        assertTrue(annualAdvice(daily.annual()).second)
        assertFalse(annualAdvice(.2).second)
    }
}
