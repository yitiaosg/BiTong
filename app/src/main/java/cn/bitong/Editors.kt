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
    var capital by rememberSaveable { mutableStateOf(old?.initial?.toPlainString() ?: "10000") }
    var date by rememberSaveable { mutableStateOf((old?.start ?: LocalDate.now()).toString()) }
    val start = LocalDate.parse(date)
    var period by rememberSaveable { mutableStateOf(old?.period ?: Period.DAY) }
    var days by rememberSaveable { mutableStateOf((old?.days ?: 3).toString()) }
    var count by rememberSaveable { mutableStateOf((old?.count ?: 30).toString()) }
    var mode by rememberSaveable { mutableStateOf(old?.mode ?: Mode.COMPOUND) }
    var split by rememberSaveable { mutableIntStateOf(old?.reinvest ?: 50) }
    var byAmount by rememberSaveable { mutableStateOf(old != null) }
    var amount by rememberSaveable { mutableStateOf(old?.goal?.toPlainString() ?: "12000") }
    var rate by rememberSaveable { mutableStateOf("1") }
    var auto by rememberSaveable { mutableStateOf(old?.auto ?: true) }
    val locked = old?.entries?.isNotEmpty() == true
    val min = maxOf(1, old?.entries?.size ?: 0, (old?.overrides?.keys?.maxOrNull() ?: -1) + 1)
    val n = count.toIntOrNull()?.takeIf { it in min..1200 }
    val initial = number(capital)?.takeIf { it > zero }
    val d = if (period == Period.DAYS) days.toIntOrNull()?.takeIf { it in 2..365 } else 3
    val share = when(mode) {
        Mode.COMPOUND -> 100
        Mode.FIXED -> 0
        Mode.MIXED -> split
    }
    val goal = if (byAmount) number(amount) else if (initial != null && n != null) {
        number(rate)?.let { profitForRate(initial, n, share, it.toDouble()/100)?.plus(initial) }
    } else null
    val invalid = when {
        name.isBlank() || unit.isBlank() -> "请填写名称和计价单位"
        initial == null -> "请填写正数本金，最多 8 位小数"
        d == null -> "每期天数应为 2 至 365 天"
        n == null -> "总期数应为 $min 至 1200，须包含已设定的期次"
        goal == null || goal >= limit -> "目标格式有误或超出范围，请调整金额、利率或期数"
        goal <= initial -> "期末总资产应高于初始本金"
        else -> null
    }
    Editor(if (old == null) "新建计划" else "编辑计划", close, {
        if (invalid != null) Caption(invalid, colors.error)
        Primary(if (old == null) "创建计划" else "保存计划", invalid == null) {
            save(Plan(name.trim(),unit.trim().uppercase().take(10),initial!!,start,period,d!!,n!!,
                mode,split,goal!!,auto,old?.overrides.orEmpty(),old?.entries.orEmpty()))
        }
    }) {
        Panel {
            Field("计划名称", name, type = KeyboardType.Text, max = 30) { name = it }
            if (locked) {
                Line("初始本金", "$capital $unit")
                Caption("已有记录，起始日期、周期、本金与分配方式已固定。要更换这些参数，请新建计划。")
            } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("初始本金", capital, Modifier.weight(1.5f)) { capital = it }
                Field("计价单位",unit,Modifier.weight(1f),KeyboardType.Text,10) { unit = it }
            }
        }
        Panel {
            Head("交易周期")
            if (locked) Line("起始日期 · ${old.frequency}",date)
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
            Field("总期数",count,type = KeyboardType.Number,max = 4) { count = it }
            if (n != null && d != null) {
                val last = when(period) {
                    Period.MONTH -> start.plusMonths(n.toLong())
                    Period.WEEK -> start.plusWeeks(n.toLong())
                    Period.DAY -> start.plusDays(n.toLong())
                    Period.DAYS -> start.plusDays((n*d).toLong())
                }
                Caption("截至 ${last.minusDays(1)}，共 $n 期")
            }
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
                Mode.FIXED -> "每期按初始本金计算目标，盈利全部锁定。"
                Mode.MIXED -> "盈利的 $split% 转入本金，${100-split}% 锁定。"
            } + "亏损只从在投余额扣除。")
        }
        Panel {
            Head("最终目标")
            Segments(listOf("按每期收益率","按期末总资产"),if (byAmount) 1 else 0) {
                if (it == 1 && !byAmount && goal != null) amount = goal.toPlainString()
                if (it == 0 && byAmount && goal != null && initial != null && n != null)
                    rate = Money.valueOf(requiredRate(initial,goal-initial,share,n,emptyList())*100).rounded().toPlainString()
                byAmount = it == 1
            }
            if (byAmount) Field("期末总资产 · $unit",amount) { amount = it }
            else Field("每期目标收益率 (%)", rate) { rate = it }
            if (invalid == null) {
                Line("期末总资产", goal!!.fmt(full = true), accent)
                Line("预计总盈亏", (goal-initial!!).fmt(true),accent)
                Line("基准收益率", pct(requiredRate(initial,goal-initial,share,n!!,emptyList()),true))
            }
            Caption("总资产包含在投余额与锁定利润。基准按每期等收益率计算，可在规划中为单期另设目标。")
            HorizontalDivider(color = colors.outlineVariant)
            Toggle("动态调整目标","录入后按剩余期数重算达标所需的收益率。",auto) { auto = it }
        }
    }
}
