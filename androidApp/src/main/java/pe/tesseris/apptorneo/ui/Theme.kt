package pe.tesseris.apptorneo.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Typography

val Pink = Color(0xFFFF2E6D)
val Gold = Color(0xFFF5C14A)
val Mint = Color(0xFF3EE0C4)
val Bg = Color(0xFF07070B)
val Card = Color(0xFF12121A)
val Line = Color(0xFF2A2A38)

private val colors = darkColorScheme(
    primary = Pink,
    onPrimary = Color.White,
    secondary = Gold,
    onSecondary = Color(0xFF1A1200),
    tertiary = Mint,
    background = Bg,
    onBackground = Color(0xFFF4F1EA),
    surface = Card,
    onSurface = Color(0xFFF4F1EA),
    error = Color(0xFFFF8AA8),
)

private val type = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.Black, fontSize = 34.sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 26.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp),
)

@Composable
fun TorneoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = type, content = content)
}
