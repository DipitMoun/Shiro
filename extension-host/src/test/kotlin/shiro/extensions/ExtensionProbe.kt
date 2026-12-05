package shiro.extensions

import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.CleanupMode
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Runs against real extension APKs when SHIRO_EXT_APK_DIR points to a folder of them.
 * Makes real network calls to the extensions' sites: never part of the normal test run.
 */
class ExtensionProbe {
    private val dir = System.getenv("SHIRO_EXT_APK_DIR")?.let(::File)
    // OkHttp keeps its cache journal open: leave the folder, Windows would refuse to delete it.
    @TempDir(cleanup = CleanupMode.NEVER) lateinit var tmp: File

    @Test
    fun `install and browse real extensions`() = runBlocking {
        assumeTrue(dir?.isDirectory == true)
        val host = ExtensionHost(File(tmp, "data"), File(tmp, "cache"))
        dir!!.listFiles { f -> f.extension == "apk" }!!.sorted().forEach { apk ->
            println("===== ${apk.name}")
            when (val result = host.installApk(apk)) {
                is LoadResult.Error -> println("not loaded: ${result.reason} ${result.cause}")
                is LoadResult.Success -> result.extension.sources.filterIsInstance<AnimeCatalogueSource>().forEach { source ->
                    runCatching {
                        val popular = source.getPopularAnime(1)
                        val anime = popular.animes.first()
                        val episodes = source.getEpisodeList(anime)
                        val hosters = runCatching { source.getHosterList(episodes.last()) }.getOrNull()
                        println("${source.name}: popular=${popular.animes.size} first=${anime.title} episodes=${episodes.size} hosters=${hosters?.size}")
                    }.onFailure { println("${source.name}: FAILED $it") }
                }
            }
        }
        val restarted = ExtensionHost(File(tmp, "data"), File(tmp, "cache"))
        restarted.loadInstalled()
        println("after restart: ${restarted.installed.value.map { it.name }} failed=${restarted.failed.value.map { it.pkgName to it.reason }}")
    }
}
