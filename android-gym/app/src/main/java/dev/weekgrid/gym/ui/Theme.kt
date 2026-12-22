package dev.weekgrid.gym.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

object C {
    val bg = Color(0xFF000000)
    val surface = Color(0xFF0A0A0E)
    val raise = Color(0xFF121218)
    val raise2 = Color(0xFF1A1A22)
    val line = Color(0xFF23232E)
    val glass = Color(0xA80E0E14)
    val glassSolid = Color(0xE00E0E14)
    val glassHi = Color(0x16FFFFFF)
    val rim = Color(0x22FFFFFF)
    val text = Color(0xFFECECEC)
    val muted = Color(0xFF8A8A94)
    val dim = Color(0xFF52525D)
    val gym = Color(0xFFF2667A)
    val mint = Color(0xFF86CFB0)
    val coral = Color(0xFFD99AA0)
    val amber = Color(0xFFE3B66B)
    val sky = Color(0xFF8DB4E2)
    val water = Color(0xFF4CC9F0)
    val dayColors = listOf(
        Color(0xFF8FA8E8), // Mon
        Color(0xFFB3A4E0), // Tue
        Color(0xFF86CFB0), // Wed
        Color(0xFFDCC08A), // Thu
        Color(0xFFD99AA0), // Fri
        Color(0xFF8FC4D6), // Sat
        Color(0xFFD6A3C4), // Sun
    )
}

fun dayAccent(d: LocalDate): Color = C.dayColors[(d.dayOfWeek.value - 1).mod(7)]

@Composable
fun GymTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        background = C.bg, surface = C.surface, primary = C.gym, onPrimary = Color.Black,
        onBackground = C.text, onSurface = C.text, surfaceVariant = C.raise, outline = C.line,
    ),
    content = content,
)

@Composable
fun T(text: String, size: TextUnit = 15.sp, color: Color = C.text, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier = modifier, color = color, fontSize = size, fontWeight = weight, maxLines = maxLines, lineHeight = size * 1.3f)

@Composable
fun Label(text: String, modifier: Modifier = Modifier) =
    T(text.uppercase(), 11.sp, C.muted, FontWeight.Bold, modifier.padding(bottom = 6.dp))

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    border: Color = C.rim,
    bg: Color = C.glass,
    pad: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val sheen = Brush.linearGradient(colors = listOf(C.glassHi, Color.Transparent))
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .background(sheen)
            .border(1.dp, border, shape)
            .padding(pad),
        content = content,
    )
}

@Composable
fun Btn(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, color: Color = Color.Unspecified,
    enabled: Boolean = true, danger: Boolean = false, small: Boolean = false,
) {
    val resolved = if (color == Color.Unspecified) C.gym else color
    val tinted = !primary && enabled && !danger && color != Color.Unspecified
    val shape = RoundedCornerShape(if (small) 10.dp else 14.dp)
    val bg = when { !enabled -> C.raise; primary -> resolved; tinted -> resolved.copy(alpha = 0.14f); else -> C.raise }
    val fg = when { !enabled -> C.dim; primary -> Color.Black; danger -> C.coral; tinted -> resolved; else -> C.text }
    val borderCol = when { primary && enabled -> bg; tinted -> resolved.copy(alpha = 0.45f); else -> C.line }
    Box(
        modifier.clip(shape).background(bg).border(1.dp, borderCol, shape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (small) 12.dp else 18.dp, vertical = if (small) 8.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) { T(text, if (small) 13.sp else 15.sp, fg, FontWeight.Bold) }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = C.gym) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier.clip(shape).background(if (selected) color else C.raise).border(1.dp, if (selected) color else C.line, shape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { T(text, 13.sp, if (selected) Color.Black else C.text, FontWeight.SemiBold) }
}

@Composable
fun Bar(fraction: Float, color: Color = C.gym, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(500), label = "bar")
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(C.line)) {
        Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(50)).background(color))
    }
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "",
    number: Boolean = false, size: TextUnit = 15.sp, onDone: (() -> Unit)? = null, singleLine: Boolean = true,
) {
    val shape = RoundedCornerShape(10.dp)
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = singleLine,
        textStyle = TextStyle(color = C.text, fontSize = size, fontWeight = FontWeight.SemiBold),
        cursorBrush = SolidColor(C.gym),
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = modifier,
        decorationBox = { inner ->
            Box(Modifier.clip(shape).background(C.raise).border(1.dp, C.line, shape).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (value.isEmpty()) T(placeholder, size, C.dim, FontWeight.SemiBold)
                inner()
            }
        },
    )
}

@Composable
fun SpacedRow(modifier: Modifier = Modifier, gap: Dp = 8.dp, content: @Composable RowScope.() -> Unit) =
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically, content = content)

private operator fun TextUnit.times(f: Float): TextUnit = (value * f).sp

@Suppress("DEPRECATION")
fun buzz(ctx: Context, ms: Long = 20, pattern: LongArray? = null) {
    runCatching {
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (v == null || !v.hasVibrator()) return
        if (pattern != null) v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        else v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}
