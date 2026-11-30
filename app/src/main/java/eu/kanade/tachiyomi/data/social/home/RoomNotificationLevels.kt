package eu.kanade.tachiyomi.data.social.home

import android.content.Context
import androidx.core.content.edit

/** How much a room may disturb: everything, only what mentions the user, or nothing. */
enum class NotificationLevel(val wire: String) {
    ALL("all"),
    MENTIONS("mentions"),
    SILENT("silent"),
    ;

    companion object {
        fun fromWire(raw: String?): NotificationLevel = entries.firstOrNull { it.wire == raw } ?: ALL
    }
}

/**
 * The notification level chosen for each room, kept on the phone. The notifications of the app are
 * built here (not by the server push rules), so this is where a room is muted or limited to its
 * mentions.
 */
object RoomNotificationLevels {

    private const val PREFS = "social_room_notifications"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context, roomId: String): NotificationLevel =
        NotificationLevel.fromWire(prefs(context).getString(roomId, null))

    fun set(context: Context, roomId: String, level: NotificationLevel) {
        prefs(context).edit {
            if (level == NotificationLevel.ALL) remove(roomId) else putString(roomId, level.wire)
        }
    }

    /** True when [body] names the user: their full id or their handle with an arobase. */
    fun mentions(body: String, selfMxid: String): Boolean {
        val handle = selfMxid.substringBefore(':').removePrefix("@")
        return body.contains(selfMxid, ignoreCase = true) ||
            (handle.isNotBlank() && body.contains("@$handle", ignoreCase = true))
    }
}
