package shiro.desktop.social

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import java.net.HttpURLConnection
import java.net.URI

class LoopbackOAuthReceiverTest {

    @Test
    fun `the redirect is a loopback url and the callback comes back whole`() = runBlocking {
        val receiver = LoopbackOAuthReceiver()
        val redirect = receiver.start()
        redirect shouldStartWith "http://127.0.0.1:"
        redirect shouldContain "/oauth"

        val callback = async { receiver.awaitCallback() }
        val connection = URI("$redirect?code=abc&state=xyz").toURL().openConnection() as HttpURLConnection
        connection.responseCode shouldBe 200
        connection.inputStream.bufferedReader().readText() shouldContain "Shiro"

        withTimeout(5_000) { callback.await() } shouldBe "$redirect?code=abc&state=xyz"
        receiver.stop()
    }

    @Test
    fun `a new start gives a fresh redirect and closes the old server`() = runBlocking {
        val receiver = LoopbackOAuthReceiver()
        val first = receiver.start()
        val second = receiver.start()
        (first == second) shouldBe false
        val failed = runCatching {
            (URI("$first?code=a").toURL().openConnection() as HttpURLConnection).responseCode
        }
        failed.isFailure shouldBe true
        receiver.stop()
    }
}
