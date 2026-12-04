package eu.kanade.tachiyomi.data.social.home

import shiro.platform.KeyValueStores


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

    private fun prefs(stores: KeyValueStores) = stores.open(PREFS)

    fun get(stores: KeyValueStores, roomId: String): NotificationLevel =
        NotificationLevel.fromWire(prefs(stores).getString(roomId, null))

    fun set(stores: KeyValueStores, roomId: String, level: NotificationLevel) {
        prefs(stores).edit {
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
