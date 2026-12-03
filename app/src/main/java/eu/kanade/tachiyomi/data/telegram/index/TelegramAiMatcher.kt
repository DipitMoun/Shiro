package eu.kanade.tachiyomi.data.telegram.index

import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.telegram.TelegramLog
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Asks the Shiro AI gateway (a Cloudflare Worker, see `ai-gateway/`) which AniList entry a raw
 * Telegram title refers to. The model only picks among the candidates sent, or none, and gives
 * the official titles it knows so a new AniList search can be made.
 *
 * Any failure (no network, quota, gateway not deployed) gives null: the resolver then keeps its
 * own logic. After a refusal by the gateway it is left alone for a while.
 */
class TelegramAiMatcher(network: NetworkHelper) {

    @Serializable
    data class Candidate(val id: Int, val titles: List<String>, val format: String?, val year: Int?)

    @Serializable
    private data class MatchRequest(
        val kind: String,
        val query: String,
        val season: Int?,
        val candidates: List<Candidate>,
    )

    @Serializable
    data class Answer(
        val match: Int? = null,
        val confidence: Double = 0.0,
        val aliases: List<String> = emptyList(),
        val source: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val client = network.client.newBuilder()
        // La passerelle réessaie un modèle saturé : un appel peut dépasser 25 s.
        .callTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var pausedUntil = 0L

    /** Faux pendant une pause après un refus du service : inutile de préparer des questions. */
    val available: Boolean get() = System.currentTimeMillis() >= pausedUntil

    suspend fun match(
        query: String,
        season: Int?,
        kind: TelegramMediaKind,
        candidates: List<Candidate>,
    ): Answer? = withContext(Dispatchers.IO) {
        if (System.currentTimeMillis() < pausedUntil) return@withContext null
        val body = json.encodeToString(
            MatchRequest(
                kind = if (kind == TelegramMediaKind.VIDEO) "ANIME" else "MANGA",
                query = query,
                season = season,
                candidates = candidates.take(MAX_CANDIDATES),
            ),
        )
        val request = Request.Builder()
            .url(BuildConfig.TELEGRAM_AI_GATEWAY)
            .header("X-Shiro-App", BuildConfig.APPLICATION_ID)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val start = System.nanoTime()
        try {
            client.newCall(request).execute().use { response ->
                val elapsed = (System.nanoTime() - start) / 1_000_000
                if (!response.isSuccessful) {
                    // Quota reached, model down or gateway not deployed yet: no new call for a while.
                    val pause = pauseFor(response.code, response.body.string())
                    pausedUntil = System.currentTimeMillis() + pause
                    TelegramLog.w("ia", "HTTP ${response.code} pour ${TelegramLog.clip(query)} en $elapsed ms → pause ${pause / 60_000} min")
                    return@use null
                }
                json.decodeFromString<Answer>(response.body.string()).also {
                    TelegramLog.i(
                        "ia",
                        "${TelegramLog.clip(query)} candidats=${candidates.size} → choix=${it.match ?: "aucun"} " +
                            "confiance=${"%.2f".format(it.confidence)} alias=${it.aliases.joinToString(" | ") { a -> TelegramLog.clip(a, 40) }} " +
                            "source=${it.source} en $elapsed ms",
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pausedUntil = System.currentTimeMillis() + SHORT_PAUSE_MS
            TelegramLog.w("ia", "indisponible pour ${TelegramLog.clip(query)}: ${e::class.java.simpleName}: ${e.message}")
            null
        }
    }

    @Serializable
    private data class JudgeRequest(
        val kind: String,
        val question: String,
        val work: String,
        val title: String,
        val samples: List<String>,
    )

    @Serializable
    private data class JudgeAnswer(val yes: Boolean = false, val confidence: Double = 0.0, val source: String? = null)

    /** Réponses déjà obtenues dans ce processus (la passerelle garde aussi les siennes, pour tous). */
    private val judged = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** Vrai si [title] est un titre de chapitre (ou d'épisode) de [work] ; null si le service ne répond pas. */
    suspend fun chapterOf(work: String, title: String, samples: List<String>, kind: TelegramMediaKind): Boolean? =
        judge("chapter_of", work, title, samples, kind)

    /** Vrai si [work] et [title] désignent la même œuvre ; null si le service ne répond pas. */
    suspend fun sameWork(work: String, title: String, kind: TelegramMediaKind): Boolean? =
        judge("same_work", work, title, emptyList(), kind)

    private suspend fun judge(
        question: String,
        work: String,
        title: String,
        samples: List<String>,
        kind: TelegramMediaKind,
    ): Boolean? = withContext(Dispatchers.IO) {
        val key = "$question|$kind|${work.lowercase()}|${title.lowercase()}"
        judged[key]?.let { return@withContext it }
        if (System.currentTimeMillis() < pausedUntil) return@withContext null
        val body = json.encodeToString(
            JudgeRequest(
                kind = if (kind == TelegramMediaKind.VIDEO) "ANIME" else "MANGA",
                question = question,
                work = work,
                title = title,
                samples = samples.take(5),
            ),
        )
        val request = Request.Builder()
            .url(BuildConfig.TELEGRAM_AI_GATEWAY.replace("/v1/match", "/v1/judge"))
            .header("X-Shiro-App", BuildConfig.APPLICATION_ID)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    pausedUntil = System.currentTimeMillis() + pauseFor(response.code, response.body.string())
                    TelegramLog.w("ia", "jugement HTTP ${response.code} ($question)")
                    return@use null
                }
                val answer = json.decodeFromString<JudgeAnswer>(response.body.string())
                val verdict = answer.yes && answer.confidence >= JUDGE_ACCEPT
                TelegramLog.i(
                    "ia",
                    "$question « ${TelegramLog.clip(title, 50)} » / « ${TelegramLog.clip(work, 40)} » → " +
                        "${if (verdict) "OUI" else "non"} confiance=${"%.2f".format(answer.confidence)} source=${answer.source}",
                )
                judged[key] = verdict
                verdict
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pausedUntil = System.currentTimeMillis() + SHORT_PAUSE_MS
            TelegramLog.w("ia", "jugement indisponible ($question): ${e::class.java.simpleName}: ${e.message}")
            null
        }
    }

    @Serializable
    private data class AnnounceRequest(val captions: List<String>)

    /** Lecture d'une légende : [a] annonce une œuvre, [t] son titre tel qu'écrit, [al] ses autres titres. */
    @Serializable
    data class Reading(
        val a: Boolean = false,
        val t: String = "",
        val al: List<String> = emptyList(),
        /** Faux quand la passerelle a rejeté la réponse du modèle (titre absent de la légende). */
        val ok: Boolean = true,
    )

    @Serializable
    private data class AnnounceAnswer(val results: List<Reading?> = emptyList(), val source: String? = null)

    /**
     * Lit des légendes d'images par paquets de [ANNOUNCE_BATCH] : une lecture par légende, dans
     * l'ordre, null quand le modèle n'a rien dit pour l'une d'elles. Null en entier si le service
     * ne répond pas. Les liens et les @mentions sont retirés avant l'envoi.
     */
    suspend fun readAnnouncements(captions: List<String>): List<Reading?>? = withContext(Dispatchers.IO) {
        if (System.currentTimeMillis() < pausedUntil) return@withContext null
        val cleaned = captions.map(::stripForAi)
        val body = json.encodeToString(AnnounceRequest(cleaned))
        val request = Request.Builder()
            .url(BuildConfig.TELEGRAM_AI_GATEWAY.replace("/v1/match", "/v1/announce"))
            .header("X-Shiro-App", BuildConfig.APPLICATION_ID)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        // Les modèles gratuits refusent parfois un appel sur cinq (« high demand ») : on réessaie
        // avant de couper l'IA. Seul le plafond du jour (« daily limit ») vaut la longue pause.
        for (attempt in 1..ANNOUNCE_ATTEMPTS) {
            if (System.currentTimeMillis() < pausedUntil) return@withContext null
            val start = System.nanoTime()
            val outcome: Any? = try {
                announceClient.newCall(request).execute().use { response ->
                    val elapsed = (System.nanoTime() - start) / 1_000_000
                    if (!response.isSuccessful) {
                        val pause = pauseFor(response.code, response.body.string())
                        if (pause == LONG_PAUSE_MS || attempt == ANNOUNCE_ATTEMPTS) {
                            pausedUntil = System.currentTimeMillis() + pause
                            TelegramLog.w("ia", "annonces HTTP ${response.code} en $elapsed ms (essai $attempt) → pause ${pause / 60_000} min")
                            return@use STOP
                        }
                        TelegramLog.d("ia", "annonces HTTP ${response.code} en $elapsed ms (essai $attempt) → nouvel essai")
                        return@use null
                    }
                    val answer = json.decodeFromString<AnnounceAnswer>(response.body.string())
                    TelegramLog.d("ia", "annonces: ${captions.size} légendes en $elapsed ms (source=${answer.source}, essai $attempt)")
                    // Garde-fou côté appli aussi : le titre doit être écrit dans la légende envoyée.
                    cleaned.indices.map { i ->
                        answer.results.getOrNull(i)?.takeIf { r -> !r.a || containsLoosely(cleaned[i], r.t) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == ANNOUNCE_ATTEMPTS) {
                    pausedUntil = System.currentTimeMillis() + SHORT_PAUSE_MS
                    TelegramLog.w("ia", "annonces indisponibles (essai $attempt): ${e::class.java.simpleName}: ${e.message}")
                    STOP
                } else {
                    TelegramLog.d("ia", "annonces: ${e::class.java.simpleName} (essai $attempt) → nouvel essai")
                    null
                }
            }
            if (outcome === STOP) return@withContext null
            @Suppress("UNCHECKED_CAST")
            if (outcome != null) return@withContext outcome as List<Reading?>
            delay(ANNOUNCE_RETRY_DELAY_MS * attempt)
        }
        null
    }

    /** Le plafond du jour coupe l'IA une heure ; une surcharge passagère, quelques minutes. */
    private fun pauseFor(code: Int, body: String): Long =
        if (code == 429 && body.contains("daily limit")) LONG_PAUSE_MS else SHORT_PAUSE_MS

    private val announceClient = client.newBuilder()
        .callTimeout(90, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private fun containsLoosely(text: String, part: String): Boolean {
        fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
        val needle = norm(part)
        return needle.isNotEmpty() && norm(text).contains(needle)
    }

    companion object {
        /** Légendes envoyées par appel à la passerelle. */
        const val ANNOUNCE_BATCH = 20
        private const val ANNOUNCE_ATTEMPTS = 3
        private const val ANNOUNCE_RETRY_DELAY_MS = 4_000L
        private val STOP = Any()

        private val LINK = Regex("""https?://\S+|t\.me/\S+""", RegexOption.IGNORE_CASE)
        private val MENTION = Regex("""@\w+""")

        /** Ce qui part vers le modèle : la légende sans liens ni comptes Telegram, tronquée. */
        fun stripForAi(caption: String): String =
            caption.replace(LINK, " ").replace(MENTION, " ").replace(Regex("""[ \t]+"""), " ").trim().take(1000)

        private const val JUDGE_ACCEPT = 0.6
        private const val MAX_CANDIDATES = 10
        private const val SHORT_PAUSE_MS = 5L * 60_000
        private const val LONG_PAUSE_MS = 60L * 60_000
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
