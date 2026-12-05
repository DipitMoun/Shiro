package shiro.desktop.anime

import eu.kanade.tachiyomi.animesource.model.Video
import java.io.File

enum class PlayerKind(val label: String) { MPV("mpv"), VLC("VLC") }

data class PlayerApp(val kind: PlayerKind, val executable: File)

/**
 * Plays a video in mpv or VLC when one is installed. A stopgap until the player is built
 * into Shiro: nothing is bundled, the user's own player is launched with the headers the
 * extension asked for (most hosters refuse a request without their Referer).
 */
object ExternalPlayer {

    fun command(player: PlayerApp, video: Video, title: String): List<String> = buildList {
        add(player.executable.path)
        val headers = video.headers
        when (player.kind) {
            PlayerKind.MPV -> {
                add("--force-media-title=$title")
                headers?.forEach { (name, value) -> add("--http-header-fields-append=$name: $value") }
                video.subtitleTracks.forEach { add("--sub-file=${it.url}") }
                video.audioTracks.forEach { add("--audio-file=${it.url}") }
                video.mpvArgs.forEach { (key, value) -> add("--$key=$value") }
            }
            PlayerKind.VLC -> {
                add("--meta-title=$title")
                headers?.get("Referer")?.let { add("--http-referrer=$it") }
                headers?.get("User-Agent")?.let { add("--http-user-agent=$it") }
            }
        }
        add(video.videoUrl)
    }

    fun find(
        os: String = System.getProperty("os.name"),
        pathEnv: String = System.getenv("PATH").orEmpty(),
        env: Map<String, String> = System.getenv(),
        exists: (File) -> Boolean = { it.isFile && it.canExecute() },
    ): PlayerApp? {
        val windows = os.startsWith("Windows", ignoreCase = true)
        val mac = os.startsWith("Mac", ignoreCase = true)
        val pathDirs = pathEnv.split(if (windows) ';' else ':').filter { it.isNotBlank() }
        fun onPath(name: String) = pathDirs.map { File(it, if (windows) "$name.exe" else name) }

        val home = env["USERPROFILE"] ?: env["HOME"] ?: System.getProperty("user.home")
        val mpv = onPath("mpv") + when {
            windows -> listOfNotNull(
                File("C:/Program Files/mpv/mpv.exe"),
                home?.let { File(it, "scoop/apps/mpv/current/mpv.exe") },
            )
            mac -> listOf(File("/opt/homebrew/bin/mpv"), File("/usr/local/bin/mpv"), File("/Applications/mpv.app/Contents/MacOS/mpv"))
            else -> listOf(File("/usr/bin/mpv"), File("/usr/local/bin/mpv"))
        }
        val vlc = onPath("vlc") + when {
            windows -> listOf(File("C:/Program Files/VideoLAN/VLC/vlc.exe"), File("C:/Program Files (x86)/VideoLAN/VLC/vlc.exe"))
            mac -> listOf(File("/Applications/VLC.app/Contents/MacOS/VLC"))
            else -> listOf(File("/usr/bin/vlc"), File("/snap/bin/vlc"))
        }
        mpv.firstOrNull(exists)?.let { return PlayerApp(PlayerKind.MPV, it) }
        vlc.firstOrNull(exists)?.let { return PlayerApp(PlayerKind.VLC, it) }
        return null
    }

    fun play(player: PlayerApp, video: Video, title: String) {
        ProcessBuilder(command(player, video, title))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    }
}
