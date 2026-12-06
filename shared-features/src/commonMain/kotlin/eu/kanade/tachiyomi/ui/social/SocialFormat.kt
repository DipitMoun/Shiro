package eu.kanade.tachiyomi.ui.social

import androidx.compose.ui.graphics.ImageBitmap
import eu.kanade.tachiyomi.data.social.matrix.SocialTimelineItem
import eu.kanade.tachiyomi.data.social.matrix.MomentPayloadCodec
import java.text.DateFormat
import java.util.Date

/** "à l'instant", "il y a 5 min", "hier"... short and human. */
fun relativeTime(timestamp: Long, now: Long = System.currentTimeMillis()): String {
    if (timestamp <= 0L) return ""
    val minutes = (now - timestamp) / 60_000
    return when {
        minutes < 1 -> "à l'instant"
        minutes < 60 -> "il y a $minutes min"
        minutes < 24 * 60 -> "il y a ${minutes / 60} h"
        minutes < 48 * 60 -> "hier"
        minutes < 7 * 24 * 60 -> "il y a ${minutes / (24 * 60)} j"
        else -> DateFormat.getDateInstance(DateFormat.SHORT).format(Date(timestamp))
    }
}

fun messageText(item: SocialTimelineItem): String = when (item) {
    is SocialTimelineItem.MomentItem ->
        item.payload.note ?: MomentPayloadCodec.fallbackBody(item.payload)
    is SocialTimelineItem.ReplyItem ->
        if (item.body.isBlank() && item.media != null) "Photo" else item.body
}

/** Avatar or picture bytes as an image; null when they do not decode. */
expect fun decodeAvatar(bytes: ByteArray): ImageBitmap?
