package tachiyomi.domain.track.anime.interactor

import kotlinx.coroutines.flow.Flow
import tachiyomi.core.common.util.system.LogLevel
import tachiyomi.core.common.util.system.log
import tachiyomi.domain.track.anime.model.AnimeTrack
import tachiyomi.domain.track.anime.repository.AnimeTrackRepository

class GetAnimeTracks(
    private val animetrackRepository: AnimeTrackRepository,
) {

    suspend fun awaitOne(id: Long): AnimeTrack? {
        return try {
            animetrackRepository.getTrackByAnimeId(id)
        } catch (e: Exception) {
            log(LogLevel.ERROR, e)
            null
        }
    }

    suspend fun await(animeId: Long): List<AnimeTrack> {
        return try {
            animetrackRepository.getTracksByAnimeId(animeId)
        } catch (e: Exception) {
            log(LogLevel.ERROR, e)
            emptyList()
        }
    }

    fun subscribe(animeId: Long): Flow<List<AnimeTrack>> {
        return animetrackRepository.getTracksByAnimeIdAsFlow(animeId)
    }
}
