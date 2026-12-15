package cn.bitong

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.expm1
import kotlin.math.ln1p

/**
 * Amounts are exact decimals. Stored values keep at most [SCALE] decimal places and
 * derived amounts are rounded half-up to the same scale, so settling a balance in
 * several trades never leaves a binary residue. Compare money with compareTo or
 * signum: BigDecimal.equals also compares the scale, so 1.0 != 1.00.
 */
typealias Money = BigDecimal

val zero: Money = BigDecimal.ZERO
const val SCALE = 8
private val precision = MathContext(34, RoundingMode.HALF_EVEN)
private val hundred = BigDecimal(100)

/** Forecasts stop here; such totals are far beyond anything worth displaying. */
val ceiling: Money = BigDecimal("1e30")

fun Money.round(): Money = setScale(SCALE, RoundingMode.HALF_UP).norm()
fun Money.norm(): Money = if (signum() == 0) zero else stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }
fun Money.same(other: Money) = compareTo(other) == 0
fun Money.ratio(other: Money): Double = if (other.signum() == 0) 0.0 else divide(other, precision).toDouble()
fun Money.percent(percent: Money): Money = (this * percent).movePointLeft(2).round()
fun Money.per(count: Int): Money = divide(BigDecimal(count), SCALE, RoundingMode.HALF_UP).norm()
fun money(value: Double): Money = BigDecimal(value).round()

fun number(value: String): Money? = value.trim().replace('。','.').replace(',','.')
    .takeIf { it.matches(Regex("""[0-9]{1,15}(\.[0-9]{0,8})?""")) }?.let { BigDecimal(it).norm() }

enum class Period(val label: String) { DAY("日"), DAYS("多日"), WEEK("周"), MONTH("月") }
enum class Mode(val label: String) { COMPOUND("持续复利"), FIXED("固定盈利"), MIXED("混合") }
enum class Side(val label: String) { LONG("做多"), SHORT("做空") }

/** [pnl] is the realized result before fees; the period counts [net]. */
data class Trade(
    val pair: String, val side: Side, val pnl: Money, val fee: Money = zero,
    val tag: String = "", val followed: Boolean = true, val note: String = ""
) {
    val net get() = pnl - fee
}

/** When [trades] is not empty, [pnl] is their net sum. */
data class Entry(
    val pnl: Money, val note: String = "", val target: Money? = null,
    val trades: List<Trade> = emptyList()
)

enum class FlowKind(val label: String) {
    /** Adds to the active balance and to the capital. */
    DEPOSIT("入金"),
    /** Takes money out of the active balance. Recorded profit is unchanged: the
     *  amount moves to the locked side, and the next periods trade with less. */
    WITHDRAW("提现"),
    /** Takes already locked profit out of the account; targets are unchanged. */
    CASHOUT("提取锁盈")
}

/** A cash movement at the start of period [index], before that period's trading. */
data class Flow(val index: Int, val kind: FlowKind, val amount: Money, val date: LocalDate, val note: String = "")

