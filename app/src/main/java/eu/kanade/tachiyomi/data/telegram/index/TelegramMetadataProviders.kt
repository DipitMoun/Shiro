package eu.kanade.tachiyomi.data.telegram.index

import eu.kanade.tachiyomi.data.telegram.TelegramLog
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/** Fournisseurs de fiches. Tous gratuits et sans compte ni clé. */
enum class TelegramMetadataProvider(val label: String) {
    ANILIST("AniList"),
    KITSU("Kitsu"),
    TVMAZE("TVmaze"),
    WIKIPEDIA("Wikipédia"),
    MANGADEX("MangaDex"),
}

/** Une fiche proposée par un fournisseur secondaire, avant évaluation de la ressemblance. */
internal data class ProviderCandidate(
    val provider: TelegramMetadataProvider,
    val id: String,
    val title: String,
    /** Tous les titres connus de la fiche (titre principal, traductions, abréviations). */
    val names: List<String>,
    val coverUrl: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val year: Int? = null,
    val episodes: Int? = null,
    val status: String? = null,
    /** Fiche AniList correspondante, quand le fournisseur la connaît (MangaDex). */
    val anilistId: Int? = null,
)

/**
 * Fournisseurs de reconnaissance de second rang, interrogés quand AniList ne
 * trouve rien : Kitsu (animés et mangas), TVmaze (séries TV) et Wikipédia
 * (dernier recours). Chaque appel lève une exception en cas d'erreur réseau
 * ou HTTP, pour que l'appelant distingue « rien trouvé » de « service injoignable ».
 */
