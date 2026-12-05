package android.util

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class Base64Test {
    private val bytes = ByteArray(100) { it.toByte() }

    @Test
    fun `default wraps lines at 76 chars and ends with a newline, like Android`() {
        val encoded = Base64.encodeToString(bytes, Base64.DEFAULT)
        encoded.lines().first().length shouldBe 76
        encoded.endsWith("\n") shouldBe true
        Base64.decode(encoded, Base64.DEFAULT).toList() shouldBe bytes.toList()
    }

    @Test
    fun `no wrap and no padding`() {
        Base64.encodeToString("ab".toByteArray(), Base64.NO_WRAP) shouldBe "YWI="
        Base64.encodeToString("ab".toByteArray(), Base64.NO_WRAP or Base64.NO_PADDING) shouldBe "YWI"
        String(Base64.decode("YWI", Base64.DEFAULT)) shouldBe "ab"
    }

    @Test
    fun `url safe uses - and _`() {
        val data = byteArrayOf(-5, -1, -2)
        val encoded = Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP)
        encoded shouldBe "-__-"
        Base64.decode(encoded, Base64.URL_SAFE).toList() shouldBe data.toList()
    }
}
