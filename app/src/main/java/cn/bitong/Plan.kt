package cn.bitong

import java.math.BigDecimal
import java.math.RoundingMode.HALF_UP
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.expm1
import kotlin.math.ln1p

typealias Money = BigDecimal
val zero: Money = BigDecimal.ZERO
val limit = BigDecimal("1000000000000000")
fun Money.rounded(): Money = setScale(8, HALF_UP).stripTrailingZeros()
fun Money.ratio(other: Money) = if (other.signum() == 0) 0.0 else toDouble() / other.toDouble()
fun number(value: String): Money? = value.trim().replace('。','.').replace(',','.')
    .takeIf { it.matches(Regex("""[0-9]{1,15}(\.[0-9]{0,8})?""")) }?.toBigDecimalOrNull()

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
    val count: Int,
    val mode: Mode,
    val reinvest: Int,
    val goal: Money, // 总资产 = 在投余额 + 累计锁盈
    val auto: Boolean = true,
    val overrides: Map<Int, Money> = emptyMap(), // per-period percent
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
        require(index in 0..entries.size && index < count)
        return copy(entries = entries.toMutableList().apply {
            if (index == size) add(entry) else this[index] = entry
        })
    }
}

data class Balance(val active: Money, val locked: Money = zero) {
    val total get() = active + locked
    fun apply(pnl: Money, share: Int): Balance {
        val frozen = (pnl.max(zero) * (100 - share).toBigDecimal()).movePointLeft(2).rounded()
        return Balance(active + pnl - frozen, locked + frozen)
    }
}

data class RowData(
    val index: Int, val before: Balance, val after: Balance, val pnl: Money,
    val rate: Double, val actual: Boolean
)
data class Report(
    val rows: List<RowData>, val balance: Balance, val next: RowData?, val end: Balance,
    val baseRate: Double, val blocked: Boolean
)

// Constant positive rate over n periods. For reinvestment fraction f,
// profit = capital * ((1 + f*r)^n - 1) / f, with a linear limit when f = 0.
fun profitForRate(initial: Money, count: Int, share: Int, rate: Double): Money? {
    val f = share / 100.0
    val factor = if (f == 0.0) count * rate else expm1(count * ln1p(f * rate)) / f
    val result = initial.toDouble() * factor
    return if (result.isFinite() && result < limit.toDouble()) BigDecimal.valueOf(result).rounded() else null
}

// Fixed overrides consume part of the total growth. Only unpinned periods
// share the remainder. Products become sums in log space.
fun requiredRate(base: Money, gap: Money, share: Int, periods: Int, pinned: Collection<Money>): Double {
    val free = periods - pinned.size
    if (free <= 0 || gap <= zero || base <= zero) return 0.0
    val f = share / 100.0
    val growth = gap.ratio(base)
    val rate = if (f == 0.0) {
        (growth - pinned.sumOf { it.toDouble() / 100 }) / free
    } else {
        val remaining = ln1p(f * growth) - pinned.sumOf { ln1p(f * it.toDouble() / 100) }
        expm1(remaining / free) / f
    }
    return rate.coerceAtLeast(0.0)
}

fun Plan.report(): Report {
    val rows = ArrayList<RowData>(count)
    var b = Balance(initial)
    fun base() = if (mode == Mode.FIXED) initial else b.active
    entries.forEachIndexed { i, e ->
        val after = b.apply(e.pnl, share)
        rows += RowData(i, b, after, e.pnl, e.pnl.ratio(base()), true)
        b = after
    }
    val current = b
    val n = entries.size
    val standard = requiredRate(initial, goal - initial, share, count, emptyList())
    val pinned = overrides.filterKeys { it in n until count }
    val rate = if (auto) requiredRate(base(), goal - current.total, share, count - n, pinned.values) else standard
    if (current.active > zero) {
        for (i in n until count) {
            val custom = pinned[i]
            val r = custom?.toDouble()?.div(100) ?: rate
            val amount = if (i == count - 1 && auto && custom == null) {
                (goal - b.total).max(zero)
            } else (base() * BigDecimal.valueOf(r)).rounded()
            if (b.total + amount >= limit) break
            val after = b.apply(amount, share)
            rows += RowData(i, b, after, amount, amount.ratio(base()), false)
            b = after
        }
    }
    return Report(rows, current, rows.getOrNull(n), b, standard, rows.size < count)
}
