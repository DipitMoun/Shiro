package shiro.desktop

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import shiro.desktop.ui.HomeScreen
import shiro.desktop.ui.ShiroTheme
import java.awt.Dimension

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Shiro",
        icon = painterResource("shiro-logo.png"),
        state = rememberWindowState(width = 1100.dp, height = 720.dp),
    ) {
        window.minimumSize = Dimension(800, 560)
        ShiroTheme { HomeScreen() }
    }
}
