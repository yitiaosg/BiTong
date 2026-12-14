package cn.bitong

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StorageTest {
    @Test fun roundTrip() {
        val p = Plan("交易计划","BTC",1.00003f,LocalDate.of(2024,1,1),
            Period.DAYS,3,Mode.MIXED,25,1.5f,null,false,
            mapOf(35000 to 1.25f),listOf(Entry(-.00000001f,"手续费"),Entry(.18f,"反弹",.01f)))
        assertEquals(listOf(p,p),decode(encode(listOf(p,p))))
        assertThrows(IllegalArgumentException::class.java) { decode(encode(listOf(p.copy(ratePercent = -1f)))) }
    }

    @Test fun importVersionOne() {
        val old = """{"bitong":1,"plans":[{"name":"原计划","unit":"USDT","initial":"1000",
            "start":"2024-01-01","period":"WEEK","days":3,"count":2,"mode":"COMPOUND","reinvest":50,
            "goal":"1210","auto":true,"rates":{"0":"5.0"},"entries":[{"pnl":"-2.34567891","note":"测试","target":"50"}]}]}"""
        val p = decode(old).single()
        assertEquals(10f,p.ratePercent,1e-5f)
        assertEquals("测试",p.entries.single().note)
        assertEquals(-2.34567891f,p.entries.single().pnl,0f)
        assertEquals(5f,p.overrides.getValue(0),0f)
        assertNotNull(p.report().row(2))
        assertEquals(p,decode(encode(listOf(p))).single())
    }
}
