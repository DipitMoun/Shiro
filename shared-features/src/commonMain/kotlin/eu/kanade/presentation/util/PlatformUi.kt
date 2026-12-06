package eu.kanade.presentation.util

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import tachiyomi.domain.entries.anime.model.Anime

/** System back (gesture or button). The desktop has none yet. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)

/** Copies a text to the clipboard, with the platform's confirmation. */
@Composable
expect fun rememberCopyToClipboard(): (String) -> Unit

/** One swipe action of a list row. */
class EntrySwipeAction(
    val icon: ImageVector,
    val background: Color,
    val isUndo: Boolean,
    val onSwipe: () -> Unit,
)

/** A list row with swipe actions on Android; a plain row on the desktop, which has no swipe. */
@Composable
expect fun EntrySwipeBox(
    modifier: Modifier,
    startActions: List<EntrySwipeAction>,
    endActions: List<EntrySwipeAction>,
    swipeThreshold: Dp,
    backgroundUntilSwipeThreshold: Color,
    content: @Composable BoxScope.() -> Unit,
)

/** Image model that fades in when loaded (Coil crossfade on Android). */
@Composable
expect fun crossfadeModel(data: Any?): Any?

/** Model of the backdrop of a work: its background picture, or its cover. */
@Composable
expect fun animeBackdropModel(anime: Anime): Any?

/** "Upcoming" status icon. */
@Composable
expect fun calendarClockIcon(): ImageVector

/** Caret of the description, turned by [expanded]. */
@Composable
expect fun expandCaretPainter(expanded: Boolean): Painter

/** Incognito mode icon (glasses). */
@Composable
expect fun glassesIcon(): ImageVector
