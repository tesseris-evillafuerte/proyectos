package pe.tesseris.apptorneo.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Ink = Color(0xFFF3F2EE)
val Paper = Color(0xFF111111)
val Card = Color(0xFF1A1A1A)
val Line = Color(0xFF2C2C2C)
val Muted = Color(0xFF9B9B97)
val Glow = Color(0xFF3DD68C)

@Deprecated("Usar Ink")
val Pink = Ink
@Deprecated("Usar Ink")
val Gold = Ink
@Deprecated("Usar Muted")
val Mint = Muted
val Bg = Paper

private val colors = darkColorScheme(
    primary = Ink,
    onPrimary = Paper,
    secondary = Ink,
    onSecondary = Paper,
    tertiary = Muted,
    background = Paper,
    onBackground = Ink,
    surface = Card,
    onSurface = Ink,
    surfaceVariant = Card,
    onSurfaceVariant = Muted,
    outline = Line,
    error = Color(0xFFE08A8A),
    onError = Paper,
)

private val type = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 32.sp, color = Ink),
    headlineMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, color = Ink),
    titleLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 18.sp, color = Ink),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, color = Ink),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Ink),
)

@Composable
fun TorneoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = type, content = content)
}