data class Plan(
    val name: String,
    val unit: String,
    val initial: Money,
    val start: LocalDate,
    val period: Period,
    val days: Int,
    val mode: Mode,
    val reinvest: Int,
    val ratePercent: Money,
    val goal: Money? = null,
    val auto: Boolean = true,
    val overrides: Map<Int, Money> = emptyMap(),
    val entries: List<Entry> = emptyList(),
    val flows: List<Flow> = emptyList(),
    /** A shortfall against the baseline is made up over this many periods. */
    val spread: Int = 1,
    /** Automatic targets never exceed this multiple of the base rate. Null: no cap. */
    val cap: Money? = null,
    /** Percent of the period's opening active balance. */
    val lossLimit: Money? = null,
    val streakLimit: Int? = null,
    /** Percent drawdown of total assets from the profit peak. */
    val drawdownLimit: Money? = null,
    val archived: Boolean = false,
    /** Compare the exchange balance with this plan. */
    val linked: Boolean = false,
    /** Exchange funds that this plan does not manage. */
    val offset: Money = zero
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
    fun end(index: Int): LocalDate = date(index + 1).minusDays(1)
    fun range(i: Int): String {
        val a = date(i)
        val b = end(i)
        val fmt = DateTimeFormatter.ofPattern(if (a.year == b.year) "MM/dd" else "yy/MM/dd")
        return if (a == b) a.format(fmt) else "${a.format(fmt)} – ${b.format(fmt)}"
    }
    /** The period that contains [day], or -1 before the start. */
    fun indexOf(day: LocalDate): Int {
        if (day < start) return -1
        var i = when (period) {
            Period.DAY -> java.time.temporal.ChronoUnit.DAYS.between(start, day).toInt()
            Period.DAYS -> (java.time.temporal.ChronoUnit.DAYS.between(start, day) / days).toInt()
            Period.WEEK -> (java.time.temporal.ChronoUnit.DAYS.between(start, day) / 7).toInt()
            Period.MONTH -> java.time.temporal.ChronoUnit.MONTHS.between(start, day).toInt()
        }
        while (i > 0 && date(i) > day) i--
        while (date(i + 1) <= day) i++
        return i
    }
    fun record(index: Int, entry: Entry): Plan {
        require(index in 0..entries.size)
        return copy(entries = entries.toMutableList().apply {
            if (index == size) add(entry) else this[index] = entry
        })
    }
    fun base(balance: Balance) = if (mode == Mode.FIXED) balance.capital else balance.active
    fun stopLine(balance: Balance): Money? = lossLimit?.let { balance.active.percent(it) }

    /** A fresh plan that continues from the current active balance, starting [today]. */
    fun continuation(balance: Balance, today: LocalDate) = copy(
        name = (name.take(28) + "·续"), initial = balance.active.round(), start = today,
        goal = goal?.takeIf { it > balance.active }, overrides = emptyMap(), entries = emptyList(),
        flows = emptyList(), archived = false, offset = offset
    )
}

data class Balance(
    val active: Money,
    val locked: Money = zero,
    val profit: Money = zero,
    /** Initial amount plus deposits minus withdrawals from the active balance. */
    val capital: Money = active,
    /** Part of [locked] that has left the account. */
    val withdrawn: Money = zero,
    val deposits: Money = zero
) {
    val total get() = active + locked
    /** What should still be in the exchange account. */
    val held get() = total - withdrawn
    val valid get() = active.signum() >= 0 && withdrawn <= locked

    fun apply(pnl: Money, share: Int): Balance {
        val frozen = if (pnl.signum() > 0) (pnl * BigDecimal(100 - share)).movePointLeft(2).round() else zero
        return copy(active = active + pnl - frozen, locked = locked + frozen, profit = profit + pnl)
    }

    fun apply(flow: Flow): Balance {
        val a = flow.amount
        return when (flow.kind) {
            FlowKind.DEPOSIT -> copy(active = active + a, capital = capital + a, deposits = deposits + a)
            FlowKind.WITHDRAW -> copy(active = active - a, locked = locked + a, withdrawn = withdrawn + a,
                capital = (capital - a).coerceAtLeast(zero))
            FlowKind.CASHOUT -> copy(withdrawn = withdrawn + a)
        }
    }
}

data class RowData(
    val index: Int, val before: Balance, val after: Balance, val pnl: Money,
    val rate: Double, val actual: Boolean,
    val flows: List<Flow> = emptyList(),
    /** An automatic target held back by [Plan.cap]. */
    val capped: Boolean = false
)

/** Total profit over [periods] at [rate] per period, as a multiple of the base. */
fun growth(periods: Double, share: Int, rate: Double): Double {
    if (periods == 0.0 || rate == 0.0) return 0.0
    val f = share / 100.0
    return if (f == 0.0) rate * periods else expm1(periods * ln1p(f * rate)) / f
}

fun periodsPerYear(p: Plan) = when (p.period) {
    Period.DAY -> 365.0
    Period.DAYS -> 365.0 / p.days
    Period.WEEK -> 365.0 / 7
    Period.MONTH -> 12.0
}

/** Profit after one year at the base rate, as a fraction of the starting capital. */
fun Plan.annual(): Double = growth(periodsPerYear(this), share, ratePercent.toDouble() / 100)

