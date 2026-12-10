package pe.tesseris.apptorneo.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Typography

val Ink = Color(0xFF171717)
val Paper = Color(0xFFF7F6F3)
val Card = Color(0xFFFFFFFF)
val Line = Color(0xFFE4E2DC)
val Muted = Color(0xFF6B6B6B)

@Deprecated("Usar Ink")
val Pink = Ink
@Deprecated("Usar Ink")
val Gold = Ink
@Deprecated("Usar Muted")
val Mint = Muted
val Bg = Paper

private val colors = lightColorScheme(
    primary = Ink,
    onPrimary = Color.White,
    secondary = Ink,
    onSecondary = Color.White,
    tertiary = Muted,
    background = Paper,
    onBackground = Ink,
    surface = Card,
    onSurface = Ink,
    error = Color(0xFF8B1E2D),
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
