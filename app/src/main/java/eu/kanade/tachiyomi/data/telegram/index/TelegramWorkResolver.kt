package eu.kanade.tachiyomi.data.telegram.index

import eu.kanade.tachiyomi.data.telegram.parse.TelegramTitleParser
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import eu.kanade.tachiyomi.data.telegram.TelegramFileHeuristics
import eu.kanade.tachiyomi.data.telegram.TelegramLog
import logcat.LogPriority
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.core.common.util.system.logcat

/**
 * Résout une œuvre Telegram vers une fiche, sans aucune action manuelle.
 *
 * Chaîne :
 * 1. cache persistant (titre normalisé + saison + type) ;
 * 2. AniList, sur le titre de la saison puis sur le titre de base ;
 * 3. si AniList n'accepte rien : Kitsu, puis TVmaze (vidéo), puis Wikipédia ;
 * 4. score minimal strict, sinon « non reconnu » avec le meilleur essai conservé.
 *
 * Les fournisseurs secondaires exigent une quasi-égalité des titres : mieux vaut
 * une œuvre non reconnue qu'une mauvaise fiche.
 */
class TelegramWorkResolver(
    private val store: TelegramIndexStore,
    private val network: NetworkHelper,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Plusieurs œuvres se résolvent en même temps : seule la file AniList est commune (30
     * recherches par minute en ce moment), Kitsu, Wikipédia et l'IA avancent pendant ce temps.
     */
    private val anilistGate = Mutex()

    @Volatile
    private var anilistBlockedUntil = 0L

    @Volatile
    private var cacheDirty = false
    private var cacheWrittenAt = 0L
    private val providers = TelegramMetadataProviders(network)
    val ai = TelegramAiMatcher(network)

    private val cacheLock = Any()
    private var cache: MutableMap<String, TelegramResolvedWork>? = null
    @Volatile
    private var lastRequestAt = 0L

    /**
     * Résultat déjà connu et encore valable, sans aucun appel réseau. Utilisé
     * par la synchronisation pour ne jamais attendre les fournisseurs.
     */
    fun peek(
        title: String,
        season: Int?,
        kind: TelegramMediaKind,
        forcedTitle: String? = null,
    ): TelegramResolvedWork? {
        val query = (forcedTitle?.takeIf { it.isNotBlank() } ?: title).trim()
        if (query.isBlank()) return null
        val cached = synchronized(cacheLock) { loadCache()[cacheKey(query, season, kind)] }
        return cached?.takeIf { isFresh(it) }
    }

    /**
     * Vrai si la fiche gardée pour ce titre a été retirée : un choix du modèle accepté sous
     * l'ancien seuil (chaîne 4). L'index ne doit plus la reprendre telle quelle.
     */
    fun revoked(title: String, season: Int?, kind: TelegramMediaKind, forcedTitle: String? = null): Boolean {
        val query = (forcedTitle?.takeIf { it.isNotBlank() } ?: title).trim()
        if (query.isBlank()) return false
        val cached = synchronized(cacheLock) { loadCache()[cacheKey(query, season, kind)] } ?: return false
        return cached.anilistId != null && isWeakChain4Pick(cached)
    }

    private fun isWeakChain4Pick(work: TelegramResolvedWork): Boolean =
        work.chain == 4 && work.score < AI_ACCEPT && work.provider == TelegramMetadataProvider.ANILIST.name

    /**
     * @param patient vrai pour la reconnaissance en arrière-plan : un code 429
     *        d'AniList fait attendre puis réessayer, au lieu d'échouer.
     */
    suspend fun resolve(
        title: String,
        season: Int?,
        kind: TelegramMediaKind,
        forcedTitle: String? = null,
        patient: Boolean = false,
    ): TelegramResolvedWork = run {
        val base = forcedTitle?.takeIf { it.isNotBlank() } ?: title
        val query = base.trim()
        if (query.isBlank()) {
            return@run TelegramResolvedWork(query = "")
        }
        // Identifiant ou texte trop pauvre : aucune requête réseau, rien en cache.
        if (forcedTitle.isNullOrBlank() && (TelegramFileHeuristics.isGibberish(query) || query.count { it.isLetter() } < 3)) {
            TelegramLog.d("resolver", "IGNORÉ ${TelegramLog.clip(query)}: identifiant ou titre inexploitable, aucune requête")
            return@run TelegramResolvedWork(query = query, title = query, resolvedAt = System.currentTimeMillis(), chain = CHAIN_VERSION)
        }

        val key = cacheKey(query, season, kind)
        val cached = synchronized(cacheLock) { loadCache()[key] }
        val resolveStart = System.nanoTime()
        if (cached != null && isFresh(cached)) {
            TelegramLog.d(
                "resolver",
                "CACHE ${TelegramLog.clip(query)} S=$season $kind → ${cacheSummary(cached)} " +
                    "âge=${(System.currentTimeMillis() - cached.resolvedAt) / 60_000} min chain=${cached.chain}",
            )
            return@run cached
        }
        TelegramLog.i(
            "resolver",
            "RECHERCHE ${TelegramLog.clip(query)} S=$season $kind patient=$patient forcé=${!forcedTitle.isNullOrBlank()} " +
                "cache=${if (cached == null) "absent" else "périmé(chain=${cached.chain}, " + cacheSummary(cached) + ")"}",
        )

        // Le titre du canal sans ses suffixes (« - Tome », « (part 2) », « N art BD »…). Un titre
        // imposé par l'utilisateur est pris tel quel.
        val cleaned = if (forcedTitle.isNullOrBlank()) TelegramQueryCleaner.clean(query) else CleanedQuery(query, emptyList())
        val name = cleaned.primary
        if (name != query) TelegramLog.d("resolver", "titre nettoyé ${TelegramLog.clip(query)} → ${TelegramLog.clip(name)}")

        val searchTitle = if (!forcedTitle.isNullOrBlank() || season == null || season < 2) {
            name
        } else {
            "$name Season $season"
        }

        val type = if (kind == TelegramMediaKind.VIDEO) "ANIME" else "MANGA"

        val firstSearch = runCatching { search(searchTitle, type, patient) }
        firstSearch.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        if (firstSearch.isFailure) {
            TelegramLog.w(
                "resolver",
                "ANILIST INDISPONIBLE pour ${TelegramLog.clip(query)}: ${firstSearch.exceptionOrNull()?.message} " +
                    "(résultat non mis en cache, nouvel essai à la prochaine passe)",
                firstSearch.exceptionOrNull(),
            )
            return@run TelegramResolvedWork(query = query, title = query, failed = true)
        }
        val candidates = firstSearch.getOrDefault(emptyList())

        val fallback = buildList {
            if (candidates.none { score(name, season, kind, it) >= ACCEPT_SCORE }) {
                if (searchTitle != name) {
                    addAll(runCatching { search(name, type, patient) }.getOrDefault(emptyList()))
                }
                // « Kagura Bachi » -> « KaguraBachi ». Seulement pour un titre court : sur un titre
                // long, c'est une recherche AniList (la ressource rare) dépensée pour rien.
                val compact = name.replace(" ", "")
                if (compact != name && compact.isNotBlank() && name.trim().split(' ').size <= COMPACT_MAX_WORDS) {
                    addAll(runCatching { search(compact, type, patient) }.getOrDefault(emptyList()))
                }
                // « DICE – Le Cube Qui Change Tout » -> « DICE », « (THE NEW GATE) » : de nouveaux
                // candidats pour le modèle, comparés quand même au titre entier.
                cleaned.alternatives.take(MAX_ALTERNATIVES).forEach { alternative ->
                    addAll(runCatching { search(alternative, type, patient) }.getOrDefault(emptyList()))
                }
            }
        }

        val pool = (candidates + fallback).distinctBy { it.id }
        val scored = pool
            .map { media -> media to score(name, season, kind, media) }
            .sortedWith(
                compareByDescending<Pair<AniListMedia, Double>> { it.second }
                    .thenByDescending { formatRank(it.first, kind) },
            )
        TelegramLog.i(
            "resolver",
            "AniList ${TelegramLog.clip(query)}: première_requête=${candidates.size} secours=${fallback.size} " +
                "pool=${pool.size} top=${
                    scored.take(4).joinToString(" | ") { (m, v) ->
                        TelegramLog.clip(m.bestTitle(), 40) + "#" + m.id + "@" + "%.2f".format(v) + "/" + (m.format ?: "?")
                    }.ifEmpty { "aucun" }
                } (seuil=$ACCEPT_SCORE marge=$MIN_MARGIN)",
        )

        val best = scored.firstOrNull()
        val bestTitle = best?.first?.bestTitle()?.let(::normalize)

        // Une série TV et un film homonymes ne sont pas une ambiguïté : le
        // classement par format a déjà tranché.
        val runnerUp = scored.drop(1).firstOrNull { (media, _) ->
            normalize(media.bestTitle()) != bestTitle
        }

        val accepted = best != null &&
            best.second >= ACCEPT_SCORE &&
            (runnerUp == null || best.second - runnerUp.second >= MIN_MARGIN)

        if (!accepted && best != null) {
            TelegramLog.i(
                "resolver",
                "AniList REFUSÉ ${TelegramLog.clip(query)}: " + when {
                    best.second < ACCEPT_SCORE -> "meilleur score ${"%.2f".format(best.second)} < seuil $ACCEPT_SCORE"
                    else -> "ambigu: 1er=${"%.2f".format(best.second)} 2e=${"%.2f".format(runnerUp?.second ?: 0.0)} " +
                        "écart < marge $MIN_MARGIN (2e=${TelegramLog.clip(runnerUp?.first?.bestTitle(), 40)})"
                },
            )
        }

        // AniList seul n'a pas tranché : le modèle choisit parmi les vrais candidats, ou donne les
        // titres officiels qu'il connaît pour une nouvelle recherche.
        val aiOutcome = if (accepted) null else aiResolve(name, season, kind, type, scored.map { it.first }, patient)
        var chosen = if (accepted) best else aiOutcome?.pick
        // Sans réponse du modèle (en pause, saturé), un échec ne vaut pas 24 h de cache : il sera
        // retenté dès que le modèle répond de nouveau.
        val aiChecked = accepted || aiOutcome?.answered == true

        // Titre français ou traduit : MangaDex connaît les noms de chaque langue et renvoie vers AniList.
        if (chosen == null && kind == TelegramMediaKind.DOCUMENT) {
            mangaDex(name, cleaned.alternatives, patient)?.let { (media, value) ->
                TelegramLog.i("resolver", "MANGADEX ${TelegramLog.clip(name)} → ANILIST#${media.id} ${TelegramLog.clip(media.bestTitle(), 40)}")
                chosen = media to value
            }
        }

        var cacheable = true
        val picked = chosen
        val result = if (picked != null) {
            val media = picked.first
            val best = picked
            TelegramResolvedWork(
                query = query,
                anilistId = media.id,
                provider = TelegramMetadataProvider.ANILIST.name,
                title = media.bestTitle(),
                coverUrl = media.coverImage?.large,
                description = media.description?.let(::stripHtml),
                genres = media.genres,
                year = media.seasonYear,
                totalEpisodes = media.episodes,
                status = media.status,
                score = best.second,
                candidates = candidatesOf(scored),
                resolvedAt = System.currentTimeMillis(),
                chain = CHAIN_VERSION,
                aiChecked = aiChecked,
            )
        } else {
            val secondary = searchSecondary(name, searchTitle, kind)
            if (secondary.transientError) {
                cacheable = false
                TelegramLog.w("resolver", "${TelegramLog.clip(query)}: erreur réseau chez un fournisseur de secours → résultat NON mis en cache")
            }
            val anilistCandidates = candidatesOf(scored)
            val match = secondary.best
            if (match != null && match.second >= ACCEPT_SECONDARY) {
                val found = match.first
                TelegramResolvedWork(
                    query = query,
                    providerId = "${found.provider.name}:${found.id}",
                    provider = found.provider.name,
                    title = found.title,
                    coverUrl = found.coverUrl,
                    description = found.description,
                    genres = found.genres,
                    year = found.year,
                    totalEpisodes = found.episodes,
                    status = found.status,
                    score = match.second,
                    candidates = anilistCandidates,
                    resolvedAt = System.currentTimeMillis(),
                    chain = CHAIN_VERSION,
                aiChecked = aiChecked,
                )
            } else {
                val bestTry = listOfNotNull(
                    best?.let { (media, value) ->
                        TelegramWorkCandidate(title = media.bestTitle(), score = value, anilistId = media.id)
                    },
                    match?.let { (found, value) -> TelegramWorkCandidate(title = found.title, score = value) },
                ).sortedByDescending { it.score }
                TelegramResolvedWork(
                    query = query,
                    title = query,
                    score = bestTry.firstOrNull()?.score ?: 0.0,
                    candidates = bestTry.take(MAX_CANDIDATES),
                    resolvedAt = System.currentTimeMillis(),
                    chain = CHAIN_VERSION,
                aiChecked = aiChecked,
                )
            }
        }

        TelegramLog.i(
            "resolver",
            "RÉSULTAT ${TelegramLog.clip(query)} S=$season $kind → ${cacheSummary(result)} " +
                "score=${"%.2f".format(result.score)} cache=${if (cacheable) "écrit" else "NON"} " +
                "en ${(System.nanoTime() - resolveStart) / 1_000_000} ms",
        )
        if (cacheable) {
            synchronized(cacheLock) {
                val updated = loadCache().toMutableMap()
                updated[key] = result
                cache = updated
                cacheDirty = true
                // Écrit au plus toutes les 10 s pendant une reconnaissance en série ; [flushCache] à la fin.
                if (System.currentTimeMillis() - cacheWrittenAt >= CACHE_WRITE_INTERVAL_MS) writeCacheLocked()
            }
        }
        result
    }

    /**
     * Demande au modèle quel candidat AniList correspond à [query]. S'il n'en retient aucun mais
     * connaît l'œuvre, ses titres officiels servent à une nouvelle recherche AniList, puis il
     * choisit parmi ces nouveaux candidats. Null si rien n'est sûr ou si le service ne répond pas.
     */
    private class AiOutcome(val pick: Pair<AniListMedia, Double>?, val answered: Boolean)

    private suspend fun aiResolve(
        query: String,
        season: Int?,
        kind: TelegramMediaKind,
        type: String,
        pool: List<AniListMedia>,
        patient: Boolean,
    ): AiOutcome {
        val first = ai.match(query, season, kind, pool.map { it.toAiCandidate() }) ?: return AiOutcome(null, false)
        pickFrom(first, pool)?.let { return AiOutcome(it, true) }

        val aliases = first.aliases
            .filter { normalize(it) != normalize(query) }
            .distinctBy { normalize(it) }
            .take(MAX_AI_ALIASES)
        if (aliases.isEmpty()) return AiOutcome(null, true)
        val extra = aliases.flatMap { alias ->
            val found = runCatching { search(alias, type, patient) }
            found.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            found.getOrDefault(emptyList())
        }
        val widened = (pool + extra).distinctBy { it.id }
        if (widened.size == pool.size) return AiOutcome(null, true)
        TelegramLog.i(
            "resolver",
            "IA ${TelegramLog.clip(query)}: recherche relancée avec ${aliases.joinToString(" | ") { TelegramLog.clip(it, 40) }} " +
                "→ ${widened.size - pool.size} nouveau(x) candidat(s)",
        )
        val second = ai.match(query, season, kind, widened.map { it.toAiCandidate() }) ?: return AiOutcome(null, true)
        return AiOutcome(pickFrom(second, widened), true)
    }

    private fun pickFrom(answer: TelegramAiMatcher.Answer, pool: List<AniListMedia>): Pair<AniListMedia, Double>? {
        val id = answer.match ?: return null
        if (answer.confidence < AI_ACCEPT) return null
        val media = pool.firstOrNull { it.id == id } ?: return null
        TelegramLog.i(
            "resolver",
            "IA ACCEPTÉ ${TelegramLog.clip(media.bestTitle(), 50)}#${media.id} confiance=${"%.2f".format(answer.confidence)}",
        )
        return media to answer.confidence
    }

    private fun AniListMedia.toAiCandidate() = TelegramAiMatcher.Candidate(
        id = id,
        titles = (listOfNotNull(title.english, title.romaji, title.native) + synonyms.take(4))
            .filter { it.isNotBlank() }
            .distinct(),
        format = format,
        year = seasonYear,
    )

    /**
     * MangaDex : une fiche dont un titre, dans n'importe quelle langue, égale presque [name] est
     * prise ; plus loin, le modèle doit confirmer. Les morceaux de titre ([alternatives]) passent
     * toujours par le modèle. Renvoie la fiche AniList liée.
     */
    private suspend fun mangaDex(name: String, alternatives: List<String>, patient: Boolean): Pair<AniListMedia, Double>? {
        for ((index, query) in (listOf(name) + alternatives).distinct().take(1 + MAX_ALTERNATIVES).withIndex()) {
            val hits = try {
                providers.mangadex(query)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TelegramLog.w("resolver", "MANGADEX indisponible pour ${TelegramLog.clip(query)}: ${e::class.java.simpleName}: ${e.message}")
                return null
            }
            val top = hits.map { it to secondaryScore(query, it) }.maxByOrNull { it.second }
            if (top == null) continue
            val (hit, value) = top
            val primary = index == 0
            val decision = when {
                primary && value >= ACCEPT_SECONDARY -> true
                // MangaDex a déjà trouvé la fiche par traduction (« Prisonnier Riku » -> « Prisoner
                // Riku ») : sur le titre entier, le modèle juge toujours la meilleure.
                primary || value >= MANGADEX_ASK_AI -> ai.sameWork(hit.title, name, TelegramMediaKind.DOCUMENT) == true
                else -> false
            }
            TelegramLog.i(
                "resolver",
                "MANGADEX ${TelegramLog.clip(query)}: ${hits.size} fiches liées à AniList, meilleure=${TelegramLog.clip(hit.title, 40)}" +
                    "@${"%.2f".format(value)} → ${if (decision) "ACCEPTÉ" else "refusé"}",
            )
            if (!decision) continue
            val media = runCatching { fetchById(hit.anilistId ?: continue, patient) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: continue
            return media to maxOf(value, ACCEPT_SCORE)
        }
        return null
    }

    private class SecondaryOutcome(
        val best: Pair<ProviderCandidate, Double>?,
        val transientError: Boolean,
    )

    /** Kitsu, puis TVmaze (vidéo), puis Wikipédia ; s'arrête à la première fiche assez proche. */
    private suspend fun searchSecondary(
        query: String,
        searchTitle: String,
        kind: TelegramMediaKind,
    ): SecondaryOutcome {
        var transient = false
        var best: Pair<ProviderCandidate, Double>? = null

        suspend fun consider(block: suspend () -> List<ProviderCandidate>): Boolean {
            val found = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                transient = true
                TelegramLog.w("resolver", "FOURNISSEUR en erreur pour ${TelegramLog.clip(query)}: ${e::class.java.simpleName}: ${e.message}", e)
                return false
            }
            val top = found
                .map { it to secondaryScore(query, it) }
                .maxByOrNull { it.second }
            val provider = found.firstOrNull()?.provider?.name ?: "?"
            TelegramLog.i(
                "resolver",
                "$provider ${TelegramLog.clip(query)}: ${found.size} résultats, meilleur=${
                    top?.let { TelegramLog.clip(it.first.title, 40) + "@" + "%.2f".format(it.second) } ?: "aucun"
                } (seuil secours=$ACCEPT_SECONDARY) → ${
                    if (top != null && top.second >= ACCEPT_SECONDARY) "ACCEPTÉ" else "refusé"
                }",
            )
            if (top != null && (best == null || top.second > best!!.second)) best = top
            return best != null && best!!.second >= ACCEPT_SECONDARY
        }

        if (consider { providers.kitsu(searchTitle, kind) }) return SecondaryOutcome(best, transient)
        if (searchTitle != query && consider { providers.kitsu(query, kind) }) {
            return SecondaryOutcome(best, transient)
        }
        if (kind == TelegramMediaKind.VIDEO && consider { providers.tvmaze(query) }) {
            return SecondaryOutcome(best, transient)
        }
        // Un titre de page qui ne peut pas atteindre le seuil ne vaut pas l'appel de son résumé.
        consider { providers.wikipedia(query, kind) { page -> similarity(normalize(query), normalize(page)) >= ACCEPT_SECONDARY } }
        return SecondaryOutcome(best, transient)
    }

    private fun cacheSummary(work: TelegramResolvedWork): String = when {
        work.anilistId != null -> "ANILIST#${work.anilistId} ${TelegramLog.clip(work.title, 40)}"
        work.providerId != null -> "${work.providerId} ${TelegramLog.clip(work.title, 40)}"
        work.failed -> "échec réseau"
        else -> "non reconnu"
    }

    private fun secondaryScore(query: String, candidate: ProviderCandidate): Double {
        val normalizedQuery = normalize(query)
        return candidate.names.maxOfOrNull { similarity(normalizedQuery, normalize(it)) } ?: 0.0
    }

    private fun candidatesOf(scored: List<Pair<AniListMedia, Double>>): List<TelegramWorkCandidate> {
        return scored.take(MAX_CANDIDATES).map { (media, value) ->
            TelegramWorkCandidate(
                anilistId = media.id,
                title = media.bestTitle(),
                score = value,
                year = media.seasonYear,
                coverUrl = media.coverImage?.large,
            )
        }
    }

    private fun isFresh(work: TelegramResolvedWork): Boolean {
        if (work.resolvedAt == 0L) return false
        val positive = work.anilistId != null || work.providerId != null
        // Un échec enregistré avant l'arrivée des fournisseurs secondaires doit
        // être retenté tout de suite, pas dans 24 h.
        if (!positive && work.chain < 4) return false
        if (!positive && !work.aiChecked && ai.available) return false
        // Choix du modèle acceptés sous l'ancien seuil (0,6) pendant la chaîne 4 : refaits.
        if (positive && isWeakChain4Pick(work)) return false
        val age = System.currentTimeMillis() - work.resolvedAt
        val ttl = if (positive) POSITIVE_TTL_MS else NEGATIVE_TTL_MS
        return age in 0..ttl
    }

    /** Enregistre les résultats pas encore écrits (fin d'une passe de reconnaissance). */
    fun flushCache() {
        synchronized(cacheLock) { if (cacheDirty) writeCacheLocked() }
    }

    private fun writeCacheLocked() {
        cache?.let { store.writeResolveCache(it) }
        cacheDirty = false
        cacheWrittenAt = System.currentTimeMillis()
    }

    private fun loadCache(): Map<String, TelegramResolvedWork> {
        return cache ?: store.readResolveCache().also { cache = it.toMutableMap() }
    }

    private fun cacheKey(title: String, season: Int?, kind: TelegramMediaKind): String {
        return "v$RESOLVER_VERSION|${TelegramTitleParser.slug(title)}|${season ?: 0}|${kind.name}"
    }

    /** Départage à score égal : une série TV prime sur un film homonyme. */
    private fun formatRank(media: AniListMedia, kind: TelegramMediaKind): Int = when (kind) {
        TelegramMediaKind.VIDEO -> when (media.format) {
            "TV" -> 5
            "TV_SHORT" -> 4
            "ONA" -> 3
            "MOVIE" -> 2
            "OVA", "SPECIAL" -> 1
            else -> 0
        }
        TelegramMediaKind.DOCUMENT -> when (media.format) {
            "MANGA" -> 3
            "ONE_SHOT" -> 2
            else -> 0
        }
    }

    // ------------------------------------------------------------------
    // AniList
    // ------------------------------------------------------------------

    /** La fiche AniList [id] (lien donné par MangaDex). */
    private suspend fun fetchById(id: Int, patient: Boolean): AniListMedia? =
        search("#$id", "MANGA", patient, id = id).firstOrNull()

    private suspend fun search(
        search: String,
        type: String,
        patient: Boolean,
        id: Int? = null,
    ): List<AniListMedia> = withContext(Dispatchers.IO) {
        var attempt = 0
        var found: List<AniListMedia>? = null
        while (found == null) {
            anilistGate.withLock {
                throttle()
                lastRequestAt = System.currentTimeMillis()
            }

            val body = buildJsonObject {
                put("query", if (id != null) ID_QUERY else QUERY)
                put(
                    "variables",
                    buildJsonObject {
                        if (id != null) {
                            put("id", id)
                        } else {
                            put("search", search)
                            put("type", type)
                        }
                    },
                )
            }.toString()

            val request = Request.Builder()
                .url(API_URL)
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            var retryAfterMs = 0L
            // L'écart entre deux recherches se compte depuis le départ de la précédente (voir anilistGate).
            found = run {
                val httpStart = System.nanoTime()
                network.client.newCall(request).execute().use { response ->
                    TelegramLog.d(
                        "anilist",
                        "HTTP ${response.code} pour ${TelegramLog.clip(search, 50)} type=$type en ${(System.nanoTime() - httpStart) / 1_000_000} ms " +
                            "tentative=${attempt + 1} restant=${response.header("X-RateLimit-Remaining") ?: "?"}",
                    )
                    when {
                        response.code == 429 -> {
                            val seconds = response.header("Retry-After")?.toLongOrNull() ?: DEFAULT_RETRY_AFTER_S
                            retryAfterMs = seconds.coerceIn(1L, MAX_RETRY_AFTER_S) * 1000L
                            // Les autres recherches en cours attendent aussi.
                            anilistBlockedUntil = System.currentTimeMillis() + retryAfterMs
                            null
                        }
                        !response.isSuccessful -> throw IllegalStateException("AniList HTTP ${response.code}")
                        else -> {
                            val parsed = json.decodeFromString<AniListResponse>(response.body.string())
                            parsed.data?.Page?.media.orEmpty()
                        }
                    }
                }
            }

            if (found == null) {
                attempt++
                TelegramLog.w(
                    "anilist",
                    "429 (limite de débit) tentative=$attempt/$MAX_RATE_LIMIT_RETRIES patient=$patient attente=${retryAfterMs} ms",
                )
                if (!patient || attempt >= MAX_RATE_LIMIT_RETRIES) {
                    throw IllegalStateException("AniList HTTP 429")
                }
                delay(retryAfterMs)
            }
        }
        checkNotNull(found)
    }

    private suspend fun throttle() {
        val blocked = anilistBlockedUntil - System.currentTimeMillis()
        if (blocked > 0) delay(blocked)
        val elapsed = System.currentTimeMillis() - lastRequestAt
        if (elapsed < MIN_REQUEST_INTERVAL_MS) {
            delay(MIN_REQUEST_INTERVAL_MS - elapsed)
        }
    }

    private fun score(
        query: String,
        season: Int?,
        kind: TelegramMediaKind,
        media: AniListMedia,
    ): Double {
        val normalizedQuery = normalize(query)
        val primaryNames = listOfNotNull(
            media.title.romaji,
            media.title.english,
            media.title.native,
        )
        val primaryScore = primaryNames.maxOfOrNull { similarity(normalizedQuery, normalize(it)) } ?: 0.0
        val synonymScore = media.synonyms.maxOfOrNull { similarity(normalizedQuery, normalize(it)) } ?: 0.0

        // Un synonyme exact (« Petit Clover Advance » -> « Black Clover ») ne doit
        // pas égaler un vrai titre : il est légèrement pondéré.
        var value = maxOf(primaryScore, synonymScore * SYNONYM_WEIGHT)

        if (season != null) {
            val candidateSeason = detectSeason(media.allTitles())
            value += when {
                candidateSeason == season -> 0.08
                candidateSeason != null -> -0.12
                else -> 0.0
            }
        }

        value += when (kind) {
            TelegramMediaKind.VIDEO -> when (media.format) {
                "TV", "TV_SHORT", "ONA", "MOVIE", "OVA", "SPECIAL" -> 0.04
                else -> -0.10
            }
            TelegramMediaKind.DOCUMENT -> when (media.format) {
                "MANGA", "ONE_SHOT" -> 0.04
                else -> -0.10
            }
        }

        return value.coerceIn(0.0, 1.0)
    }

    private fun similarity(a: String, b: String): Double {
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0

        // « Kagura Bachi » et « Kagurabachi », « Blue Lock » et « Bluelock ».
        if (a.replace(" ", "") == b.replace(" ", "")) return 0.95

        val aTokens = a.split(' ').filter { it.isNotBlank() }.toSet()
        val bTokens = b.split(' ').filter { it.isNotBlank() }.toSet()
        if (aTokens.isEmpty() || bTokens.isEmpty()) return 0.0

        val intersection = aTokens.intersect(bTokens).size
        val union = aTokens.union(bTokens).size
        val jaccard = intersection.toDouble() / union
        val containment = if (a.contains(b) || b.contains(a)) 0.12 else 0.0

        return (jaccard * 0.88 + containment).coerceAtMost(0.99)
    }

    private fun normalize(value: String): String {
        return TelegramTitleParser.slug(TelegramQueryCleaner.romanize(value)).replace('-', ' ')
    }

    private fun detectSeason(title: String): Int? {
        SEASON_PATTERN.find(title)?.let { match ->
            match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun stripHtml(value: String): String {
        return value
            .replace(BR_TAG, "\n")
            .replace(HTML_TAG, "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .trim()
    }

    // ------------------------------------------------------------------
    // Modèles AniList
    // ------------------------------------------------------------------

    @Serializable
    private data class AniListResponse(val data: AniListData? = null)

    @Serializable
    private data class AniListData(val Page: AniListPage? = null)

    @Serializable
    private data class AniListPage(val media: List<AniListMedia> = emptyList())

    @Serializable
    private data class AniListMedia(
        val id: Int,
        val title: AniListTitle = AniListTitle(),
        val synonyms: List<String> = emptyList(),
        val format: String? = null,
        val episodes: Int? = null,
        val seasonYear: Int? = null,
        val coverImage: AniListCover? = null,
        val description: String? = null,
        val genres: List<String> = emptyList(),
        val status: String? = null,
    ) {
        fun allTitles(): String = listOfNotNull(
            title.romaji,
            title.english,
            title.native,
        ).joinToString(" ")

        fun bestTitle(): String = title.english?.takeIf { it.isNotBlank() }
            ?: title.romaji?.takeIf { it.isNotBlank() }
            ?: title.native.orEmpty()
    }

    @Serializable
    private data class AniListTitle(
        val romaji: String? = null,
        val english: String? = null,
        val native: String? = null,
    )

    @Serializable
    private data class AniListCover(val large: String? = null)

    private companion object {
        const val API_URL = "https://graphql.anilist.co"
        const val ACCEPT_SCORE = 0.72
        const val MIN_MARGIN = 0.05

        /** Fournisseurs secondaires : quasi-égalité des titres, sinon non reconnu. */
        const val ACCEPT_SECONDARY = 0.88
        const val MAX_CANDIDATES = 3

        /** AniList limite à environ 90 requêtes par minute : on reste dessous. */
        // AniList plafonne à 30 requêtes/min en ce moment (en-tête X-RateLimit-Limit).
        const val MIN_REQUEST_INTERVAL_MS = 2100L
        const val DEFAULT_RETRY_AFTER_S = 30L
        const val MAX_RETRY_AFTER_S = 90L
        const val MAX_RATE_LIMIT_RETRIES = 3
        const val COMPACT_MAX_WORDS = 3
        const val MAX_ALTERNATIVES = 2

        /** MangaDex, morceau de titre : le modèle n'est consulté qu'à partir de ce score. */
        const val MANGADEX_ASK_AI = 0.6
        const val CACHE_WRITE_INTERVAL_MS = 10_000L
        const val POSITIVE_TTL_MS = 30L * 24 * 60 * 60 * 1000
        const val NEGATIVE_TTL_MS = 24L * 60 * 60 * 1000

        /** À incrémenter quand le scoring change : invalide les anciens résultats. */
        const val RESOLVER_VERSION = 4

        /** Version de la chaîne de fournisseurs ; les échecs plus anciens sont retentés. */
        // 3 : arrivée du modèle (passerelle IA) : les œuvres non reconnues sont retentées.
        // 4 : titres nettoyés, MangaDex, et échecs enregistrés pendant que le modèle était en panne.
        // 5 : seuil du modèle relevé à 0,9 (les choix plus faibles de la chaîne 4 sont refaits).
        const val CHAIN_VERSION = 5

        /**
         * Confiance minimale du modèle pour retenir un candidat. Mesuré le 03/12 sur 11 choix : tous
         * ceux à 0,95 et plus étaient justes, ceux à 0,80–0,85 douteux (« Abattoir » -> Kachiku no Danran).
         */
        const val AI_ACCEPT = 0.9
        const val MAX_AI_ALIASES = 2

        /** Un synonyme exact reste sous un titre principal exact. */
        const val SYNONYM_WEIGHT = 0.9
        val JSON_MEDIA_TYPE = "application/json".toMediaType()

        val QUERY = """
            query (${'$'}search: String, ${'$'}type: MediaType) {
              Page(perPage: 6) {
                media(search: ${'$'}search, type: ${'$'}type, sort: SEARCH_MATCH) {
                  id
                  title { romaji english native }
                  synonyms
                  format
                  episodes
                  seasonYear
                  status
                  coverImage { large }
                  description(asHtml: false)
                  genres
                }
              }
            }
        """.trimIndent()

        val ID_QUERY = """
            query (${'$'}id: Int) {
              Page(perPage: 1) {
                media(id: ${'$'}id) {
                  id
                  title { romaji english native }
                  synonyms
                  format
                  episodes
                  seasonYear
                  status
                  coverImage { large }
                  description(asHtml: false)
                  genres
                }
              }
            }
        """.trimIndent()

        val BR_TAG = Regex("""(?i)<br\s*/?>""")
        val HTML_TAG = Regex("""<[^>]+>""")
        val SEASON_PATTERN = Regex(
            """(?i)\b(?:saison|season)\s*(\d{1,2})\b|\b(\d{1,2})(?:st|nd|rd|th)\s+season\b""",
        )
    }
}
