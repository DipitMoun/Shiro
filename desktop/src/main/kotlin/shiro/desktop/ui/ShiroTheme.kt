package shiro.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Ink = Color(0xFF0B0E12)
private val Paper = Color(0xFFF0F4F8)
private val Mist = Color(0xFF98A4B3)
private val Seal = Color(0xFFB3261E)
private val InkRaised = Color(0xFF161B22)

private val ShiroColors = darkColorScheme(
    primary = Paper,
    onPrimary = Ink,
    secondary = Mist,
    onSecondary = Ink,
    background = Ink,
    onBackground = Paper,
    surface = Ink,
    onSurface = Paper,
    surfaceVariant = InkRaised,
    onSurfaceVariant = Mist,
    error = Seal,
    onError = Paper,
)

@Composable
fun ShiroTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ShiroColors, content = content)
}
