package eu.kanade.tachiyomi.data.social.home

import shiro.platform.KeyValueStores


/**
 * The work threads the user takes part in. A message in a thread of somebody else room notifies
 * only when the user wrote in that thread; in their own room, every thread does.
 */
class ThreadSubscriptions(stores: KeyValueStores) {

    private val prefs = stores.open("social_thread_subs")

    @Synchronized
    fun isSubscribed(roomId: String, rootEventId: String): Boolean =
        key(roomId, rootEventId) in prefs.getStringSet(KEY, emptySet()).orEmpty()

    @Synchronized
    fun subscribe(roomId: String, rootEventId: String) {
        val current = prefs.getStringSet(KEY, emptySet()).orEmpty()
        val added = key(roomId, rootEventId)
        if (added in current) return
        prefs.edit { putStringSet(KEY, (current + added).toList().takeLast(MAX).toSet()) }
    }

    @Synchronized
    fun unsubscribe(roomId: String, rootEventId: String) {
        val current = prefs.getStringSet(KEY, emptySet()).orEmpty()
        prefs.edit { putStringSet(KEY, current - key(roomId, rootEventId)) }
    }

    private fun key(roomId: String, rootEventId: String) = "$roomId|$rootEventId"

    private companion object {
        const val KEY = "subscribed"
        const val MAX = 500
    }
}
