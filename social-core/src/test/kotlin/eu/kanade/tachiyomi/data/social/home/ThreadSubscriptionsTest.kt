package eu.kanade.tachiyomi.data.social.home

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import shiro.platform.InMemoryKeyValueStores

class ThreadSubscriptionsTest {

    @Test
    fun `reads subscriptions stored by the previous version`() {
        val stores = InMemoryKeyValueStores()
        stores.open("social_thread_subs").edit { putStringSet("subscribed", setOf("!room:x|\$root")) }

        val subscriptions = ThreadSubscriptions(stores)

        subscriptions.isSubscribed("!room:x", "\$root") shouldBe true
        subscriptions.isSubscribed("!room:x", "\$other") shouldBe false
    }

    @Test
    fun `subscribe then unsubscribe`() {
        val subscriptions = ThreadSubscriptions(InMemoryKeyValueStores())
        subscriptions.subscribe("!r:x", "\$a")
        subscriptions.isSubscribed("!r:x", "\$a") shouldBe true
        subscriptions.unsubscribe("!r:x", "\$a")
        subscriptions.isSubscribed("!r:x", "\$a") shouldBe false
    }
}
