package eu.kanade.tachiyomi.data.social.home

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import shiro.platform.InMemoryKeyValueStores

class RoomNotificationLevelsTest {

    @Test
    fun `reads levels stored by the previous version`() {
        val stores = InMemoryKeyValueStores()
        stores.open("social_room_notifications").edit {
            putString("!muted:x", "silent")
            putString("!mentions:x", "mentions")
        }

        RoomNotificationLevels.get(stores, "!muted:x") shouldBe NotificationLevel.SILENT
        RoomNotificationLevels.get(stores, "!mentions:x") shouldBe NotificationLevel.MENTIONS
        RoomNotificationLevels.get(stores, "!unknown:x") shouldBe NotificationLevel.ALL
    }

    @Test
    fun `setting ALL removes the stored level`() {
        val stores = InMemoryKeyValueStores()
        RoomNotificationLevels.set(stores, "!r:x", NotificationLevel.SILENT)
        stores.open("social_room_notifications").getString("!r:x", null) shouldBe "silent"
        RoomNotificationLevels.set(stores, "!r:x", NotificationLevel.ALL)
        stores.open("social_room_notifications").contains("!r:x") shouldBe false
    }
}
