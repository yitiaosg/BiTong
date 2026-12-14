package cn.bitong

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PlanTest {
    private val p = Plan("Test","USDT",1000f,LocalDate.of(2024,1,31),
        Period.MONTH,3,Mode.COMPOUND,50,10f,1210f)

    @Test fun calendarAnchors() {
        assertEquals("2024-02-29", p.date(1).toString())
        assertEquals("2024-03-31", p.date(2).toString())
        assertEquals("2025-02-28", p.date(13).toString())
        for ((unit,n) in listOf(Period.DAY to 1L, Period.DAYS to 3L, Period.WEEK to 7L)) {
            assertEquals(p.start.plusDays(2*n), p.copy(period = unit).date(2))
        }
    }
    @Test fun missedTargetRaisesRate() {
        assertEquals(.1f,p.report().next!!.rate,1e-6f)
        val result = p.record(0,Entry(-100f)).report()
        assertEquals(310f/900,result.next!!.rate,1e-6f)
        assertEquals(1210f,result.next!!.after.total,.001f)
    }
    @Test fun fixedUsesOriginalPrincipalEvenAfterLoss() {
        val r = p.copy(mode = Mode.FIXED).record(0,Entry(-100f)).report()
        assertEquals(.3f,r.next!!.rate,1e-6f)
        assertEquals(400f,r.row(2)!!.after.locked,.001f)
        assertEquals(900f,r.row(2)!!.after.active,.001f)
    }
    @Test fun onlyPositiveProfitIsSplit() {
        val plan = p.copy(mode = Mode.MIXED)
        assertEquals(205f,plan.report().row(1)!!.after.profit,.001f)
        val r = plan.record(0,Entry(100f)).record(1,Entry(-75f)).report()
        assertEquals(50f,r.balance.locked,0f)
        assertEquals(975f,r.balance.active,0f)
        assertNotNull(r.next)
    }
    @Test fun rateAndTargetAreInverse() {
        for (f in listOf(0,1,30,50,99,100)) for (count in listOf(1,5,100,1000)) {
            val profit = profitForRate(p.initial,count,f,.001f)
            assertEquals(.001f,legacyRate(p.initial,p.initial + profit,count,f),1e-6f)
        }
    }
    @Test fun overrideRespectedAndNextUnpinnedPeriodCatchesUp() {
        for (mode in Mode.entries) {
            val r = p.copy(mode = mode,overrides = mapOf(0 to 5f)).report()
            assertEquals(.05f,r.next!!.rate,1e-6f)
            assertEquals(profitForRate(1000f,2,p.copy(mode = mode).share,.1f),r.row(1)!!.after.profit,.001f)
        }
    }
    @Test fun continuesBeyondMilestone() {
        val r = p.record(0,Entry(220f)).report()
        assertEquals(0f,r.next!!.rate,0f)
        assertEquals(1220f,r.next!!.after.total,0f)
        assertEquals(111f,r.row(2)!!.pnl,.001f)
    }
    @Test fun decimalLossesCanSettleEntireBalance() {
        val after = Balance(.7f).apply(-.4f,50).apply(-.3f,50)
        assertEquals(0f,after.active,0f)
        assertTrue(Balance(.3f).apply(-.31f,50).active < 0f)
    }
    @Test fun noRateWhenDepleted() {
        assertNull(p.record(0,Entry(-p.initial)).report().next)
    }
    @Test fun editingReplaysHistory() {
        val plan = p.copy(auto = false).record(0,Entry(-20f))
        assertEquals(98f,plan.report().next!!.pnl,.001f)
        assertEquals(110f,plan.record(0,Entry(100f)).report().next!!.pnl,.001f)
    }
    @Test fun onlyDisplayIsRounded() {
        val actual = p.record(0,Entry(.00123f)).report().balance
        assertEquals(.00123f,actual.profit,0f)
        assertEquals("0.00",actual.profit.fmt(true))
        assertEquals("0.00",(-.00499f).fmt(true))
        assertEquals("+1.24",1.235f.fmt(true))
        assertEquals("-0.01",(-.005f).fmt())
        assertEquals("1.00%",pct(.01f))
        assertNull(number("1e9"))
        assertNull(number("-50"))
    }
    @Test fun farFutureDoesNotMaterializeInterveningRows() {
        val r = p.copy(mode = Mode.FIXED,goal = null,auto = false,
            overrides = mapOf(8000 to 2f, 99999 to 5f)).report()
        assertEquals(20f,r.row(8000)!!.pnl,0f)
        assertEquals(50f,r.row(99999)!!.pnl,0f)
        assertEquals(100f,r.row(100000)!!.pnl,0f)
        assertEquals(9999970f,r.row(100000)!!.after.profit,1f)
        assertEquals(30,r.preview.size)
        assertNull(p.report().row(100000))
        assertNotNull(p.report().next)
    }
    @Test fun unlimitedHistory() {
        val list = List(1250) { Entry(.01f) }
        val r = p.copy(entries = list,mode = Mode.FIXED).record(1250,Entry(5f)).report()
        assertEquals(1251,r.next!!.index)
        assertEquals(17.50f,r.balance.profit,.001f)
    }
}