internal class TelegramMetadataProviders(private val network: NetworkHelper) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    // Appels simultanés possibles (reconnaissance en parallèle) : l'écart minimal entre deux appels
    // à un même service est tenu par un verrou par service.
    private val lastCallAt = java.util.concurrent.ConcurrentHashMap<TelegramMetadataProvider, Long>()
    private val blockedUntil = java.util.concurrent.ConcurrentHashMap<TelegramMetadataProvider, Long>()
    private val gates = TelegramMetadataProvider.entries.associateWith { kotlinx.coroutines.sync.Mutex() }

    suspend fun kitsu(query: String, kind: TelegramMediaKind): List<ProviderCandidate> {
        val type = if (kind == TelegramMediaKind.VIDEO) "anime" else "manga"
        val url = "https://kitsu.io/api/edge/$type".toHttpUrl().newBuilder()
            .addQueryParameter("filter[text]", query)
            .addQueryParameter("page[limit]", "5")
            .build()
        val body = get(TelegramMetadataProvider.KITSU, url, accept = "application/vnd.api+json")
        return json.decodeFromString<KitsuResponse>(body).data.mapNotNull { item ->
            val attrs = item.attributes ?: return@mapNotNull null
            val title = attrs.canonicalTitle?.takeIf { it.isNotBlank() }
                ?: attrs.titles.values.firstNotNullOfOrNull { it?.takeIf(String::isNotBlank) }
                ?: return@mapNotNull null
            ProviderCandidate(
                provider = TelegramMetadataProvider.KITSU,
                id = item.id,
                title = attrs.titles["en"]?.takeIf { it.isNotBlank() } ?: title,
                names = buildList {
                    add(title)
                    attrs.titles.values.forEach { name -> if (!name.isNullOrBlank()) add(name) }
                    attrs.abbreviatedTitles.orEmpty().forEach { name -> if (name.isNotBlank()) add(name) }
                },
                coverUrl = attrs.posterImage?.large ?: attrs.posterImage?.original,
                description = attrs.synopsis?.takeIf { it.isNotBlank() },
                year = attrs.startDate?.take(4)?.toIntOrNull(),
                episodes = attrs.episodeCount ?: attrs.chapterCount,
                status = when (attrs.status) {
                    "finished" -> "FINISHED"
                    "current" -> "RELEASING"
                    "upcoming", "unreleased", "tba" -> "NOT_YET_RELEASED"
                    else -> null
                },
            )
        }
    }

    /**
     * MangaDex connaît les titres dans chaque langue (« Le Sens de l'épée absolu ») et renvoie
     * souvent vers la fiche AniList : seules ces fiches-là sont gardées.
     */
    suspend fun mangadex(query: String): List<ProviderCandidate> {
        val url = "https://api.mangadex.org/manga".toHttpUrl().newBuilder()
            .addQueryParameter("title", query)
            .addQueryParameter("limit", "5")
            .addQueryParameter("order[relevance]", "desc")
            .apply { listOf("safe", "suggestive", "erotica", "pornographic").forEach { addQueryParameter("contentRating[]", it) } }
            .build()
        val body = get(TelegramMetadataProvider.MANGADEX, url)
        return json.decodeFromString<MangaDexResponse>(body).data.mapNotNull { item ->
            val attrs = item.attributes ?: return@mapNotNull null
            val anilistId = attrs.links?.get("al")?.toIntOrNull() ?: return@mapNotNull null
            val names = buildList {
                attrs.title.values.forEach { if (it.isNotBlank()) add(it) }
                attrs.altTitles.forEach { alt -> alt.values.forEach { if (it.isNotBlank()) add(it) } }
            }.distinct()
            val title = attrs.title["en"]?.takeIf { it.isNotBlank() } ?: names.firstOrNull() ?: return@mapNotNull null
            ProviderCandidate(
                provider = TelegramMetadataProvider.MANGADEX,
                id = item.id,
                title = title,
                names = names,
                year = attrs.year,
                anilistId = anilistId,
            )
        }
    }

    suspend fun tvmaze(query: String): List<ProviderCandidate> {
        val url = "https://api.tvmaze.com/search/shows".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()
        val body = get(TelegramMetadataProvider.TVMAZE, url)
        return json.decodeFromString<List<TvmazeHit>>(body).take(5).map { hit ->
            val show = hit.show
            ProviderCandidate(
                provider = TelegramMetadataProvider.TVMAZE,
                id = show.id.toString(),
                title = show.name,
                names = listOf(show.name),
                coverUrl = show.image?.original ?: show.image?.medium,
                description = show.summary?.let(::stripHtml)?.takeIf { it.isNotBlank() },
                genres = show.genres,
                year = show.premiered?.take(4)?.toIntOrNull(),
                status = when (show.status) {
                    "Ended" -> "FINISHED"
                    "Running" -> "RELEASING"
                    "In Development" -> "NOT_YET_RELEASED"
                    else -> null
                },
            )
        }
    }

    /**
     * Dernier recours : on ne garde qu'une page dont la description courte
     * annonce bien une série, un film ou une bande dessinée du bon type.
     */
    suspend fun wikipedia(
        query: String,
        kind: TelegramMediaKind,
        /** Titre de page qui pourrait être accepté : les autres ne valent pas un appel de plus. */
        plausible: (String) -> Boolean = { true },
    ): List<ProviderCandidate> {
        val search = "https://en.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("list", "search")
            .addQueryParameter("srsearch", query)
            .addQueryParameter("srlimit", "3")
            .addQueryParameter("format", "json")
            .build()
        val titles = json.decodeFromString<WikiSearchResponse>(
            get(TelegramMetadataProvider.WIKIPEDIA, search),
        ).query?.search.orEmpty().map { it.title }

        val keywords = if (kind == TelegramMediaKind.VIDEO) VIDEO_KEYWORDS else DOCUMENT_KEYWORDS
        return titles.filter { plausible(it.replace(PARENTHETICAL, "").trim()) }.mapNotNull { pageTitle ->
            val url = "https://en.wikipedia.org/api/rest_v1/page/summary/".toHttpUrl().newBuilder()
                .addPathSegment(pageTitle.replace(' ', '_'))
                .build()
            val page = runCatching {
                json.decodeFromString<WikiSummary>(get(TelegramMetadataProvider.WIKIPEDIA, url))
            }.getOrNull() ?: return@mapNotNull null
            val description = page.description.orEmpty()
            if (page.type != "standard" || keywords.none { description.contains(it, ignoreCase = true) }) {
                return@mapNotNull null
            }
            val bare = page.title.replace(PARENTHETICAL, "").trim()
            ProviderCandidate(
                provider = TelegramMetadataProvider.WIKIPEDIA,
                id = page.title,
                title = bare,
                names = listOf(bare),
                coverUrl = page.thumbnail?.source,
                description = page.extract?.takeIf { it.isNotBlank() },
            )
        }
    }

    private suspend fun get(
        provider: TelegramMetadataProvider,
        url: HttpUrl,
        accept: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val blocked = blockedUntil[provider] ?: 0L
        if (System.currentTimeMillis() < blocked) {
            throw IllegalStateException(
                "${provider.label} suspendu après un 429 (encore ${(blocked - System.currentTimeMillis()) / 1000} s)",
            )
        }
        gates.getValue(provider).withLock {
            val wait = MIN_INTERVAL_MS.getValue(provider) -
                (System.currentTimeMillis() - (lastCallAt[provider] ?: 0L))
            if (wait > 0) delay(wait)
            lastCallAt[provider] = System.currentTimeMillis()
        }
        val request = Request.Builder().url(url).apply {
            if (accept != null) header("Accept", accept)
            // Wikipédia exige un User-Agent qui décrit l'application, sans donnée personnelle.
            if (provider == TelegramMetadataProvider.WIKIPEDIA || provider == TelegramMetadataProvider.MANGADEX) {
                header("User-Agent", "ShiroApp/0.22 (media library metadata lookup)")
            }
        }.build()
        val start = System.nanoTime()
        try {
            network.client.newCall(request).execute().use { response ->
                val ms = (System.nanoTime() - start) / 1_000_000
                if (response.code == 429) {
                    val pause = (response.header("Retry-After")?.toLongOrNull() ?: 60L).coerceIn(30L, 900L)
                    blockedUntil[provider] = System.currentTimeMillis() + pause * 1000L
                    TelegramLog.w("provider", "${provider.name} 429 → fournisseur suspendu ${pause} s")
                }
                if (!response.isSuccessful) {
                    TelegramLog.w(
                        "provider",
                        "${provider.name} HTTP ${response.code} en $ms ms url=${url.encodedPath}?${url.encodedQuery.orEmpty().take(120)}",
                    )
                    throw IllegalStateException("${provider.label} HTTP ${response.code}")
                }
                val body = response.body.string()
                TelegramLog.d(
                    "provider",
                    "${provider.name} HTTP ${response.code} en $ms ms taille=${body.length} o url=${url.encodedPath}?${url.encodedQuery.orEmpty().take(120)}",
                )
                body
            }
        } catch (e: java.io.IOException) {
            TelegramLog.w("provider", "${provider.name} erreur réseau après ${(System.nanoTime() - start) / 1_000_000} ms: ${e::class.java.simpleName}: ${e.message}")
            throw e
        }
    }

    private fun stripHtml(value: String): String =
        value.replace(Regex("""(?i)<br\s*/?>"""), "\n")
            .replace(Regex("""<[^>]+>"""), "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .trim()

    @Serializable
    private data class KitsuResponse(val data: List<KitsuItem> = emptyList())

    @Serializable
    private data class KitsuItem(val id: String, val attributes: KitsuAttributes? = null)

    @Serializable
    private data class KitsuAttributes(
        val canonicalTitle: String? = null,
        val titles: Map<String, String?> = emptyMap(),
        val abbreviatedTitles: List<String>? = null,
        val synopsis: String? = null,
        val startDate: String? = null,
        val status: String? = null,
        val episodeCount: Int? = null,
        val chapterCount: Int? = null,
        val posterImage: KitsuPoster? = null,
    )

    @Serializable
    private data class KitsuPoster(val large: String? = null, val original: String? = null)

    @Serializable
    private data class TvmazeHit(val show: TvmazeShow)

    @Serializable
    private data class TvmazeShow(
        val id: Int,
        val name: String,
        val genres: List<String> = emptyList(),
        val premiered: String? = null,
        val status: String? = null,
        val summary: String? = null,
        val image: TvmazeImage? = null,
    )

    @Serializable
    private data class TvmazeImage(val medium: String? = null, val original: String? = null)

    @Serializable
    private data class WikiSearchResponse(val query: WikiQuery? = null)

    @Serializable
    private data class WikiQuery(val search: List<WikiHit> = emptyList())

    @Serializable
    private data class WikiHit(val title: String)

    @Serializable
    private data class WikiSummary(
        val type: String? = null,
        val title: String,
        val description: String? = null,
        val extract: String? = null,
        val thumbnail: WikiThumbnail? = null,
    )

    @Serializable
    private data class WikiThumbnail(val source: String? = null)

    @Serializable
    private data class MangaDexResponse(val data: List<MangaDexManga> = emptyList())

    @Serializable
    private data class MangaDexManga(val id: String, val attributes: MangaDexAttributes? = null)

    @Serializable
    private data class MangaDexAttributes(
        val title: Map<String, String> = emptyMap(),
        val altTitles: List<Map<String, String>> = emptyList(),
        val links: Map<String, String>? = null,
        val year: Int? = null,
    )

    private companion object {
        val MIN_INTERVAL_MS = mapOf(
            TelegramMetadataProvider.ANILIST to 0L,
            TelegramMetadataProvider.KITSU to 300L,
            TelegramMetadataProvider.TVMAZE to 550L,
            TelegramMetadataProvider.WIKIPEDIA to 400L,
            // 5 requêtes par seconde au plus chez MangaDex.
            TelegramMetadataProvider.MANGADEX to 250L,
        )
        val PARENTHETICAL = Regex("""\s*\([^)]*\)\s*$""")
        val VIDEO_KEYWORDS = listOf(
            "television series", "tv series", "animated series", "web series", "miniseries",
            "drama", "anime", "film", "sitcom", "cartoon", "television show",
        )
        val DOCUMENT_KEYWORDS = listOf("manga", "manhwa", "manhua", "comic", "webtoon", "graphic novel")
    }
}
