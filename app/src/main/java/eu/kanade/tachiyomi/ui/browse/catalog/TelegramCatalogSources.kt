package eu.kanade.tachiyomi.ui.browse.catalog

import eu.kanade.tachiyomi.data.telegram.saved.TelegramSavedKind
import eu.kanade.tachiyomi.data.telegram.saved.TelegramSavedWorkStore
import eu.kanade.tachiyomi.data.telegram.source.TelegramAnimeSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** The Telegram videos saved in the library, offered next to the extensions. */
class TelegramCatalogSources(
    private val savedStore: TelegramSavedWorkStore = Injekt.get(),
) : CatalogExtraSources {

    override val excludedSourceIds: Set<Long> = setOf(TelegramAnimeSource.ID)

    override fun matches(work: CatalogWork, episode: Int, accepts: (String) -> Boolean): List<CatalogSourceMatch> {
        return savedStore.snapshot()
            .asSequence()
            .filter { it.kind == TelegramSavedKind.VIDEO && it.libraryId != null }
            .filter { accepts(it.title) }
            .filter { saved ->
                saved.files.any { file ->
                    val start = file.episode
                    start != null && episode >= start && episode <= (file.episodeEnd ?: start)
                } ||
                    saved.files.singleOrNull()?.episode == null
            }
            .mapNotNull { saved ->
                val libraryId = saved.libraryId ?: return@mapNotNull null
                val file = saved.files.firstOrNull { candidate ->
                    val start = candidate.episode
                    start != null && episode >= start && episode <= (candidate.episodeEnd ?: start)
                } ?: saved.files.singleOrNull()?.takeIf { it.episode == null }
                CatalogSourceMatch(
                    animeId = libraryId,
                    sourceName = "Telegram · ${saved.title}",
                    animeTitle = saved.title,
                    episodeName = file?.fileName ?: "Épisode $episode",
                    isTelegram = true,
                )
            }
            .toList()
    }
}
