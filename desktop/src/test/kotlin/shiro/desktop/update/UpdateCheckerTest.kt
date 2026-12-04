package shiro.desktop.update

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import java.io.IOException

class UpdateCheckerTest {

    private val releasesPage = "https://github.com/DipitMoun/Shiro/releases/latest"

    private fun manifest(
        versionCode: Int,
        versionName: String = "0.23.1",
        downloads: Map<String, String> = emptyMap(),
    ) = Json.encodeToString(DesktopManifest(versionCode, versionName, downloads = downloads))

    private fun checker(body: String, platform: String?) = checker(platform) { body }

    private fun checker(platform: String?, fetch: suspend (String) -> String) = UpdateChecker(
        fetchText = fetch,
        manifestUrl = "https://github.com/DipitMoun/Shiro/releases/latest/download/desktop.json",
        currentVersionCode = 166,
        platform = platform,
        releasesPageUrl = releasesPage,
    )

    @Test
    fun `newer version with an installer for this platform`() = runTest {
        val msi = "https://x/shiro-0.23.1-windows-x64.msi"
        checker(manifest(167, downloads = mapOf("windows-x64" to msi)), platform = "windows-x64")
            .check() shouldBe UpdateResult.Available("0.23.1", "", msi)
    }

    @Test
    fun `same version is up to date`() = runTest {
        checker(manifest(166), platform = "windows-x64").check() shouldBe UpdateResult.UpToDate
    }

    @Test
    fun `older manifest is up to date`() = runTest {
        checker(manifest(150), platform = "windows-x64").check() shouldBe UpdateResult.UpToDate
    }

    @Test
    fun `newer version without installer for this platform links the release page`() = runTest {
        val body = manifest(167, downloads = mapOf("windows-x64" to "https://x/a.msi"))
        checker(body, platform = "linux-arm64").check() shouldBe UpdateResult.Available("0.23.1", "", releasesPage)
        checker(body, platform = null).check() shouldBe UpdateResult.Available("0.23.1", "", releasesPage)
    }

    @Test
    fun `network error gives Failed`() = runTest {
        checker("windows-x64") { throw IOException("Unable to resolve host") }
            .check().shouldBeInstanceOf<UpdateResult.Failed>()
    }

    @Test
    fun `missing desktop json gives Failed`() = runTest {
        val result = checker("windows-x64") { throw IOException("HTTP 404") }.check()
        result shouldBe UpdateResult.Failed("HTTP 404")
    }

    @Test
    fun `malformed json gives Failed`() = runTest {
        checker("<html>", platform = "windows-x64").check().shouldBeInstanceOf<UpdateResult.Failed>()
    }

    @Test
    fun `unknown fields in the manifest are ignored`() = runTest {
        val body = """{"versionCode":167,"versionName":"0.23.1","sha256":"abc","downloads":{}}"""
        checker(body, platform = null).check() shouldBe UpdateResult.Available("0.23.1", "", releasesPage)
    }

    @Test
    fun `platform keys`() {
        platformKey("Windows 11", "amd64") shouldBe "windows-x64"
        platformKey("Mac OS X", "aarch64") shouldBe "macos-arm64"
        platformKey("Mac OS X", "x86_64") shouldBe "macos-x64"
        platformKey("Linux", "amd64") shouldBe "linux-x64"
        platformKey("Linux", "aarch64") shouldBe null
    }
}
