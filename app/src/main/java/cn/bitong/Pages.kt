package cn.bitong

import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.unit.Dp

private fun contentPadding(bottom: Dp) = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = bottom + 18.dp)

fun ratioText(value: Double?): String =
    if (value == null || !value.isFinite()) "—" else BigDecimal(value).setScale(2, RoundingMode.HALF_UP).toPlainString()

@Composable
private fun Duo(left: String, a: Money, right: String, b: Money) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) { Caption(left); Figure(a.fmt()) }
        Column(Modifier.weight(1f)) { Caption(right); Figure(b.fmt()) }
    }
}

@Composable
fun Overview(p: Plan, r: Report, today: LocalDate, bottom: Dp, exchange: Exchange,
             record: (Int, Money?) -> Unit, plan: () -> Unit, funds: () -> Unit, update: (Plan) -> Unit) {
    val n = p.entries.size
    val next = r.next
    val actual = r.balance.profit
    val alerts = remember(r) { r.alerts() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding(bottom),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Curve(p,r) }
        if (alerts.isNotEmpty()) item {
            Panel(color = colors.errorContainer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Warning, null, tint = colors.error)
                    Head("  风控提醒")
                }
                alerts.forEach { Caption(it, colors.onSurface) }
            }
        }
        if (exchange.key != null) item {
            LivePanel(p, r, today, exchange, update) { record(n, it) }
        }
        if (next != null) item {
            val canRecord = today >= p.date(n)
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Head("第 ${n+1} 期",Modifier.weight(1f))
                    Chip(p.range(n))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1.2f)) {
                        Caption("目标盈亏 · ${p.unit}")
                        Figure(next.pnl.fmt(true),24,accent)
                    }
                    Column(Modifier.weight(1f)) {
                        Caption("目标收益率")
                        Figure(pct(next.rate),24)
                    }
                }
                p.stopLine(next.before)?.let { Line("本期止损线 · ${p.lossLimit!!.inputText()}%", it.negate().fmt(), colors.error) }
                if (next.capped)
                    Caption("落后较多，本期目标已按基准的 ${p.cap!!.inputText()} 倍封顶，其余差额继续顺延。")
                else if (next.rate > r.baseRate + 1e-9 && p.auto && n !in p.overrides)
                    Caption(if (p.spread > 1) "为追上原计划，差额分 ${p.spread} 期补足，本期收益率已从基准 ${pct(r.baseRate)} 上调。"
                        else "为追上原计划，本期所需收益率已从基准 ${pct(r.baseRate)} 上调。")
                if (today > p.end(n)) Caption("本期已结束，请先补录。无交易可填 0。")
                Primary(if (canRecord) "记录盈亏" else "${p.date(n)} 开始记录",canRecord) { record(n, null) }
            }
        } else item {
            Panel {
                Head("推算已暂停")
                Caption(when {
                    !r.valid -> "记录中有超出余额的亏损或提现，请检查后续记录。"
                    r.balance.active <= zero -> "在投余额已用尽，锁定利润不会自动回投。可通过入金继续计划。"
                    else -> "预计总资产超出可显示范围，请调整收益率。"
                })
                Line("实际总盈亏",actual.fmt(true),tone(actual))
            }
        }
        item {
            Panel {
                val goal = p.goal
                if (goal == null) {
                    Head("资产概览")
                    Duo("当前总资产",r.balance.total,"初始本金",p.initial)
                } else {
                    val progress = actual.ratio(goal-p.initial)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Head(if (r.balance.total >= goal) "已达标 · 继续记录" else "目标进度", Modifier.weight(1f))
                        Text(pct(progress), color = tone(actual),fontWeight = FontWeight.Bold)
                    }
                    LinearProgressIndicator(progress = { progress.toFloat().coerceIn(0f,1f) },
                        modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                        trackColor = colors.surfaceContainerHigh,drawStopIndicator = {})
                    Duo("当前总资产",r.balance.total,"资产目标",goal)
                    Line("距目标还需",(goal-r.balance.total).coerceAtLeast(zero).fmt())
                }
                HorizontalDivider(color = colors.outlineVariant)
                Duo("在投余额",r.balance.active,"累计锁盈",r.balance.locked)
                if (r.balance.deposits.signum() > 0 || r.balance.withdrawn.signum() > 0)
                    Duo("累计入金",r.balance.deposits,"其中已提现",r.balance.withdrawn)
                Row {
                    TextButton(funds,Modifier.weight(1f)) { Text("入金 / 提现") }
                    TextButton(plan,Modifier.weight(1f)) { Text("逐期规划 · 已完成 $n 期") }
                }
            }
        }
        if (n > 0) item {
            Panel {
                Head("最近记录")
                r.history.takeLast(3).reversed().forEach { row ->
                    PeriodLine(p,row) { record(row.index, null) }
                }
            }
        }
        item { Disclaimer() }
    }
}

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")

