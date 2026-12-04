package shiro.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import shiro.desktop.ui.HomeScreen
import shiro.desktop.ui.ShiroLogo
import shiro.desktop.ui.ShiroTheme
import shiro.desktop.update.UpdateChecker
import shiro.desktop.update.UpdateResult
import shiro.desktop.update.platformKey
import java.awt.Desktop
import java.awt.Dimension
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

private val httpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .callTimeout(10, TimeUnit.SECONDS)
    .build()

private fun fetchText(url: String): String {
    httpClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
        return response.body.string()
    }
}

private val updateChecker = UpdateChecker(
    fetchText = { url -> fetchText(url) },
    manifestUrl = BuildInfo.DESKTOP_MANIFEST_URL,
    currentVersionCode = BuildInfo.VERSION_CODE,
    platform = platformKey(System.getProperty("os.name"), System.getProperty("os.arch")),
    releasesPageUrl = BuildInfo.RELEASES_PAGE_URL,
)

private fun openInBrowser(url: String) {
    runCatching { Desktop.getDesktop().browse(URI(url)) }
}

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Shiro",
        icon = ShiroLogo,
        state = rememberWindowState(width = 1100.dp, height = 720.dp),
    ) {
        window.minimumSize = Dimension(800, 560)
        var update by remember { mutableStateOf<UpdateResult?>(null) }
        LaunchedEffect(Unit) {
            update = withContext(Dispatchers.IO) { updateChecker.check() }
        }
        ShiroTheme { HomeScreen(update, ::openInBrowser) }
    }
}
