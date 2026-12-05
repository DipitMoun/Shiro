package eu.kanade.presentation.library

import tachiyomi.domain.entries.anime.model.Anime

/** What the library screen needs from services each app provides (downloads, multi-source). */
interface LibraryPlatform {
    fun isEpisodeDownloaded(episodeName: String, scanlator: String?, animeTitle: String, sourceId: Long): Boolean

    fun isChapterDownloaded(chapterName: String, scanlator: String?, mangaTitle: String, sourceId: Long): Boolean

    /** Catalogue id ("anilist:…", "mal:…") of a multi-source work, null for any other anime. */
    fun multiSourceCatalogId(anime: Anime): String?
}
