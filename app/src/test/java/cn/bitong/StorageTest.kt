package cn.bitong

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StorageTest {
    private val p = Plan("交易计划","BTC",BigDecimal("1.00003"),LocalDate.of(2024,1,1),
        Period.DAYS,3,Mode.MIXED,25,BigDecimal("1.5"),null,false,
        mapOf(35000 to BigDecimal("1.25")),
        listOf(Entry(BigDecimal("-0.00000001"),"手续费"),
            Entry(BigDecimal("0.18"),"反弹",BigDecimal("0.01"),
                listOf(Trade("BTC-USDT",Side.LONG,BigDecimal("0.2"),BigDecimal("0.02"),"突破",false,"追高")))),
        listOf(Flow(1,FlowKind.DEPOSIT,BigDecimal("0.5"),LocalDate.of(2024,1,4),"加仓"),
            Flow(2,FlowKind.WITHDRAW,BigDecimal("0.1"),LocalDate.of(2024,1,7))),
        spread = 3, cap = BigDecimal("1.5"), lossLimit = BigDecimal(5), streakLimit = 3,
        drawdownLimit = BigDecimal(15), archived = true, linked = true, offset = BigDecimal("12.5"))

    @Test fun roundTrip() {
        assertEquals(listOf(p,p),decode(encode(listOf(p,p))))
        assertThrows(IllegalArgumentException::class.java) { decode(encode(listOf(p.copy(ratePercent = BigDecimal(-1))))) }
        assertThrows(IllegalArgumentException::class.java) { decode(encode(listOf(p.copy(spread = 0)))) }
        // Trades must add up to the period's result.
        val broken = p.copy(entries = p.entries.mapIndexed { i, e -> if (i == 1) e.copy(pnl = BigDecimal(1)) else e })
        assertThrows(IllegalArgumentException::class.java) { decode(encode(listOf(broken))) }
        // A withdrawal larger than the balance cannot be imported.
        val overdrawn = p.copy(flows = listOf(Flow(0,FlowKind.WITHDRAW,BigDecimal(5),LocalDate.of(2024,1,1))))
        assertThrows(IllegalArgumentException::class.java) { decode(encode(listOf(overdrawn))) }
    }

    @Test fun importVersionOne() {
        val old = """{"bitong":1,"plans":[{"name":"原计划","unit":"USDT","initial":"1000",
            "start":"2024-01-01","period":"WEEK","days":3,"count":2,"mode":"COMPOUND","reinvest":50,
            "goal":"1210","auto":true,"rates":{"0":"5.0"},"entries":[{"pnl":"-2.34567891","note":"测试","target":"50"}]}]}"""
        val p = decode(old).single()
        assertEquals(10.0,p.ratePercent.toDouble(),1e-5)
        assertEquals("测试",p.entries.single().note)
        assertEquals(0, BigDecimal("-2.34567891").compareTo(p.entries.single().pnl))
        assertEquals(0, BigDecimal(5).compareTo(p.overrides.getValue(0)))
        assertEquals(1, p.spread)
        assertNull(p.cap)
        assertNotNull(p.report().row(2))
        assertEquals(p,decode(encode(listOf(p))).single())
    }

    @Test fun importVersionTwoFloatText() {
        val old = """{"bitong":2,"plans":[{"name":"旧版","unit":"USDT","initial":"1.0E7",
            "start":"2024-01-01","period":"DAY","days":3,"mode":"FIXED","reinvest":50,"ratePercent":"0.1",
            "auto":true,"rates":{},"entries":[{"pnl":"1.0E-4","note":""},{"pnl":"0.3","note":""}]}]}"""
        val p = decode(old).single()
        assertEquals("10000000", p.initial.toPlainString())
        assertEquals("0.0001", p.entries[0].pnl.toPlainString())
        assertEquals(0, BigDecimal("0.3001").compareTo(p.report().balance.profit))
        assertTrue(p.flows.isEmpty())
    }

    @Test fun orderingKeepsCurrentFirst() {
        val a = p.copy(name = "A", archived = true)
        val b = p.copy(name = "B", archived = false)
        assertEquals(listOf("B","A"), listOf(a,b).ordered().map { it.name })
        assertNull(listOf(a).current())
        assertEquals("B", listOf(b,a).current()!!.name)
    }
}
