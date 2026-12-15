package cn.bitong

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected backups: PBKDF2-HMAC-SHA256 derives an AES-256 key and
 * AES-GCM seals the plain backup. Nothing about the password is stored.
 */
object Vault {
    private const val MARK = "bitongEncrypted"
    private const val ITERATIONS = 210_000
    private val aad = "BiTong backup".encodeToByteArray()

    fun sealed(raw: String): Boolean = try { JSONObject(raw).has(MARK) } catch (_: Exception) { false }

    private fun key(password: CharArray, salt: ByteArray, rounds: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, rounds, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun seal(plain: String, password: CharArray): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, ITERATIONS), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val data = cipher.doFinal(plain.encodeToByteArray())
        val b64 = Base64.getEncoder()
        return JSONObject().put(MARK, 1).put("kdf", "PBKDF2WithHmacSHA256").put("iterations", ITERATIONS)
            .put("salt", b64.encodeToString(salt)).put("iv", b64.encodeToString(iv))
            .put("data", b64.encodeToString(data)).toString()
    }

    /** Throws when the password is wrong or the file was changed. */
    fun open(raw: String, password: CharArray): String {
        val obj = JSONObject(raw)
        require(obj.getInt(MARK) == 1)
        val rounds = obj.getInt("iterations")
        require(rounds in 10_000..10_000_000)
        val b64 = Base64.getDecoder()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, b64.decode(obj.getString("salt")), rounds),
            GCMParameterSpec(128, b64.decode(obj.getString("iv"))))
        cipher.updateAAD(aad)
        return cipher.doFinal(b64.decode(obj.getString("data"))).decodeToString()
    }
}

private fun cell(value: String, text: Boolean = true): String {
    // A spreadsheet treats a leading = + - @ as a formula; notes are only text.
    val safe = if (text && value.isNotEmpty() && value[0] in "=+-@\t\r") "'$value" else value
    return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' })
        "\"" + safe.replace("\"", "\"\"") + "\"" else safe
}

private fun num(value: Money?) = value?.toPlainString() ?: ""

/** One table with settlements, trades and cash flows in order, for spreadsheets. */
fun csv(p: Plan): String {
    val r = p.report()
    val head = listOf("类型", "期数", "日期", "金额", "收益率%", "当期目标", "期末在投余额", "累计锁盈",
        "已提现", "总资产", "交易对", "方向", "手续费", "标签", "按计划执行", "备注")
    val rows = mutableListOf(head.joinToString(","))
    fun flowRows(i: Int) = p.flows.filter { it.index == i }.forEach { f ->
        rows += listOf(cell(f.kind.label), "${i + 1}", f.date.toString(), num(f.amount), "", "", "", "", "", "",
            "", "", "", "", "", cell(f.note)).joinToString(",")
    }
    r.history.forEach { row ->
        val i = row.index
        val entry = p.entries[i]
        flowRows(i)
        rows += listOf("结算", "${i + 1}", "${p.date(i)}~${p.end(i)}", num(row.pnl),
            java.math.BigDecimal(row.rate * 100).setScale(4, java.math.RoundingMode.HALF_UP).toPlainString(),
            num(entry.target), num(row.after.active), num(row.after.locked), num(row.after.withdrawn),
            num(row.after.total), "", "", "", "", "", cell(entry.note)).joinToString(",")
        entry.trades.forEach { t ->
            rows += listOf("交易", "${i + 1}", "", num(t.net), "", "", "", "", "", "", cell(t.pair), t.side.label,
                num(t.fee), cell(t.tag), if (t.followed) "是" else "否", cell(t.note)).joinToString(",")
        }
    }
    flowRows(r.history.size)
    return "﻿" + rows.joinToString("\r\n") + "\r\n"
}
