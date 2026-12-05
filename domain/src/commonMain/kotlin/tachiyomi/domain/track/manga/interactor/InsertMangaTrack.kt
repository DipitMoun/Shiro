package tachiyomi.domain.track.manga.interactor

import tachiyomi.core.common.util.system.LogLevel
import tachiyomi.core.common.util.system.log
import tachiyomi.domain.track.manga.model.MangaTrack
import tachiyomi.domain.track.manga.repository.MangaTrackRepository

class InsertMangaTrack(
    private val trackRepository: MangaTrackRepository,
) {

    suspend fun await(track: MangaTrack) {
        try {
            trackRepository.insertManga(track)
        } catch (e: Exception) {
            log(LogLevel.ERROR, e)
        }
    }

    suspend fun awaitAll(tracks: List<MangaTrack>) {
        try {
            trackRepository.insertAllManga(tracks)
        } catch (e: Exception) {
            log(LogLevel.ERROR, e)
        }
    }
}
