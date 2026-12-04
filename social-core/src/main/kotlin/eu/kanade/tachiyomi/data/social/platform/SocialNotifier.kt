package eu.kanade.tachiyomi.data.social.platform

import eu.kanade.tachiyomi.data.social.activity.SocialActivityItem
import eu.kanade.tachiyomi.data.social.friends.SocialRoomInvite

/** What the user is shown by the system: the platform builds and posts the notifications. */
interface SocialNotifier {
    /** The app is on screen; with [activeRoomId], tells which conversation the user is reading. */
    val isAppForeground: Boolean
    val activeRoomId: String?

    fun showMessage(message: MessageNotification)
    fun showInvite(invite: SocialRoomInvite, requestKey: String, avatarBytes: ByteArray?)
    fun cancelInvite(requestKey: String)

    /** May load the cover of the work, hence suspend. */
    suspend fun showActivity(activity: SocialActivityItem, actorName: String, avatarBytes: ByteArray?)
    fun showStory(ownerMxid: String, ownerName: String, timestamp: Long, avatarBytes: ByteArray?)
}

data class MessageNotification(
    val roomId: String,
    val workId: String?,
    val authorMxid: String?,
    val selfMxid: String,
    val senderDisplayName: String,
    val senderMxid: String,
    val body: String,
    val timestamp: Long,
    val avatarBytes: ByteArray?,
    val roomTitle: String?,
)
