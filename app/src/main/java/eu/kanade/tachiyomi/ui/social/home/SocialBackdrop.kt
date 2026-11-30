package eu.kanade.tachiyomi.ui.social.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import android.graphics.Color as AndroidColor

private const val SAMPLE = 28
private const val BUCKETS = 24

/**
 * The hue that dominates a profile picture, as a sober colour (muted saturation, fixed lightness
 * for the theme), or null when the picture is grey or unreadable. No palette library: the picture
 * is shrunk, each pixel votes for its hue with the weight of its saturation and of how far it is
 * from black and white, and the strongest hue wins.
 */
internal fun dominantTint(bytes: ByteArray, dark: Boolean): Color? {
    val source = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: return null
    return dominantTint(source, dark)
}

internal fun dominantTint(source: android.graphics.Bitmap, dark: Boolean): Color? {
    val small = runCatching { android.graphics.Bitmap.createScaledBitmap(source, SAMPLE, SAMPLE, true) }.getOrNull() ?: return null
    val weight = FloatArray(BUCKETS)
    val hueSum = FloatArray(BUCKETS)
    val satSum = FloatArray(BUCKETS)
    val hsv = FloatArray(3)
    for (x in 0 until SAMPLE) {
        for (y in 0 until SAMPLE) {
            val pixel = small.getPixel(x, y)
            if (AndroidColor.alpha(pixel) < 128) continue
            AndroidColor.colorToHSV(pixel, hsv)
            val s = hsv[1]
            val v = hsv[2]
            // Greys, near-black and near-white say nothing about a colour.
            val vote = s * (1f - abs(2f * v - 1f))
            if (vote < 0.04f) continue
            val bucket = ((hsv[0] / 360f) * BUCKETS).toInt().coerceIn(0, BUCKETS - 1)
            weight[bucket] += vote
            hueSum[bucket] += hsv[0] * vote
            satSum[bucket] += s * vote
        }
    }
    val best = weight.indices.maxByOrNull { weight[it] } ?: return null
    if (weight[best] < 0.6f) return null
    val hue = hueSum[best] / weight[best]
    val saturation = (satSum[best] / weight[best]).coerceIn(0.28f, 0.6f)
    val value = if (dark) 0.5f else 0.92f
    return Color(AndroidColor.HSVToColor(floatArrayOf(hue, if (dark) saturation else saturation * 0.55f, value)))
}

/**
 * The background of the social page: a quiet vertical fade from the colour of the profile picture
 * into the theme background, behind everything including the app bar, like the home of YouTube.
 */
@Composable
internal fun SocialBackdrop(tint: Color?, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme.background
    val dark = base.luminance() < 0.5f
    Box(
        Modifier
            .fillMaxSize()
            .background(base)
            .then(
                if (tint == null) {
                    Modifier
                } else {
                    Modifier.background(
                        Brush.verticalGradient(
                            0f to tint.copy(alpha = if (dark) 0.55f else 0.5f),
                            0.45f to tint.copy(alpha = if (dark) 0.2f else 0.18f),
                            1f to Color.Transparent,
                        ),
                    )
                },
            ),
    ) {
        content()
    }
}
