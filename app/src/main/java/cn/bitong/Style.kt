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

import android.os.Build
import androidx.compose.ui.platform.LocalContext

val colors @Composable get() = MaterialTheme.colorScheme
val muted @Composable get() = colors.onSurfaceVariant
val accent @Composable get() = colors.primary
val largeShape = RoundedCornerShape(26.dp)

@Composable
fun TongTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        val dynamic = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dynamic.copy(background = dynamic.surfaceContainerLow, surface = dynamic.surfaceContainerLowest)
    } else if (dark) darkColorScheme(
        primary = Color(0xFFB0C6FF), onPrimary = Color(0xFF002D71), primaryContainer = Color(0xFF264588),
        onPrimaryContainer = Color(0xFFD8E2FF), background = Color(0xFF10131B), surface = Color(0xFF1B1F2B),
        onSurface = Color(0xFFE3E7F3), onSurfaceVariant = Color(0xFFC4C7D6),
        surfaceContainerHigh = Color(0xFF2C303C), outlineVariant = Color(0xFF414753),
        tertiary = Color(0xFF83D6E7), error = Color(0xFFFFB4AB)
    ) else lightColorScheme(
        primary = Color(0xFF315FCE), onPrimary = Color.White, primaryContainer = Color(0xFFDCE6FF),
        onPrimaryContainer = Color(0xFF143E9D), background = Color(0xFFF1F4FC), surface = Color.White,
        onSurface = Color(0xFF161E32), onSurfaceVariant = Color(0xFF525E73),
        surfaceContainerHigh = Color(0xFFEBEFF9), outlineVariant = Color(0xFFDEE3EF),
        tertiary = Color(0xFF006777), error = Color(0xFFBB313A)
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content)
    }
}

// Decimal conversion here is for presentation and editable strings only.
// In particular a value that rounds to zero must not show a misleading sign.
private val amounts = ThreadLocal.withInitial {
    DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US)).apply { roundingMode = RoundingMode.HALF_UP }
}
fun Money.inputText(): String = norm().toPlainString()
fun Money.fmt(signed: Boolean = false): String {
    val shown = setScale(2, RoundingMode.HALF_UP)
    if (shown.signum() == 0) return "0.00"
    return (if (signed && shown.signum() > 0) "+" else "") + amounts.get()!!.format(shown)
}
fun pct(rate: Double): String {
    if (!rate.isFinite()) return "—"
    return java.math.BigDecimal(rate * 100).fmt() + "%"
}
@Composable fun tone(value: Money) = when (value.setScale(2, RoundingMode.HALF_UP).signum()) {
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
fun Panel(modifier: Modifier = Modifier, color: Color = colors.surface, body: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(largeShape).background(color).padding(18.dp),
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
