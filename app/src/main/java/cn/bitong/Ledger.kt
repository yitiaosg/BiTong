package cn.bitong

import android.app.Application
import android.util.AtomicFile
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.time.LocalDate

private fun Plan.json() = JSONObject().apply {
    put("name", name)
    put("unit", unit)
    put("initial", initial.toString())
    put("start", start.toString())
    put("period", period.name)
    put("days", days)
    put("ratePercent", ratePercent.toString())
    put("mode", mode.name)
    put("reinvest", reinvest)
    put("goal", goal?.toString())
    put("auto", auto)
    put("rates", JSONObject().also { rates ->
        overrides.forEach { (index, rate) -> rates.put(index.toString(), rate.toString()) }
    })
    put("entries", JSONArray().also { items ->
        entries.forEach {
            items.put(JSONObject().put("pnl", it.pnl.toString())
                .put("note", it.note).put("target", it.target?.toString()))
        }
    })
}

fun encode(plans: List<Plan>) = JSONObject().put("bitong", 2)
    .put("plans", JSONArray(plans.map { it.json() })).toString()

private fun JSONObject.money(key: String): Money {
    return getString(key).toFloat().also { require(it.isFinite()) }
}

fun decode(raw: String): List<Plan> {
    val obj = JSONObject(raw)
    val version = obj.getInt("bitong")
    require(version in 1..2)
    val plans = obj.getJSONArray("plans")
    return List(plans.length()) { i ->
        with(plans.getJSONObject(i)) {
            val rates = getJSONObject("rates")
            val data = getJSONArray("entries")
            val plan = Plan(
                getString("name"), getString("unit"), money("initial"),
                LocalDate.parse(getString("start")), Period.valueOf(getString("period")),
                getInt("days"), Mode.valueOf(getString("mode")), getInt("reinvest"),
                if (version == 1) 0f else money("ratePercent"),
                if (has("goal")) money("goal") else null, getBoolean("auto"),
                rates.keys().asSequence().associate { it.toInt() to rates.money(it) },
                List(data.length()) { index ->
                    with(data.getJSONObject(index)) {
                        Entry(money("pnl"), getString("note"), if (has("target")) money("target") else null)
                    }
                }
            )
            require(plan.initial > 0f && (plan.goal == null || plan.goal >= plan.initial))
            val p = if (version == 1) {
                val rate = legacyRate(plan.initial,requireNotNull(plan.goal),getInt("count"),plan.share)
                plan.copy(ratePercent = rate * 100f)
            } else plan
            require(p.name.length in 1..30 && p.unit.length in 1..10)
            require(p.days in 1..365 && p.reinvest in 1..99 && p.start.year in 1900..2200)
            require(p.ratePercent.isFinite() && p.ratePercent >= 0f)
            require(p.entries.all { it.note.length <= 240 })
            require(p.overrides.all { (index, rate) -> index in 0 until Int.MAX_VALUE && rate >= 0f })
            require(p.report().history.all { it.after.active >= 0f && it.after.total.isFinite() })
            p
        }
    }
}

/** First plan is active. Commit an entire snapshot before updating UI state. */
class Ledger(app: Application) : AndroidViewModel(app) {
    private val disk = AtomicFile(File(app.noBackupFilesDir, "plans.json"))
    var plans by mutableStateOf<List<Plan>?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    init { read() }

    fun read() = transact("无法读取计划，原文件已保留。") {
        plans = withContext(Dispatchers.IO) {
            try {
                decode(disk.readFully().decodeToString())
            } catch (e: FileNotFoundException) {
                if (disk.baseFile.exists()) throw e
                emptyList()
            }
        }
    }

    fun save(next: List<Plan>, done: () -> Unit) = transact("保存失败，请检查可用空间后重试。") {
        withContext(Dispatchers.IO) {
            val bytes = encode(next).encodeToByteArray()
            val stream = disk.startWrite()
            try {
                stream.write(bytes)
                disk.finishWrite(stream)
            } catch (e: Exception) {
                disk.failWrite(stream)
                throw e
            }
        }
        plans = next
        done()
    }

    private fun transact(message: String, work: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try { work() } catch (_: Exception) { error = message } finally { busy = false }
        }
    }
}
