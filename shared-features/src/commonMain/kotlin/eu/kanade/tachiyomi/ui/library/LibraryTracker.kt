package eu.kanade.tachiyomi.ui.library

import tachiyomi.domain.track.anime.model.AnimeTrack
import tachiyomi.domain.track.manga.model.MangaTrack

/** A logged in tracker, as the library filters and sorts by it. */
class LibraryTracker(
    val id: Long,
    val name: String,
    private val animeScore: ((AnimeTrack) -> Double)? = null,
    private val mangaScore: ((MangaTrack) -> Double)? = null,
) {
    fun get10PointScore(track: AnimeTrack): Double? = animeScore?.invoke(track)
    fun get10PointScore(track: MangaTrack): Double? = mangaScore?.invoke(track)
}
