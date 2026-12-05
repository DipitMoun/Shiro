package shiro.library

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dataanime.Animehistory
import dataanime.Animes
import dataanime.Episodes
import eu.kanade.tachiyomi.animesource.model.AnimeUpdateStrategy
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject
import tachiyomi.data.AnimeUpdateStrategyColumnAdapter
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.FetchTypeColumnAdapter
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.SingleConnectionDriver
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.mi.data.AnimeDatabase
import java.io.Closeable
import java.io.File
import java.util.Properties

/** An anime as the library grid shows it, one row per category it belongs to. */
data class LibraryAnime(
    val id: Long,
    val source: Long,
    val url: String,
    val title: String,
    val thumbnailUrl: String?,
    val totalCount: Long,
    val seenCount: Long,
    val category: Long,
    val dateAdded: Long,
    val lastSeen: Long,
    val latestUpload: Long,
) {
    val unseenCount: Long get() = (totalCount - seenCount).coerceAtLeast(0)
}

data class LibraryCategory(val id: Long, val name: String, val order: Long)

data class StoredAnime(val id: Long, val favorite: Boolean)

data class StoredEpisode(
    val id: Long,
    val url: String,
    val name: String,
    val number: Double,
    val seen: Boolean,
    val dateUpload: Long,
    val sourceOrder: Long,
    /** Milliseconds, despite the column name (same as Android). */
    val lastSecondSeen: Long = 0L,
    val totalSeconds: Long = 0L,
)

/**
 * The desktop anime library. Same SQLite schema as the Android app (AnimeDatabase from
 * data/src/commonMain/sqldelightanime), so a later backup import or export maps one to one.
 */
class AnimeLibrary private constructor(private val driver: SqlDriver) : Closeable {

    private val db = AnimeDatabase(
        driver = driver,
        animehistoryAdapter = Animehistory.Adapter(last_seenAdapter = DateColumnAdapter),
        animesAdapter = Animes.Adapter(
            genreAdapter = StringListColumnAdapter,
            update_strategyAdapter = AnimeUpdateStrategyColumnAdapter,
            fetch_typeAdapter = FetchTypeColumnAdapter,
            memoAdapter = MemoColumnAdapter,
        ),
        episodesAdapter = Episodes.Adapter(memoAdapter = MemoColumnAdapter),
    )

    fun observeLibrary(): Flow<List<LibraryAnime>> =
        db.animelibViewQueries.animelib().asFlow().mapToList(Dispatchers.IO).map { rows ->
            rows.map {
                LibraryAnime(
                    id = it._id,
                    source = it.source,
                    url = it.url,
                    title = it.title,
                    thumbnailUrl = it.thumbnail_url,
                    totalCount = it.totalCount,
                    seenCount = it.seenCount.toLong(),
                    category = it.category,
                    dateAdded = it.date_added,
                    lastSeen = it.lastSeen,
                    latestUpload = it.latestUpload,
                )
            }
        }

    /** User categories, without the hidden system one (id 0). */
    fun observeCategories(): Flow<List<LibraryCategory>> =
        db.categoriesQueries.getCategories().asFlow().mapToList(Dispatchers.IO).map { rows ->
            rows.filter { it.id > 0 }.map { LibraryCategory(it.id, it.name, it.order) }
        }

    fun find(source: Long, url: String): StoredAnime? =
        db.animesQueries.getAnimeByUrlAndSource(url, source).executeAsOneOrNull()?.let {
            StoredAnime(it._id, it.favorite)
        }

    fun observeEntry(source: Long, url: String): Flow<StoredAnime?> =
        db.animesQueries.getAnimeByUrlAndSource(url, source).asFlow().mapToOneOrNull(Dispatchers.IO)
            .map { row -> row?.let { StoredAnime(it._id, it.favorite) } }

