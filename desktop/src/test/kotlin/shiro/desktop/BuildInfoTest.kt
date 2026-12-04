package shiro.desktop

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class BuildInfoTest {

    @Test
    fun `version comes from gradle properties`() {
        BuildInfo.VERSION_NAME shouldBe "0.23.0"
        BuildInfo.VERSION_CODE shouldBe 166
    }

    @Test
    fun `manifest is the desktop json of the latest release`() {
        BuildInfo.DESKTOP_MANIFEST_URL shouldBe "https://github.com/DipitMoun/Shiro/releases/latest/download/desktop.json"
        BuildInfo.RELEASES_PAGE_URL shouldBe "https://github.com/DipitMoun/Shiro/releases/latest"
    }
}