@Composable
private fun LivePanel(p: Plan, r: Report, today: LocalDate, ex: Exchange, update: (Plan) -> Unit, settle: (Money) -> Unit) {
    val snap = ex.snapshot
    val live = snap?.value(p.unit, ex.source)
    val usd = ex.source == Source.TOTAL || (ex.source == Source.AUTO && p.unit.uppercase() in stablecoins)
    val n = p.entries.size
    var calibrate by remember { mutableStateOf(false) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Head("OKX 实时余额", Modifier.weight(1f))
            if (ex.key?.demo == true) Chip("模拟盘")
            IconButton({ ex.refresh() }) { Icon(Icons.Outlined.Refresh, "刷新余额", tint = muted) }
        }
        when {
            snap == null -> if (ex.error == null) Caption("正在读取交易账户…")
            live == null -> Caption("交易账户中没有 ${p.unit}。可在设置中改为按总权益（USD）对照。")
            else -> {
                Figure("${live.fmt()} ${if (usd) "USD" else p.unit}", 26)
                if (usd && p.unit.uppercase() !in stablecoins)
                    Caption("总权益以 USD 计，与计划单位 ${p.unit} 不同，对照仅供参考。", colors.error)
                if (!p.linked) {
                    Caption("关联后按「实时余额 − 期初账面」显示本期浮动盈亏，并可直接按实时余额结算本期。")
                    OutlinedButton({ update(p.copy(linked = true)) }, Modifier.fillMaxWidth()) { Text("关联到此计划") }
                } else {
                    val floating = live - p.offset - r.balance.held
                    Line("期初账面 · 未提现资产", r.balance.held.fmt())
                    if (p.offset.signum() != 0) Line("计划外资金", p.offset.fmt(true))
                    Line("本期浮动盈亏", floating.fmt(true), tone(floating))
                    r.next?.let { target ->
                        if (target.pnl.signum() > 0) Line("目标完成度", pct(floating.ratio(target.pnl)), tone(floating))
                    }
                    p.stopLine(r.balance)?.let { stop ->
                        if (floating.signum() < 0 && floating.negate() >= stop)
                            Caption("浮亏已触及本期止损线 −${stop.fmt()}，请按计划执行。", colors.error)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ calibrate = true }) { Text("校准") }
                        TextButton({ update(p.copy(linked = false)) }) { Text("取消关联") }
                        Spacer(Modifier.weight(1f))
                        Button({ settle(floating.round()) }, enabled = today >= p.date(n) && r.next != null) { Text("按实时结算") }
                    }
                }
            }
        }
        ex.error?.let { Caption(it, colors.error) }
        snap?.let {
            val at = Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).format(clock)
            Caption("更新于 $at · 每 ${ex.interval} 秒自动刷新" + if (ex.loading) " · 读取中" else "")
        }
    }
    if (calibrate && live != null) {
        val offset = (live - r.balance.held).round()
        Confirm("校准实时余额？",
            "将实时余额与期初账面的差额 ${offset.fmt(true)} 记为计划外资金，本期浮动盈亏从 0 开始。适合账户里还有其他资金，或本期尚未交易时使用。",
            { calibrate = false }) {
            calibrate = false
            update(p.copy(offset = offset))
        }
    }
}

