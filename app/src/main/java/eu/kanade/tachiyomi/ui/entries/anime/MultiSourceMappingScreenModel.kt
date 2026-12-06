package eu.kanade.tachiyomi.ui.entries.anime

import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.data.multisource.MultiSourceAnimeMapper
import eu.kanade.tachiyomi.data.multisource.MultiSourceCompatibility
import eu.kanade.tachiyomi.data.multisource.MultiSourceMappingReport
import eu.kanade.tachiyomi.data.multisource.MultiSourceMappingState
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MultiSourceMappingScreenModel(
    private val workUrl: String,
) : ScreenModel {
    private val extensionManager: AnimeExtensionManager = Injekt.get()
    private val mapper = MultiSourceAnimeMapper()

    private val _state = MutableStateFlow(MultiSourceMappingState())
    val state: StateFlow<MultiSourceMappingState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var loaded = false

    fun load(force: Boolean = false) {
        if (loadJob?.isActive == true) return
        if (!force && loaded) return

        if (!force) {
            mapper.cached(workUrl)?.let { report ->
                loaded = true
                _state.value = report.toState(extensionManager.installedExtensionsFlow.value, error = null)
                return
            }
        }

        _state.value = _state.value.copy(loading = true, error = null)
        loadJob = screenModelScope.launch {
            val extensions = extensionManager.installedExtensionsFlow.value
            val installedSourceIds = extensions.flatMap { extension -> extension.sources.map { it.id } }.toSet()
            val result = mapper.map(workUrl, installedSourceIds)
            val report = result.report
            if (report == null) {
                _state.value = MultiSourceMappingState(loading = false, totalEpisodes = 0, error = result.error)
                return@launch
            }
            loaded = true
            _state.value = report.toState(extensions, result.error)
        }
    }

    fun retry() {
        loaded = false
        load(force = true)
    }

    private fun MultiSourceMappingReport.toState(
        extensions: List<AnimeExtension.Installed>,
        error: String?,
    ) = MultiSourceMappingState(
        loading = false,
        totalEpisodes = totalEpisodes,
        assignedEpisodes = assignedEpisodes,
        complete = complete,
        sources = sources.map { persisted ->
            MultiSourceCompatibility(
                sourceId = persisted.sourceId,
                sourceName = persisted.sourceName,
                extension = extensions.firstOrNull { extension ->
                    extension.sources.any { it.id == persisted.sourceId }
                },
                compatibility = persisted.compatibility,
                coveredEpisodes = persisted.coveredEpisodes,
                assignedEpisodes = persisted.assignedEpisodes,
            )
        },
        error = error,
    )
}
