package eu.kanade.tachiyomi.data.social.story

import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.POST
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/** A theme the user can pick for a story. */
data class ThemeOption(
    val themeId: Long,
    /** "OP1", "ED2"… */
    val slug: String,
    val songTitle: String?,
    val artist: String?,
)

/** An anime of the AnimeThemes catalogue, as the search shows it. */
data class ThemeAnime(
    val anilistId: Long,
    val title: String,
    val year: Int?,
    val coverUrl: String?,
    val themeCount: Int,
)

/** A theme ready to be played: where to stream it from. Never stored, never copied. */
data class ResolvedTheme(val streamUrl: String, val isAudioOnly: Boolean)

/** An anime with all its themes, as the music sheet of the anime page needs them. */
data class ThemeBundle(
    val title: String?,
    val coverUrl: String?,
    val themes: List<ParsedTheme>,
)

/** What AnimeThemes says about one theme. */
data class ThemeDetails(
    val slug: String?,
    val songTitle: String?,
    val artist: String?,
    val stream: ResolvedTheme?,
    /** The video of the opening or ending itself (webm), for a story that shows the extract. */
    val videoUrl: String? = null,
)

/** A video file of a theme: [height] is null when AnimeThemes does not say. */
data class ThemeVideo(val link: String, val height: Int?, val noCredits: Boolean)

/** One theme as AnimeThemes returns it, before it is turned into an option or a playable theme. */
data class ParsedTheme(
    val id: Long,
    val slug: String,
    val songTitle: String?,
    val artist: String?,
    val audioLink: String?,
    /** Video files, the lightest first. */
    val videos: List<ThemeVideo> = emptyList(),
    /** "OP", "ED" or "IN" (insert song). */
    val type: String = slug.take(2).uppercase(),
) {
    /** The file played first: the lightest. */
    val videoLink: String? get() = videos.firstOrNull()?.link

    fun toOption() = ThemeOption(id, slug, songTitle, artist)

    fun toDetails() = ThemeDetails(
        slug = slug,
        songTitle = songTitle,
        artist = artist,
        // Audio only when there is a file for it: lighter, and nothing to look at in a story.
        stream = audioLink?.let { ResolvedTheme(it, isAudioOnly = true) }
            ?: videoLink?.let { ResolvedTheme(it, isAudioOnly = false) },
        videoUrl = videoLink,
    )
}

/** The GraphQL request and the reading of its answer, apart from the network so they can be tested. */
object AnimeThemesGraphQl {

    /** Openings and endings of the anime that AnimeThemes links to this AniList id. */
    fun query(anilistId: Long): String = """
        {
          findAnimeByExternalSite(site: ANILIST, id: [$anilistId]) {
            animethemes {
              id
              slug
              type
              sequence
              song {
                title { romaji native }
                performances { artist { ... on Artist { name { main } } } }
              }
              animethemeentries {
                videos { nodes { link resolution nc audio { link } } }
              }
            }
          }
        }
    """.trimIndent()

    /** Same as [query], with the title and the artwork of the anime (music sheet of the anime page). */
    fun bundleQuery(anilistId: Long): String = """
        {
          findAnimeByExternalSite(site: ANILIST, id: [$anilistId]) {
            title { romaji english }
            images { nodes { link facet } }
            animethemes {
              id
              slug
              type
              sequence
              song {
                title { romaji native }
                performances { artist { ... on Artist { name { main } } } }
              }
              animethemeentries {
                videos { nodes { link resolution nc audio { link } } }
              }
            }
          }
        }
    """.trimIndent()

