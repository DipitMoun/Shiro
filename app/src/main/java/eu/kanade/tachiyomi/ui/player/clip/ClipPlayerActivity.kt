package eu.kanade.tachiyomi.ui.player.clip

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.tachiyomi.data.social.story.ThemeVideo
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity

/**
 * Plays the clip of an opening or an ending on its own screen, in landscape and full screen,
 * as the native player does. It is an activity of its own because turning the main one would
 * rebuild it and close the clip.
 */
class ClipPlayerActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val links = intent.getStringArrayListExtra(EXTRA_LINKS).orEmpty()
        val heights = intent.getIntArrayExtra(EXTRA_HEIGHTS) ?: IntArray(0)
        val noCredits = intent.getBooleanArrayExtra(EXTRA_NO_CREDITS) ?: BooleanArray(0)
        val videos = links.mapIndexed { index, link ->
            ThemeVideo(
                link = link,
                height = heights.getOrNull(index)?.takeIf { it > 0 },
                noCredits = noCredits.getOrNull(index) ?: false,
            )
        }
        if (videos.isEmpty()) {
            finish()
            return
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val subtitle = intent.getStringExtra(EXTRA_SUBTITLE).orEmpty()
        setContent {
            TachiyomiTheme {
                ClipPlayer(
                    title = title,
                    subtitle = subtitle,
                    videos = videos,
                    onClose = { finish() },
                )
            }
        }
    }

    companion object {
        private const val EXTRA_TITLE = "clip_title"
        private const val EXTRA_SUBTITLE = "clip_subtitle"
        private const val EXTRA_LINKS = "clip_links"
        private const val EXTRA_HEIGHTS = "clip_heights"
        private const val EXTRA_NO_CREDITS = "clip_no_credits"

        fun intent(context: Context, title: String, subtitle: String, videos: List<ThemeVideo>): Intent =
            Intent(context, ClipPlayerActivity::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_SUBTITLE, subtitle)
                .putStringArrayListExtra(EXTRA_LINKS, ArrayList(videos.map { it.link }))
                .putExtra(EXTRA_HEIGHTS, IntArray(videos.size) { videos[it].height ?: 0 })
                .putExtra(EXTRA_NO_CREDITS, BooleanArray(videos.size) { videos[it].noCredits })
    }
}
