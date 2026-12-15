package cn.bitong

import java.math.BigDecimal

/** Trades grouped under one name, such as a pair or a tag. */
data class Group(val name: String, val count: Int, val wins: Int, val net: Money) {
    val winRate get() = if (count == 0) 0.0 else wins.toDouble() / count
}

data class Stats(
    val periods: Int,
    val wins: Int,
    val losses: Int,
    val best: Money,
    val worst: Money,
    val avgWin: Money,
    val avgLoss: Money,
    /** Average win over the size of the average loss; null without losses or wins. */
    val payoff: Double?,
    /** Gross profit over gross loss; null without losses. */
    val profitFactor: Double?,
    /** Average result per settled period. */
    val expectancy: Money,
    val maxDrawdown: Money,
    val maxDrawdownRate: Double,
    val drawdown: Money,
    val drawdownRate: Double,
    val longestWin: Int,
    val longestLoss: Int,
    /** Positive for a run of wins, negative for a run of losses. */
    val streak: Int,
    val targetsHit: Int,
    val targetsSet: Int,
    val deposits: Money,
    val withdrawn: Money,
    val fees: Money,
    val tradeCount: Int,
    val pairs: List<Group>,
    val tags: List<Group>,
    val followed: Group,
    val broken: Group
) {
    val winRate get() = if (periods == 0) 0.0 else wins.toDouble() / periods
}

private fun group(name: String, trades: List<Trade>) =
    Group(name, trades.size, trades.count { it.net.signum() > 0 }, trades.fold(zero) { s, t -> s + t.net })

fun Report.stats(): Stats {
    val entries = plan.entries
    val pnl = history.map { it.pnl }
    val gains = pnl.filter { it.signum() > 0 }
    val drops = pnl.filter { it.signum() < 0 }
    val gross = gains.fold(zero) { a, b -> a + b }
    val loss = drops.fold(zero) { a, b -> a + b }

    var peak = zero
    var peakTotal = plan.initial
    var maxDd = zero
    var maxDdRate = 0.0
    var run = 0
    var longestWin = 0
    var longestLoss = 0
    for (row in history) {
        val profit = row.after.profit
        if (profit > peak) {
            peak = profit
            peakTotal = row.after.total
        }
        val dd = peak - profit
        val rate = if (peakTotal.signum() > 0) dd.ratio(peakTotal) else 0.0
        if (dd > maxDd) maxDd = dd
        if (rate > maxDdRate) maxDdRate = rate
        run = when (row.pnl.signum()) {
            1 -> if (run > 0) run + 1 else 1
            -1 -> if (run < 0) run - 1 else -1
            else -> 0
        }
        longestWin = maxOf(longestWin, run)
        longestLoss = maxOf(longestLoss, -run)
    }
    val drawdown = peak - balance.profit
    val trades = entries.flatMap { it.trades }
    val withTarget = entries.filter { it.target != null }
    val avgWin = if (gains.isEmpty()) zero else gross.per(gains.size)
    val avgLoss = if (drops.isEmpty()) zero else loss.per(drops.size)
    return Stats(
        periods = history.size,
        wins = gains.size,
        losses = drops.size,
        best = pnl.maxOrNull() ?: zero,
        worst = pnl.minOrNull() ?: zero,
        avgWin = avgWin,
        avgLoss = avgLoss,
        payoff = if (gains.isEmpty() || drops.isEmpty()) null else avgWin.ratio(avgLoss.negate()),
        profitFactor = if (drops.isEmpty()) null else gross.ratio(loss.negate()),
        expectancy = if (pnl.isEmpty()) zero else pnl.fold(zero) { a, b -> a + b }.per(pnl.size),
        maxDrawdown = maxDd,
        maxDrawdownRate = maxDdRate,
        drawdown = drawdown,
        drawdownRate = if (peakTotal.signum() > 0) drawdown.ratio(peakTotal) else 0.0,
        longestWin = longestWin,
        longestLoss = longestLoss,
        streak = run,
        targetsHit = withTarget.count { it.pnl >= it.target!! },
        targetsSet = withTarget.size,
        deposits = balance.deposits,
        withdrawn = balance.withdrawn,
        fees = trades.fold(zero) { s, t -> s + t.fee },
        tradeCount = trades.size,
        pairs = trades.groupBy { it.pair.ifBlank { "未填写" } }.map { (k, v) -> group(k, v) }.sortedByDescending { it.count },
        tags = trades.filter { it.tag.isNotBlank() }.groupBy { it.tag }.map { (k, v) -> group(k, v) }.sortedByDescending { it.count },
        followed = group("按计划执行", trades.filter { it.followed }),
        broken = group("未按计划", trades.filter { !it.followed })
    )
}

/** Plain-language warnings for the rules the plan has set. */
fun Report.alerts(s: Stats = stats()): List<String> = buildList {
    plan.streakLimit?.let { limit ->
        if (-s.streak >= limit) add("已连续亏损 ${-s.streak} 期，达到 $limit 期的暂停线。建议停止交易，复盘后再继续。")
    }
    plan.drawdownLimit?.let { limit ->
        if (s.drawdownRate * 100 >= limit.toDouble() && s.drawdown.signum() > 0)
            add("当前回撤 ${pct(s.drawdownRate)}，已超过 ${limit.inputText()}% 的上限。建议降低仓位或暂停。")
    }
    plan.lossLimit?.let { limit ->
        val last = history.lastOrNull()
        if (last != null && last.pnl.signum() < 0) {
            val rate = last.pnl.negate().ratio(last.before.active)
            if (rate * 100 > limit.toDouble())
                add("第 ${last.index + 1} 期亏损 ${pct(rate)}，超出单期 ${limit.inputText()}% 的上限。")
        }
    }
    if (plan.auto && gap.signum() > 0) {
        val normal = (plan.base(balance) * plan.ratePercent).movePointLeft(2)
        if (normal.signum() > 0 && gap > normal * BigDecimal(5))
            add("累计落后基准 ${gap.fmt()} ${plan.unit}，超过 5 期的正常目标。建议下调基准收益率，或以当前余额另开计划。")
    }
}

/** A short verdict on the yearly growth that the base rate implies. */
fun annualAdvice(annual: Double): Pair<String, Boolean> = when {
    !annual.isFinite() || annual > 100.0 -> "按此收益率一年后的利润超过本金的百倍，几乎不可能长期实现。" to true
    annual > 10.0 -> "等效年化超过 1000%，远超绝大多数专业交易者的长期表现，请谨慎设定。" to true
    annual > 1.0 -> "等效年化超过 100%，属于激进目标，需要严格的风控。" to false
    else -> "" to false
}
