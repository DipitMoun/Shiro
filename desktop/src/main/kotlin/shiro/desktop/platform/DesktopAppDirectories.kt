package shiro.desktop.platform

import shiro.platform.AppDirectories
import java.io.File

/** The usual per-user folders of each system. */
class DesktopAppDirectories(
    override val dataDir: File,
    override val cacheDir: File,
) : AppDirectories {

    companion object {
        fun current(): DesktopAppDirectories = forSystem(
            os = System.getProperty("os.name").orEmpty(),
            home = File(System.getProperty("user.home")),
            env = System.getenv(),
        )

        fun forSystem(os: String, home: File, env: Map<String, String>): DesktopAppDirectories {
            val name = os.lowercase()
            return when {
                name.startsWith("windows") -> {
                    val roaming = env["APPDATA"]?.let(::File) ?: File(home, "AppData/Roaming")
                    val local = env["LOCALAPPDATA"]?.let(::File) ?: File(home, "AppData/Local")
                    DesktopAppDirectories(File(roaming, "Shiro"), File(local, "Shiro/cache"))
                }
                name.startsWith("mac") -> DesktopAppDirectories(
                    File(home, "Library/Application Support/Shiro"),
                    File(home, "Library/Caches/Shiro"),
                )
                else -> {
                    val data = env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() }?.let(::File) ?: File(home, ".local/share")
                    val cache = env["XDG_CACHE_HOME"]?.takeIf { it.isNotBlank() }?.let(::File) ?: File(home, ".cache")
                    DesktopAppDirectories(File(data, "shiro"), File(cache, "shiro"))
                }
            }
        }
    }
}