    /** Search in the whole catalogue; the text goes as a variable, never inside the query. */
    const val SEARCH_QUERY = """
        query(${'$'}s: String) {
          animePagination(search: ${'$'}s, first: 30) {
            data {
              title { romaji english }
              year
              resources(site: ANILIST) { nodes { externalId } }
              images { nodes { link facet } }
              animethemes { id }
            }
          }
        }
    """

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The anime in a search answer. Only the ones with an AniList id are kept: that is how a theme is played. */
    fun parseSearch(raw: String): List<ThemeAnime>? {
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val data = ((root["data"] as? JsonObject)?.get("animePagination") as? JsonObject)?.get("data") as? JsonArray ?: return null
        return data.mapNotNull { element ->
            val anime = element.asObject() ?: return@mapNotNull null
            val anilistId = ((anime["resources"].asObject()?.get("nodes") as? JsonArray).orEmpty())
                .firstNotNullOfOrNull { it.asObject()?.get("externalId").asLong() }
                ?: return@mapNotNull null
            val title = anime["title"].asObject()
            val name = title?.get("english").asString() ?: title?.get("romaji").asString() ?: return@mapNotNull null
            val images = ((anime["images"].asObject()?.get("nodes") as? JsonArray).orEmpty()).mapNotNull { it.asObject() }
            val cover = images.firstOrNull { it["facet"].asString() == "LARGE_COVER" }?.get("link").asString()
                ?: images.firstNotNullOfOrNull { it["link"].asString() }
            ThemeAnime(
                anilistId = anilistId,
                title = name,
                year = anime["year"].asLong()?.toInt(),
                coverUrl = cover?.takeIf(::isHttp),
                themeCount = (anime["animethemes"] as? JsonArray)?.size ?: 0,
            )
        }.filter { it.themeCount > 0 }.distinctBy { it.anilistId }
    }

    /**
     * The themes in an answer. Null when the answer is not usable (errors, no data); an empty list
     * when AnimeThemes answered but does not know the anime.
     */
    fun parse(raw: String): List<ParsedTheme>? = parseBundle(raw)?.themes

    /** The anime of an answer with its themes; null when the answer is not usable. */
    fun parseBundle(raw: String): ThemeBundle? {
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val animes = (root["data"] as? JsonObject)?.get("findAnimeByExternalSite") as? JsonArray ?: return null
        val anime = animes.firstOrNull().asObject()
        val title = anime?.get("title").asObject()
        val images = ((anime?.get("images").asObject()?.get("nodes") as? JsonArray).orEmpty()).mapNotNull { it.asObject() }
        val cover = images.firstOrNull { it["facet"].asString() == "LARGE_COVER" }?.get("link").asString()
            ?: images.firstNotNullOfOrNull { it["link"].asString() }
        val themes = anime?.get("animethemes") as? JsonArray ?: return ThemeBundle(null, null, emptyList())
        return ThemeBundle(
            title = title?.get("english").asString() ?: title?.get("romaji").asString(),
            coverUrl = cover?.takeIf(::isHttp),
            themes = parseThemes(themes),
        )
    }

    private fun parseThemes(themes: JsonArray): List<ParsedTheme> {
        return themes.mapNotNull { element ->
            val theme = element.asObject() ?: return@mapNotNull null
            val id = theme["id"].asLong() ?: return@mapNotNull null
            val song = theme["song"].asObject()
            val title = song?.get("title").asObject()
            val videos = (theme["animethemeentries"] as? JsonArray).orEmpty()
                .flatMap { entry -> ((entry.asObject()?.get("videos").asObject()?.get("nodes")) as? JsonArray).orEmpty() }
                .mapNotNull { it.asObject() }
            ParsedTheme(
                id = id,
                slug = theme["slug"].asString() ?: theme["type"].asString().orEmpty(),
                songTitle = title?.get("romaji").asString() ?: title?.get("native").asString(),
                artist = ((song?.get("performances") as? JsonArray).orEmpty()
                    .firstNotNullOfOrNull { it.asObject()?.get("artist").asObject()?.get("name").asObject()?.get("main").asString() }),
                audioLink = videos.firstNotNullOfOrNull { it["audio"].asObject()?.get("link").asString()?.takeIf(::isHttp) },
                videos = videoOptions(videos),
            )
        }
    }

