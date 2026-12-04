package shiro.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import shiro.desktop.platform.DesktopAppDirectories
import shiro.desktop.platform.DesktopLogSink
import shiro.desktop.platform.DesktopSocialNotifier
import shiro.desktop.platform.EmptyLibraryWorks
import shiro.desktop.platform.FileKeyValueStores
import shiro.desktop.social.DesktopSocial
import shiro.desktop.ui.Place
import shiro.desktop.ui.ShiroApp
import shiro.desktop.ui.ShiroLogo
import shiro.desktop.ui.ShiroTheme
import shiro.desktop.update.UpdateChecker
import shiro.desktop.update.UpdateResult
import shiro.desktop.update.platformKey
import shiro.platform.ShiroLog
import java.awt.Desktop
import java.awt.Dimension
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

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

/** What the notifier needs to know about the window, read from any thread. */
private object WindowFocus {
    @Volatile var focused = false
    @Volatile var openRoomId: String? = null
}

/** The tray icon carries the notifications; a click on it brings the window back. */
private fun installTray(onOpen: () -> Unit): TrayIcon? = runCatching {
    if (!SystemTray.isSupported()) return null
    val image = ImageIO.read(Thread.currentThread().contextClassLoader.getResource("shiro-logo.png"))
    TrayIcon(image, "Shiro").apply {
        isImageAutoSize = true
        addActionListener { onOpen() }
        SystemTray.getSystemTray().add(this)
    }
}.getOrNull()

fun main() {
    val dirs = DesktopAppDirectories.current()
    val logs = DesktopLogSink(File(dirs.cacheDir, "logs"), debug = System.getenv("SHIRO_DEBUG") != null)
    ShiroLog.sink = logs
    ShiroLog.systemSink = logs

    var bringToFront: () -> Unit = {}
    val tray = installTray { bringToFront() }
    val social = DesktopSocial(
        dirs = dirs,
        stores = FileKeyValueStores(File(dirs.dataDir, "settings")),
        notifier = DesktopSocialNotifier(
            tray = { tray },
            foreground = { WindowFocus.focused },
            openRoom = { WindowFocus.openRoomId },
        ),
        library = EmptyLibraryWorks,
    )
    social.start(CoroutineScope(SupervisorJob() + Dispatchers.Default))

    application {
        Window(
            onCloseRequest = {
                tray?.let { SystemTray.getSystemTray().remove(it) }
                exitApplication()
            },
            title = "Shiro",
            icon = ShiroLogo,
            state = rememberWindowState(width = 1100.dp, height = 720.dp),
        ) {
            window.minimumSize = Dimension(900, 600)
            DisposableEffect(window) {
                bringToFront = {
                    window.isVisible = true
                    window.toFront()
                    window.requestFocus()
                }
                val listener = object : WindowAdapter() {
                    override fun windowGainedFocus(e: WindowEvent) { WindowFocus.focused = true }
                    override fun windowLostFocus(e: WindowEvent) { WindowFocus.focused = false }
                }
                window.addWindowFocusListener(listener)
                onDispose { window.removeWindowFocusListener(listener) }
            }
            var update by remember { mutableStateOf<UpdateResult?>(null) }
            var place by remember { mutableStateOf(Place.Messages) }
            var openRoomId by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                update = withContext(Dispatchers.IO) { updateChecker.check() }
            }
            WindowFocus.openRoomId = if (place == Place.Messages) openRoomId else null
            ShiroTheme {
                ShiroApp(
                    social = social,
                    update = update,
                    place = place,
                    onPlace = { place = it },
                    openRoomId = openRoomId,
                    onOpenRoom = { openRoomId = it },
                    openBrowser = ::openInBrowser,
                )
            }
        }
    }
}
