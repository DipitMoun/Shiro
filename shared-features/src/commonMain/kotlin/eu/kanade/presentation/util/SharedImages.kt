package eu.kanade.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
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

/** The logo at the top of More. */
@Composable
expect fun aniLogoPainter(): Painter

/** Incognito mode icon (glasses). */
@Composable
expect fun incognitoIcon(): ImageVector

/** Recent updates icon, outlined. */
@Composable
expect fun updatesOutlineIcon(): ImageVector

/** Picture of the built-in Telegram source card. */
@Composable
expect fun telegramBannerPainter(): Painter

/** "Mark previous as seen" icon. */
@Composable
expect fun donePreviousIcon(): ImageVector

/** Download icon of an episode row. */
@Composable
expect fun downloadItemIcon(): ImageVector
