package shiro.desktop.social

import eu.kanade.tachiyomi.data.social.friends.SocialFriendRecord
import eu.kanade.tachiyomi.data.social.friends.SocialFriendStore
import eu.kanade.tachiyomi.data.social.home.HomeTopics
import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.Membership
import shiro.platform.LogPriority
import shiro.platform.logcat

/** A joined room, as far as finding friends goes. */
data class JoinedRoom(val topic: String?)

/**
 * The friends list is a local file: a new computer starts with none. Every friend shares a
 * home room and a library room with us, so their owners, once joined, are the friends.
 */
object FriendRecovery {

    fun friendsIn(rooms: List<JoinedRoom>, self: String): Set<String> =
        rooms.mapNotNull { HomeTopics.homeOwner(it.topic) ?: HomeTopics.libraryOwner(it.topic) }
            .filterTo(mutableSetOf()) { it != self }

    fun missing(found: Set<String>, known: Set<String>, rejected: (String) -> Boolean): Set<String> =
        found.filterTo(mutableSetOf()) { it !in known && !rejected(it) }

    /** Adds the friends found in the joined rooms of [client]; returns how many were added. */
    suspend fun recover(client: Client, self: String, store: SocialFriendStore): Int {
        val joined = client.rooms().filter { runCatching { it.membership() == Membership.JOINED }.getOrDefault(false) }
        val topics = joined.map { room -> room to runCatching { room.topic() }.getOrNull() }
        val found = friendsIn(topics.map { JoinedRoom(it.second) }, self)
        val known = store.friends.value.mapTo(mutableSetOf()) { it.mxid }
        val toAdd = missing(found, known, store::isRejected)
        for (mxid in toAdd) {
            val room = topics.firstOrNull { (_, topic) -> HomeTopics.homeOwner(topic) == mxid || HomeTopics.libraryOwner(topic) == mxid }?.first
            val name = room?.let { runCatching { it.member(mxid).displayName }.getOrNull() }
            store.add(SocialFriendRecord(mxid = mxid, displayName = name))
        }
        if (toAdd.isNotEmpty()) logcat(LogPriority.INFO) { "friends recovered from rooms: ${toAdd.size}" }
        return toAdd.size
    }
}
