package shiro.extensions

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File

data class AvailableSource(val id: Long, val name: String, val lang: String, val baseUrl: String)

data class AvailableExtension(
    val name: String,
    val pkgName: String,
    val apkUrl: String,
    val iconUrl: String,
    val lang: String,
    val versionCode: Long,
    val versionName: String,
    val libVersion: Double?,
    val isNsfw: Boolean,
    val sources: List<AvailableSource>,
    val repoUrl: String,
)

/** Legacy extension repos (`<base>/index.min.json`, APKs under `<base>/apk/`), the format most anime repos serve. */
class ExtensionRepoClient(private val client: OkHttpClient) {

    suspend fun fetch(repoUrl: String): List<AvailableExtension> {
        val base = baseUrl(repoUrl)
        val body = client.newCall(GET("$base/index.min.json")).awaitSuccess().use { it.body.string() }
        return parseIndex(base, body)
    }

    suspend fun download(extension: AvailableExtension, target: File) {
        target.parentFile?.mkdirs()
        client.newCall(GET(extension.apkUrl)).awaitSuccess().use { response ->
            target.outputStream().use { out -> response.body.byteStream().copyTo(out) }
        }
    }

    @Serializable
    private data class Entry(
        val name: String,
        val pkg: String,
        val apk: String,
        val lang: String,
        val code: Long,
        val version: String,
        val nsfw: Int = 0,
        val sources: List<Source>? = null,
    )

    @Serializable
    private data class Source(val id: Long, val lang: String, val name: String, val baseUrl: String = "")

    companion object {
        private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

        fun baseUrl(url: String): String = url.trim()
            .removeSuffix("/")
            .removeSuffix("/index.min.json")
            .removeSuffix("/index.json")
            .removeSuffix("/repo.json")
            .removeSuffix("/")

        fun parseIndex(base: String, body: String): List<AvailableExtension> =
            json.decodeFromString<List<Entry>>(body).map { e ->
                AvailableExtension(
                    name = e.name.substringAfter("Aniyomi: "),
                    pkgName = e.pkg,
                    apkUrl = "$base/apk/${e.apk}",
                    iconUrl = "$base/icon/${e.pkg}.png",
                    lang = e.lang,
                    versionCode = e.code,
                    versionName = e.version,
                    libVersion = e.version.substringBeforeLast('.').toDoubleOrNull(),
                    isNsfw = e.nsfw == 1,
                    sources = e.sources.orEmpty().map { AvailableSource(it.id, it.name, it.lang, it.baseUrl) },
                    repoUrl = base,
                )
            }

        fun newestPerPackage(all: List<AvailableExtension>): List<AvailableExtension> =
            all.groupBy { it.pkgName }.values.map { dups -> dups.maxBy { it.versionCode } }
    }
}
