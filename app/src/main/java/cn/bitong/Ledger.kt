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
    put("initial", initial.toPlainString())
    put("start", start.toString())
    put("period", period.name)
    put("days", days)
    put("count", count)
    put("mode", mode.name)
    put("reinvest", reinvest)
    put("goal", goal.toPlainString())
    put("auto", auto)
    put("rates", JSONObject().also { rates ->
        overrides.forEach { (index, rate) -> rates.put(index.toString(), rate.toPlainString()) }
    })
    put("entries", JSONArray().also { items ->
        entries.forEach {
            items.put(JSONObject().put("pnl", it.pnl.toPlainString())
                .put("note", it.note).put("target", it.target?.toPlainString()))
        }
    })
}

fun encode(plans: List<Plan>) = JSONObject().put("bitong", 1)
    .put("plans", JSONArray(plans.map { it.json() })).toString()

private fun JSONObject.money(key: String): Money {
    val raw = getString(key)
    return requireNotNull(number(raw.removePrefix("-"))).let { if (raw.startsWith('-')) -it else it }
}

fun decode(raw: String): List<Plan> {
    val obj = JSONObject(raw)
    require(obj.getInt("bitong") == 1)
    val plans = obj.getJSONArray("plans")
    return List(plans.length()) { i ->
        with(plans.getJSONObject(i)) {
            val rates = getJSONObject("rates")
            val data = getJSONArray("entries")
            Plan(
                getString("name"), getString("unit"), money("initial"),
                LocalDate.parse(getString("start")), Period.valueOf(getString("period")),
                getInt("days"), getInt("count"), Mode.valueOf(getString("mode")),
                getInt("reinvest"), money("goal"), getBoolean("auto"),
                rates.keys().asSequence().associate { it.toInt() to rates.money(it) },
                List(data.length()) { index ->
                    with(data.getJSONObject(index)) {
                        Entry(money("pnl"), getString("note"), if (has("target")) money("target") else null)
                    }
                }
            ).also { p ->
                require(p.name.length in 1..30 && p.unit.length in 1..10 && p.initial > zero && p.goal > p.initial)
                require(p.days in 1..365 && p.count in 1..1200 && p.reinvest in 1..99 && p.start.year in 1900..2200)
                require(p.entries.size <= p.count && p.entries.all { it.note.length <= 240 })
                require(p.overrides.all { (index, rate) -> index in 0 until p.count && rate >= zero })
                require(p.report().rows.filter { it.actual }.all { it.after.active >= zero && it.after.total < limit })
            }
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
