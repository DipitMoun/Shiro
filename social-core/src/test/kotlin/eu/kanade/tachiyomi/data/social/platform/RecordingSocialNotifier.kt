package eu.kanade.tachiyomi.data.social.platform

import eu.kanade.tachiyomi.data.social.activity.SocialActivityItem
import eu.kanade.tachiyomi.data.social.friends.SocialRoomInvite

/** Keeps what would have been shown, for tests. */
class RecordingSocialNotifier(
    override var isAppForeground: Boolean = false,
    override var activeRoomId: String? = null,
) : SocialNotifier {
    val messages = mutableListOf<String>()
    val invites = mutableListOf<String>()
    val cancelledInvites = mutableListOf<String>()
    val activities = mutableListOf<String>()
    val stories = mutableListOf<String>()

    override fun showMessage(message: MessageNotification) { messages += message.body }
    override fun showInvite(invite: SocialRoomInvite, requestKey: String, avatarBytes: ByteArray?) { invites += requestKey }
    override fun cancelInvite(requestKey: String) { cancelledInvites += requestKey }
    override suspend fun showActivity(activity: SocialActivityItem, actorName: String, avatarBytes: ByteArray?) {
        activities += activity.eventId
    }
    override fun showStory(ownerMxid: String, ownerName: String, timestamp: Long, avatarBytes: ByteArray?) { stories += ownerMxid }
}
