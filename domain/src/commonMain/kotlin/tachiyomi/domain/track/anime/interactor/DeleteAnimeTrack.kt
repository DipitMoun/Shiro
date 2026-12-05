package tachiyomi.domain.track.anime.interactor

import tachiyomi.core.common.util.system.LogLevel
import tachiyomi.core.common.util.system.log
import tachiyomi.domain.track.anime.repository.AnimeTrackRepository

class DeleteAnimeTrack(
    private val trackRepository: AnimeTrackRepository,
) {

    suspend fun await(animeId: Long, trackerId: Long) {
        try {
            trackRepository.delete(animeId, trackerId)
        } catch (e: Exception) {
            log(LogLevel.ERROR, e)
        }
    }
}
