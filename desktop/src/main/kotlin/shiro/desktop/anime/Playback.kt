package shiro.desktop.anime

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.animesource.model.Video
import kotlinx.coroutines.delay
import shiro.desktop.ui.ShiroPalette
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

data class Notice(val text: String, val action: Pair<String, () -> Unit>? = null)

/** Plays a video in mpv or VLC until the built-in player exists, and says what happened. */
class Playback(private val openBrowser: (String) -> Unit) {
    private val player = ExternalPlayer.find()
    var notice by mutableStateOf<Notice?>(null)

    fun play(video: Video, title: String) {
        val app = player
        if (app != null) {
            runCatching { ExternalPlayer.play(app, video, title) }
                .onSuccess { notice = Notice("Lecture dans ${app.kind.label} : $title") }
                .onFailure { notice = Notice("${app.kind.label} n'a pas pu démarrer.") }
        } else {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(video.videoUrl), null)
            notice = Notice(
                "Le lecteur intégré arrive bientôt. En attendant, installe mpv ou VLC. Le lien de la vidéo est copié.",
                action = "Télécharger mpv" to { openBrowser("https://mpv.io/installation/") },
            )
        }
    }

    fun tell(text: String) {
        notice = Notice(text)
    }
}

@Composable
fun rememberPlayback(openBrowser: (String) -> Unit): Playback = remember { Playback(openBrowser) }

@Composable
fun BoxScope.PlaybackNotice(playback: Playback) {
    val n = playback.notice ?: return
    LaunchedEffect(n) {
        delay(8_000)
        if (playback.notice == n) playback.notice = null
    }
    Snackbar(
        modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp).width(560.dp),
        containerColor = ShiroPalette.InkRaised,
        contentColor = ShiroPalette.Paper,
        action = n.action?.let { (label, run) ->
            { TextButton(onClick = { run(); playback.notice = null }) { Text(label, color = ShiroPalette.Paper) } }
        },
    ) { Text(n.text, fontSize = 14.sp) }
}