@Composable
fun Disclaimer() {
    Caption("预计盈亏是按目标计算的情景推演，不代表市场预测或收益承诺。请独立评估风险。")
}

@Composable
private fun PeriodLine(p: Plan, row: RowData, click: () -> Unit) {
    val i = row.index
    val entry = p.entries.getOrNull(i)
    val note = entry?.note
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = click)
        .padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("第 ${i+1} 期", fontWeight = FontWeight.Medium)
                Caption(p.range(i))
            }
            Column(Modifier.weight(1.15f),horizontalAlignment = Alignment.End) {
                Figure(row.pnl.fmt(true),18,if (row.actual) tone(row.pnl) else colors.onSurface,true)
                Caption((if (row.actual) "实际" else if (i in p.overrides) "指定" else if (row.capped) "封顶" else "预计") + "  " + pct(row.rate))
            }
        }
        if (row.flows.isNotEmpty()) Caption(row.flows.joinToString("  ") { "${it.kind.label} ${it.amount.fmt()}" })
        if (!entry?.trades.isNullOrEmpty()) Caption("${entry!!.trades.size} 笔交易 · " + entry.trades.map { it.pair }.distinct().take(3).joinToString("、"))
        if (!note.isNullOrBlank()) Caption(note,modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun Schedule(p: Plan,r: Report,bottom: Dp,edit: () -> Unit,auto: (Boolean) -> Unit,target: (Int) -> Unit) {
    val n = p.entries.size
    // Save the visible range with the list position so returning from a
    // distant period editor never jumps back to the first page.
    var shown by rememberSaveable { mutableIntStateOf(48) }
    val list = rememberLazyListState()
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (last >= shown - 6) shown += 48
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = contentPadding(bottom),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Head("交易计划",Modifier.weight(1f))
                    TextButton(edit) { Icon(Icons.Outlined.Edit,null,Modifier.size(17.dp)); Text("  编辑计划") }
                }
                Line("起始日期",p.start.toString())
                Line("${p.frequency} · 长期",p.mode.label + if (p.mode == Mode.MIXED) " · 回投 ${p.share}%" else "")
                Line("初始本金",p.initial.fmt())
                Line("基准收益率",pct(r.baseRate))
                val annual = p.annual()
                Line("等效年化",if (annual.isFinite() && annual < 1e6) pct(annual) else "极高", if (annualAdvice(annual).second) colors.error else colors.onSurface)
                p.goal?.let { Line("资产目标",it.fmt()) }
                if (r.gap.signum() != 0 && p.entries.isNotEmpty())
                    Line(if (r.gap.signum() > 0) "落后基准进度" else "领先基准进度", r.gap.abs().fmt(), if (r.gap.signum() > 0) colors.error else accent)
                r.preview.lastOrNull()?.let { last ->
                    val expected = last.after.profit - r.balance.profit
                    Line("未来 ${r.preview.size} 期盈亏",expected.fmt(true),tone(expected))
                    Line("预计累计锁盈",last.after.locked.fmt())
                }
                HorizontalDivider(color = colors.outlineVariant)
                Toggle("动态调整目标",
                    "按基准累计盈亏，在之后 ${p.spread} 个未指定的周期补足差额" +
                        (p.cap?.let { "，单期最多为基准的 ${it.inputText()} 倍。" } ?: "，不设上限。"),
                    p.auto,auto)
            }
        }
        item {
            Head("未来盈亏  ·  ${p.unit}")
            Caption(if (r.balance.active <= zero) "在投余额已用尽。" else "向下滑动查看更多，点击任一期指定收益率。")
            Disclaimer()
        }
        if (r.balance.active > zero) items(shown, key = { n + it }) { offset ->
            val i = n + offset
            val row = remember(r, i) { r.row(i) }
            if (row == null) {
                Panel {
                    Head("第 ${i+1} 期 · ${p.range(i)}")
                    Caption("预计金额超出可显示的范围。")
                }
            } else {
                Panel(Modifier.clickable { target(i) }) {
                    PeriodLine(p,row) { target(i) }
                    HorizontalDivider(color = colors.outlineVariant)
                    Line("预计累计盈亏",row.after.profit.fmt(true))
                    Line("预计总资产",row.after.total.fmt())
                }
            }
        }
    }
}

