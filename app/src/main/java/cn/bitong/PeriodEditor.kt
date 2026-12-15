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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable
fun PeriodEditor(p: Plan, r: Report, i: Int, targetOnly: Boolean, prefill: Money?, close: () -> Unit, save: (Plan) -> Unit) {
    val row = r.row(i) ?: return
    val old = p.entries.getOrNull(i)
    val title = "第 ${i+1} 期 · ${p.range(i)}"
    if (targetOnly) {
        TargetEditor(p, row, title, close, save)
        return
    }

    val start = old?.pnl ?: prefill
    var loss by rememberSaveable { mutableStateOf((start ?: zero) < zero) }
    var input by rememberSaveable { mutableStateOf(start?.abs()?.inputText() ?: "") }
    var note by rememberSaveable { mutableStateOf(old?.note ?: "") }
    var tradesText by rememberSaveable { mutableStateOf(tradesJson(old?.trades.orEmpty())) }
    val trades = remember(tradesText) { tradesFrom(tradesText) }
    // -2: none, -1: a new trade, otherwise the index being edited.
    var editing by rememberSaveable { mutableIntStateOf(-2) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    if (editing != -2) {
        val tags = remember(p) { p.entries.flatMap { e -> e.trades.map { it.tag } }.filter { it.isNotBlank() }.distinct().takeLast(6) }
        TradeEditor(trades.getOrNull(editing), p.unit, tags, close = { editing = -2 },
            delete = if (editing >= 0) ({
                tradesText = tradesJson(trades.filterIndexed { k, _ -> k != editing })
                editing = -2
            }) else null) { t ->
            tradesText = tradesJson(if (editing >= 0) trades.mapIndexed { k, x -> if (k == editing) t else x } else trades + t)
            editing = -2
        }
        return
    }

    val itemized = trades.isNotEmpty()
    val amount = if (itemized) trades.fold(zero) { s, t -> s + t.net } else number(input)?.let { if (loss) it.negate() else it }
    val target = old?.target ?: if (old == null) row.pnl else null
    val changed = amount?.let { p.record(i, Entry(it,note.trim(),target,trades)) }
    val preview = remember(changed) { changed?.report() }
    val error = when {
        preview == null -> "请填入实际金额，最多 8 位小数"
        !preview.valid -> "亏损超出在投余额，请检查本期和后续记录"
        else -> null
    }
    val stop = p.stopLine(row.before)
    Editor(if (old == null) "记录盈亏" else "修改盈亏", close, {
        if (error != null && (input.isNotEmpty() || itemized)) Caption(error, colors.error)
        Primary("保存盈亏", error == null) { save(changed!!) }
    }) {
        Panel {
            Head(title)
            Line("期初在投余额",row.before.active.fmt())
            target?.let { Line("当期目标",it.fmt(true),accent) }
            stop?.let { Line("本期止损线", it.negate().fmt(), colors.error) }
            if (itemized) {
                Line("本期净盈亏 · ${p.unit}", amount!!.fmt(true), tone(amount))
                Caption("已按逐笔交易汇总。删除全部交易后可直接填写整期金额。")
            } else {
                Segments(listOf("盈利","亏损"),if (loss) 1 else 0) { loss = it == 1 }
                Field("实际净盈亏 · ${p.unit}",input) { input = it }
                Caption("填写扣除手续费后的金额，无交易填 0。保存后将结算整期。")
            }
            if (amount != null && amount.signum() < 0 && stop != null && amount.negate() > stop)
                Caption("亏损超出单期 ${p.lossLimit!!.inputText()}% 的上限。请确认已按计划止损，并在备注中记录原因。", colors.error)
            Field("备注或复盘（可选）",note,type = KeyboardType.Text,max = 240) { note = it }
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Head("逐笔交易", Modifier.weight(1f))
                TextButton({ editing = -1 }) { Icon(Icons.Outlined.Add, null); Text(" 添加") }
            }
            if (!itemized) Caption("可选。按交易对、方向、手续费和是否按计划执行逐笔记录，复盘页会按交易对和标签统计胜率。")
            trades.forEachIndexed { k, t ->
                Row(Modifier.fillMaxWidth().clickable { editing = k }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${t.pair.ifBlank { "未填写" }} · ${t.side.label}", fontWeight = FontWeight.Medium)
                        Caption(listOfNotNull(
                            if (t.fee.signum() > 0) "手续费 ${t.fee.fmt()}" else null,
                            t.tag.ifBlank { null },
                            if (t.followed) null else "未按计划",
                            t.note.ifBlank { null }
                        ).joinToString(" · ").ifEmpty { "按计划执行" })
                    }
                    Text(t.net.fmt(true), color = tone(t.net), fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (preview != null && error == null) {
            Panel {
                Head("结算预览")
                val result = preview.history[i]
                Line("本期收益率",pct(result.rate),tone(result.pnl))
                Line("新增锁盈",(result.after.locked-result.before.locked).fmt(true))
                Line("期末在投余额",result.after.active.fmt())
                preview.next?.let {
                    Line("第 ${it.index+1} 期目标率",pct(it.rate),accent)
                    Line("目标盈亏",it.pnl.fmt(true))
                }
                if (preview.balance.active <= zero) Caption("在投余额已用尽，将暂停推算。",colors.error)
                if (i < p.entries.lastIndex) Caption("保存后会重算后续余额，保留各期实际盈亏和录入时的目标。")
            }
        }
        if (i == p.entries.lastIndex) {
            TextButton({ deleting = true },Modifier.fillMaxWidth()) { Text("撤销本期结算", color = colors.error) }
        }
    }
    if (deleting) Confirm("撤销第 ${i+1} 期？","本期将恢复为待记录，备注和逐笔交易也会移除。",{ deleting = false }) {
        save(p.copy(entries = p.entries.dropLast(1)))
    }
}

@Composable
private fun TargetEditor(p: Plan, row: RowData, title: String, close: () -> Unit, save: (Plan) -> Unit) {
    val i = row.index
    var rate by rememberSaveable { mutableStateOf(p.overrides[i]?.inputText() ?: "") }
    val custom = number(rate)
    val next = p.copy(overrides = if (custom == null) p.overrides - i else p.overrides + (i to custom))
    val preview = remember(next) { next.report().row(i) }
    Editor("本期目标", close, {
        Primary("保存目标", (rate.isBlank() || custom != null) && (preview != null || rate.isBlank())) { save(next) }
    }) {
        Panel {
            Head(title)
            Line("预计期初余额",row.before.active.fmt())
            Field("指定收益率 (%)",rate) { rate = it }
            Caption("留空恢复默认。指定后，本期收益率将固定，动态调整只影响其他未指定的周期。")
            if (rate.isNotBlank() && custom == null) Caption("请输入非负数，最多 8 位小数", colors.error)
            else if (preview == null) Caption("预计金额超出范围，请调低收益率。",colors.error)
            else {
                Line("本期目标盈亏", preview.pnl.fmt(true),accent)
                Line("本期末总资产",preview.after.total.fmt())
                p.goal?.let {
                    val delta = preview.after.total - it
                    Line("与目标差额",delta.fmt(true),tone(delta))
                }
            }
        }
    }
}

@Composable
private fun TradeEditor(old: Trade?, unit: String, tags: List<String>, close: () -> Unit,
                        delete: (() -> Unit)?, save: (Trade) -> Unit) {
    var pair by rememberSaveable { mutableStateOf(old?.pair ?: "") }
    var side by rememberSaveable { mutableIntStateOf(old?.side?.ordinal ?: 0) }
    var loss by rememberSaveable { mutableStateOf((old?.pnl ?: zero) < zero) }
    var input by rememberSaveable { mutableStateOf(old?.pnl?.abs()?.inputText() ?: "") }
    var fee by rememberSaveable { mutableStateOf(old?.fee?.takeIf { it.signum() > 0 }?.inputText() ?: "") }
    var tag by rememberSaveable { mutableStateOf(old?.tag ?: "") }
    var followed by rememberSaveable { mutableStateOf(old?.followed ?: true) }
    var note by rememberSaveable { mutableStateOf(old?.note ?: "") }
    val pnl = number(input)?.let { if (loss) it.negate() else it }
    val cost = if (fee.isBlank()) zero else number(fee)
    val ready = pnl != null && cost != null
    Editor(if (old == null) "添加交易" else "修改交易", close, {
        if (!ready && input.isNotEmpty()) Caption("请填写金额，最多 8 位小数", colors.error)
        Primary("保存交易", ready) {
            save(Trade(pair.trim().uppercase(), Side.entries[side], pnl!!, cost!!, tag.trim(), followed, note.trim()))
        }
        if (delete != null) TextButton(delete, Modifier.fillMaxWidth()) { Text("删除这笔交易", color = colors.error) }
    }) {
        Panel {
            Field("交易对（如 BTC-USDT）", pair, type = KeyboardType.Text, max = 20) { pair = it }
            Segments(Side.entries.map { it.label }, side) { side = it }
            Segments(listOf("盈利","亏损"), if (loss) 1 else 0) { loss = it == 1 }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("已实现盈亏 · $unit", input, Modifier.weight(1.4f)) { input = it }
                Field("手续费", fee, Modifier.weight(1f)) { fee = it }
            }
            if (pnl != null && cost != null) Line("净盈亏", (pnl - cost).fmt(true), tone(pnl - cost))
        }
        Panel {
            Head("复盘")
            Segments(listOf("按计划执行","未按计划"), if (followed) 0 else 1) { followed = it == 0 }
            Field("标签（如 突破、追单、情绪化）", tag, type = KeyboardType.Text, max = 20) { tag = it }
            if (tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.forEach { t -> Box(Modifier.clickable { tag = t }) { Chip(t) } }
            }
            Field("备注（可选）", note, type = KeyboardType.Text, max = 240) { note = it }
        }
    }
}

/** Deposits and withdrawals, recorded at the start of the pending period. */
@Composable
fun FlowEditor(p: Plan, r: Report, today: LocalDate, close: () -> Unit, save: (Plan) -> Unit) {
    val n = p.entries.size
    val b = r.balance
    var kind by rememberSaveable { mutableIntStateOf(1) }
    var fromLocked by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val k = when {
        kind == 0 -> FlowKind.DEPOSIT
        fromLocked -> FlowKind.CASHOUT
        else -> FlowKind.WITHDRAW
    }
    val available = when (k) {
        FlowKind.WITHDRAW -> b.active
        FlowKind.CASHOUT -> b.locked - b.withdrawn
        FlowKind.DEPOSIT -> null
    }
    val amount = number(input)?.takeIf { it > zero }
    val next = amount?.let { p.copy(flows = p.flows + Flow(n, k, it, today, note.trim())) }
    val preview = remember(next) { next?.report() }
    val error = when {
        input.isBlank() -> null
        amount == null -> "请填写正数金额，最多 8 位小数"
        available != null && amount > available -> "超出可提金额 ${available.fmt()}"
        preview?.valid != true -> "提现后余额不足以支撑已有记录"
        else -> null
    }
    Editor("入金 / 提现", close, {
        error?.let { Caption(it, colors.error) }
        Primary("保存", amount != null && error == null) { save(next!!) }
    }) {
        Panel {
            Head("第 ${n + 1} 期期初 · ${p.range(n)}")
            Segments(listOf("入金","提现"), kind) { kind = it }
            if (kind == 1) Segments(listOf("从在投余额","从锁定利润"), if (fromLocked) 1 else 0) { fromLocked = it == 1 }
            Field("金额 · ${p.unit}", input) { input = it }
            available?.let { Line("可提金额", it.fmt()) }
            Caption(when (k) {
                FlowKind.DEPOSIT -> "入金增加在投余额与本金，不计入盈亏。动态调整的基准会同步增加，不会被当作落后。"
                FlowKind.WITHDRAW -> "提现相当于锁住这部分资金：累计盈亏不变，金额从在投余额转入锁盈并记为已提现，本期及之后按减少后的余额计算目标。" +
                    if (p.mode == Mode.FIXED) "固定盈利模式下同时减少计算目标的本金。" else ""
                FlowKind.CASHOUT -> "从已锁定的利润中提取，只记录离开账户的金额，不影响在投余额和目标。"
            })
            Field("备注（可选）", note, type = KeyboardType.Text, max = 240) { note = it }
        }
        val after = preview?.balance
        if (after != null && error == null && amount != null) Panel {
            Head("变动后")
            Line("在投余额", after.active.fmt())
            Line("累计锁盈", after.locked.fmt())
            Line("其中已提现", after.withdrawn.fmt())
            Line("累计盈亏 · 不变", after.profit.fmt(true), tone(after.profit))
            preview?.next?.let { Line("本期目标盈亏", it.pnl.fmt(true), accent) }
        }
    }
}

@Composable
fun Confirm(title: String, message: String, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Head(title) }, text = { Text(message) },
        confirmButton = { TextButton(confirm) { Text("确认",color = colors.error) } },
        dismissButton = { TextButton(close) { Text("取消") } })
}