    /**
     * The video files of a theme, the lightest first: a clip starts at once on a weak network, and
     * the player lets the user go up to a sharper version. At equal height the version without
     * credits comes first. A height AnimeThemes does not give is taken as full HD (the usual case).
     */
    private fun videoOptions(videos: List<JsonObject>): List<ThemeVideo> = videos
        .mapNotNull { node ->
            val link = node["link"].asString()?.takeIf(::isHttp) ?: return@mapNotNull null
            val clean = link.contains("-NC") || node["nc"].asString() == "true"
            ThemeVideo(link, node["resolution"].asLong()?.toInt(), clean)
        }
        .distinctBy { it.link }
        .sortedWith(compareBy<ThemeVideo> { it.height ?: 1080 }.thenByDescending { it.noCredits })

    private fun isHttp(url: String) = url.startsWith("https://") || url.startsWith("http://")

    private fun JsonElement?.asObject(): JsonObject? = this as? JsonObject
    private fun JsonElement?.asString(): String? = runCatching { this?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
    private fun JsonElement?.asLong(): Long? = runCatching { this?.jsonPrimitive?.longOrNull }.getOrNull()
}

/**
 * AnimeThemes (https://animethemes.moe), read only, through its GraphQL API: the JSON API is
 * deprecated and answers 503. The app asks it for the themes of an anime when a story is made, and
 * again for the stream when a story is played: nothing of it is downloaded, stored or re-hosted.
 * Any failure ends in null (the viewer then falls back to other sources for the card).
 */
class AnimeThemesClient(private val network: NetworkHelper) {

    /** Openings and endings of an anime, found through its AniList id. Null when the lookup fails. */
    suspend fun themesFor(anilistId: Long): List<ThemeOption>? =
        fetchThemes(anilistId)?.map { it.toOption() }

    /**
     * Title, artist and stream of a theme, the stream preferring the audio-only file. Null when
     * AnimeThemes does not answer or does not have the theme: the caller then falls back to other
     * sources for the card.
     */
    suspend fun fetchTheme(anilistId: Long, themeId: Long): ThemeDetails? =
        fetchThemes(anilistId)?.firstOrNull { it.id == themeId }?.toDetails()

    /** Title, artwork and every theme of an anime. Null when the lookup fails. */
    suspend fun bundleFor(anilistId: Long): ThemeBundle? = withContext(Dispatchers.IO) {
        runCatching {
            val body = buildJsonObject { put("query", AnimeThemesGraphQl.bundleQuery(anilistId)) }.toString()
            val request = POST(
                GRAPHQL_URL,
                Headers.Builder().add("Accept", "application/json").build(),
                body.toRequestBody("application/json".toMediaType()),
            )
            network.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                AnimeThemesGraphQl.parseBundle(response.body.string())
            }
        }.getOrNull()
    }

    /** Anime of the whole AnimeThemes catalogue matching [text]. Null when the search fails. */
    suspend fun searchAnime(text: String): List<ThemeAnime>? = withContext(Dispatchers.IO) {
        runCatching {
            val body = buildJsonObject {
                put("query", AnimeThemesGraphQl.SEARCH_QUERY)
                put("variables", buildJsonObject { put("s", text) })
            }.toString()
            val request = POST(
                GRAPHQL_URL,
                Headers.Builder().add("Accept", "application/json").build(),
                body.toRequestBody("application/json".toMediaType()),
            )
            network.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                AnimeThemesGraphQl.parseSearch(response.body.string())
            }
        }.getOrNull()
    }

    private suspend fun fetchThemes(anilistId: Long): List<ParsedTheme>? = withContext(Dispatchers.IO) {
        runCatching {
            val body = buildJsonObject { put("query", AnimeThemesGraphQl.query(anilistId)) }.toString()
            val request = POST(
                GRAPHQL_URL,
                Headers.Builder().add("Accept", "application/json").build(),
                body.toRequestBody("application/json".toMediaType()),
            )
            network.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                AnimeThemesGraphQl.parse(response.body.string())
            }
        }.getOrNull()
    }

    private companion object {
        const val GRAPHQL_URL = "https://graphql.animethemes.moe/"
    }
}
