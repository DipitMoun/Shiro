package eu.kanade.tachiyomi.data.multisource

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tachiyomi.core.common.preference.PreferenceStore

/** Rattachement d'un épisode de l'œuvre multi-source à un épisode d'une extension. */
@Serializable
data class MultiSourceEpisodeRef(
    val sourceId: Long,
    val sourceName: String,
    val animeUrl: String,
    val animeTitle: String? = null,
    val episodeUrl: String,
    val episodeNumber: Int,
    val episodeName: String,
    /** Manga chapters only: upload date, scanlator and the source's own metadata. */
    val dateUpload: Long = 0L,
    val scanlator: String? = null,
    val memo: String? = null,
)

@Serializable
data class PersistedSourceCompatibility(
    val sourceId: Long,
    val sourceName: String,
    val compatibility: Float,
    val coveredEpisodes: Int,
    val assignedEpisodes: Int,
)

@Serializable
data class MultiSourceMappingReport(
    val totalEpisodes: Int,
    val assignedEpisodes: Int,
    val complete: Boolean,
    val sources: List<PersistedSourceCompatibility>,
    val version: Int = 1,
    /** Sélection utilisée pour ce rapport ; null = toutes les sources. */
    val selectedSourceIds: List<Long>? = null,
    /** When the report was built; 0 for reports saved before this field existed. */
    val createdAt: Long = 0L,
) {
    companion object {
        const val CURRENT_VERSION = 2
    }
}

/**
 * Persiste les affectations épisode → source.
 *
 * L'URL d'épisode générée par l'adaptateur contient l'URL de l'œuvre et le
 * numéro d'épisode ; on peut donc retrouver la source à utiliser pour les
 * vidéos, la lecture et le téléchargement.
 */
