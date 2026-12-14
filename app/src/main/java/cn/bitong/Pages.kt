package cn.bitong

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.unit.Dp

private fun contentPadding(bottom: Dp) = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = bottom + 18.dp)

@Composable
private fun Duo(left: String, a: Money, right: String, b: Money) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) { Caption(left); Figure(a.fmt()) }
        Column(Modifier.weight(1f)) { Caption(right); Figure(b.fmt()) }
    }
}

@Composable
fun Overview(p: Plan, r: Report, today: LocalDate, bottom: Dp, record: (Int) -> Unit, plan: () -> Unit) {
    val n = p.entries.size
    val next = r.next
    val actual = r.balance.profit
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding(bottom),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Curve(p,r) }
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
                if (next.rate > r.baseRate + 0.000001f && p.auto && n !in p.overrides)
                    Caption("为追上原计划，本期所需收益率已从基准 ${pct(r.baseRate)} 上调。")
                if (today > p.date(n+1).minusDays(1)) Caption("本期已结束，请先补录。无交易可填 0。")
                Primary(if (canRecord) "记录盈亏" else "${p.date(n)} 开始记录",canRecord) { record(n) }
            }
        } else item {
            Panel {
                Head("推算已暂停")
                Caption(if (r.balance.active <= zero) "在投余额已用尽，锁定利润不会自动回投。" else "预计总资产超出范围，请调整收益率。")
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
                    LinearProgressIndicator(progress = { progress.coerceIn(0f,1f) },
                        modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                        trackColor = colors.surfaceContainerHigh,drawStopIndicator = {})
                    Duo("当前总资产",r.balance.total,"资产目标",goal)
                    Line("距目标还需",(goal-r.balance.total).coerceAtLeast(0f).fmt())
                }
                HorizontalDivider(color = colors.outlineVariant)
                Duo("在投余额",r.balance.active,"累计锁盈",r.balance.locked)
                TextButton(plan,Modifier.fillMaxWidth()) { Text("查看逐期规划  ·  已完成 $n 期") }
            }
        }
        if (n > 0) item {
            Panel {
                Head("最近记录")
                r.history.takeLast(3).reversed().forEach { row ->
                    PeriodLine(p,row) { record(row.index) }
                }
            }
        }
        item { Disclaimer() }
    }
}

@Composable
fun Disclaimer() {
    Caption("预计盈亏是按目标计算的情景推演，不代表市场预测或收益承诺。请独立评估风险。")
}

@Composable
private fun PeriodLine(p: Plan, row: RowData, click: () -> Unit) {
    val i = row.index
    val note = p.entries.getOrNull(i)?.note
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = click)
        .padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("第 ${i+1} 期", fontWeight = FontWeight.Medium)
                Caption(p.range(i))
            }
            Column(Modifier.weight(1.15f),horizontalAlignment = Alignment.End) {
                Figure(row.pnl.fmt(true),18,if (row.actual) tone(row.pnl) else colors.onSurface,true)
                Caption((if (row.actual) "实际" else if (i in p.overrides) "指定" else "预计") + "  " + pct(row.rate))
            }
        }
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
                p.goal?.let { Line("资产目标",it.fmt()) }
                r.preview.lastOrNull()?.let { last ->
                    val expected = last.after.profit - r.balance.profit
                    Line("未来 ${r.preview.size} 期盈亏",expected.fmt(true),tone(expected))
                    Line("预计累计锁盈",last.after.locked.fmt())
                }
                HorizontalDivider(color = colors.outlineVariant)
                Toggle("动态调整目标","下一未指定的周期按基准进度补足差额。",p.auto,auto)
            }
        }
        item {
            Head("未来盈亏  ·  ${p.unit}")
            Caption(if (r.balance.active <= 0f) "在投余额已用尽。" else "向下滑动查看更多，点击任一期指定收益率。")
            Disclaimer()
        }
        if (r.balance.active > 0f) items(shown, key = { n + it }) { offset ->
            val i = n + offset
            val row = remember(r, i) { r.row(i) }
            if (row == null) {
                Panel {
                    Head("第 ${i+1} 期 · ${p.range(i)}")
                    Caption("预计金额超出 Float 可表示的范围。")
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

@Composable
fun History(p: Plan, r: Report, bottom: Dp, edit: (Int) -> Unit) {
    var bars by rememberSaveable { mutableStateOf(false) }
    val entries = p.entries
    val history = remember(p) { r.history.reversed() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding(bottom),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (entries.isEmpty()) {
            item {
                Panel {
                    Icon(curveIcon,null,Modifier.size(42.dp),tint = accent)
                    Head("还没有结算记录")
                    Caption("在概览中记录第一期的实际盈亏后，这里会显示累计曲线和每期表现。")
                }
            }
        } else {
            item { Segments(listOf("累计曲线","单期盈亏"),if (bars) 1 else 0) { bars = it == 1 } }
            item { Curve(p,r,history = true,bars = bars) }
            item {
                Panel {
                    val pnl = r.balance.profit
                    val wins = entries.count { it.pnl > zero }
                    Line("累计收益率",pct(pnl.ratio(p.initial)),tone(pnl))
                    Line("盈利期占比","$wins / ${entries.size}  ·  " + pct(wins.toFloat()/entries.size))
                    Line("最佳单期",entries.maxOf { it.pnl }.fmt(true))
                    Line("最差单期",entries.minOf { it.pnl }.fmt(true))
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
    }
}
