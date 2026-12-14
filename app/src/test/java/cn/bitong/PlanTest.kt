package cn.bitong

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PlanTest {
    private val p = Plan("Test", "USDT", Money("1000"), LocalDate.of(2024,1,31),
        Period.MONTH, 3, 2, Mode.COMPOUND, 50, Money("1210"))

    @Test fun calendarAnchors() {
        assertEquals("2024-02-29", p.date(1).toString())
        assertEquals("2024-03-31", p.date(2).toString())
        assertEquals("2025-02-28", p.date(13).toString())
        for ((unit,n) in listOf(Period.DAY to 1L, Period.DAYS to 3L, Period.WEEK to 7L)) {
            assertEquals(p.start.plusDays(2*n), p.copy(period = unit).date(2))
        }
    }
    @Test fun missedTargetRaisesRate() {
        assertEquals(0.1, p.report().next!!.rate, 1e-10)
        val result = p.record(0, Entry(Money("-100"))).report()
        assertEquals(310.0/900, result.next!!.rate, 1e-10)
        assertEquals(1210.0, result.end.total.toDouble(), 0.0)
    }
    @Test fun fixedUsesOriginalPrincipalEvenAfterLoss() {
        val plan = p.copy(mode = Mode.FIXED, count = 3, goal = Money("1300"))
        val r = plan.record(0, Entry(Money("-100"))).report()
        assertEquals(0.2, r.next!!.rate, 1e-10)
        assertEquals(400.0, r.end.locked.toDouble(), 0.0)
        assertEquals(900.0, r.end.active.toDouble(), 0.0)
    }
    @Test fun onlyPositiveProfitIsSplit() {
        val plan = p.copy(mode = Mode.MIXED, goal = Money("1205"))
        assertEquals(0.1, plan.report().baseRate, 1e-10)
        val r = plan.record(0, Entry(Money("100"))).record(1, Entry(Money("-75"))).report()
        assertEquals(50.0, r.balance.locked.toDouble(), 0.0)
        assertEquals(975.0, r.balance.active.toDouble(), 0.0)
        assertNull(r.next)
    }
    @Test fun rateAndTargetAreInverse() {
        for (f in listOf(0,1,30,50,99,100)) for (count in listOf(1,5,100,1000)) {
            val profit = profitForRate(p.initial, count, f, 0.001)!!
            assertEquals(0.001, requiredRate(p.initial, profit, f, count, emptyList()), 1e-10)
        }
        assertNull(profitForRate(p.initial, 1200, 100, 2.0))
    }
    @Test fun customPeriodAndAutomaticRemainder() {
        for (mode in Mode.entries) {
            val r = p.copy(count = 5, mode = mode, overrides = mapOf(4 to Money("5"))).report()
            assertEquals(0.05, r.rows.last().rate, 1e-8)
            assertEquals(1210.0, r.end.total.toDouble(), 1e-6)
        }
    }
    @Test fun profitAlreadyReached() {
        val r = p.record(0, Entry(Money("220"))).report()
        assertEquals(0.0, r.next!!.rate, 0.0)
        assertEquals(1220.0, r.end.total.toDouble(), 0.0)
    }
    @Test fun noRateWhenDepleted() {
        val r = p.record(0, Entry(-p.initial)).report()
        assertTrue(r.blocked)
        assertNull(r.next)
    }
    @Test fun editingReplaysHistory() {
        val plan = p.copy(auto = false).record(0, Entry(Money("-20")))
        assertEquals(98.0, plan.report().next!!.pnl.toDouble(), 0.0)
        assertEquals(110.0, plan.record(0, Entry(Money("100"))).report().next!!.pnl.toDouble(), 0.0)
    }
    @Test fun decimalsAreExact() {
        val e = Entry(Money("0.00000001"))
        assertEquals("1000.00000001", p.record(0,e).report().balance.total.toPlainString())
        assertNull(number("1e9"))
        assertNull(number("-50"))
    }
}
