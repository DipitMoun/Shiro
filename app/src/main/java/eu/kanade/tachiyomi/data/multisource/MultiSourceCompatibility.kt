package eu.kanade.tachiyomi.data.multisource

import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension

/** Ligne de compatibilité affichée dans la modal des sources. */
data class MultiSourceCompatibility(
    val sourceId: Long,
    val sourceName: String,
    val extension: AnimeExtension.Installed?,
    val compatibility: Float,
    val coveredEpisodes: Int,
    val assignedEpisodes: Int,
)

/** État du mapping d'une œuvre multi-source. */
data class MultiSourceMappingState(
    val loading: Boolean = true,
    val totalEpisodes: Int = 0,
    val assignedEpisodes: Int = 0,
    val complete: Boolean = false,
    val sources: List<MultiSourceCompatibility> = emptyList(),
    val error: String? = null,
)

/** Source line shown in the manga sources sheet. */
data class MangaSourceCompatibility(
    val sourceId: Long,
    val sourceName: String,
    val extension: eu.kanade.tachiyomi.extension.manga.model.MangaExtension.Installed?,
    val compatibility: Float,
    val coveredChapters: Int,
    val assignedChapters: Int,
)

/** Mapping state of a multi-source manga, mirror of [MultiSourceMappingState]. */
data class MangaMappingState(
    val loading: Boolean = true,
    val totalChapters: Int = 0,
    val assignedChapters: Int = 0,
    val complete: Boolean = false,
    val sources: List<MangaSourceCompatibility> = emptyList(),
    val preferredSourceId: Long? = null,
    val error: String? = null,
)


fun MultiSourceMappingState.summary() = MultiSourceMappingSummary(
    loading = loading,
    totalEpisodes = totalEpisodes,
    assignedEpisodes = assignedEpisodes,
    complete = complete,
)
