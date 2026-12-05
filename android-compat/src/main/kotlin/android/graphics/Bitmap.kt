package android.graphics

import java.awt.image.BufferedImage
import java.io.InputStream
import javax.imageio.ImageIO

class Bitmap internal constructor(val image: BufferedImage) {
    fun getWidth() = image.width
    fun getHeight() = image.height
}

object BitmapFactory {
    @JvmStatic fun decodeStream(input: InputStream?): Bitmap? = input?.let { ImageIO.read(it) }?.let(::Bitmap)
    @JvmStatic fun decodeByteArray(data: ByteArray, offset: Int, length: Int): Bitmap? =
        decodeStream(data.inputStream(offset, length))
}
