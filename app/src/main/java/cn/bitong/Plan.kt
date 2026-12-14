package cn.bitong

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.TreeMap
import kotlin.math.expm1
import kotlin.math.ln1p

typealias Money = Float
const val zero = 0f
fun Money.ratio(other: Money) = if (other == zero) zero else this / other
fun number(value: String): Float? = value.trim().replace('。','.').replace(',','.')
    .takeIf { it.matches(Regex("""[0-9]{1,15}(\.[0-9]{0,8})?""")) }?.toFloatOrNull()

enum class Period(val label: String) { DAY("日"), DAYS("多日"), WEEK("周"), MONTH("月") }
enum class Mode(val label: String) { COMPOUND("持续复利"), FIXED("固定盈利"), MIXED("混合") }

data class Entry(val pnl: Money, val note: String = "", val target: Money? = null)

data class Plan(
    val name: String,
    val unit: String,
    val initial: Money,
    val start: LocalDate,
    val period: Period,
    val days: Int,
    val mode: Mode,
    val reinvest: Int,
    val ratePercent: Float,
    val goal: Money? = null,
    val auto: Boolean = true,
    val overrides: Map<Int, Float> = emptyMap(),
    val entries: List<Entry> = emptyList()
) {
    val share get() = when (mode) {
        Mode.COMPOUND -> 100
        Mode.FIXED -> 0
        Mode.MIXED -> reinvest
    }
    val frequency get() = if (period == Period.DAYS) "每 ${days} 天" else "每${period.label}"
    fun date(index: Int): LocalDate = when (period) {
        Period.DAY -> start.plusDays(index.toLong())
        Period.DAYS -> start.plusDays(days.toLong() * index)
        Period.WEEK -> start.plusWeeks(index.toLong())
        Period.MONTH -> start.plusMonths(index.toLong())
    }
    fun range(i: Int): String {
        val a = date(i)
        val b = date(i + 1).minusDays(1)
        val fmt = DateTimeFormatter.ofPattern(if (a.year == b.year) "MM/dd" else "yy/MM/dd")
        return if (a == b) a.format(fmt) else "${a.format(fmt)} – ${b.format(fmt)}"
    }
    fun record(index: Int, entry: Entry): Plan {
        require(index in 0..entries.size && entry.pnl.isFinite())
        return copy(entries = entries.toMutableList().apply {
            if (index == size) add(entry) else this[index] = entry
        })
    }
    fun base(balance: Balance) = if (mode == Mode.FIXED) initial else balance.active
}

data class Balance(val active: Money, val locked: Money = zero, val profit: Money = zero) {
    val total get() = active + locked
    fun apply(pnl: Money, share: Int): Balance {
        val frozen = pnl.coerceAtLeast(0f) * ((100 - share) / 100f)
        val remainder = active + (pnl - frozen)
        // Settling a decimal balance in several trades can leave a one-ULP
        // residue after converting v1 entries to Float (e.g. 0.7 - 0.4 - 0.3).
        val depleted = pnl < 0f && kotlin.math.abs(remainder) <= Math.ulp(active)
        return Balance(if (depleted) 0f else remainder, locked + frozen, profit + pnl)
    }
}

data class RowData(
    val index: Int, val before: Balance, val after: Balance, val pnl: Money,
    val rate: Float, val actual: Boolean
)

// Total positive PnL over a run of equal rates. ln1p and expm1 avoid
// losing small fractional rates when adding them to 1 in Float precision.
fun profitForRate(initial: Money, periods: Int, share: Int, rate: Float): Money {
    if (periods == 0 || rate == 0f) return 0f
    val f = share / 100f
    if (f == 0f) return (initial * rate) * periods
    return initial * expm1(periods * ln1p(f * rate)) / f
}

// Used once when reading a v1 ledger that stored only an end amount and duration.
fun legacyRate(initial: Money, goal: Money, periods: Int, share: Int): Float {
    require(periods > 0)
    val growth = (goal - initial) / initial
    val f = share / 100f
    return if (f == 0f) growth / periods else expm1(ln1p(f * growth) / periods) / f
}

class Report(private val plan: Plan) {
    val baseRate = plan.ratePercent / 100f
    val history: List<RowData>
    val balance: Balance
    private val anchors = TreeMap<Int, Balance>()

    init {
        var b = Balance(plan.initial)
        history = plan.entries.mapIndexed { i, entry ->
            val before = b
            b = before.apply(entry.pnl,plan.share)
            RowData(i,before,b,entry.pnl,entry.pnl.ratio(plan.base(before)),true)
        }
        balance = b
        anchors[history.size] = b
        // Cache only the balances after explicitly set rates. Looking up a
        // distant period never allocates the intervening forecast rows.
        for ((i, percent) in plan.overrides.toSortedMap()) {
            if (i < history.size) continue
            val before = beforePeriod(i) ?: break
            val after = before.apply(plan.base(before) * (percent / 100f),plan.share)
            if (!after.total.isFinite()) break
            anchors[i + 1] = after
        }
    }

    // With no deadline the next free period aims for the original cumulative
    // profit path. If ahead, wait until that path catches up, without a loss.
    private fun advance(from: Int, b: Balance, end: Int): Balance {
        if (end == from) return b
        val gain = if (plan.auto) {
            val baseline = profitForRate(plan.initial,end,plan.share,baseRate)
            (baseline - b.profit).coerceAtLeast(0f)
        } else profitForRate(plan.base(b),end - from,plan.share,baseRate)
        return b.apply(gain, plan.share)
    }

    private fun beforePeriod(i: Int): Balance? {
        if (balance.active <= 0f) return null
        val anchor = anchors.floorEntry(i) ?: return null
        return advance(anchor.key,anchor.value,i).takeIf { it.total.isFinite() && it.profit.isFinite() }
    }

    fun row(i: Int): RowData? {
        if (i < history.size) return history.getOrNull(i)
        val before = beforePeriod(i) ?: return null
        val base = plan.base(before)
        val custom = plan.overrides[i]
        val amount = when {
            custom != null -> base * (custom / 100f)
            !plan.auto -> base * baseRate
            else -> (profitForRate(plan.initial,i + 1,plan.share,baseRate) - before.profit).coerceAtLeast(0f)
        }
        val after = before.apply(amount,plan.share)
        if (!after.total.isFinite() || !after.profit.isFinite()) return null
        return RowData(i,before,after,amount,amount.ratio(base),false)
    }

    val next get() = row(history.size)
    val preview by lazy {
        buildList {
            repeat(30) { offset -> add(row(history.size + offset) ?: return@buildList) }
        }
    }
}

fun Plan.report() = Report(this)
