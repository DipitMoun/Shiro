package shiro.desktop.social

import eu.kanade.tachiyomi.data.social.home.HomeTopics
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class FriendRecoveryTest {

    private val self = "@me:matrix.org"

    @Test
    fun `owners of joined home and library rooms are friends, not the user`() {
        val rooms = listOf(
            JoinedRoom(HomeTopics.home(self)),
            JoinedRoom(HomeTopics.library(self)),
            JoinedRoom(HomeTopics.home("@ana:matrix.org")),
            JoinedRoom(HomeTopics.library("@ana:matrix.org")),
            JoinedRoom(HomeTopics.library("@bob:matrix.org")),
            JoinedRoom("une autre room"),
            JoinedRoom(null),
        )
        FriendRecovery.friendsIn(rooms, self) shouldBe setOf("@ana:matrix.org", "@bob:matrix.org")
    }

    @Test
    fun `missing friends are those not known yet and not rejected`() {
        FriendRecovery.missing(
            found = setOf("@ana:x", "@bob:x", "@cy:x"),
            known = setOf("@ana:x"),
            rejected = { it == "@cy:x" },
        ) shouldBe setOf("@bob:x")
    }
}
