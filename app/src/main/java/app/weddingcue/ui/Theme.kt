package app.weddingcue.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val Blue = Color(0xFF5AA6F5)
private val BlueDeep = Color(0xFF1568C7)
private val Ink = Color(0xFF122033)
private val Paper = Color(0xFFF3F7FB)
private val Night = Color(0xFF0E141C)
private val NightText = Color(0xFFE8EEF6)

private val DarkColors = darkColorScheme(
    primary = Blue,
    onPrimary = Color(0xFF041425),
    primaryContainer = Color(0xFF1B4F86),
    onPrimaryContainer = Color(0xFFD7EBFF),
    secondary = Color(0xFF8FB8E0),
    onSecondary = Color(0xFF0C1C2C),
    background = Night,
    onBackground = NightText,
    surface = Color(0xFF16202C),
    onSurface = NightText,
    surfaceVariant = Color(0xFF243244),
    onSurfaceVariant = Color(0xFFC5D2E2),
    outline = Color(0xFF7E93A8),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

private val LightColors = lightColorScheme(
    primary = BlueDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E8FA),
    onPrimaryContainer = Color(0xFF06284A),
    secondary = Color(0xFF3E6E96),
    onSecondary = Color.White,
    background = Paper,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE4EDF6),
    onSurfaceVariant = Color(0xFF3E5166),
    outline = Color(0xFF6E849A),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
)

@Composable
fun WeddingCueTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = scheme) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = scheme.background,
            contentColor = scheme.onBackground,
            content = content,
        )
    }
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