class MultiSourceMappingStore(
    /** Android: the "multi_source_mappings" shared preferences file. */
    private val prefs: PreferenceStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Dernière œuvre ouverte. Sert de secours quand d'anciens épisodes ont encore
     * une URL sans l'URL de l'œuvre (`episode:12` au lieu de `work#episode=12`).
     */
    @Volatile
    var activeWorkUrl: String? = null

    fun save(workUrl: String, assignments: Map<Int, MultiSourceEpisodeRef>) {
        val encoded = assignments.mapKeys { it.key.toString() }
        prefs.getString(workUrl).set(json.encodeToString(encoded))
    }

    fun get(workUrl: String): Map<Int, MultiSourceEpisodeRef> {
        val raw = stringOrNull(workUrl) ?: return emptyMap()
        val decoded = runCatching {
            json.decodeFromString<Map<String, MultiSourceEpisodeRef>>(raw)
        }.getOrNull().orEmpty()
        return decoded.mapNotNull { (key, value) -> key.toIntOrNull()?.let { it to value } }.toMap()
    }

    fun getByEpisodeUrl(episodeUrl: String): MultiSourceEpisodeRef? {
        val workUrl = episodeUrl.substringBefore(EPISODE_MARKER)
        if (workUrl == episodeUrl) return null
        val number = episodeUrl.substringAfter(EPISODE_MARKER).toIntOrNull() ?: return null
        return get(workUrl)[number]
    }

    fun getForEpisode(episodeUrl: String, episodeNumber: Int): MultiSourceEpisodeRef? {
        getByEpisodeUrl(episodeUrl)?.let { return it }
        val workUrl = activeWorkUrl ?: return null
        return get(workUrl)[episodeNumber]
    }

    /**
     * Sources de secours pour un épisode, dans l'ordre de compatibilité.
     * La source principale n'est pas incluse ici.
     */
    fun getAlternativesForEpisode(episodeUrl: String, episodeNumber: Int): List<MultiSourceEpisodeRef> {
        val workUrl = episodeUrl
            .substringBefore(EPISODE_MARKER)
            .takeIf { it != episodeUrl }
            ?: activeWorkUrl
            ?: return emptyList()
        return getAlternatives(workUrl)[episodeNumber].orEmpty()
    }

    fun saveAlternatives(
        workUrl: String,
        alternatives: Map<Int, List<MultiSourceEpisodeRef>>,
    ) {
        val key = "$workUrl$ALTERNATIVES_SUFFIX"
        if (alternatives.isEmpty()) {
            prefs.getString(key).delete()
            return
        }
        val encoded = alternatives.mapKeys { it.key.toString() }
        prefs.getString(key).set(json.encodeToString(encoded))
    }

    fun getAlternatives(workUrl: String): Map<Int, List<MultiSourceEpisodeRef>> {
        val raw = stringOrNull("$workUrl$ALTERNATIVES_SUFFIX") ?: return emptyMap()
        val decoded = runCatching {
            json.decodeFromString<Map<String, List<MultiSourceEpisodeRef>>>(raw)
        }.getOrNull().orEmpty()
        return decoded.mapNotNull { (key, value) ->
            key.toIntOrNull()?.let { it to value }
        }.toMap()
    }

    fun saveReport(workUrl: String, report: MultiSourceMappingReport) {
        prefs.getString("$workUrl$REPORT_SUFFIX").set(json.encodeToString(report))
    }

    fun getReport(workUrl: String): MultiSourceMappingReport? {
        val raw = stringOrNull("$workUrl$REPORT_SUFFIX") ?: return null
        return runCatching { json.decodeFromString<MultiSourceMappingReport>(raw) }.getOrNull()
    }

    /** Manga sources taking part in the mapping (kept apart from the anime ones). */
    fun getSelectedMangaSourceIds(): Set<Long>? {
        val raw = stringSetOrNull(SELECTED_MANGA_SOURCES_KEY) ?: return null
        return raw.mapNotNull { it.toLongOrNull() }.toSet()
    }

    fun setSelectedMangaSourceIds(ids: Set<Long>) {
        if (getSelectedMangaSourceIds() == ids) return
        prefs.getStringSet(SELECTED_MANGA_SOURCES_KEY).set(ids.map { it.toString() }.toSet())
    }

    /** Forgets the mapping of a work: it is rebuilt the next time it is needed. */
    fun clear(workUrl: String) {
        prefs.getString(workUrl).delete()
        prefs.getString("$workUrl$ALTERNATIVES_SUFFIX").delete()
        prefs.getString("$workUrl$REPORT_SUFFIX").delete()
    }

    fun getSelectedSourceIds(): Set<Long>? {
        val raw = stringSetOrNull(SELECTED_SOURCES_KEY) ?: return null
        return raw.mapNotNull { it.toLongOrNull() }.toSet()
    }

    /**
     * Sources qui apparaissent le plus souvent dans les mappings existants.
     * Elles sont traitées en premier lors d'un remap pour qu'une source lente
     * mais déjà fiable (Voiranime, par exemple) ne soit pas victime du timeout
     * global au profit de sources jamais utilisées.
     */
    fun getFrequentlyUsedSourceIds(limit: Int = 8): Set<Long> {
        val counts = mutableMapOf<Long, Int>()
        prefs.getAll().values.filterIsInstance<String>().forEach { raw ->
            SOURCE_ID.findAll(raw).forEach { match ->
                val sourceId = match.groupValues[1].toLongOrNull() ?: return@forEach
                counts[sourceId] = (counts[sourceId] ?: 0) + 1
            }
        }
        return counts.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
            .toSet()
    }

    fun setSelectedSourceIds(ids: Set<Long>) {
        if (getSelectedSourceIds() == ids) return
        prefs.getStringSet(SELECTED_SOURCES_KEY).set(ids.map { it.toString() }.toSet())
    }

    private fun stringOrNull(key: String): String? = prefs.getString(key).takeIf { it.isSet() }?.get()

    private fun stringSetOrNull(key: String): Set<String>? = prefs.getStringSet(key).takeIf { it.isSet() }?.get()

    companion object {
        const val EPISODE_MARKER = "#episode="
        private const val REPORT_SUFFIX = "#report"
        private const val ALTERNATIVES_SUFFIX = "#alternatives"
        private const val SELECTED_SOURCES_KEY = "selected_mapping_sources"
        private const val SELECTED_MANGA_SOURCES_KEY = "selected_mapping_manga_sources"
        private val SOURCE_ID = Regex("\"sourceId\"\\s*:\\s*(\\d+)")
    }
}
