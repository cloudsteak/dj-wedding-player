package app.weddingcue.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFFE6B15A),
    onPrimary = Color(0xFF2A1C00),
    secondary = Color(0xFFD7C4A3),
    background = Color(0xFF101114),
    surface = Color(0xFF1A1C21),
    surfaceVariant = Color(0xFF2A2D34),
    onBackground = Color(0xFFF3F1EA),
    onSurface = Color(0xFFF3F1EA),
    error = Color(0xFFFFB4AB),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF8A5A00),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF6B5A45),
    background = Color(0xFFF7F4EE),
    surface = Color(0xFFFFFCF7),
    surfaceVariant = Color(0xFFE7E1D6),
    onBackground = Color(0xFF1C1B19),
    onSurface = Color(0xFF1C1B19),
)

@Composable
fun WeddingCueTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
}

val CueColors = listOf(
    Color(0xFFE35D5D),
    Color(0xFFE6A23C),
    Color(0xFFE6D35C),
    Color(0xFF7DCE6A),
    Color(0xFF5EC8C5),
    Color(0xFF5B8DEF),
    Color(0xFFB07BE0),
    Color(0xFFE07BB4),
)
