package shiro.desktop.update

import kotlinx.serialization.Serializable

/**
 * Content of desktop.json, attached to each GitHub release by the desktop-release workflow.
 * Keys of [downloads]: windows-x64, macos-arm64, macos-x64, linux-x64.
 */
@Serializable
data class DesktopManifest(
    val versionCode: Int,
    val versionName: String,
    val notes: String = "",
    val downloads: Map<String, String> = emptyMap(),
)

/** Maps the os.name / os.arch system properties to a key of [DesktopManifest.downloads]. */
fun platformKey(osName: String, osArch: String): String? {
    val os = osName.lowercase()
    val arch = when (osArch.lowercase()) {
        "amd64", "x86_64" -> "x64"
        "aarch64", "arm64" -> "arm64"
        else -> return null
    }
    val key = when {
        os.startsWith("windows") -> "windows-$arch"
        os.startsWith("mac") -> "macos-$arch"
        os.startsWith("linux") -> "linux-$arch"
        else -> return null
    }
    return key.takeIf { it in INSTALLER_KEYS }
}

private val INSTALLER_KEYS = setOf("windows-x64", "macos-arm64", "macos-x64", "linux-x64")
