package eu.kanade.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale

/**
 * Image loaded from a model (URL, file, cover object). Coil on Android; on desktop the loader the
 * app registers as [DesktopImageLoader].
 */
@Composable
expect fun RemoteImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    placeholder: Painter? = null,
    error: Painter? = null,
)

/** The Shiro logo, used where an entry or a collection has no image. */
@Composable
expect fun shiroLogoPainter(): Painter

/** Shown when a cover fails to load. */
@Composable
expect fun coverErrorPainter(): Painter
