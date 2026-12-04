package shiro.desktop.ui

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

/** The Shiro logo from the app resources, decoded once. */
val ShiroLogo: BitmapPainter by lazy {
    val bytes = checkNotNull(object {}.javaClass.getResourceAsStream("/shiro-logo.png")) {
        "shiro-logo.png missing from resources"
    }.use { it.readBytes() }
    BitmapPainter(Image.makeFromEncoded(bytes).toComposeImageBitmap())
}
