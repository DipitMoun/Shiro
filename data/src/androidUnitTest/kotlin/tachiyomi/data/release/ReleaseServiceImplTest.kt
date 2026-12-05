package tachiyomi.data.release

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.data.release.ReleaseServiceImpl.Companion.pickApkAsset

class ReleaseServiceImplTest {

    @Test
    fun `picks the asset of the device abi`() {
        pickApkAsset(
            listOf("shiro-0.23.1-arm64-v8a.apk" to "A", "shiro-0.23.1-armeabi-v7a.apk" to "B"),
            "arm64-v8a",
        ) shouldBe "A"
    }

    @Test
    fun `never offers a desktop installer`() {
        pickApkAsset(
            listOf("shiro-0.23.1-windows-x64.msi" to "M", "desktop.json" to "J", "latest.json" to "L"),
            "arm64-v8a",
        ) shouldBe null
    }

    @Test
    fun `falls back to an apk without abi`() {
        pickApkAsset(
            listOf("shiro-0.23.1.apk" to "U", "shiro-0.23.1-linux-x64.deb" to "D"),
            "arm64-v8a",
        ) shouldBe "U"
    }

    @Test
    fun `an apk of another abi is not a fallback`() {
        pickApkAsset(listOf("shiro-0.23.1-x86.apk" to "X"), "arm64-v8a") shouldBe null
    }
}
