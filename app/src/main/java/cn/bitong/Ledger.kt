package cn.bitong

import android.app.Application
import android.content.Context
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
import java.math.BigDecimal
import java.time.LocalDate

const val FORMAT = 3

private fun Trade.json() = JSONObject().put("pair", pair).put("side", side.name)
    .put("pnl", pnl.toPlainString()).put("fee", fee.toPlainString()).put("tag", tag)
    .put("followed", followed).put("note", note)

private fun Plan.json() = JSONObject().apply {
    put("name", name)
    put("unit", unit)
    put("initial", initial.toPlainString())
    put("start", start.toString())
    put("period", period.name)
    put("days", days)
    put("ratePercent", ratePercent.toPlainString())
    put("mode", mode.name)
    put("reinvest", reinvest)
    put("goal", goal?.toPlainString())
    put("auto", auto)
    put("spread", spread)
    put("cap", cap?.toPlainString())
    put("lossLimit", lossLimit?.toPlainString())
    put("streakLimit", streakLimit)
    put("drawdownLimit", drawdownLimit?.toPlainString())
    put("archived", archived)
    put("linked", linked)
    put("offset", offset.toPlainString())
    put("rates", JSONObject().also { rates ->
        overrides.forEach { (index, rate) -> rates.put(index.toString(), rate.toPlainString()) }
    })
    put("entries", JSONArray().also { items ->
        entries.forEach {
            items.put(JSONObject().put("pnl", it.pnl.toPlainString())
                .put("note", it.note).put("target", it.target?.toPlainString())
                .put("trades", JSONArray(it.trades.map { t -> t.json() })))
        }
    })
    put("flows", JSONArray(flows.map {
        JSONObject().put("index", it.index).put("kind", it.kind.name)
            .put("amount", it.amount.toPlainString()).put("date", it.date.toString()).put("note", it.note)
    }))
}

fun encode(plans: List<Plan>) = JSONObject().put("bitong", FORMAT)
    .put("plans", JSONArray(plans.map { it.json() })).toString()

// Versions 1 and 2 wrote Float.toString(), which may use exponent notation.
// Reading that text as a decimal recovers the amount the user typed.
private fun JSONObject.money(key: String): Money = BigDecimal(getString(key)).norm()
private fun JSONObject.optMoney(key: String): Money? = if (has(key) && !isNull(key)) money(key) else null

private fun JSONObject.trade() = Trade(
    getString("pair"), Side.valueOf(getString("side")), money("pnl"), money("fee"),
    optString("tag"), optBoolean("followed", true), optString("note")
)

/** Editors keep unsaved trades as text so they survive configuration changes. */
fun tradesJson(list: List<Trade>): String = JSONArray(list.map { it.json() }).toString()
fun tradesFrom(raw: String): List<Trade> = JSONArray(raw).let { a -> List(a.length()) { a.getJSONObject(it).trade() } }

fun decode(raw: String): List<Plan> {
    val obj = JSONObject(raw)
    val version = obj.getInt("bitong")
    require(version in 1..FORMAT)
    val plans = obj.getJSONArray("plans")
    return List(plans.length()) { i ->
        with(plans.getJSONObject(i)) {
            val rates = getJSONObject("rates")
            val data = getJSONArray("entries")
            val cash = optJSONArray("flows") ?: JSONArray()
            val plan = Plan(
                getString("name"), getString("unit"), money("initial"),
                LocalDate.parse(getString("start")), Period.valueOf(getString("period")),
                getInt("days"), Mode.valueOf(getString("mode")), getInt("reinvest"),
                if (version == 1) zero else money("ratePercent"),
                optMoney("goal"), getBoolean("auto"),
                rates.keys().asSequence().associate { it.toInt() to rates.money(it) },
                List(data.length()) { index ->
                    with(data.getJSONObject(index)) {
                        val trades = optJSONArray("trades") ?: JSONArray()
                        Entry(money("pnl"), getString("note"), optMoney("target"),
                            List(trades.length()) { trades.getJSONObject(it).trade() })
                    }
                },
                List(cash.length()) { index ->
                    with(cash.getJSONObject(index)) {
                        Flow(getInt("index"), FlowKind.valueOf(getString("kind")), money("amount"),
                            LocalDate.parse(getString("date")), optString("note"))
                    }
                },
                spread = optInt("spread", 1),
                cap = optMoney("cap"),
                lossLimit = optMoney("lossLimit"),
                streakLimit = if (has("streakLimit") && !isNull("streakLimit")) getInt("streakLimit") else null,
                drawdownLimit = optMoney("drawdownLimit"),
                archived = optBoolean("archived", false),
                linked = optBoolean("linked", false),
                offset = optMoney("offset") ?: zero
            )
            require(plan.initial.signum() > 0 && (plan.goal == null || plan.goal >= plan.initial))
            val p = if (version == 1) {
                plan.copy(ratePercent = legacyRate(plan.initial, requireNotNull(plan.goal), getInt("count"), plan.share))
            } else plan
            check(p)
            p
        }
    }
}

