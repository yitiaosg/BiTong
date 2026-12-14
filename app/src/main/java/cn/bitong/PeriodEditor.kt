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
import androidx.compose.ui.text.input.KeyboardType
import kotlin.math.absoluteValue

@Composable
fun PeriodEditor(p: Plan, r: Report, i: Int, targetOnly: Boolean, close: () -> Unit, save: (Plan) -> Unit) {
    val row = r.row(i) ?: return
    val old = p.entries.getOrNull(i)
    val title = "第 ${i+1} 期 · ${p.range(i)}"
    if (targetOnly) {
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
        return
    }

    var loss by rememberSaveable { mutableStateOf((old?.pnl ?: zero) < zero) }
    var input by rememberSaveable { mutableStateOf(old?.pnl?.absoluteValue?.inputText() ?: "") }
    var note by rememberSaveable { mutableStateOf(old?.note ?: "") }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val amount = number(input)?.let { if (loss) -it else it }
    val target = old?.target ?: if (old == null) row.pnl else null
    val changed = amount?.let { p.record(i, Entry(it,note.trim(),target)) }
    val preview = remember(changed) { changed?.report() }
    val error = when {
        preview == null -> "请填入实际金额，最多 8 位小数"
        preview.history.any { it.after.active < zero } -> "亏损超出在投余额，请检查本期和后续记录"
        preview.history.any { !it.after.total.isFinite() } -> "总资产超出范围"
        else -> null
    }
    Editor(if (old == null) "记录盈亏" else "修改盈亏", close, {
        if (error != null && input.isNotEmpty()) Caption(error, colors.error)
        Primary("保存盈亏", error == null) { save(changed!!) }
    }) {
        Panel {
            Head(title)
            Line("期初在投余额",row.before.active.fmt())
            target?.let { Line("当期目标",it.fmt(true),accent) }
            Segments(listOf("盈利","亏损"),if (loss) 1 else 0) { loss = it == 1 }
            Field("实际净盈亏 · ${p.unit}",input) { input = it }
            Caption("填写扣除手续费后的金额，无交易填 0。保存后将结算整期。")
            Field("备注或交易对（可选）",note,type = KeyboardType.Text,max = 240) { note = it }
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
    if (deleting) Confirm("撤销第 ${i+1} 期？","本期将恢复为待记录，备注也会移除。",{ deleting = false }) {
        save(p.copy(entries = p.entries.dropLast(1)))
    }
}

@Composable
fun Confirm(title: String, message: String, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Head(title) }, text = { Text(message) },
        confirmButton = { TextButton(confirm) { Text("确认",color = colors.error) } },
        dismissButton = { TextButton(close) { Text("取消") } })
}