    /** Stores [anime] (or refreshes its metadata) without touching its library state. */
    fun upsertAnime(source: Long, anime: SAnime): Long = db.transactionWithResult {
        val existing = db.animesQueries.getAnimeByUrlAndSource(anime.url, source).executeAsOneOrNull()
        if (existing != null) {
            db.animesQueries.update(
                source = null, url = null,
                artist = anime.artist ?: existing.artist,
                author = anime.author ?: existing.author,
                description = anime.description ?: existing.description,
                genre = anime.genre?.let { StringListColumnAdapter.encode(anime.getGenres().orEmpty()) },
                title = anime.title.ifBlank { existing.title },
                status = anime.status.toLong(),
                thumbnailUrl = anime.thumbnail_url ?: existing.thumbnail_url,
                favorite = null, lastUpdate = null, nextUpdate = null,
                initialized = anime.initialized || existing.initialized,
                viewer = null, episodeFlags = null, coverLastModified = null, dateAdded = null,
                updateStrategy = null, calculateInterval = null, version = null, isSyncing = null,
                fetchType = null, parentId = null, seasonFlags = null, seasonNumber = null,
                seasonSourceOrder = null, backgroundUrl = null, backgroundLastModified = null, memo = null,
                animeId = existing._id,
            )
            existing._id
        } else {
            db.animesQueries.insert(
                source = source,
                url = anime.url,
                artist = anime.artist,
                author = anime.author,
                description = anime.description,
                genre = anime.getGenres(),
                title = anime.title,
                status = anime.status.toLong(),
                thumbnailUrl = anime.thumbnail_url,
                favorite = false,
                lastUpdate = 0L,
                nextUpdate = 0L,
                initialized = anime.initialized,
                viewerFlags = 0L,
                episodeFlags = 0L,
                coverLastModified = 0L,
                dateAdded = 0L,
                updateStrategy = anime.update_strategy,
                calculateInterval = 0L,
                version = 0L,
                fetchType = FetchType.Episodes,
                parentId = null,
                seasonFlags = 0L,
                seasonNumber = -1.0,
                seasonSourceOrder = 0L,
                backgroundUrl = null,
                backgroundLastModified = 0L,
                memo = JsonObject(emptyMap()),
            )
            db.animesQueries.selectLastInsertedRowId().executeAsOne()
        }
    }

    fun addToLibrary(source: Long, anime: SAnime, categoryIds: List<Long> = emptyList()): Long =
        db.transactionWithResult {
            val id = upsertAnime(source, anime)
            val wasFavorite = db.animesQueries.getAnimeById(id).executeAsOne().favorite
            if (!wasFavorite) {
                db.animesQueries.update(
                    source = null, url = null, artist = null, author = null, description = null, genre = null,
                    title = null, status = null, thumbnailUrl = null, favorite = true, lastUpdate = null,
                    nextUpdate = null, initialized = null, viewer = null, episodeFlags = null,
                    coverLastModified = null, dateAdded = System.currentTimeMillis(), updateStrategy = null,
                    calculateInterval = null, version = null, isSyncing = null, fetchType = null,
                    parentId = null, seasonFlags = null, seasonNumber = null, seasonSourceOrder = null,
                    backgroundUrl = null, backgroundLastModified = null, memo = null, animeId = id,
                )
                setCategories(id, categoryIds)
            }
            id
        }

    /** Leaves the library; the row and its episodes stay, as on Android, for history. */
    fun removeFromLibrary(animeId: Long) = db.transaction {
        db.animesQueries.update(
            source = null, url = null, artist = null, author = null, description = null, genre = null,
            title = null, status = null, thumbnailUrl = null, favorite = false, lastUpdate = null,
            nextUpdate = null, initialized = null, viewer = null, episodeFlags = null,
            coverLastModified = null, dateAdded = 0L, updateStrategy = null, calculateInterval = null,
            version = null, isSyncing = null, fetchType = null, parentId = null, seasonFlags = null,
            seasonNumber = null, seasonSourceOrder = null, backgroundUrl = null,
            backgroundLastModified = null, memo = null, animeId = animeId,
        )
        db.animes_categoriesQueries.deleteAnimeCategoryByAnimeId(animeId)
    }

    fun observeEpisodes(animeId: Long): Flow<List<StoredEpisode>> =
        db.episodesQueries.getEpisodesByAnimeId(animeId).asFlow().mapToList(Dispatchers.IO).map { rows ->
            rows.sortedBy { it.source_order }.map {
                StoredEpisode(
                    it._id, it.url, it.name, it.episode_number, it.seen, it.date_upload, it.source_order,
                    it.last_second_seen, it.total_seconds,
                )
            }
        }

    /**
     * Makes the stored episodes match [episodes] (source order, newest first as sources give
     * them): new ones are inserted, known ones refreshed with their seen state kept, the rest
     * removed.
     */
    fun syncEpisodes(animeId: Long, episodes: List<SEpisode>, now: Long = System.currentTimeMillis()) =
        db.transaction {
            val stored = db.episodesQueries.getEpisodesByAnimeId(animeId).executeAsList().associateBy { it.url }
            val urls = episodes.mapTo(HashSet()) { it.url }
            episodes.forEachIndexed { index, ep ->
                val known = stored[ep.url]
                if (known == null) {
                    db.episodesQueries.insert(
                        animeId = animeId, url = ep.url, name = ep.name, scanlator = ep.scanlator,
                        seen = false, bookmark = false, lastSecondSeen = 0L, totalSeconds = 0L,
                        episodeNumber = ep.episode_number.toDouble(), sourceOrder = index.toLong(),
                        dateFetch = now, dateUpload = ep.date_upload, version = 0L,
                        summary = ep.summary, previewUrl = ep.preview_url, fillermark = ep.fillermark,
                        memo = JsonObject(emptyMap()),
                    )
                } else {
                    db.episodesQueries.update(
                        animeId = null, url = null, name = ep.name, scanlator = ep.scanlator, seen = null,
                        bookmark = null, lastSecondSeen = null, totalSeconds = null,
                        episodeNumber = ep.episode_number.toDouble(), sourceOrder = index.toLong(),
                        dateFetch = null, dateUpload = ep.date_upload, version = null, isSyncing = null,
                        summary = ep.summary, previewUrl = ep.preview_url, fillermark = null, memo = null,
                        episodeId = known._id,
                    )
                }
            }
            val gone = stored.values.filter { it.url !in urls }.map { it._id }
            if (gone.isNotEmpty()) db.episodesQueries.removeEpisodesWithIds(gone)
        }

