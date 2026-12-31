package app.murmur.voice.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.murmur.voice.R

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

// Brand pairing: Instrument Serif for display and headings, Inter for body and UI text.
// Bundled so every surface stays on-brand regardless of the user's system font.
val MurmurDisplay = FontFamily(Font(R.font.instrument_serif, FontWeight.Normal))
val MurmurText = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)

private val type = Typography(
    displaySmall = TextStyle(fontFamily = MurmurDisplay, fontWeight = FontWeight.Normal, fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = MurmurDisplay, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = MurmurDisplay, fontWeight = FontWeight.Normal, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = MurmurDisplay, fontWeight = FontWeight.Normal, fontSize = 18.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = MurmurText, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontFamily = MurmurText, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontFamily = MurmurText, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = MurmurText, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = MurmurText, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.8.sp),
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
