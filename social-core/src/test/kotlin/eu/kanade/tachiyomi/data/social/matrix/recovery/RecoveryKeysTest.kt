package eu.kanade.tachiyomi.data.social.matrix.recovery

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class RecoveryKeysTest {

    private val key = "EsTj 3yST y93F SLpB jJsz eAXc 2XzA ygD3 w69H fGaN TKBj jXEd"

    @Test
    fun `a key typed with odd spacing and line breaks is cleaned to groups of four`() {
        RecoveryKeys.normalize("  EsTj3ySTy93F\nSLpBjJsz   eAXc2XzAygD3w69HfGaNTKBjjXEd ") shouldBe key
    }

    @Test
    fun `a well formed key is accepted`() {
        RecoveryKeys.looksValid(key) shouldBe true
    }

    @Test
    fun `wrong length or characters outside base58 are refused`() {
        RecoveryKeys.looksValid("EsTj 3yST") shouldBe false
        // 0, O, I and l are not in the base58 alphabet.
        RecoveryKeys.looksValid(key.replace('E', '0')) shouldBe false
        RecoveryKeys.looksValid("") shouldBe false
    }
}
