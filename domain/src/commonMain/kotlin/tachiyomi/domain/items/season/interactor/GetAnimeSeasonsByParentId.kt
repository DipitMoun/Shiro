package tachiyomi.domain.items.season.interactor

import aniyomi.domain.anime.SeasonAnime
import tachiyomi.core.common.util.system.LogLevel
import tachiyomi.core.common.util.system.log
import tachiyomi.domain.entries.anime.repository.AnimeRepository

class GetAnimeSeasonsByParentId(
    private val animeRepository: AnimeRepository,
) {
    suspend fun await(animeId: Long): List<SeasonAnime> {
        return try {
            animeRepository.getAnimeSeasonsById(animeId)
        } catch (e: Exception) {
            log(LogLevel.ERROR, e)
            emptyList()
        }
    }
}
