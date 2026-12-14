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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

val ink = Color(0xFF052C2C)
val mint = Color(0xFF72F4C4)
val citron = Color(0xFFD7FA90)
val colors @Composable get() = MaterialTheme.colorScheme
val muted @Composable get() = colors.onSurfaceVariant
val accent @Composable get() = colors.primary
val largeShape = RoundedCornerShape(26.dp)

@Composable
fun TongTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) darkColorScheme(
        primary = mint, onPrimary = ink, primaryContainer = Color(0xFF124F47),
        onPrimaryContainer = mint, background = Color(0xFF0A1618), surface = Color(0xFF132425),
        onSurface = Color(0xFFF0F8F6), onSurfaceVariant = Color(0xFFA2BAB7),
        surfaceContainerHigh = Color(0xFF23383A), outlineVariant = Color(0xFF314648),
        error = Color(0xFFFF958D)
    ) else lightColorScheme(
        primary = Color(0xFF007960), onPrimary = Color.White, primaryContainer = Color(0xFFCCF7EA),
        onPrimaryContainer = Color(0xFF00644F), background = Color(0xFFF1F6F5), surface = Color.White,
        onSurface = Color(0xFF102E2B), onSurfaceVariant = Color(0xFF5D7371),
        surfaceContainerHigh = Color(0xFFEBF2F1), outlineVariant = Color(0xFFE0EAE8),
        error = Color(0xFFC54148)
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content)
    }
}

private val formats = ThreadLocal.withInitial {
    listOf("#,##0.00######","#,##0.00","#,##0.00####").map {
        DecimalFormat(it, DecimalFormatSymbols(Locale.US)).apply { roundingMode = RoundingMode.HALF_UP }
    }
}
fun Money.fmt(signed: Boolean = false, full: Boolean = false): String {
    val precise = full || (signum() != 0 && abs() < Money("0.01"))
    return (if (signed && signum() > 0) "+" else "") + formats.get()!![if (precise) 0 else 1].format(this)
}
fun pct(rate: Double, fine: Boolean = false): String {
    val x = rate * 100
    return if (x != 0.0 && kotlin.math.abs(x) < 0.000001) {
        if (x > 0) "<0.000001%" else ">−0.000001%"
    } else formats.get()!![if (fine || kotlin.math.abs(x) < 0.01) 2 else 1].format(Money.valueOf(rate).movePointRight(2)) + "%"
}
@Composable fun tone(value: Money) = when (value.signum()) {
    1 -> accent
    -1 -> colors.error
    else -> colors.onSurface
}

@Composable
fun Figure(value: String, size: Int = 20, color: Color = colors.onSurface, end: Boolean = false) {
    BasicText(value, Modifier.fillMaxWidth(), maxLines = 1,
        style = MaterialTheme.typography.titleLarge.copy(color = color, fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp, lineHeight = (size + 5).sp, fontFeatureSettings = "tnum",
            textAlign = if (end) TextAlign.End else TextAlign.Start),
        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = size.sp, stepSize = 0.5.sp))
}
@Composable
fun Caption(text: String, color: Color = muted, modifier: Modifier = Modifier) {
    Text(text, modifier, color = color, fontSize = 13.sp, lineHeight = 20.sp)
}
@Composable
fun Head(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 25.sp)
}
@Composable
fun Panel(modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(largeShape).background(colors.surface).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = body)
}
@Composable
fun Chip(label: String, fg: Color = colors.onPrimaryContainer, bg: Color = colors.primaryContainer) {
    Text(label, Modifier.background(bg, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
        color = fg, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
}
@Composable
fun Line(label: String, value: String, color: Color = colors.onSurface) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Caption(label, modifier = Modifier.weight(.43f))
        Box(Modifier.weight(.57f)) { Figure(value, 16, color, true) }
    }
}
@Composable
fun Primary(text: String, enabled: Boolean = true, action: () -> Unit) {
    Button(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
@Composable
fun Toggle(title: String, message: String, checked: Boolean, action: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Caption(message)
        }
        LiquidSwitch(checked, action)
    }
}
@Composable
fun Segments(items: List<String>, index: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().background(colors.surfaceContainerHigh, CircleShape).padding(4.dp)) {
        items.forEachIndexed { i, text ->
            val active = i == index
            Box(Modifier.weight(1f).clip(CircleShape)
                .background(if (active) colors.surface else Color.Transparent)
                .clickable { onSelect(i) }.heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
                Text(text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (active) accent else muted, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

val curveIcon = ImageVector.Builder("趋势", 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round,
        strokeLineCap = StrokeCap.Round) {
        moveTo(3f, 4f); lineTo(3f,20f); lineTo(21f,20f)
        moveTo(6f,14f); lineTo(11f,9f); lineTo(15f,12f); lineTo(21f,5f)
    }
}.build()
