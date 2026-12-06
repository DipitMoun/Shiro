package eu.kanade.presentation.util

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import coil3.compose.AsyncImage
import eu.kanade.shared.R

@Composable
actual fun RemoteImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier,
    contentScale: ContentScale,
    placeholder: Painter?,
    error: Painter?,
) {
    AsyncImage(
        model = model,
        contentDescription = contentDescription,
        modifier = modifier,
        placeholder = placeholder,
        error = error,
        contentScale = contentScale,
    )
}

@Composable
actual fun shiroLogoPainter(): Painter = painterResource(R.drawable.ic_launcher_foreground)

// A layer-list, which painterResource cannot read.
@Composable
actual fun coverErrorPainter(): Painter {
    val context = LocalContext.current
    return remember {
        val drawable = ContextCompat.getDrawable(context, R.drawable.cover_error)
            ?: throw Resources.NotFoundException()
        BitmapPainter(drawable.toBitmap().asImageBitmap())
    }
}

@Composable
actual fun aniLogoPainter(): Painter = painterResource(R.drawable.ic_ani)

@Composable
actual fun incognitoIcon(): ImageVector = ImageVector.vectorResource(R.drawable.ic_glasses_24dp)

@Composable
actual fun updatesOutlineIcon(): ImageVector = ImageVector.vectorResource(R.drawable.ic_updates_outline_24dp)

@Composable
actual fun telegramBannerPainter(): Painter = painterResource(R.drawable.telegram_baniere)

@Composable
actual fun donePreviousIcon(): ImageVector = ImageVector.vectorResource(R.drawable.ic_done_prev_24dp)

@Composable
actual fun downloadItemIcon(): ImageVector = ImageVector.vectorResource(R.drawable.ic_download_item_24dp)
