package eu.kanade.tachiyomi.ui.social

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.items.episode.interactor.GetEpisodesByAnimeId
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** How far the user has watched or read a work: the highest episode or chapter seen. Null when none, or the work is not in the library. */
internal object SeenProgress {

    suspend fun load(context: SocialChatContext): Double? = withContext(Dispatchers.IO) {
        runCatching {
            when {
                context.animeId <= 0L -> null
                context.medium == SocialChatMedium.MANGA ->
                    Injekt.get<GetChaptersByMangaId>().await(context.animeId)
                        .filter { it.read }
                        .maxOfOrNull { it.chapterNumber }
                else ->
                    Injekt.get<GetEpisodesByAnimeId>().await(context.animeId)
                        .filter { it.seen }
                        .maxOfOrNull { it.episodeNumber }
            }?.takeIf { it > 0.0 }
        }.getOrNull()
    }
}
