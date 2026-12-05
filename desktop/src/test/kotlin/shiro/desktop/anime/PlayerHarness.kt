package shiro.desktop.anime

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import eu.kanade.tachiyomi.animesource.model.Video
import shiro.desktop.ui.ShiroTheme

/** Opens the built-in player on a local file, for checks without network: gradlew :desktop:runPlayerHarness -Pfile=... */
fun main(args: Array<String>) {
    val path = args.firstOrNull() ?: error("file path expected")
    application {
        Window(onCloseRequest = ::exitApplication, title = "Shiro player harness") {
            ShiroTheme {
                PlayerView(
                    now = NowPlaying(Video(path, "local", path), "Harness", path, 0L) { pos, dur -> println("PROGRESS $pos/$dur") },
                    fullscreen = false,
                    onFullscreen = {},
                    onClose = ::exitApplication,
                    onOpenExternally = null,
                )
            }
        }
    }
}
