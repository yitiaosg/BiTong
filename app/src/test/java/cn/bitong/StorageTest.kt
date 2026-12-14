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
        val p = Plan("交易计划", "BTC", Money("1.00003"), LocalDate.of(2024,1,1),
            Period.DAYS, 3, 10, Mode.MIXED, 25, Money("2"), false,
            mapOf(3 to Money("1.25")), listOf(Entry(Money("-0.00000001"),"手续费"), Entry(Money("0.18"),"反弹",Money("0.01"))))
        assertEquals(listOf(p,p),decode(encode(listOf(p,p))))
        assertThrows(IllegalArgumentException::class.java) { decode(encode(listOf(p.copy(count = 0)))) }
    }
}