private fun groupText(g: Group) = "${g.count} 笔 · 胜率 ${pct(g.winRate)} · ${g.net.fmt(true)}"

@Composable
fun History(p: Plan, r: Report, bottom: Dp, edit: (Int) -> Unit, update: (Plan) -> Unit) {
    val context = LocalContext.current
    var view by rememberSaveable { mutableIntStateOf(0) }
    var removing by remember { mutableIntStateOf(-1) }
    val entries = p.entries
    val history = remember(p) { r.history.reversed() }
    val s = remember(r) { r.stats() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding(bottom),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (entries.isEmpty()) {
            item {
                Panel {
                    Icon(curveIcon,null,Modifier.size(42.dp),tint = accent)
                    Head("还没有结算记录")
                    Caption("在概览中记录第一期的实际盈亏后，这里会显示累计曲线、日历和每期表现。")
                }
            }
        } else {
            item { Segments(listOf("累计曲线","单期盈亏","日历"),view) { view = it } }
            item {
                if (view == 2) Heatmap(p, r, edit)
                else Curve(p,r,history = true,bars = view == 1)
            }
            item {
                Panel {
                    Head("表现统计")
                    val pnl = r.balance.profit
                    Line("累计收益率",pct(pnl.ratio(p.initial + s.deposits)),tone(pnl))
                    Line("盈利期占比","${s.wins} / ${s.periods}  ·  " + pct(s.winRate))
                    Line("平均盈利",s.avgWin.fmt(true),tone(s.avgWin))
                    Line("平均亏损",s.avgLoss.fmt(true),tone(s.avgLoss))
                    Line("盈亏比",ratioText(s.payoff))
                    Line("利润因子",ratioText(s.profitFactor))
                    Line("每期期望",s.expectancy.fmt(true),tone(s.expectancy))
                    Line("最大回撤","${s.maxDrawdown.fmt()} · ${pct(s.maxDrawdownRate)}",
                        if (s.maxDrawdown.signum() > 0) colors.error else colors.onSurface)
                    Line("当前回撤","${s.drawdown.fmt()} · ${pct(s.drawdownRate)}")
                    Line("最长连胜 / 连亏","${s.longestWin} / ${s.longestLoss} 期")
                    Line("当前连续",when {
                        s.streak > 0 -> "盈利 ${s.streak} 期"
                        s.streak < 0 -> "亏损 ${-s.streak} 期"
                        else -> "—"
                    })
                    if (s.targetsSet > 0) Line("达成当期目标","${s.targetsHit} / ${s.targetsSet}  ·  " + pct(s.targetsHit.toDouble() / s.targetsSet))
                    Line("最佳单期",s.best.fmt(true))
                    Line("最差单期",s.worst.fmt(true))
                }
            }
            if (s.tradeCount > 0) item {
                Panel {
                    Head("交易复盘")
                    Line("交易笔数","${s.tradeCount}")
                    Line("手续费合计",s.fees.fmt())
                    if (s.followed.count > 0) Line("按计划执行",groupText(s.followed),tone(s.followed.net))
                    if (s.broken.count > 0) Line("未按计划",groupText(s.broken),tone(s.broken.net))
                    if (s.broken.count > 0 && s.broken.net < s.followed.net)
                        Caption("未按计划的交易表现更差，坚持计划是最直接的改进。")
                    HorizontalDivider(color = colors.outlineVariant)
                    Caption("按交易对")
                    s.pairs.take(8).forEach { Line(it.name,groupText(it),tone(it.net)) }
                    if (s.tags.isNotEmpty()) {
                        Caption("按标签")
                        s.tags.take(8).forEach { Line(it.name,groupText(it),tone(it.net)) }
                    }
                }
            }
            item { Head("结算记录  ·  ${p.unit}"); Caption("点击记录可查看详情或修改盈亏。") }
            items(history,key = { it.index }) { row ->
                Panel(Modifier.clickable { edit(row.index) }) {
                    PeriodLine(p,row) { edit(row.index) }
                    entries[row.index].target?.let { Line("当期目标",it.fmt(true)) }
                    Line("期末总资产",row.after.total.fmt())
                }
            }
        }
        if (p.flows.isNotEmpty()) item {
            Panel {
                Head("资金变动")
                Caption("入金与提现计入所在周期的期初，不计入盈亏。")
                p.flows.withIndex().sortedByDescending { it.value.index }.forEach { (j, f) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${f.kind.label} · 第 ${f.index + 1} 期期初", fontWeight = FontWeight.Medium)
                            Caption(f.date.toString() + if (f.note.isNotBlank()) " · ${f.note}" else "")
                        }
                        Text((if (f.kind == FlowKind.DEPOSIT) "+" else "−") + f.amount.fmt(),
                            color = if (f.kind == FlowKind.DEPOSIT) accent else colors.onSurface, fontWeight = FontWeight.SemiBold)
                        IconButton({
                            val next = p.copy(flows = p.flows.filterIndexed { k, _ -> k != j })
                            if (next.report().valid) removing = j
                            else Toast.makeText(context, "删除后余额不足以支撑之后的亏损或提现，请先修改相关记录。", Toast.LENGTH_LONG).show()
                        }) { Icon(Icons.Outlined.Delete, "删除资金变动", tint = muted) }
                    }
                }
            }
        }
    }
    if (removing in p.flows.indices) {
        val f = p.flows[removing]
        Confirm("删除这笔${f.kind.label}？","${f.amount.fmt()} ${p.unit} · 第 ${f.index + 1} 期。删除后会重算之后的余额与目标。",{ removing = -1 }) {
            val j = removing
            removing = -1
            update(p.copy(flows = p.flows.filterIndexed { k, _ -> k != j }))
        }
    }
}

