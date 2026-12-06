package eu.kanade.tachiyomi.data.multisource

import eu.kanade.tachiyomi.ui.browse.catalog.CatalogSourceResolver
import eu.kanade.tachiyomi.ui.browse.catalog.SourceCoverage
import tachiyomi.core.common.util.system.LogLevel
import tachiyomi.core.common.util.system.log
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Outcome of a mapping: the saved report, or why there is none (or why it is empty). */
data class MultiSourceMappingResult(
    val report: MultiSourceMappingReport?,
    val error: String?,
)

/**
 * Assigns every episode of a multi-source work to an installed source, with fallbacks. The
 * phone (the sources sheet) and the PC (the work page) both run it; playback then reads the
 * saved assignments in [MultiSourceAnimeSource].
 */
class MultiSourceAnimeMapper(
    private val workStore: MultiSourceWorkStore = Injekt.get(),
    private val mappingStore: MultiSourceMappingStore = Injekt.get(),
    private val resolver: CatalogSourceResolver = CatalogSourceResolver(),
) {

    /** The saved report when it is still valid for the current source selection, else null. */
    fun cached(workUrl: String, now: Long = System.currentTimeMillis()): MultiSourceMappingReport? {
        val report = mappingStore.getReport(workUrl) ?: return null
        val currentSelection = mappingStore.getSelectedSourceIds()
        val reportSelection = report.selectedSourceIds?.toSet()
        val selectionMatches = if (currentSelection == null) {
            reportSelection == null
        } else {
            reportSelection == currentSelection
        }
        // A partial mapping is only trusted for a short while: after that it is rebuilt, so a
        // slow source or a new episode does not stay missing until the user retries by hand.
        val fresh = report.complete || now - report.createdAt < INCOMPLETE_REPORT_TTL_MS
        if (report.version < MultiSourceMappingReport.CURRENT_VERSION || !selectionMatches || !fresh) return null
        mappingStore.activeWorkUrl = workUrl
        return report
    }

    /**
     * Rebuilds the mapping from the sources. [installedSourceIds] limits it to the installed
     * extensions; empty means no limit.
     */
    suspend fun map(workUrl: String, installedSourceIds: Set<Long>): MultiSourceMappingResult {
        mappingStore.activeWorkUrl = workUrl
        val work = workStore.get(workUrl)
            ?: return MultiSourceMappingResult(null, "Œuvre multi-source introuvable.")

        // The catalog count is a hint, not a limit: when it is missing (airing shows) or
        // behind the sources, the real total is taken from what the sources list.
        val catalogTotal = work.episodes ?: 0
        val provisionalTotal = if (catalogTotal > 0) catalogTotal else MAX_UNKNOWN_TOTAL

        val selectedSourceIds = mappingStore.getSelectedSourceIds()

        fun isAllowedSourceId(sourceId: Long): Boolean {
            val selected = selectedSourceIds == null || sourceId in selectedSourceIds
            val installed = installedSourceIds.isEmpty() || sourceId in installedSourceIds
            return selected && installed
        }

        fun isAllowedSource(ref: MultiSourceEpisodeRef): Boolean = isAllowedSourceId(ref.sourceId)

        val previousAssignments = mappingStore.get(workUrl)
            .filterKeys { it in 1..MAX_UNKNOWN_TOTAL }
            .filterValues { isAllowedSource(it) }
        val previousAlternatives = mappingStore.getAlternatives(workUrl)
            .filterKeys { it in 1..MAX_UNKNOWN_TOTAL }
            .mapValues { (_, refs) -> refs.filter { isAllowedSource(it) } }
            .filterValues { it.isNotEmpty() }
        val previousReport = mappingStore.getReport(workUrl)

        val prioritySourceIds = buildSet {
            addAll(previousReport?.sources.orEmpty().map { it.sourceId })
            addAll(previousAssignments.values.map { it.sourceId })
            addAll(previousAlternatives.values.flatten().map { it.sourceId })
            addAll(mappingStore.getFrequentlyUsedSourceIds())
        }

        val coverages = runCatching {
            resolver.coverage(
                work = work,
                selectedSourceIds = selectedSourceIds,
                prioritySourceIds = prioritySourceIds,
            )
        }
            .onFailure { log(LogLevel.WARN, it) { "Mapping multi-source impossible pour ${work.title}" } }
            .getOrDefault(emptyList())
            .sortedWith(
                compareByDescending<SourceCoverage> { coverage ->
                    coverage.episodes.keys.count { it in 1..provisionalTotal }
                }.thenBy { it.sourceName.lowercase() },
            )

        val bestSourceMax = coverages.firstOrNull()?.episodes?.keys?.maxOrNull() ?: 0
        val total = when {
            catalogTotal <= 0 -> bestSourceMax
            // A source may be ahead of the catalog, within reason (a wrong match listing
            // hundreds of episodes must not inflate the work).
            else -> maxOf(catalogTotal, minOf(bestSourceMax, maxOf(catalogTotal * 2, catalogTotal + 50)))
        }
        if (total <= 0) {
            return MultiSourceMappingResult(
                report = null,
                error = if (catalogTotal <= 0) {
                    "Nombre d'épisodes inconnu et aucune source compatible trouvée."
                } else {
                    "Aucune source compatible trouvée pour cette œuvre."
                },
            )
        }

        val newAssignments = linkedMapOf<Int, MultiSourceEpisodeRef>()
        val newRefsByEpisode = mutableMapOf<Int, MutableList<MultiSourceEpisodeRef>>()

        coverages.forEach { coverage ->
            coverage.episodes.forEach { (number, episode) ->
                if (number in 1..total) {
                    val ref = MultiSourceEpisodeRef(
                        sourceId = coverage.sourceId,
                        sourceName = coverage.sourceName,
                        animeUrl = coverage.sourceAnime.url,
                        animeTitle = coverage.sourceAnime.title,
                        episodeUrl = episode.url,
                        episodeNumber = number,
                        episodeName = episode.name,
                    )
                    newRefsByEpisode.getOrPut(number) { mutableListOf() }.add(ref)

                    if (number !in newAssignments) {
                        newAssignments[number] = ref
                    }
                }
            }
        }

        // Une couverture partielle ne doit jamais effacer un mapping qui
        // fonctionnait déjà : on garde l'ancienne source principale et on
        // conserve les anciennes alternatives en secours.
        val assignments = linkedMapOf<Int, MultiSourceEpisodeRef>()
        for (number in 1..total) {
            val primary = previousAssignments[number] ?: newAssignments[number] ?: continue
            assignments[number] = primary
        }

        val alternatives = buildMap {
            for (number in 1..total) {
                val primary = assignments[number] ?: continue
                val candidates = buildList {
                    add(previousAssignments[number])
                    addAll(previousAlternatives[number].orEmpty())
                    addAll(newRefsByEpisode[number].orEmpty())
                }
                val fallbacks = candidates
                    .filterNotNull()
                    .filterNot { it.sourceId == primary.sourceId && it.episodeUrl == primary.episodeUrl }
                    .distinctBy { it.sourceId to it.episodeUrl }
                    .take(MAX_ALTERNATIVES)
                if (fallbacks.isNotEmpty()) put(number, fallbacks)
            }
        }

        mappingStore.save(workUrl, assignments)
        mappingStore.saveAlternatives(workUrl, alternatives)

        val coverageById = coverages.associateBy { it.sourceId }
        val previousSourceById = previousReport?.sources.orEmpty().associateBy { it.sourceId }
        val sourceNames = buildMap {
            assignments.values.forEach { put(it.sourceId, it.sourceName) }
            alternatives.values.flatten().forEach { put(it.sourceId, it.sourceName) }
        }
        val sourceIds = buildSet {
            addAll(coverages.map { it.sourceId })
            addAll(sourceNames.keys)
            addAll(
                previousSourceById.keys.filter { sourceId ->
                    isAllowedSourceId(sourceId) && (sourceId in sourceNames || sourceId in coverageById)
                },
            )
        }

        val sources = sourceIds.mapNotNull { sourceId ->
            val coverage = coverageById[sourceId]
            val previous = previousSourceById[sourceId]
            val sourceName = coverage?.sourceName
                ?: previous?.sourceName
                ?: sourceNames[sourceId]
                ?: return@mapNotNull null
            val covered = coverage?.episodes?.keys?.count { it in 1..total }
                ?: previous?.coveredEpisodes
                ?: 0
            PersistedSourceCompatibility(
                sourceId = sourceId,
                sourceName = sourceName,
                compatibility = if (total > 0) covered.toFloat() / total else 0f,
                coveredEpisodes = covered,
                assignedEpisodes = assignments.values.count { it.sourceId == sourceId },
            )
        }.sortedWith(
            compareByDescending<PersistedSourceCompatibility> { it.assignedEpisodes }
                .thenByDescending { it.coveredEpisodes }
                .thenBy { it.sourceName.lowercase() },
        )

        val report = MultiSourceMappingReport(
            totalEpisodes = total,
            assignedEpisodes = assignments.size,
            complete = assignments.size == total,
            sources = sources,
            version = MultiSourceMappingReport.CURRENT_VERSION,
            selectedSourceIds = selectedSourceIds?.sorted(),
            createdAt = System.currentTimeMillis(),
        )
        mappingStore.saveReport(workUrl = workUrl, report = report)

        return MultiSourceMappingResult(
            report = report,
            error = if (assignments.isEmpty()) "Aucune source compatible trouvée pour cette œuvre." else null,
        )
    }

    private companion object {
        const val MAX_ALTERNATIVES = 3
        const val MAX_UNKNOWN_TOTAL = 2_000
        const val INCOMPLETE_REPORT_TTL_MS = 15 * 60_000L
    }
}

/** What the work page shows of a mapping. */
fun MultiSourceMappingReport.summary(loading: Boolean = false) = MultiSourceMappingSummary(
    loading = loading,
    totalEpisodes = totalEpisodes,
    assignedEpisodes = assignedEpisodes,
    complete = complete,
)
