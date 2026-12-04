package eu.kanade.tachiyomi.data.social.matrix.sync

import eu.kanade.tachiyomi.data.social.home.HomeTopics
import eu.kanade.tachiyomi.data.social.home.NotificationLevel
import eu.kanade.tachiyomi.data.social.home.RoomNotificationLevels
import eu.kanade.tachiyomi.data.social.matrix.media.SocialAvatarLoader
import eu.kanade.tachiyomi.data.social.platform.RecordingSocialNotifier
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import shiro.platform.InMemoryKeyValueStores

class SocialMessageNotifierTest {

    private val self = "@me:x.org"
    private val friend = "@friend:x.org"
    private val room = "!home:x.org"
    private val stores = InMemoryKeyValueStores()
    private val notifier = RecordingSocialNotifier()
    private val avatars = object : SocialAvatarLoader {
        override suspend fun loadAvatar(mxcUrl: String, sizePx: Int): ByteArray? = null
        override suspend fun loadOwnAvatar(sizePx: Int): ByteArray? = null
        override suspend fun loadProfileAvatar(mxid: String, sizePx: Int): ByteArray? = null
    }
    private val messages = SocialMessageNotifier(notifier, stores, SocialNotificationCursor(stores), avatars)

    private val now = System.currentTimeMillis() + 1_000

    private suspend fun receive(eventId: String, body: String = "salut", timestamp: Long = now) = messages.onMessage(
        roomId = room,
        eventId = eventId,
        timestamp = timestamp,
        senderMxid = friend,
        senderDisplayName = "Friend",
        body = body,
        selfMxid = self,
        roomTopic = HomeTopics.home(self),
        roomDisplayName = null,
    )

    @Test
    fun `notifies once per new message`() = runTest {
        receive("\$1") shouldBe true
        receive("\$1") shouldBe false
        receive("\$2", body = "encore", timestamp = now + 1) shouldBe true
        notifier.messages shouldBe listOf("salut", "encore")
    }

    @Test
    fun `a silent room does not notify`() = runTest {
        RoomNotificationLevels.set(stores, room, NotificationLevel.SILENT)
        receive("\$1") shouldBe false
        notifier.messages shouldBe emptyList()
    }

    @Test
    fun `an open conversation does not notify`() = runTest {
        notifier.isAppForeground = true
        notifier.activeRoomId = room
        receive("\$1") shouldBe false
        notifier.messages shouldBe emptyList()
    }
}
