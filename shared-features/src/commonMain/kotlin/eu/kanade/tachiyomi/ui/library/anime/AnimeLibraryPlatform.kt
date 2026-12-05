package eu.kanade.tachiyomi.ui.library.anime

import eu.kanade.tachiyomi.ui.library.LibraryTracker
import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.model.Episode

/** Services of the app the anime library works with: downloads, covers, seen status, trackers. */
interface AnimeLibraryPlatform {
    val downloadChanges: Flow<Unit>
    fun getDownloadCount(anime: Anime): Int
    fun isQueuedOrDownloaded(anime: Anime, episode: Episode): Boolean
    fun downloadEpisodes(anime: Anime, episodes: List<Episode>)
    fun deleteDownloads(anime: Anime)

    /** Next episode to watch, with the anime's episode filters applied. */
    fun getNextUnseen(anime: Anime, episodes: List<Episode>): Episode?
    suspend fun setSeenStatus(anime: Anime, seen: Boolean)

    /** Takes the anime out of the library, with its cached cover and background. */
    suspend fun removeFromLibrary(animes: List<Anime>)

    fun loggedInTrackers(): List<LibraryTracker>
    fun loggedInTrackersFlow(): Flow<List<LibraryTracker>>
}
