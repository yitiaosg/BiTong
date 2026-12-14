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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt

private val fog = Color.White.copy(alpha = .84f)
private val coral = Color(0xFFFFB6AF)

@Composable
private fun Legend(color: Color, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(title, fontSize = 12.sp, color = fog)
    }
}

@Composable
fun Curve(p: Plan, report: Report, history: Boolean = false, bars: Boolean = false) {
    val n = p.entries.size
    val ink = lerp(Color.Black, colors.primary, .38f)
    val mint = lerp(colors.primary, Color.White, .56f)
    val citron = lerp(colors.tertiary, Color.White, .72f)
    val points = remember(p, history, bars) {
        val rows = if (history) report.history else report.history + report.preview
        listOf(zero) + rows.map { if (bars) it.pnl else it.after.profit }
    }
    val end = points.lastIndex
    var selected by remember(p, history, bars) { mutableIntStateOf(n) }
    val current = points[selected]
    val valueColor = if (current < zero) coral else Color.White
    val readout = when {
        selected == 0 -> "起点"
        selected > n -> "预计 · 第 ${selected} 期"
        else -> "实际 · 第 ${selected} 期"
    }
    val heading = if (bars) "单期盈亏" else "累计盈亏"
    Column(Modifier.fillMaxWidth().clip(largeShape)
        .background(Brush.linearGradient(listOf(lerp(Color.Black, colors.primary, .54f), ink, lerp(ink, Color.Black, .28f))))
        .padding(horizontal = 20.dp, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Caption("$heading  ·  ${p.unit}", fog, Modifier.weight(1f))
            Chip(readout, mint, mint.copy(.11f))
        }
        Spacer(Modifier.height(4.dp))
        Figure(current.fmt(true), 36, valueColor)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (bars) {
                Legend(mint, "盈利")
                Legend(coral, "亏损")
            } else {
                Legend(mint, "实际")
                if (end > n) Legend(citron, "目标推算")
            }
            Spacer(Modifier.weight(1f))
            Caption(if (selected == 0) p.start.toString() else p.range(selected - 1), fog)
        }
        val high = points.max().toDouble()
        val low = points.min().toDouble()
        Spacer(Modifier.height(12.dp))
        Canvas(Modifier.fillMaxWidth().height(if (history) 174.dp else 128.dp)
            .semantics { contentDescription = "$readout $heading ${current.fmt(true)} ${p.unit}" }
            .pointerInput(end) {
                detectTapGestures { at ->
                    val inset = 8.dp.toPx()
                    selected = ((at.x - inset) / (size.width - 2 * inset) * end).roundToInt().coerceIn(0,end)
                }
            }) {
            val inset = 8.dp.toPx()
            val gap = (size.width - 2 * inset) / end.coerceAtLeast(1)
            fun x(i: Int) = inset + i * gap
            fun y(v: Double): Float = if (high == low) size.height / 2 else
                inset + ((high - v) / (high - low)).toFloat() * (size.height - 2 * inset)
            fun pt(i: Int) = Offset(x(i),y(points[i].toDouble()))
            val base = y(0.0)
            for (i in 0..4) {
                val yy = inset + (size.height - inset*2)*i/4
                drawLine(fog.copy(.12f), Offset(0f,yy), Offset(size.width,yy), 1.dp.toPx())
            }
            drawLine(fog.copy(.35f), Offset(0f,base), Offset(size.width,base), 1.dp.toPx())
            val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
            if (bars) {
                val w = minOf(14.dp.toPx(), gap * .65f)
                for (i in 1..end) {
                    val a = pt(i)
                    drawRect(if (a.y < base) mint else coral,
                        Offset(a.x - w/2, minOf(a.y,base)), Size(w,kotlin.math.abs(a.y-base)))
                }
            } else {
                fun path(first: Int, last: Int) = Path().apply {
                    moveTo(pt(first).x,pt(first).y)
                    for (i in first + 1..last) lineTo(x(i),pt(i).y)
                }
                val actual = path(0,n)
                val fill = path(0,n).apply {
                    lineTo(x(n),size.height); lineTo(x(0),size.height); close()
                }
                drawPath(fill, Brush.verticalGradient(listOf(mint.copy(.34f),mint.copy(.01f))))
                drawPath(actual, mint, style = Stroke(2.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (n < end) drawPath(path(n,end), citron,
                    style = Stroke(2.dp.toPx(), pathEffect = dash, cap = StrokeCap.Round))
                drawCircle(mint,3.dp.toPx(), pt(n))
                if (end > n) drawCircle(citron,3.dp.toPx(),pt(end))
            }
            val spot = pt(selected)
            val tint = if (selected > n) citron else if (bars && current < zero) coral else mint
            drawLine(tint.copy(.5f), Offset(spot.x,0f),Offset(spot.x,size.height),1.dp.toPx(),pathEffect = dash)
            drawCircle(tint.copy(.2f),8.dp.toPx(),spot)
            drawCircle(tint,4.dp.toPx(),spot)
            drawCircle(ink,2.dp.toPx(),spot)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Caption("起点", fog)
            Caption(if (bars) "轻触柱形查看各期" else "轻触曲线查看各期", fog)
            Caption("第 $end 期", fog)
        }
    }
}
