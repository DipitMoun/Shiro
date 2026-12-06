package eu.kanade.tachiyomi.data.multisource

import eu.kanade.tachiyomi.ui.browse.catalog.CatalogWork
import tachiyomi.core.common.preference.PreferenceStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Persistance locale des œuvres multi-source.
 *
 * L'URL sert d'identifiant stable au source adaptateur ; les métadonnées
 * complètes restent disponibles après redémarrage, notamment pour une œuvre
 * ajoutée à la bibliothèque.
 */
class MultiSourceWorkStore(
    /** Android: the "multi_source_works" shared preferences file. */
    private val prefs: PreferenceStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun urlFor(work: CatalogWork): String = "$URL_PREFIX${work.id}"

    fun put(work: CatalogWork): String {
        val url = urlFor(work)
        // Providers disagree on airing shows (and a provider may not answer): never lower a
        // known episode count, the generated episode list would shrink with it.
        val previousCount = get(url)?.episodes
        val stored = if (previousCount != null && previousCount > (work.episodes ?: 0)) {
            work.copy(episodes = previousCount)
        } else {
            work
        }
        prefs.getString(url).set(json.encodeToString(stored))
        return url
    }

    fun get(url: String): CatalogWork? {
        val raw = prefs.getString(url).takeIf { it.isSet() }?.get() ?: return null
        return runCatching { json.decodeFromString<CatalogWork>(raw) }.getOrNull()
    }

    /** Source choisie manuellement pour une œuvre (null = automatique). */
    fun preferredSource(url: String): Long? = prefs.getLong("$url$SOURCE_SUFFIX", -1L).get().takeIf { it > 0L }

    fun setPreferredSource(url: String, sourceId: Long?) {
        val preference = prefs.getLong("$url$SOURCE_SUFFIX", -1L)
        if (sourceId == null || sourceId <= 0L) preference.delete() else preference.set(sourceId)
    }

    private companion object {
        const val URL_PREFIX = "multisource:"
        const val SOURCE_SUFFIX = "#source"
    }
}
