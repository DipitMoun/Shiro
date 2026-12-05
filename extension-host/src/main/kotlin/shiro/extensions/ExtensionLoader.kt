package shiro.extensions

import com.googlecode.d2j.dex.Dex2jar
import com.googlecode.d2j.reader.MultiDexFileReader
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.AnimeSourceFactory
import java.io.File

data class InstalledExtension(
    val pkgName: String,
    val name: String,
    val versionName: String,
    val versionCode: Long,
    val libVersion: Double,
    val lang: String,
    val isNsfw: Boolean,
    val sources: List<AnimeSource>,
)

enum class LoadError { NOT_AN_EXTENSION, UNSUPPORTED_LIB, TORRENT, NSFW_HIDDEN, NO_SOURCE_CLASS, CLASS_LOAD_FAILED }

sealed interface LoadResult {
    data class Success(val extension: InstalledExtension) : LoadResult
    data class Error(val pkgName: String, val reason: LoadError, val cause: Throwable? = null) : LoadResult
}

/** Same rules as Android's AnimeExtensionLoader, with the converted jar loaded in memory. */
object ExtensionLoader {
    private const val FEATURE = "tachiyomi.animeextension"
    private const val META_CLASS = "tachiyomi.animeextension.class"
    private const val META_NSFW = "tachiyomi.animeextension.nsfw"
    private const val META_TORRENT = "tachiyomi.animeextension.torrent"
    private const val META_NAME = "aniyomix.name"
    private const val META_LIB = "aniyomix.extensionLib"
    private const val META_CONTENT_WARNING = "aniyomix.contentWarning"
    private const val META_IS_TORRENT = "aniyomix.torrent"

    val SUPPORTED_LIB_VERSIONS = listOf(14.0, 16.0, 17.0)

    /**
     * dex to jar. Frames are computed for the JVM verifier, and names stay as they are:
     * Kotlin mangled names such as `maxAge-LRDsOJo` must keep their hyphen to link.
     */
    fun convert(apk: File, jar: File) {
        jar.parentFile?.mkdirs()
        val tmp = File(jar.parentFile, jar.name + ".tmp")
        Dex2jar.from(MultiDexFileReader.open(apk.readBytes()))
            .topoLogicalSort()
            .computeFrames(true)
            .dontSanitizeNames(true)
            .to(tmp.toPath())
        tmp.copyTo(jar, overwrite = true)
        tmp.delete()
    }

    fun load(jar: File, manifest: ApkManifest, allowNsfw: Boolean = true, label: String? = null): LoadResult {
        val pkg = manifest.packageName
        val meta = manifest.metaData
        fun error(reason: LoadError, cause: Throwable? = null) = LoadResult.Error(pkg, reason, cause)

        if (FEATURE !in manifest.features) return error(LoadError.NOT_AN_EXTENSION)
        val lib = libVersion(meta, manifest.versionName)
        if (lib == null || lib !in SUPPORTED_LIB_VERSIONS) return error(LoadError.UNSUPPORTED_LIB)
        if (isTorrent(meta)) return error(LoadError.TORRENT)
        val nsfw = isNsfw(meta)
        if (nsfw && !allowNsfw) return error(LoadError.NSFW_HIDDEN)
        val classNames = sourceClassNames(pkg, meta)
        if (classNames.isEmpty()) return error(LoadError.NO_SOURCE_CLASS)

        val loader = try {
            InMemoryJarClassLoader(jar, AnimeSource::class.java.classLoader)
        } catch (e: Exception) {
            return error(LoadError.CLASS_LOAD_FAILED, e)
        }
        val sources = try {
            classNames.flatMap { name ->
                when (val obj = Class.forName(name, false, loader).getDeclaredConstructor().newInstance()) {
                    is AnimeSource -> listOf(obj)
                    is AnimeSourceFactory -> obj.createSources()
                    else -> throw IllegalStateException("Unknown source class type: ${obj.javaClass}")
                }
            }
        } catch (e: Throwable) {
            return error(LoadError.CLASS_LOAD_FAILED, e)
        }
        val langs = sources.mapNotNull { (it as? eu.kanade.tachiyomi.animesource.AnimeCatalogueSource)?.lang }.toSet()
        return LoadResult.Success(
            InstalledExtension(
                pkgName = pkg,
                name = extensionName(manifest, label),
                versionName = manifest.versionName.orEmpty(),
                versionCode = manifest.versionCode,
                libVersion = lib,
                lang = langs.singleOrNull() ?: if (langs.isEmpty()) "" else "all",
                isNsfw = nsfw,
                sources = sources,
            ),
        )
    }

    fun sourceClassNames(pkg: String, meta: Map<String, String>): List<String> =
        meta[META_CLASS].orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }
            .map { if (it.startsWith(".")) pkg + it else it }

    fun libVersion(meta: Map<String, String>, versionName: String?): Double? =
        meta[META_LIB]?.toIntOrNull()?.takeUnless { it == 0 }?.toDouble()
            ?: versionName?.substringBeforeLast('.')?.toDoubleOrNull()

    fun isNsfw(meta: Map<String, String>): Boolean =
        (meta[META_CONTENT_WARNING]?.toIntOrNull() ?: 0) > 0 || meta[META_NSFW] == "1"

    fun isTorrent(meta: Map<String, String>): Boolean =
        meta[META_IS_TORRENT] == "true" || meta[META_TORRENT] == "1"

    fun extensionName(manifest: ApkManifest, label: String?): String =
        manifest.metaData[META_NAME]
            ?: label?.substringAfter("Aniyomi: ")
            ?: manifest.packageName.substringAfterLast('.')
}