// Used once when reading a v1 ledger that stored only an end amount and duration.
fun legacyRate(initial: Money, goal: Money, periods: Int, share: Int): Money {
    require(periods > 0)
    val g = (goal - initial).toDouble() / initial.toDouble()
    val f = share / 100.0
    val r = if (f == 0.0) g / periods else expm1(ln1p(f * g) / periods) / f
    return money(r * 100)
}

/**
 * Replays the ledger and projects later periods one by one. The baseline is the
 * cumulative profit the plan would have made at the base rate; cash flows move the
 * baseline by the same amount as the real balance, so they never count as a shortfall.
 */
class Report(val plan: Plan) {
    private val rate = plan.ratePercent.movePointLeft(2)
    val baseRate: Double = rate.toDouble()
    private val share = plan.share
    private val reinvested = BigDecimal(share).movePointLeft(2)
    private val byIndex = plan.flows.groupBy { it.index }

    private data class Line(val active: Money, val capital: Money, val profit: Money)

    private fun Line.with(flows: List<Flow>) = flows.fold(this) { l, flow ->
        when (flow.kind) {
            FlowKind.DEPOSIT -> l.copy(active = l.active + flow.amount, capital = l.capital + flow.amount)
            FlowKind.WITHDRAW -> l.copy(active = (l.active - flow.amount).coerceAtLeast(zero),
                capital = (l.capital - flow.amount).coerceAtLeast(zero))
            FlowKind.CASHOUT -> l
        }
    }
    private fun Line.gain() = ((if (plan.mode == Mode.FIXED) capital else active) * rate).round()
    private fun Line.next(): Line {
        val g = gain()
        return Line(active + (g * reinvested).round(), capital, profit + g)
    }

    val history: List<RowData>
    /** After every settled period and the cash flows of the pending one. */
    val balance: Balance
    /** False when a loss or a withdrawal exceeds what was available. */
    val valid: Boolean
    /** Baseline profit minus actual profit before the pending period. Negative when ahead. */
    val gap: Money

    private var state: Balance
    private var line: Line
    private val forecast = ArrayList<RowData>()
    private var ended = false

    init {
        var b = Balance(plan.initial)
        var l = Line(plan.initial, plan.initial, zero)
        var ok = plan.flows.all { it.index in 0..plan.entries.size && it.amount.signum() > 0 }
        history = plan.entries.mapIndexed { i, entry ->
            val flows = byIndex[i].orEmpty()
            val before = flows.fold(b) { x, flow -> x.apply(flow) }
            val after = before.apply(entry.pnl, share)
            if (!before.valid || !after.valid) ok = false
            l = l.with(flows).next()
            b = after
            RowData(i, before, after, entry.pnl, entry.pnl.ratio(plan.base(before)), true, flows)
        }
        balance = byIndex[history.size].orEmpty().fold(b) { x, flow -> x.apply(flow) }
        valid = ok && balance.valid
        gap = l.profit - b.profit
        state = b
        line = l
    }

    fun row(i: Int): RowData? {
        if (i < 0) return null
        if (i < history.size) return history[i]
        while (!ended && forecast.size <= i - history.size) extend()
        return forecast.getOrNull(i - history.size)
    }

    private fun extend() {
        val i = history.size + forecast.size
        val flows = byIndex[i].orEmpty()
        val before = flows.fold(state) { x, flow -> x.apply(flow) }
        val l = line.with(flows)
        if (!valid || before.active.signum() <= 0 || before.total > ceiling) {
            ended = true
            return
        }
        val base = plan.base(before)
        val normal = (base * rate).round()
        val custom = plan.overrides[i]
        var capped = false
        val amount = when {
            custom != null -> base.percent(custom)
            !plan.auto -> normal
            else -> {
                val due = (l.gain() + (l.profit - before.profit).per(plan.spread)).coerceAtLeast(zero)
                val limit = plan.cap?.let { (normal * it).round() }
                if (limit != null && due > limit) { capped = true; limit } else due
            }
        }
        val after = before.apply(amount, share)
        forecast += RowData(i, before, after, amount, amount.ratio(base), false, flows, capped)
        state = after
        line = l.next()
    }

    val next get() = row(history.size)
    val preview by lazy {
        buildList {
            for (offset in 0 until 30) add(row(history.size + offset) ?: break)
        }
    }
}

fun Plan.report() = Report(this)
