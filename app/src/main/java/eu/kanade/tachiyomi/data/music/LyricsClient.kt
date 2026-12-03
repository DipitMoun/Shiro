package eu.kanade.tachiyomi.data.music

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Headers
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.math.abs

/** One line of lyrics; [timeMs] is set when the lyrics are synced with the song. */
data class LyricLine(val timeMs: Int?, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean) {
    /** Index of the line being sung at [positionMs], or -1 before the first one (synced only). */
    fun currentIndex(positionMs: Int): Int {
        if (!synced) return -1
        var found = -1
        for (i in lines.indices) {
            val time = lines[i].timeMs ?: continue
            if (time <= positionMs) found = i else break
        }
        return found
    }
}

/**
 * Lyrics of a song from LRCLIB (free, no key). Only the song title and artist are sent. Results,
 * including "nothing found", are kept for the process; a network failure is not kept, so the next
 * opening tries again.
 */
class LyricsClient(private val network: NetworkHelper) {

    private val json = Json { ignoreUnknownKeys = true }
    private val cache = object : LinkedHashMap<Long, Lyrics?>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Lyrics?>?) = size > CACHE_SIZE
    }

    /** True when [track] was already looked up, found or not. */
    fun known(track: MusicTrack): Boolean = synchronized(cache) { cache.containsKey(track.id) }

    fun cached(track: MusicTrack): Lyrics? = synchronized(cache) { cache[track.id] }

    /** The lyrics of [track], or null when LRCLIB has none or cannot be reached. */
    suspend fun lyricsFor(track: MusicTrack, durationMs: Int): Lyrics? {
        synchronized(cache) { if (cache.containsKey(track.id)) return cache[track.id] }
        val title = track.title.takeIf { it.isNotBlank() && it != track.slug } ?: return remember(track, null)
        val artist = track.artist?.takeIf { it.isNotBlank() }

        val attempts = buildList {
            if (artist != null) add(listOf("track_name" to title, "artist_name" to artist))
            add(listOf("track_name" to title))
        }
        for (params in attempts) {
            val results = search(params) ?: return null
            val best = pick(results, title, artist, durationMs)
            if (best != null) return remember(track, best)
        }
        return remember(track, null)
    }

    private fun remember(track: MusicTrack, lyrics: Lyrics?): Lyrics? {
        synchronized(cache) { cache[track.id] = lyrics }
        return lyrics
    }

    private suspend fun search(params: List<Pair<String, String>>): JsonArray? = withContext(Dispatchers.IO) {
        runCatching {
            val url = SEARCH_URL.toHttpUrl().newBuilder().apply {
                params.forEach { (key, value) -> addQueryParameter(key, value) }
            }.build()
            val request = GET(url.toString(), Headers.Builder().add("User-Agent", USER_AGENT).build())
            network.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                json.parseToJsonElement(response.body.string()) as? JsonArray
            }
        }.getOrNull()
    }

    /**
     * The result that is this song: the title matching, the artist too when known, synced lyrics
     * preferred. Synced lyrics are kept only when the duration is close: AnimeThemes often plays
     * the 1:30 TV size while LRCLIB has the full song, and lines out of time are worse than plain
     * text. Then the plain lyrics of the full song are shown, without timing.
     */
    private fun pick(results: JsonArray, title: String, artist: String?, durationMs: Int): Lyrics? {
        data class Candidate(val score: Double, val gap: Double?, val synced: String?, val plain: String?)

        val candidates = results.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            if (item["instrumental"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
            val synced = item["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val plain = item["plainLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            if (synced == null && plain == null) return@mapNotNull null
            val name = item["trackName"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val by = item["artistName"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val seconds = item["duration"]?.jsonPrimitive?.doubleOrNull

            val titleScore = similarity(title, name)
            if (titleScore < MIN_TITLE_SIMILARITY) return@mapNotNull null
            val artistScore = artist?.let { similarity(it, by) }
            if (artistScore != null && artistScore < MIN_ARTIST_SIMILARITY) return@mapNotNull null
            val gap = if (durationMs > 0 && seconds != null) abs(seconds * 1000 - durationMs) / 1000 else null
            Candidate(titleScore + 0.5 * (artistScore ?: 0.0), gap, synced, plain)
        }

        val timed = candidates
            .filter { it.synced != null && (it.gap == null || it.gap <= MAX_DURATION_GAP_S) }
            .maxByOrNull { it.score + 0.5 * (1 - (it.gap ?: MAX_DURATION_GAP_S) / MAX_DURATION_GAP_S) }
        if (timed != null) return parseSynced(timed.synced!!).takeIf { it.lines.isNotEmpty() }

        val best = candidates.maxByOrNull { it.score + if (it.plain != null) 0.1 else 0.0 } ?: return null
        val text = best.plain ?: best.synced!!.replace(TIME_TAG, "")
        return parsePlain(text).takeIf { it.lines.isNotEmpty() }
    }

    companion object {
        /** One client for the process, so the cache is shared by every screen. */
        val shared: LyricsClient by lazy { LyricsClient(Injekt.get<NetworkHelper>()) }

        private const val SEARCH_URL = "https://lrclib.net/api/search"
        private const val USER_AGENT = "Shiro (anime music lyrics lookup)"
        private const val CACHE_SIZE = 200
        private const val MAX_DURATION_GAP_S = 6.0
        private const val MIN_TITLE_SIMILARITY = 0.5
        private const val MIN_ARTIST_SIMILARITY = 0.5

        private val TIME_TAG = Regex("""\[(\d{1,3}):(\d{1,2}(?:[.:]\d{1,3})?)]""")

        internal fun parseSynced(text: String): Lyrics {
            val lines = text.lineSequence().flatMap { raw ->
                val tags = TIME_TAG.findAll(raw).toList()
                if (tags.isEmpty()) return@flatMap emptySequence()
                val words = raw.substring(tags.last().range.last + 1).trim()
                tags.asSequence().map { tag ->
                    val minutes = tag.groupValues[1].toInt()
                    val seconds = tag.groupValues[2].replace(':', '.').toDouble()
                    LyricLine(((minutes * 60 + seconds) * 1000).toInt(), words)
                }
            }.filter { it.text.isNotEmpty() }.sortedBy { it.timeMs }.toList()
            return Lyrics(lines, synced = true)
        }

        internal fun parsePlain(text: String): Lyrics =
            Lyrics(text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { LyricLine(null, it) }, synced = false)

        private fun tokens(text: String) =
            text.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim().split(' ').filter { it.isNotEmpty() }.toSet()

        internal fun similarity(a: String, b: String): Double {
            val ta = tokens(a)
            val tb = tokens(b)
            if (ta.isEmpty() || tb.isEmpty()) return 0.0
            if (ta == tb) return 1.0
            return ta.intersect(tb).size.toDouble() / minOf(ta.size, tb.size)
        }
    }
}
