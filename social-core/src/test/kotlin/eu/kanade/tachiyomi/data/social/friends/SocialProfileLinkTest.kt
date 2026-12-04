package eu.kanade.tachiyomi.data.social.friends

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SocialProfileLinkTest {

    // Same output as android.net.Uri.Builder: RFC 3986 unreserved plus !'()* kept, the rest
    // percent-encoded in upper case, space as %20.
    @Test
    fun `encode matches the links Android builds`() {
        SocialProfileLink.encode("@alice:matrix.org") shouldBe "shiro://social/friend?mxid=%40alice%3Amatrix.org"
        SocialProfileLink.encode("@bob:x.org", "Bob l'éclair (2)!") shouldBe
            "shiro://social/friend?mxid=%40bob%3Ax.org&name=Bob%20l'%C3%A9clair%20(2)!"
        SocialProfileLink.encode(" @c:x.org ", " ") shouldBe "shiro://social/friend?mxid=%40c%3Ax.org"
    }

    @Test
    fun `decode reads links built by encode`() {
        SocialProfileLink.decode(SocialProfileLink.encode("@bob:x.org", "Bob l'éclair & co")).pair() shouldBe
            ("@bob:x.org" to "Bob l'éclair & co")
    }

    @Test
    fun `decode accepts unencoded values and plus as space`() {
        SocialProfileLink.decode("  shiro://social/friend?mxid=@a:x.org&name=A+B  ").pair() shouldBe
            ("@a:x.org" to "A B")
    }

    @Test
    fun `decode refuses other links and bad ids`() {
        SocialProfileLink.decode("https://social/friend?mxid=%40a%3Ax.org").pair() shouldBe null
        SocialProfileLink.decode("shiro://other/friend?mxid=%40a%3Ax.org").pair() shouldBe null
        SocialProfileLink.decode("shiro://social/room?mxid=%40a%3Ax.org").pair() shouldBe null
        SocialProfileLink.decode("shiro://social/friend?name=A").pair() shouldBe null
        SocialProfileLink.decode("shiro://social/friend?mxid=alice").pair() shouldBe null
        SocialProfileLink.decode("shiro://social/friend?mxid=%40a%3Ax.org&name=").pair() shouldBe
            ("@a:x.org" to null)
    }
}

private fun SocialFriendRecord?.pair() = this?.let { it.mxid to it.displayName }
