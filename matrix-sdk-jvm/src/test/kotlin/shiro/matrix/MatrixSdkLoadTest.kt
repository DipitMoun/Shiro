package shiro.matrix

import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import org.matrix.rustcomponents.sdk.ClientBuilder
import org.matrix.rustcomponents.sdk.sdkGitSha

class MatrixSdkLoadTest {

    @Test
    fun `the native answers with the pinned commit`() {
        sdkGitSha() shouldStartWith "8de215a"
    }

    @Test
    fun `bindings come from the same build as the native`() {
        // UniFFI compares the API checksums of bindings and native on first use and throws on mismatch.
        ClientBuilder().homeserverUrl("https://matrix.org").close()
    }
}
