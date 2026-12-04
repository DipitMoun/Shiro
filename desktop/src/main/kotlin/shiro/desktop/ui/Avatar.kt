package shiro.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.skia.Image as SkiaImage

/** Avatars already decoded, by mxid: the lists ask for the same people again and again. */
private val avatarCache = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()

fun decodeImage(bytes: ByteArray?): ImageBitmap? =
    bytes?.let { runCatching { SkiaImage.makeFromEncoded(it).toComposeImageBitmap() }.getOrNull() }

/** A round avatar; the initial of the name until the picture is in, or when there is none. */
@Composable
fun Avatar(
    key: String,
    name: String,
    size: Dp = 36.dp,
    load: (suspend () -> ByteArray?)? = null,
) {
    var image by remember(key) { mutableStateOf(avatarCache[key]) }
    if (load != null && image == null) {
        LaunchedEffect(key) {
            decodeImage(runCatching { load() }.getOrNull())?.let {
                avatarCache[key] = it
                image = it
            }
        }
    }
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(ShiroPalette.InkLine),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = image
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            Text(
                text = initialOf(name),
                color = ShiroPalette.Paper,
                fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * 0.4f).sp,
            )
        }
    }
}

fun initialOf(name: String): String =
    name.trim().removePrefix("@").firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"

/** `@ana:matrix.org` becomes `ana`. */
fun shortHandle(mxid: String): String = mxid.removePrefix("@").substringBefore(':')
