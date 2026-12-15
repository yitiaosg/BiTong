package cn.bitong

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.LocalDate

// Robolectric provides the real org.json used by backups.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecurityTest {
    @Test fun okxSignature() {
        // Base64(HMAC-SHA256(timestamp + method + requestPath + body, secret))
        val prehash = "2020-12-08T09:08:57.715Z" + "GET" + "/api/v5/account/balance?ccy=BTC"
        assertEquals("HiZhvSfMtWJA3uUIVXV3a/bSXNPCWvYFXoGCVS8V4zY=",
            OkxClient.sign("22582BD0CFF14C41EDBF1AB98506286D", prehash))
        assertEquals("2020-12-08T09:08:57.715Z", OkxClient.timestamp(1607418537715))
        assertEquals("2020-12-08T09:08:57.000Z", OkxClient.timestamp(1607418537000))
    }

    @Test fun snapshotValues() {
        val s = Snapshot(BigDecimal("1050.5"), mapOf("BTC" to BigDecimal("0.02"), "USDT" to BigDecimal(900)), emptyMap(), 0)
        assertEquals(0, BigDecimal("1050.5").compareTo(s.value("usdt", Source.AUTO)))
        assertEquals(0, BigDecimal("0.02").compareTo(s.value("BTC", Source.AUTO)))
        assertEquals(0, BigDecimal(900).compareTo(s.value("USDT", Source.CURRENCY)))
        assertNull(s.value("ETH", Source.CURRENCY))
    }

    @Test fun encryptedBackup() {
        val plain = encode(emptyList())
        val sealed = Vault.seal(plain, "correct horse".toCharArray())
        assertTrue(Vault.sealed(sealed))
        assertFalse(Vault.sealed(plain))
        assertFalse(sealed.contains("plans"))
        assertEquals(plain, Vault.open(sealed, "correct horse".toCharArray()))
        assertThrows(Exception::class.java) { Vault.open(sealed, "wrong".toCharArray()) }
    }

    @Test fun csvEscapesFormulas() {
        val p = Plan("表","USDT",BigDecimal(100),LocalDate.of(2024,1,1),Period.DAY,3,Mode.FIXED,50,BigDecimal(1),
            entries = listOf(Entry(BigDecimal("-2"),"=HYPERLINK(\"x\"), 注意")),
            flows = listOf(Flow(1,FlowKind.WITHDRAW,BigDecimal(10),LocalDate.of(2024,1,2))))
        val text = csv(p)
        assertTrue(text.startsWith("﻿类型,"))
        assertTrue(text.contains("\"'=HYPERLINK(\"\"x\"\"), 注意\""))
        assertTrue(text.contains("结算,1,2024-01-01~2024-01-01,-2,"))
        assertTrue(text.contains("提现,2,2024-01-02,10,"))
    }
}
