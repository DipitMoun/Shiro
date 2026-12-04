package shiro.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Ink and paper, with the red of a seal kept for what needs the eye: the active place, the unread. */
object ShiroPalette {
    val Ink = Color(0xFF0B0E12)
    val InkRaised = Color(0xFF161B22)
    val InkLine = Color(0xFF232A33)
    val Paper = Color(0xFFF0F4F8)
    val Mist = Color(0xFF98A4B3)
    val Seal = Color(0xFFB3261E)
}

private val ShiroColors = darkColorScheme(
    primary = ShiroPalette.Paper,
    onPrimary = ShiroPalette.Ink,
    secondary = ShiroPalette.Mist,
    onSecondary = ShiroPalette.Ink,
    background = ShiroPalette.Ink,
    onBackground = ShiroPalette.Paper,
    surface = ShiroPalette.Ink,
    onSurface = ShiroPalette.Paper,
    surfaceVariant = ShiroPalette.InkRaised,
    onSurfaceVariant = ShiroPalette.Mist,
    outline = ShiroPalette.InkLine,
    outlineVariant = ShiroPalette.InkLine,
    error = ShiroPalette.Seal,
    onError = ShiroPalette.Paper,
)

@Composable
fun ShiroTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ShiroColors, content = content)
}
