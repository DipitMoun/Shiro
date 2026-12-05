package eu.kanade.tachiyomi.ui.library

import eu.kanade.presentation.library.LibraryPlatform
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.multisource.MultiSourceAnimeSource
import eu.kanade.tachiyomi.data.multisource.MultiSourceWorkStore
import tachiyomi.domain.entries.anime.model.Anime
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class AndroidLibraryPlatform : LibraryPlatform {
    private val animeDownloads: AnimeDownloadManager by lazy { Injekt.get() }
    private val mangaDownloads: MangaDownloadManager by lazy { Injekt.get() }

    override fun isEpisodeDownloaded(episodeName: String, scanlator: String?, animeTitle: String, sourceId: Long) =
        animeDownloads.isEpisodeDownloaded(episodeName, scanlator, animeTitle, sourceId)

    override fun isChapterDownloaded(chapterName: String, scanlator: String?, mangaTitle: String, sourceId: Long) =
        mangaDownloads.isChapterDownloaded(chapterName, scanlator, mangaTitle, sourceId)

    override fun multiSourceCatalogId(anime: Anime): String? {
        if (anime.source != MultiSourceAnimeSource.ID) return null
        return Injekt.get<MultiSourceWorkStore>().get(anime.url)?.id
    }
}
