package eu.kanade.presentation.util

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.asAnimeCover

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

@Suppress("DEPRECATION")
@Composable
actual fun rememberCopyToClipboard(): (String) -> Unit {
    val clipboard = LocalClipboardManager.current
    return remember(clipboard) { { if (it.isNotBlank()) clipboard.setText(AnnotatedString(it)) } }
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
    Box(modifier = modifier, content = content)
}

// The desktop loader reads covers (with their source headers), URLs and files, not works.
@Composable
actual fun crossfadeModel(data: Any?): Any? = if (data is Anime) data.asAnimeCover() else data

@Composable
actual fun animeBackdropModel(anime: Anime): Any? =
    anime.backgroundUrl?.takeIf { it.isNotBlank() } ?: anime.asAnimeCover()

@Composable
actual fun calendarClockIcon(): ImageVector = drawableVector("ic_calendar_clock_24dp")

@Composable
actual fun expandCaretPainter(expanded: Boolean): Painter =
    rememberVectorPainter(if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown)

@Composable
actual fun glassesIcon(): ImageVector = drawableVector("ic_glasses_24dp")