    fun setSeen(episodeIds: Collection<Long>, seen: Boolean) = db.transaction {
        episodeIds.forEach { id ->
            db.episodesQueries.update(
                animeId = null, url = null, name = null, scanlator = null, seen = seen, bookmark = null,
                lastSecondSeen = null, totalSeconds = null, episodeNumber = null, sourceOrder = null,
                dateFetch = null, dateUpload = null, version = null, isSyncing = null, summary = null,
                previewUrl = null, fillermark = null, memo = null, episodeId = id,
            )
        }
    }

    /** An episode was started: it counts as seen and dates the anime for the "recent" row. */
    fun markWatched(episodeId: Long, at: Long = System.currentTimeMillis()) = db.transaction {
        setSeen(listOf(episodeId), true)
        db.animehistoryQueries.upsert(episodeId, java.util.Date(at))
    }

    /** An episode was opened in the built-in player: dates the anime for the "recent" row. */
    fun recordHistory(episodeId: Long, at: Long = System.currentTimeMillis()) {
        db.animehistoryQueries.upsert(episodeId, java.util.Date(at))
    }

    /**
     * Where the player is, in milliseconds like Android. Past [threshold] of the duration
     * (Android's default progress preference) the episode counts as seen.
     */
    fun saveProgress(episodeId: Long, positionMs: Long, durationMs: Long, threshold: Float = 0.85f) {
        if (durationMs <= 0L) return
        val done = positionMs >= durationMs * threshold
        db.episodesQueries.update(
            animeId = null, url = null, name = null, scanlator = null, seen = if (done) true else null,
            bookmark = null, lastSecondSeen = positionMs, totalSeconds = durationMs, episodeNumber = null,
            sourceOrder = null, dateFetch = null, dateUpload = null, version = null, isSyncing = null,
            summary = null, previewUrl = null, fillermark = null, memo = null, episodeId = episodeId,
        )
    }

    fun createCategory(name: String): Long = db.transactionWithResult {
        val next = (db.categoriesQueries.getCategories().executeAsList().maxOfOrNull { it.order } ?: 0L) + 1
        db.categoriesQueries.insert(name = name, order = next, flags = 0L, parentId = null)
        db.categoriesQueries.selectLastInsertedRowId().executeAsOne()
    }

    fun renameCategory(id: Long, name: String) {
        db.categoriesQueries.update(name = name, order = null, flags = null, hidden = null, parentId = null, categoryId = id)
    }

    fun deleteCategory(id: Long) {
        db.categoriesQueries.delete(id)
    }

    fun categoriesOf(animeId: Long): List<Long> =
        db.categoriesQueries.getCategoriesByAnimeId(animeId).executeAsList().map { it.id }

    fun setCategories(animeId: Long, categoryIds: List<Long>) = db.transaction {
        db.animes_categoriesQueries.deleteAnimeCategoryByAnimeId(animeId)
        categoryIds.filter { it > 0 }.distinct().forEach { db.animes_categoriesQueries.insert(animeId, it) }
    }

    override fun close() = driver.close()

    companion object {
        fun open(file: File): AnimeLibrary {
            file.parentFile?.mkdirs()
            return AnimeLibrary(createDriver("jdbc:sqlite:${file.absolutePath}"))
        }

        fun inMemory(): AnimeLibrary = AnimeLibrary(createDriver(JdbcSqliteDriver.IN_MEMORY))

        /** On a driver whose schema is already in place (the shared DesktopAnimeDatabase): one connection per file. */
        fun on(driver: SqlDriver): AnimeLibrary = AnimeLibrary(driver)

        private fun createDriver(url: String): SqlDriver {
            val driver = SingleConnectionDriver(url, Properties().apply { put("foreign_keys", "true") })
            val current = driver.executeQuery(null, "PRAGMA user_version", { cursor ->
                QueryResult.Value(if (cursor.next().value) cursor.getLong(0) ?: 0L else 0L)
            }, 0).value
            val target = AnimeDatabase.Schema.version
            if (current == 0L) {
                AnimeDatabase.Schema.create(driver)
                driver.execute(null, "PRAGMA user_version = $target", 0)
            } else if (current < target) {
                AnimeDatabase.Schema.migrate(driver, current, target)
                driver.execute(null, "PRAGMA user_version = $target", 0)
            }
            return driver
        }
    }
}