private val weekdays = listOf("一","二","三","四","五","六","日")

@Composable
private fun Heatmap(p: Plan, r: Report, edit: (Int) -> Unit) {
    val n = p.entries.size
    val months = remember(p) {
        val first = YearMonth.from(p.start)
        generateSequence(YearMonth.from(p.end(n - 1))) { it.minusMonths(1) }
            .takeWhile { !it.isBefore(first) }.take(12).toList()
    }
    val largest = remember(r) { r.history.maxOf { it.pnl.abs() }.takeIf { it.signum() > 0 } ?: BigDecimal.ONE }
    val gain = accent
    val loss = colors.error
    Panel {
        Head("盈亏日历")
        Caption("颜色越深，盈亏越大。多日、周、月周期按所含日期着色。点击日期查看该期。")
        months.forEach { month ->
            Text("${month.year} 年 ${month.monthValue} 月", fontWeight = FontWeight.Medium)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                weekdays.forEach { Text(it, Modifier.weight(1f), color = muted, fontSize = 11.sp, textAlign = TextAlign.Center) }
            }
            val lead = month.atDay(1).dayOfWeek.value - 1
            val length = month.lengthOfMonth()
            for (week in 0 until (lead + length + 6) / 7) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (d in 0 until 7) {
                        val day = week * 7 + d - lead + 1
                        Box(Modifier.weight(1f).aspectRatio(1f)) {
                            if (day in 1..length) {
                                val i = p.indexOf(month.atDay(day))
                                val row = if (i in 0 until n) r.history[i] else null
                                val strength = row?.let { .18f + .82f * it.pnl.abs().ratio(largest).toFloat() } ?: 0f
                                val fill = when (row?.pnl?.signum()) {
                                    null -> Color.Transparent
                                    1 -> gain.copy(alpha = strength)
                                    -1 -> loss.copy(alpha = strength)
                                    else -> colors.surfaceContainerHigh
                                }
                                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(fill)
                                    .then(if (row != null) Modifier.clickable { edit(i) } else Modifier),
                                    contentAlignment = Alignment.Center) {
                                    Text("$day", fontSize = 11.sp,
                                        color = if (strength > .55f && row?.pnl?.signum() != 0) colors.surface else muted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
