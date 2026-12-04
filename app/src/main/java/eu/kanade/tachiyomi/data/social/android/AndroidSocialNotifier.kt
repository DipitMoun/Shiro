package eu.kanade.tachiyomi.data.social.android

import android.content.Context
import eu.kanade.tachiyomi.data.social.activity.SocialActivityItem
import eu.kanade.tachiyomi.data.social.friends.SocialRoomInvite
import eu.kanade.tachiyomi.data.social.platform.MessageNotification
import eu.kanade.tachiyomi.data.social.platform.SocialNotifier
import eu.kanade.tachiyomi.ui.social.ActivityCoverBanner
import eu.kanade.tachiyomi.ui.social.SocialNotificationHelper
import eu.kanade.tachiyomi.ui.social.SocialNotificationState

/** Posts the social notifications through the Android notification helper, as before. */
class AndroidSocialNotifier(private val context: Context) : SocialNotifier {

    override val isAppForeground: Boolean get() = SocialNotificationState.isAppForeground
    override val activeRoomId: String? get() = SocialNotificationState.activeRoomId

    override fun showMessage(message: MessageNotification) {
        SocialNotificationHelper.showMessage(
            context,
            roomId = message.roomId,
            workId = message.workId,
            authorMxid = message.authorMxid,
            selfMxid = message.selfMxid,
            senderDisplayName = message.senderDisplayName,
            senderMxid = message.senderMxid,
            body = message.body,
            timestamp = message.timestamp,
            avatarBytes = message.avatarBytes,
            roomTitle = message.roomTitle,
        )
    }

    override fun showInvite(invite: SocialRoomInvite, requestKey: String, avatarBytes: ByteArray?) =
        SocialNotificationHelper.showInvite(context, invite, requestKey, avatarBytes)

    override fun cancelInvite(requestKey: String) = SocialNotificationHelper.cancelInvite(context, requestKey)

    override suspend fun showActivity(activity: SocialActivityItem, actorName: String, avatarBytes: ByteArray?) {
        val banner = ActivityCoverBanner.load(activity.coverUrl)
        SocialNotificationHelper.showActivity(context, activity, actorName, avatarBytes, banner)
    }

    override fun showStory(ownerMxid: String, ownerName: String, timestamp: Long, avatarBytes: ByteArray?) =
        SocialNotificationHelper.showStory(context, ownerMxid, ownerName, timestamp, avatarBytes)
}
