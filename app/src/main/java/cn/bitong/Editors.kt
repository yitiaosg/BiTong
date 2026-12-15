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
import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import kotlin.math.roundToInt

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier,
          type: KeyboardType = KeyboardType.Decimal, max: Int = 24, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= max) change(it) }, modifier.fillMaxWidth(),
        label = { Text(label, maxLines = 1) }, singleLine = true, shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(keyboardType = type),
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = muted.copy(.4f)))
}

@Composable
fun Editor(title: String, close: () -> Unit, footer: @Composable () -> Unit,
           body: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().imePadding()
        .padding(horizontal = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Head(title, Modifier.weight(1f))
            IconButton(close) { Icon(Icons.Outlined.Close, "关闭") }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = body)
        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { footer() }
    }
}

@Composable
fun PlanEditor(old: Plan?, close: () -> Unit, save: (Plan) -> Unit) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(old?.name ?: "我的计划") }
    var unit by rememberSaveable { mutableStateOf(old?.unit ?: "USDT") }
    var capital by rememberSaveable { mutableStateOf(old?.initial?.inputText() ?: "10000") }
    var date by rememberSaveable { mutableStateOf((old?.start ?: LocalDate.now()).toString()) }
    val start = LocalDate.parse(date)
    var period by rememberSaveable { mutableStateOf(old?.period ?: Period.DAY) }
    var days by rememberSaveable { mutableStateOf((old?.days ?: 3).toString()) }
    var mode by rememberSaveable { mutableStateOf(old?.mode ?: Mode.COMPOUND) }
    var split by rememberSaveable { mutableIntStateOf(old?.reinvest ?: 50) }
    var amount by rememberSaveable { mutableStateOf(old?.goal?.inputText() ?: "") }
    var rate by rememberSaveable { mutableStateOf(old?.ratePercent?.inputText() ?: "1") }
    var auto by rememberSaveable { mutableStateOf(old?.auto ?: true) }
    // New plans default to a gentle catch-up and basic risk rules; existing plans keep theirs.
    var spread by rememberSaveable { mutableStateOf((old?.spread ?: 3).toString()) }
    var cap by rememberSaveable { mutableStateOf(if (old == null) "1.5" else old.cap?.inputText() ?: "") }
    var loss by rememberSaveable { mutableStateOf(if (old == null) "5" else old.lossLimit?.inputText() ?: "") }
    var streak by rememberSaveable { mutableStateOf(if (old == null) "3" else old.streakLimit?.toString() ?: "") }
    var drawdown by rememberSaveable { mutableStateOf(if (old == null) "15" else old.drawdownLimit?.inputText() ?: "") }
    val locked = old != null && (old.entries.isNotEmpty() || old.flows.isNotEmpty())
    val initial = number(capital)?.takeIf { it > zero }
    val d = if (period == Period.DAYS) days.toIntOrNull()?.takeIf { it in 2..365 } else 3
    val goal = if (amount.isBlank()) null else number(amount)
    val percent = number(rate)
    val spreadCount = spread.toIntOrNull()?.takeIf { it in 1..24 }
    val capValue = if (cap.isBlank()) null else number(cap)
    val lossValue = if (loss.isBlank()) null else number(loss)
    val streakValue = if (streak.isBlank()) null else streak.toIntOrNull()
    val drawdownValue = if (drawdown.isBlank()) null else number(drawdown)
    val hundred = java.math.BigDecimal(100)
    val invalid = when {
        name.isBlank() || unit.isBlank() -> "请填写名称和计价单位"
        initial == null -> "请填写正数本金，最多 8 位小数"
        d == null -> "每期天数应为 2 至 365 天"
        percent == null || percent <= zero -> "请填写正数收益率，最多 8 位小数"
        amount.isNotBlank() && (goal == null || goal <= initial) -> "资产目标应高于初始本金，也可以留空"
        spreadCount == null -> "差额分摊期数应为 1 至 24"
        cap.isNotBlank() && (capValue == null || capValue < java.math.BigDecimal.ONE || capValue > hundred) -> "上调上限应为 1 至 100 倍，也可以留空"
        loss.isNotBlank() && (lossValue == null || lossValue <= zero || lossValue > hundred) -> "单期亏损上限应在 0 至 100% 之间"
        streak.isNotBlank() && (streakValue == null || streakValue !in 1..99) -> "连亏暂停期数应为 1 至 99"
        drawdown.isNotBlank() && (drawdownValue == null || drawdownValue <= zero || drawdownValue > hundred) -> "最大回撤应在 0 至 100% 之间"
        else -> null
    }
    Editor(if (old == null) "新建计划" else "编辑计划", close, {
        if (invalid != null) Caption(invalid, colors.error)
        Primary(if (old == null) "创建计划" else "保存计划", invalid == null) {
            val base = old ?: Plan(name, unit, initial!!, start, period, d!!, mode, split, percent!!)
            save(base.copy(name = name.trim(), unit = unit.trim().uppercase().take(10),
                initial = if (locked) base.initial else initial!!, start = if (locked) base.start else start,
                period = if (locked) base.period else period, days = if (locked) base.days else d!!,
                mode = if (locked) base.mode else mode, reinvest = if (locked) base.reinvest else split,
                ratePercent = percent!!, goal = goal, auto = auto, spread = spreadCount!!, cap = capValue,
                lossLimit = lossValue, streakLimit = streakValue, drawdownLimit = drawdownValue))
        }
    }) {
        Panel {
            Field("计划名称", name, type = KeyboardType.Text, max = 30) { name = it }
            if (locked) {
                Line("初始本金", "${old!!.initial.fmt()} $unit")
                Caption("已有记录，起始日期、周期、本金与分配方式已固定。要更换这些参数，可在「计划与备份」中以当前余额另开新计划。")
            } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("初始本金", capital, Modifier.weight(1.5f)) { capital = it }
                Field("计价单位",unit,Modifier.weight(1f),KeyboardType.Text,10) { unit = it }
            }
        }
        Panel {
            Head("交易周期")
            if (locked) Line("起始日期 · ${old!!.frequency}",date)
            else {
                Row(Modifier.fillMaxWidth().clickable {
                    DatePickerDialog(context, { _, y, m, day -> date = LocalDate.of(y,m+1,day).toString() },
                        start.year,start.monthValue-1,start.dayOfMonth).show()
                }.padding(vertical = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.DateRange,null,tint = accent)
                    Caption("  起始日期",modifier = Modifier.weight(1f))
                    Text(date)
                    Icon(Icons.Outlined.ArrowDropDown,null)
                }
                Segments(Period.entries.map { it.label },period.ordinal) { period = Period.entries[it] }
                if (period == Period.DAYS) Field("每期天数",days,type = KeyboardType.Number,max = 3) { days = it }
            }
            Caption("计划长期有效，无需设定总期数。")
        }
        Panel {
            Head("利润分配")
            if (!locked) Segments(Mode.entries.map { it.label },mode.ordinal) { mode = Mode.entries[it] }
            else Chip(mode.label)
            if (mode == Mode.MIXED && !locked) {
                LiquidValueSlider(split.toFloat(), { split = it.roundToInt().coerceIn(1,99) },1f..99f,
                    Modifier.fillMaxWidth(),colors.surface)
            }
            Caption(when (mode) {
                Mode.COMPOUND -> "盈利全部转入下期本金，按新余额计算目标。"
                Mode.FIXED -> "每期按本金计算目标，盈利全部锁定。"
                Mode.MIXED -> "盈利的 $split% 转入本金，${100-split}% 锁定。"
            } + "亏损只从在投余额扣除。")
        }
        Panel {
            Head("收益目标")
            Field("每期目标收益率 (%)", rate) { rate = it }
            Field("目标总资产 · $unit（可选）",amount) { amount = it }
            if (initial != null && percent != null && percent > zero && d != null) {
                Line("首期基准盈亏",initial.percent(percent).fmt(true),accent)
                if (goal != null && goal > initial) Line("目标总盈亏",(goal-initial).fmt(true),accent)
                val draft = Plan(name, unit, initial, start, period, d, mode, split, percent)
                val annual = draft.annual()
                val (advice, severe) = annualAdvice(annual)
                Line("等效年化", if (annual.isFinite() && annual < 1e6) pct(annual) else "极高",
                    if (severe) colors.error else colors.onSurface)
                if (advice.isNotEmpty()) Caption(advice, if (severe) colors.error else muted)
            }
            Caption("总资产包含在投余额与锁定利润。达标后仍可继续记录。")
            HorizontalDivider(color = colors.outlineVariant)
            Toggle("动态调整目标","落后时在之后几期补足差额，领先时相应放缓。",auto) { auto = it }
            if (auto) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field("差额分摊期数", spread, Modifier.weight(1f), KeyboardType.Number, 2) { spread = it }
                    Field("上调上限（倍）", cap, Modifier.weight(1f)) { cap = it }
                }
                Caption("亏损后不把全部缺口压到下一期，避免追损。上限按基准收益率的倍数计算，留空表示不设上限。")
            }
        }
        Panel {
            Head("风控规则")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("单期亏损上限 %", loss, Modifier.weight(1f)) { loss = it }
                Field("最大回撤 %", drawdown, Modifier.weight(1f)) { drawdown = it }
            }
            Field("连续亏损暂停（期）", streak, type = KeyboardType.Number, max = 2) { streak = it }
            Caption("单期上限按期初在投余额计算，会显示为本期止损线；触及任一规则时在概览中提醒。留空表示不启用。")
        }
    }
}
