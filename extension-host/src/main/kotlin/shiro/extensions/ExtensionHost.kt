package shiro.extensions

import android.app.Application
import android.content.Context
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import java.io.File

/**
 * Installed extensions live in `dataDir/installed/<pkg>/` as `ext.apk`, `ext.jar` (dex2jar
 * output, kept so startup does not convert again) and `info.json`. Repos are a list of
 * base URLs in `dataDir/repos.json`. Source preferences go to `dataDir/prefs/`.
 */
class ExtensionHost(
    private val dataDir: File,
    cacheDir: File,
    private val allowNsfw: Boolean = true,
) {
    val application = Application(dataDir, cacheDir)
    val network = NetworkHelper(cacheDir)
    private val repoClient = ExtensionRepoClient(network.client)
    private val installedDir = File(dataDir, "installed")
    private val reposFile = File(dataDir, "repos.json")
    private val mutex = Mutex()

    private val _installed = MutableStateFlow<List<InstalledExtension>>(emptyList())
    val installed: StateFlow<List<InstalledExtension>> = _installed.asStateFlow()

    private val _failed = MutableStateFlow<List<LoadResult.Error>>(emptyList())
    /** Extensions present on disk that could not load, with the reason. */
    val failed: StateFlow<List<LoadResult.Error>> = _failed.asStateFlow()

    private val _repos = MutableStateFlow(readRepos())
    val repos: StateFlow<List<String>> = _repos.asStateFlow()

    init {
        registerInjekt(this)
    }

    val sources: List<AnimeCatalogueSource>
        get() = _installed.value.flatMap { it.sources }.filterIsInstance<AnimeCatalogueSource>()

    fun source(id: Long): AnimeCatalogueSource? = sources.firstOrNull { it.id == id }

    /** Loads everything installed. Safe to call again: it starts from the disk each time. */
    suspend fun loadInstalled() = mutex.withLock {
        withContext(Dispatchers.IO) {
            val results = installedDir.listFiles { f -> f.isDirectory }.orEmpty().sortedBy { it.name }.map(::loadDir)
            _installed.value = results.filterIsInstance<LoadResult.Success>().map { it.extension }
            _failed.value = results.filterIsInstance<LoadResult.Error>()
        }
    }

    fun addRepo(url: String) {
        val base = ExtensionRepoClient.baseUrl(url)
        require(base.startsWith("https://") || base.startsWith("http://")) { "Not a web address: $url" }
        _repos.update { (it + base).distinct() }
        writeRepos()
    }

    fun removeRepo(url: String) {
        _repos.update { it - ExtensionRepoClient.baseUrl(url) }
        writeRepos()
    }

    /** Every extension the repos offer, newest per package. Repos that fail are skipped and returned apart. */
    suspend fun available(): Pair<List<AvailableExtension>, Map<String, Throwable>> = withContext(Dispatchers.IO) {
        val failures = mutableMapOf<String, Throwable>()
        val all = _repos.value.flatMap { repo ->
            runCatching { repoClient.fetch(repo) }.onFailure { failures[repo] = it }.getOrDefault(emptyList())
        }
        ExtensionRepoClient.newestPerPackage(all) to failures
    }

    suspend fun install(extension: AvailableExtension): LoadResult = withContext(Dispatchers.IO) {
        val download = File(dataDir, "downloads/${extension.pkgName}.apk")
        repoClient.download(extension, download)
        try {
            installApk(download, extension.repoUrl, extension.name)
        } finally {
            download.delete()
        }
    }

    /** Installs an APK file (from a repo download or picked by hand). A failed load leaves nothing installed. */
    suspend fun installApk(apk: File, repoUrl: String? = null, label: String? = null): LoadResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val manifest = AxmlParser.fromApk(apk)
            val staging = File(installedDir, ".staging-${manifest.packageName}").apply { deleteRecursively(); mkdirs() }
            apk.copyTo(File(staging, APK), overwrite = true)
            ExtensionLoader.convert(File(staging, APK), File(staging, JAR))
            File(staging, INFO).writeText(json.encodeToString(Info.serializer(), Info(repoUrl, label)))
            val result = ExtensionLoader.load(File(staging, JAR), manifest, allowNsfw, label)
            if (result is LoadResult.Success) {
                val target = File(installedDir, manifest.packageName)
                target.deleteRecursively()
                if (!staging.renameTo(target)) {
                    staging.copyRecursively(target, overwrite = true)
                    staging.deleteRecursively()
                }
                _installed.update { list -> list.filterNot { it.pkgName == manifest.packageName } + result.extension }
                _failed.update { list -> list.filterNot { it.pkgName == manifest.packageName } }
            } else {
                staging.deleteRecursively()
            }
            result
        }
    }

    suspend fun uninstall(pkgName: String) = mutex.withLock {
        withContext(Dispatchers.IO) {
            File(installedDir, pkgName).deleteRecursively()
            _installed.update { list -> list.filterNot { it.pkgName == pkgName } }
            _failed.update { list -> list.filterNot { it.pkgName == pkgName } }
        }
    }

    private fun loadDir(dir: File): LoadResult {
        val apk = File(dir, APK)
        val jar = File(dir, JAR)
        return try {
            val manifest = AxmlParser.fromApk(apk)
            if (!jar.exists() || jar.lastModified() < apk.lastModified()) ExtensionLoader.convert(apk, jar)
            val info = runCatching { json.decodeFromString(Info.serializer(), File(dir, INFO).readText()) }.getOrNull()
            ExtensionLoader.load(jar, manifest, allowNsfw, info?.label)
        } catch (e: Exception) {
            LoadResult.Error(dir.name, LoadError.CLASS_LOAD_FAILED, e)
        }
    }

    private fun readRepos(): List<String> =
        runCatching { json.decodeFromString<List<String>>(reposFile.readText()) }.getOrDefault(emptyList())

    private fun writeRepos() {
        reposFile.parentFile?.mkdirs()
        val tmp = File(reposFile.parentFile, reposFile.name + ".tmp")
        tmp.writeText(json.encodeToString(_repos.value))
        java.nio.file.Files.move(
            tmp.toPath(),
            reposFile.toPath(),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
        )
    }

    @Serializable
    private data class Info(val repoUrl: String? = null, val label: String? = null)

    companion object {
        private const val APK = "ext.apk"
        private const val JAR = "ext.jar"
        private const val INFO = "info.json"
        private val json = Json { ignoreUnknownKeys = true }

        /** What extensions pull from Injekt: the same singletons Android's AppModule provides them. */
        val extensionJson = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        private fun registerInjekt(host: ExtensionHost) = synchronized(this) {
            Injekt.addSingleton(host.application)
            Injekt.addSingleton<Context>(host.application)
            Injekt.addSingleton(host.network)
            Injekt.addSingleton(extensionJson)
        }
    }
}
