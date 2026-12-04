package eu.kanade.tachiyomi.data.social.matrix.sync

import uy.kohesive.injekt.api.get
import android.content.Context
import eu.kanade.tachiyomi.data.social.matrix.SocialRoomKey
import eu.kanade.tachiyomi.data.social.matrix.media.SocialAvatarLoader
import eu.kanade.tachiyomi.ui.social.SocialNotificationHelper
import eu.kanade.tachiyomi.ui.social.SocialNotificationState
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

/**
 * Decides whether a received message deserves a notification, and posts it.
 *
 * Shared by the sync service (timeline listener) and the Firebase push handler, so both
 * apply the same rules and a message seen by both is notified once.
 */
class SocialMessageNotifier(
    private val context: Context,
    private val cursor: SocialNotificationCursor,
    private val avatarLoader: SocialAvatarLoader,
    private val subscriptions: eu.kanade.tachiyomi.data.social.home.ThreadSubscriptions? = null,
) {

    /** @return true when a notification was posted. */
    suspend fun onMessage(
        roomId: String,
        eventId: String,
        timestamp: Long,
        senderMxid: String,
        senderDisplayName: String?,
        body: String,
        selfMxid: String,
        roomTopic: String?,
        roomDisplayName: String?,
        /** Root of the thread the message is in; null for the main conversation of the room. */
        threadRootEventId: String? = null,
    ): Boolean {
        if (senderMxid == selfMxid || body.isBlank()) return false
        // Only Shiro rooms notify: the home rooms, and the work rooms of the first model.
        val homeOwner = eu.kanade.tachiyomi.data.social.home.HomeTopics.homeOwner(roomTopic)
        val roomKey = if (homeOwner == null) {
            SocialRoomKey.parseTopic(roomTopic.orEmpty()) ?: run {
                logcat(LogPriority.INFO) { "skip $eventId: not a Shiro room" }
                return false
            }
        } else {
            null
        }
        // The main conversation always notifies. A work thread notifies the owner of the room, and
        // whoever wrote in it.
        if (threadRootEventId != null && homeOwner != null && homeOwner != selfMxid &&
            subscriptions?.isSubscribed(roomId, threadRootEventId) != true
        ) {
            logcat(LogPriority.INFO) { "skip $eventId: thread not followed" }
            return false
        }
        if (!cursor.tryClaim(roomId, eventId, timestamp)) {
            logcat(LogPriority.DEBUG) { "skip $eventId: already notified or too old" }
            return false
        }

        // The level chosen for the room: everything, only the mentions of the user, or nothing.
        when (eu.kanade.tachiyomi.data.social.home.RoomNotificationLevels.get(uy.kohesive.injekt.Injekt.get<shiro.platform.KeyValueStores>(), roomId)) {
            eu.kanade.tachiyomi.data.social.home.NotificationLevel.SILENT -> {
                logcat(LogPriority.INFO) { "skip $eventId: room is silent" }
                return false
            }
            eu.kanade.tachiyomi.data.social.home.NotificationLevel.MENTIONS -> {
                if (!eu.kanade.tachiyomi.data.social.home.RoomNotificationLevels.mentions(body, selfMxid)) {
                    logcat(LogPriority.INFO) { "skip $eventId: room limited to mentions" }
                    return false
                }
            }
            eu.kanade.tachiyomi.data.social.home.NotificationLevel.ALL -> Unit
        }

        // Already reading this conversation: no notification.
        if (SocialNotificationState.isAppForeground && SocialNotificationState.activeRoomId == roomId) {
            logcat(LogPriority.INFO) { "skip $eventId: conversation open" }
            return false
        }

        val avatar = runCatching { avatarLoader.loadProfileAvatar(senderMxid, AVATAR_SIZE) }.getOrNull()
        SocialNotificationHelper.showMessage(
            context,
            roomId = roomId,
            workId = roomKey?.workId?.toString(),
            authorMxid = roomKey?.authorMxid ?: homeOwner,
            selfMxid = selfMxid,
            senderDisplayName = senderDisplayName?.takeIf { it.isNotBlank() }
                ?: senderMxid.substringBefore(":").removePrefix("@"),
            senderMxid = senderMxid,
            body = body,
            timestamp = timestamp,
            avatarBytes = avatar,
            roomTitle = roomDisplayName?.takeIf { it.isNotBlank() } ?: roomKey?.roomName(null, null) ?: "Salon Shiro",
        )
        logcat(LogPriority.INFO) { "notification posted for $eventId" }
        return true
    }

    private companion object {
        const val AVATAR_SIZE = 128
    }
}
