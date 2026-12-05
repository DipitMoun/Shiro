package android.net

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class UriTest {
    @Test
    fun `parses the parts of a url`() {
        val uri = Uri.parse("https://user@example.com:8443/anime/one%20piece/ep-1?id=42&q=a+b%26c#top")
        uri.scheme shouldBe "https"
        uri.host shouldBe "example.com"
        uri.port shouldBe 8443
        uri.path shouldBe "/anime/one piece/ep-1"
        uri.encodedPath shouldBe "/anime/one%20piece/ep-1"
        uri.pathSegments shouldBe listOf("anime", "one piece", "ep-1")
        uri.lastPathSegment shouldBe "ep-1"
        uri.getQueryParameter("id") shouldBe "42"
        uri.getQueryParameter("q") shouldBe "a b&c"
        uri.getQueryParameter("missing") shouldBe null
        uri.fragment shouldBe "top"
        uri.toString() shouldBe "https://user@example.com:8443/anime/one%20piece/ep-1?id=42&q=a+b%26c#top"
    }

    @Test
    fun `tolerates characters java URI refuses`() {
        val uri = Uri.parse("https://example.com/search?q=one piece|vf")
        uri.host shouldBe "example.com"
        uri.getQueryParameter("q") shouldBe "one piece|vf"
    }

    @Test
    fun `builder appends path and encoded query parameters`() {
        val built = Uri.parse("https://example.com/api").buildUpon()
            .appendPath("search")
            .appendQueryParameter("q", "one piece & co")
            .appendQueryParameter("page", "2")
            .build()
        built.toString() shouldBe "https://example.com/api/search?q=one%20piece%20%26%20co&page=2"
        built.getQueryParameter("q") shouldBe "one piece & co"
    }

    @Test
    fun `builder from scratch`() {
        Uri.Builder().scheme("https").authority("example.com").path("/a/b").appendQueryParameter("x", "1").build()
            .toString() shouldBe "https://example.com/a/b?x=1"
    }
}
