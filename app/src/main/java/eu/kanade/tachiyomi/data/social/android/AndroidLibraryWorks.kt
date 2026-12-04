package eu.kanade.tachiyomi.data.social.android

import eu.kanade.tachiyomi.data.multisource.MultiSourceWorkStore
import eu.kanade.tachiyomi.data.social.WorkSourceRef
import eu.kanade.tachiyomi.data.social.WorkSourceRefs
import eu.kanade.tachiyomi.data.social.platform.LibraryWork
import eu.kanade.tachiyomi.data.social.platform.LibraryWorks
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga

/** The library from the app database, one entry per work even when it sits in several categories. */
class AndroidLibraryWorks(
    private val getLibraryAnime: GetLibraryAnime,
    private val getLibraryManga: GetLibraryManga,
    private val multiSourceWorks: MultiSourceWorkStore,
) : LibraryWorks {

    override fun anime(): Flow<List<LibraryWork>> = getLibraryAnime.subscribe().map { list ->
        list.map { it.anime }.distinctBy { it.id }.map { anime ->
            LibraryWork(
                kind = WorkSourceRef.ANIME,
                id = anime.id,
                sourceId = anime.source,
                url = anime.url,
                title = anime.title,
                thumbnailUrl = anime.thumbnailUrl,
                dateAdded = anime.dateAdded,
                catalogId = catalogIdOf(anime.url),
                sourceRef = runCatching { WorkSourceRefs.forAnime(anime) }.getOrNull(),
            )
        }
    }

    override fun manga(): Flow<List<LibraryWork>> = getLibraryManga.subscribe().map { list ->
        list.map { it.manga }.distinctBy { it.id }.map { manga ->
            LibraryWork(
                kind = WorkSourceRef.MANGA,
                id = manga.id,
                sourceId = manga.source,
                url = manga.url,
                title = manga.title,
                thumbnailUrl = manga.thumbnailUrl,
                dateAdded = manga.dateAdded,
                catalogId = catalogIdOf(manga.url),
                sourceRef = runCatching { WorkSourceRefs.forManga(manga) }.getOrNull(),
            )
        }
    }

    /** A multi-source work keeps its catalogue entry (`anilist:123`) in its address. */
    private fun catalogIdOf(url: String): String? = runCatching { multiSourceWorks.get(url)?.id }.getOrNull()
}
