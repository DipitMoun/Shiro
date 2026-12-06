package shiro.desktop.shared

import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import mihon.domain.extension.anime.model.AnimeExtensionStore
import mihon.domain.extension.anime.repository.AnimeExtensionStoreRepository
import shiro.extensions.ExtensionHost

/**
 * The PC repositories: the base urls the extension host keeps in its repos file. The PC reads
 * the legacy index format only, so a repository has no name, contact or signing key of its own.
 */
class DesktopAnimeExtensionStores(private val host: ExtensionHost) : AnimeExtensionStoreRepository {

    override suspend fun insert(indexUrl: String): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) { host.addRepo(indexUrl) }
    }

    override suspend fun insertFromPreference(indexUrl: String, name: String) {
        insert(indexUrl)
    }

    // Nothing is cached per repository: the extension lists are fetched when asked.
    override suspend fun refreshAll() = Unit

    override suspend fun fetchExtensions(): List<AnimeExtension.Available> = emptyList()

    override suspend fun getAll(): List<AnimeExtensionStore> = host.repos.value.map(::storeOf)

    override fun getAllAsFlow(): Flow<List<AnimeExtensionStore>> = host.repos.map { it.map(::storeOf) }

    override fun getCountAsFlow(): Flow<Long> = host.repos.map { it.size.toLong() }

    override suspend fun remove(indexUrl: String) {
        withContext(Dispatchers.IO) { host.removeRepo(indexUrl) }
    }
}

/** A PC repository as the shared screens show it, named after its host. */
internal fun storeOf(repoUrl: String) = AnimeExtensionStore(
    indexUrl = repoUrl,
    name = repoUrl.removePrefix("https://").removePrefix("http://").substringBefore('/'),
    badgeLabel = "",
    signingKey = "",
    contact = AnimeExtensionStore.Contact(website = repoUrl, discord = null),
    isLegacy = true,
    extensionListUrl = null,
)
