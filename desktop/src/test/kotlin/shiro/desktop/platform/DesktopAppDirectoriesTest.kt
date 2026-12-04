package shiro.desktop.platform

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.File

class DesktopAppDirectoriesTest {

    private val home = File("/home/ana")

    @Test
    fun `windows uses roaming app data for data and local app data for cache`() {
        val dirs = DesktopAppDirectories.forSystem(
            os = "Windows 11",
            home = home,
            env = mapOf("APPDATA" to "C:/Users/ana/AppData/Roaming", "LOCALAPPDATA" to "C:/Users/ana/AppData/Local"),
        )
        dirs.dataDir shouldBe File("C:/Users/ana/AppData/Roaming", "Shiro")
        dirs.cacheDir shouldBe File("C:/Users/ana/AppData/Local", "Shiro/cache")
    }

    @Test
    fun `macos uses application support and caches`() {
        val dirs = DesktopAppDirectories.forSystem(os = "Mac OS X", home = home, env = emptyMap())
        dirs.dataDir shouldBe File(home, "Library/Application Support/Shiro")
        dirs.cacheDir shouldBe File(home, "Library/Caches/Shiro")
    }

    @Test
    fun `linux follows xdg and falls back to the home folders`() {
        val xdg = DesktopAppDirectories.forSystem(
            os = "Linux",
            home = home,
            env = mapOf("XDG_DATA_HOME" to "/data", "XDG_CACHE_HOME" to "/cache"),
        )
        xdg.dataDir shouldBe File("/data", "shiro")
        xdg.cacheDir shouldBe File("/cache", "shiro")

        val plain = DesktopAppDirectories.forSystem(os = "Linux", home = home, env = emptyMap())
        plain.dataDir shouldBe File(home, ".local/share/shiro")
        plain.cacheDir shouldBe File(home, ".cache/shiro")
    }
}
