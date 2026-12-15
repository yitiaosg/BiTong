package cn.bitong

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** OKX regional REST hosts; an API key works only on the site where it was created. */
enum class Site(val label: String, val host: String) {
    GLOBAL("全球站", "www.okx.com"),
    EEA("欧洲站", "eea.okx.com"),
    US("美国站", "us.okx.com")
}

data class OkxKey(val key: String, val secret: String, val passphrase: String, val site: Site, val demo: Boolean) {
    val masked get() = if (key.length > 8) key.take(4) + "…" + key.takeLast(4) else "****"
}

/** Trading account equity: [totalEq] in USD, [equity] per currency in that currency. */
data class Snapshot(val totalEq: Money?, val equity: Map<String, Money>, val upl: Map<String, Money>, val at: Long)

enum class Source(val label: String) { AUTO("自动"), CURRENCY("币种权益"), TOTAL("总权益 USD") }

val stablecoins = setOf("USDT", "USDC", "USD", "USDG", "DAI", "FDUSD")

/** The balance to compare with a plan priced in [unit]. */
fun Snapshot.value(unit: String, source: Source): Money? = when (source) {
    Source.TOTAL -> totalEq
    Source.CURRENCY -> equity[unit.uppercase()]
    Source.AUTO -> if (unit.uppercase() in stablecoins) totalEq else equity[unit.uppercase()]
}

class OkxError(val code: String, message: String) : Exception(message)

fun okxMessage(e: Throwable): String = when {
    e is OkxError -> when (e.code) {
        "50101" -> "API Key 与所选环境不匹配，请检查实盘或模拟盘、站点。"
        "50102", "50112" -> "设备时间与服务器偏差过大，请开启自动校时。"
        "50103", "50111" -> "API Key 无效，请检查是否填写正确或已被删除。"
        "50104", "50105" -> "Passphrase 不正确。"
        "50113", "50114" -> "签名无效，请检查 Secret Key。"
        "50110" -> "当前网络 IP 不在该 API Key 的白名单中。"
        "50100" -> "该 API Key 已冻结。"
        "50011" -> "请求过于频繁，稍后自动重试。"
        "50001" -> "OKX 服务维护中，稍后自动重试。"
        "readonly" -> e.message ?: "只接受只读 API Key。"
        else -> "OKX 返回 ${e.code}：${e.message}"
    }
    e is java.net.UnknownHostException -> "无法连接 OKX，请检查网络或所选站点。"
    e is java.net.SocketTimeoutException -> "连接 OKX 超时，稍后自动重试。"
    e is javax.net.ssl.SSLException -> "与 OKX 的安全连接失败。"
    else -> "读取失败：${e.javaClass.simpleName}"
}

/**
 * Signed GET requests: OK-ACCESS-SIGN is Base64(HMAC-SHA256(timestamp + method +
 * requestPath + body, secret)), with an ISO-8601 UTC timestamp in milliseconds.
 */
class OkxClient(private val k: OkxKey) {
    private var skew = 0L

    companion object {
        private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
        fun timestamp(millis: Long): String = stamp.format(Instant.ofEpochMilli(millis))
        fun sign(secret: String, prehash: String): String {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(secret.encodeToByteArray(), "HmacSHA256"))
            return Base64.getEncoder().encodeToString(mac.doFinal(prehash.encodeToByteArray()))
        }
    }

    private fun open(path: String): HttpURLConnection =
        (URL("https://${k.site.host}$path").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            if (k.demo) setRequestProperty("x-simulated-trading", "1")
        }

    private fun read(conn: HttpURLConnection): JSONObject = try {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.use { it.readBytes().decodeToString() } ?: ""
        if (text.isBlank()) throw OkxError("http${conn.responseCode}", "HTTP ${conn.responseCode}")
        JSONObject(text)
    } finally {
        conn.disconnect()
    }

    private fun syncTime() {
        val data = read(open("/api/v5/public/time")).getJSONArray("data")
        skew = data.getJSONObject(0).getString("ts").toLong() - System.currentTimeMillis()
    }

    fun get(path: String): JSONArray {
        for (attempt in 0..1) {
            val ts = timestamp(System.currentTimeMillis() + skew)
            val conn = open(path).apply {
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("OK-ACCESS-KEY", k.key)
                setRequestProperty("OK-ACCESS-SIGN", sign(k.secret, ts + "GET" + path))
                setRequestProperty("OK-ACCESS-TIMESTAMP", ts)
                setRequestProperty("OK-ACCESS-PASSPHRASE", k.passphrase)
            }
            val obj = read(conn)
            val code = obj.optString("code")
            if (code == "0") return obj.optJSONArray("data") ?: JSONArray()
            if ((code == "50102" || code == "50112") && attempt == 0) {
                syncTime()
                continue
            }
            throw OkxError(code, obj.optString("msg"))
        }
        throw OkxError("50102", "timestamp")
    }

    /** Refuses keys that can trade or withdraw. Returns the account uid. */
    fun verify(): String {
        val config = get("/api/v5/account/config").getJSONObject(0)
        val perm = config.optString("perm").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (perm.any { it != "read_only" })
            throw OkxError("readonly", "该 API Key 含有交易或提现权限（${perm.joinToString("、")}）。为了资金安全，请在 OKX 新建仅勾选「读取」的 Key。")
        return config.optString("uid")
    }

    fun balance(): Snapshot {
        val data = get("/api/v5/account/balance").optJSONObject(0) ?: JSONObject()
        val details = data.optJSONArray("details") ?: JSONArray()
        val equity = mutableMapOf<String, Money>()
        val upl = mutableMapOf<String, Money>()
        for (i in 0 until details.length()) {
            val d = details.getJSONObject(i)
            val ccy = d.optString("ccy").uppercase()
            d.optString("eq").toBigDecimalOrNull()?.let { equity[ccy] = it.norm() }
            d.optString("upl").toBigDecimalOrNull()?.let { upl[ccy] = it.norm() }
        }
        return Snapshot(data.optString("totalEq").toBigDecimalOrNull()?.norm(), equity, upl, System.currentTimeMillis())
    }
}

