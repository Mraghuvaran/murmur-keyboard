package app.murmur.voice.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF0B100D)
val Surface = Color(0xFF141B17)
val SurfaceHigh = Color(0xFF1B2520)
val Hairline = Color(0xFF243028)
val Outline = Color(0xFF39463E)
val Lime = Color(0xFFC8F57A)
val LimeDark = Color(0xFF27351E)
val Mist = Color(0xFF9CA99F)
val Paper = Color(0xFFF3F5EE)
val Coral = Color(0xFFFF8D7A)

private val colors = darkColorScheme(
    primary = Lime, onPrimary = Ink, primaryContainer = LimeDark, onPrimaryContainer = Lime,
    secondary = Mist, onSecondary = Ink, secondaryContainer = SurfaceHigh, onSecondaryContainer = Paper,
    background = Ink, onBackground = Paper, surface = Surface, onSurface = Paper,
    surfaceVariant = SurfaceHigh, onSurfaceVariant = Mist, outline = Outline,
    outlineVariant = Hairline,
    error = Coral, onError = Ink, errorContainer = Color(0xFF3A211E), onErrorContainer = Coral,
)

private val type = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.4.sp),
)

private val shapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MurmurTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = type, shapes = shapes, content = content)
}