private fun check(p: Plan) {
    require(p.name.length in 1..30 && p.unit.length in 1..10)
    require(p.days in 1..365 && p.reinvest in 1..99 && p.start.year in 1900..2200)
    require(p.ratePercent.signum() >= 0)
    require(p.spread in 1..24)
    require(p.cap == null || p.cap >= BigDecimal.ONE && p.cap <= BigDecimal(100))
    require(p.lossLimit == null || p.lossLimit.signum() > 0 && p.lossLimit <= BigDecimal(100))
    require(p.drawdownLimit == null || p.drawdownLimit.signum() > 0 && p.drawdownLimit <= BigDecimal(100))
    require(p.streakLimit == null || p.streakLimit in 1..99)
    require(p.entries.all { it.note.length <= 240 })
    require(p.entries.all { e ->
        e.trades.all { it.pair.length <= 20 && it.tag.length <= 20 && it.note.length <= 240 && it.fee.signum() >= 0 } &&
            (e.trades.isEmpty() || e.pnl.same(e.trades.fold(zero) { s, t -> s + t.net }))
    })
    require(p.flows.all { it.amount.signum() > 0 && it.note.length <= 240 })
    require(p.overrides.all { (index, rate) -> index >= 0 && rate.signum() >= 0 })
    require(p.report().valid)
}

fun planFile(context: Context) = AtomicFile(File(context.noBackupFilesDir, "plans.json"))

/** For widgets and reminders: an unreadable ledger simply shows nothing. */
fun loadPlans(context: Context): List<Plan> = try {
    decode(planFile(context).readFully().decodeToString())
} catch (_: Exception) {
    emptyList()
}

/** The plan in use: the first one, unless every plan is archived. */
fun List<Plan>.current() = firstOrNull()?.takeUnless { it.archived }

/** Keeps archived plans after active ones, so the first plan is the current one. */
fun List<Plan>.ordered() = filter { !it.archived } + filter { it.archived }

/** First plan is active. Commit an entire snapshot before updating UI state. */
class Ledger(private val app: Application) : AndroidViewModel(app) {
    private val disk = planFile(app)
    var plans by mutableStateOf<List<Plan>?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    /** A message and the snapshot to restore when the user taps undo. */
    var undo by mutableStateOf<Pair<String, List<Plan>>?>(null)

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

    fun save(next: List<Plan>, message: String? = null, done: () -> Unit) {
        val previous = plans
        transact("保存失败，请检查可用空间后重试。") {
            val list = next.ordered()
            withContext(Dispatchers.IO) {
                val bytes = encode(list).encodeToByteArray()
                val stream = disk.startWrite()
                try {
                    stream.write(bytes)
                    disk.finishWrite(stream)
                } catch (e: Exception) {
                    disk.failWrite(stream)
                    throw e
                }
            }
            plans = list
            undo = if (message != null && previous != null) message to previous else null
            done()
            try { Widget.refresh(app) } catch (_: Exception) {}
        }
    }

    private fun transact(message: String, work: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try { work() } catch (_: Exception) { error = message } finally { busy = false }
        }
    }
}