/**
 * Credentials sealed with a non-exportable AES key in the Android Keystore.
 * They live in no-backup preferences and are never part of an exported backup.
 */
object Secrets {
    private const val ALIAS = "bitong_okx"
    private fun prefs(context: Context) = context.getSharedPreferences("okx", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }

    fun save(context: Context, k: OkxKey) {
        val plain = JSONObject().put("key", k.key).put("secret", k.secret).put("passphrase", k.passphrase)
            .put("site", k.site.name).put("demo", k.demo).toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(plain.encodeToByteArray())
        val b64 = Base64.getEncoder()
        prefs(context).edit().putString("blob", b64.encodeToString(cipher.iv) + ":" + b64.encodeToString(data)).apply()
    }

    fun load(context: Context): OkxKey? {
        val blob = prefs(context).getString("blob", null) ?: return null
        return try {
            val (iv, data) = blob.split(':').map { Base64.getDecoder().decode(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            val obj = JSONObject(cipher.doFinal(data).decodeToString())
            OkxKey(obj.getString("key"), obj.getString("secret"), obj.getString("passphrase"),
                Site.valueOf(obj.getString("site")), obj.getBoolean("demo"))
        } catch (_: Exception) {
            null
        }
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
        try {
            java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
        } catch (_: Exception) {}
    }
}

/** Polls the read-only balance while the app is in the foreground. */
class Exchange(private val app: Application) : AndroidViewModel(app) {
    var key by mutableStateOf<OkxKey?>(null)
        private set
    var snapshot by mutableStateOf<Snapshot?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var source by mutableStateOf(Prefs(app).source)
        private set
    var interval by mutableIntStateOf(Prefs(app).refresh)
        private set

    private var client: OkxClient? = null
    private var poll: Job? = null
    private var started = false

    init {
        viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) { Secrets.load(app) }
            if (stored != null) {
                key = stored
                client = OkxClient(stored)
                if (started) restart()
            }
        }
    }

    fun start() {
        started = true
        restart()
    }

    fun stop() {
        started = false
        poll?.cancel()
    }

    fun refresh() = restart()

    private fun restart() {
        poll?.cancel()
        val c = client ?: return
        if (!started) return
        poll = viewModelScope.launch {
            var failures = 0
            while (isActive) {
                loading = true
                try {
                    snapshot = withContext(Dispatchers.IO) { c.balance() }
                    error = null
                    failures = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = okxMessage(e)
                    failures++
                } finally {
                    loading = false
                }
                // Back off after failures, up to five minutes, to stay well within rate limits.
                val wait = if (failures == 0) interval * 1000L
                    else minOf(300_000L, interval * 1000L shl minOf(failures, 5))
                delay(wait)
            }
        }
    }

    /** Checks the key and its permissions, then stores it. Returns an error message or null. */
    suspend fun connect(k: OkxKey): String? {
        val c = OkxClient(k)
        return try {
            withContext(Dispatchers.IO) {
                c.verify()
                val first = c.balance()
                Secrets.save(app, k)
                first
            }.let {
                snapshot = it
                key = k
                client = c
                error = null
                restart()
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            okxMessage(e)
        }
    }

    fun disconnect() {
        poll?.cancel()
        client = null
        key = null
        snapshot = null
        error = null
        viewModelScope.launch(Dispatchers.IO) { Secrets.clear(app) }
    }

    fun configure(source: Source = this.source, interval: Int = this.interval) {
        Prefs(app).source = source
        Prefs(app).refresh = interval
        this.source = source
        if (this.interval != interval) {
            this.interval = interval
            restart()
        }
    }
}
