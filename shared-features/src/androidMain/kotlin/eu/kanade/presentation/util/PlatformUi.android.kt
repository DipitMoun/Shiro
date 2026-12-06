package eu.kanade.presentation.util

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import coil3.request.ImageRequest
import coil3.request.crossfade
import eu.kanade.shared.R
import eu.kanade.shared.i18n.localize
import eu.kanade.tachiyomi.data.coil.useBackground
import me.saket.swipe.SwipeAction
import me.saket.swipe.SwipeableActionsBox
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.i18n.MR

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled = enabled, onBack = onBack)

// Same as the app's Context.copyToClipboard: Android 13+ shows its own confirmation.
@Composable
actual fun rememberCopyToClipboard(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { content ->
            if (content.isNotBlank()) {
                try {
                    context.getSystemService<ClipboardManager>()!!
                        .setPrimaryClip(ClipData.newPlainText(content, content))
                    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                        val shown = if (content.length > 50) content.take(24) + "…" + content.takeLast(24) else content
                        Toast.makeText(context, localize(MR.strings.copied_to_clipboard, shown), Toast.LENGTH_SHORT).show()
                    }
                } catch (_: Throwable) {
                    Toast.makeText(context, localize(MR.strings.clipboard_copy_error), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

@Composable
actual fun EntrySwipeBox(
    modifier: Modifier,
    startActions: List<EntrySwipeAction>,
    endActions: List<EntrySwipeAction>,
    swipeThreshold: Dp,
    backgroundUntilSwipeThreshold: Color,
    content: @Composable BoxScope.() -> Unit,
) {
    SwipeableActionsBox(
        modifier = modifier,
        startActions = startActions.map { it.toSwipeAction() },
        endActions = endActions.map { it.toSwipeAction() },
        swipeThreshold = swipeThreshold,
        backgroundUntilSwipeThreshold = backgroundUntilSwipeThreshold,
        content = content,
    )
}

private fun EntrySwipeAction.toSwipeAction() = SwipeAction(
    icon = {
        Icon(
            modifier = Modifier.padding(16.dp),
            imageVector = icon,
            tint = contentColorFor(background),
            contentDescription = null,
        )
    },
    background = background,
    onSwipe = onSwipe,
    isUndo = isUndo,
)

@Composable
actual fun crossfadeModel(data: Any?): Any? =
    ImageRequest.Builder(LocalContext.current).data(data).crossfade(true).build()

@Composable
actual fun animeBackdropModel(anime: Anime): Any? =
    ImageRequest.Builder(LocalContext.current).data(anime).useBackground(true).crossfade(true).build()

@Composable
actual fun calendarClockIcon(): ImageVector = ImageVector.vectorResource(R.drawable.ic_calendar_clock_24dp)

@OptIn(ExperimentalAnimationGraphicsApi::class)
@Composable
actual fun expandCaretPainter(expanded: Boolean): Painter =
    rememberAnimatedVectorPainter(AnimatedImageVector.animatedVectorResource(R.drawable.anim_caret_down), !expanded)

@Composable
actual fun glassesIcon(): ImageVector = ImageVector.vectorResource(R.drawable.ic_glasses_24dp)
