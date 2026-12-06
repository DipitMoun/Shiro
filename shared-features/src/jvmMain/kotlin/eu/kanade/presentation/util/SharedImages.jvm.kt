package eu.kanade.presentation.util

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.loadXmlImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xml.sax.InputSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Loads the image of a model; the desktop app registers one in Injekt. */
fun interface DesktopImageLoader {
    suspend fun load(model: Any): ImageBitmap?
}

@Composable
actual fun RemoteImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier,
    contentScale: ContentScale,
    placeholder: Painter?,
    error: Painter?,
) {
    val state by produceState<Result<ImageBitmap?>?>(null, model) {
        value = if (model == null) {
            Result.success(null)
        } else {
            runCatching { withContext(Dispatchers.IO) { Injekt.get<DesktopImageLoader>().load(model) } }
        }
    }
    val bitmap = state?.getOrNull()
    val painter = when {
        bitmap != null -> remember(bitmap) { BitmapPainter(bitmap) }
        state == null -> placeholder
        else -> error
    }
    if (painter != null) {
        Image(painter, contentDescription, modifier, contentScale = contentScale)
    } else {
        Box(modifier)
    }
}

@Composable
actual fun shiroLogoPainter(): Painter = rememberVectorPainter(drawableVector("ic_launcher_foreground"))

@Composable
actual fun aniLogoPainter(): Painter = rememberVectorPainter(drawableVector("ic_ani"))

@Composable
actual fun incognitoIcon(): ImageVector = drawableVector("ic_glasses_24dp")

@Composable
actual fun updatesOutlineIcon(): ImageVector = drawableVector("ic_updates_outline_24dp")

/** An Android vector drawable copied to the jvm resources (drawable/<name>.xml). */
@Composable
internal fun drawableVector(name: String): ImageVector {
    val density = LocalDensity.current
    return remember(name, density) {
        val stream = Thread.currentThread().contextClassLoader.getResourceAsStream("drawable/$name.xml")
            ?: error("Missing drawable/$name.xml in shared-features jvm resources")
        stream.use { loadXmlImageVector(InputSource(it), density) }
    }
}

private val CoverPlaceholder = Color(0x1F888888)

// Same drawing as the Android cover_error layer-list: placeholder fill, broken image icon inset.
@Composable
actual fun coverErrorPainter(): Painter {
    val icon = rememberVectorPainter(Icons.Filled.BrokenImage)
    return remember(icon) { CoverErrorPainter(icon) }
}

private class CoverErrorPainter(private val icon: Painter) : Painter() {
    override val intrinsicSize: Size = Size.Unspecified

    override fun DrawScope.onDraw() {
        drawRect(CoverPlaceholder)
        val inset = 48.dp.toPx()
        val w = size.width - inset * 2
        val h = size.height - inset * 2
        if (w <= 0f || h <= 0f) return
        val side = minOf(w, h)
        translate((size.width - side) / 2f, (size.height - side) / 2f) {
            with(icon) { draw(Size(side, side), colorFilter = ColorFilter.tint(CoverPlaceholder)) }
        }
    }
}

@Composable
actual fun telegramBannerPainter(): Painter = remember {
    val stream = Thread.currentThread().contextClassLoader.getResourceAsStream("drawable/telegram_baniere.jpg")
        ?: error("Missing drawable/telegram_baniere.jpg in shared-features jvm resources")
    BitmapPainter(stream.use { it.readBytes() }.let { org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap() })
}

@Composable
actual fun donePreviousIcon(): ImageVector = drawableVector("ic_done_prev_24dp")

@Composable
actual fun downloadItemIcon(): ImageVector = drawableVector("ic_download_item_24dp")
