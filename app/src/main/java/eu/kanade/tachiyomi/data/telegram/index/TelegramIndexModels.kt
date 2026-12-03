package eu.kanade.tachiyomi.data.telegram.index

import eu.kanade.tachiyomi.data.telegram.parse.TelegramTitleParser
import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
enum class TelegramMediaKind {
    VIDEO,
    DOCUMENT,
}

/**
 * Index d'un canal Telegram.
 *
 * Le fichier JSON est la seule source de vérité : les sources Aniyomi le lisent
 * de façon synchrone, sans réseau. La synchronisation incrémentale ne réécrit
 * que ce document.
 */
/** Un message d'annonce : [text] est le texte ou la légende de l'image, tronqué. */
@Serializable
data class TelegramContextEntry(
    val messageId: Long,
    val text: String,
    val threadId: Long = 0L,
    /** Image (annonce possible) ; une image sans légende compte aussi (annonce muette). */
    val image: Boolean = false,
    val albumId: Long = 0L,
    /** Secondes depuis 1970. */
    val date: Long = 0L,
    /** Lecture de la légende par l'IA : null = pas encore lue (les règles servent). */
    val ai: TelegramAnnouncementAi? = null,
)

/** Ce que l'IA a lu dans une légende d'image. */
@Serializable
data class TelegramAnnouncementAi(
    val announces: Boolean,
    val title: String = "",
    val aliases: List<String> = emptyList(),
)

@Serializable
data class TelegramChannelIndex(
    val chatId: Long,
    val title: String,
    val username: String? = null,
    val isChannel: Boolean = true,
    val lastMessageId: Long = 0L,
    val lastSyncAt: Long = 0L,
    /** Version du parseur qui a produit cet index ; 0 = index d'avant la refonte. */
    val indexVersion: Int = 0,
    /** Message le plus récent déjà examiné (y compris les posts sans fichier). */
    val newestScannedMessageId: Long = 0L,
    /** Curseur de rétro-remplissage : plus vieux message examiné. */
    val oldestScannedMessageId: Long = 0L,
    /** Messages examinés cumulés, fichiers et posts texte confondus. */
    val messagesScanned: Int = 0,
    /** Vrai si le début de l'historique a réellement été atteint. */
    val historyComplete: Boolean = false,
    /** Appartenance du compte au canal (null = inconnue). */
    val isMember: Boolean? = null,
    /** Canal de type forum (sujets). */
    val isForum: Boolean = false,
    /** Vrai si l'index doit être reconstruit depuis Telegram (fichiers ignorés
     *  par une ancienne classification, par exemple). */
    val needsRescan: Boolean = false,
    /** Photo du canal, téléchargée par TDLib (chemin local), pour la bannière. */
    val photoPath: String? = null,
    val files: List<TelegramIndexedFile> = emptyList(),
    val works: List<TelegramWorkEntry> = emptyList(),
    /**
     * Messages sans fichier qui portent un texte (annonce d'une œuvre avec son image, par exemple
     * « Jigokuraku : Hell's Paradise season 01 VF »). Les fichiers qui suivent et ne portent que
     * « Chapitre 12 » ou « T03 » appartiennent à cette œuvre.
     */
    val contexts: List<TelegramContextEntry> = emptyList(),
    /** Vrai quand les messages de contexte autour des fichiers orphelins ont été relus. */
    val contextsScanned: Boolean = false,
    /**
     * Version du parcours qui a lu ce canal. Un index plus ancien est relu depuis zéro par la
     * lecture filtrée (documents, vidéos, images d'annonce), sans perdre les réglages manuels.
     */
    val crawlVersion: Int = 0,
    /** Curseur de reprise par type de message (le plus vieux message lu). */
    val crawlCursors: Map<String, Long> = emptyMap(),
    /** Types de message dont le canal a été lu jusqu'au début. */
    val crawlDone: Set<String> = emptySet(),
    /** Fichiers que Telegram annonce pour ce canal (comptage approximatif), 0 = inconnu. */
    val expectedFiles: Int = 0,
    /** Lecture chronologique : tout est lu jusqu'à ce message (fin de la dernière fenêtre rangée). */
    val timelineCursor: Long = 0L,
    /** Dates (secondes) du premier message du canal, du dernier message lu, du dernier message du canal. */
    val firstMessageDate: Long = 0L,
    val readUntilDate: Long = 0L,
    val lastMessageDate: Long = 0L,
    /** Vrai quand les légendes ont été relues par l'IA et le canal rangé à nouveau. */
    val aiPassDone: Boolean = false,
    /** Réponses « même œuvre ? » déjà obtenues pour ce canal : « titre annoncé|œuvre » → oui/non. */
    val aliasAnswers: Map<String, Boolean> = emptyMap(),
) {
    val videoFiles: List<TelegramIndexedFile>
        get() = files.filter { it.mediaKind == TelegramMediaKind.VIDEO }

    val documentFiles: List<TelegramIndexedFile>
        get() = files.filter { it.mediaKind == TelegramMediaKind.DOCUMENT }

    val videoWorks: List<TelegramWorkEntry>
        get() = works.filter { it.mediaKind == TelegramMediaKind.VIDEO }

    val documentWorks: List<TelegramWorkEntry>
        get() = works.filter { it.mediaKind == TelegramMediaKind.DOCUMENT }
}

/**
 * Version légère d'un index, lue par l'écran Telegram pour afficher la liste
 * des canaux sans décoder les dizaines de milliers de fichiers de chaque JSON.
 */

/** Signature stable d'une œuvre, commune à tous les canaux qui la proposent. */
fun TelegramWorkEntry.aggregationKey(): String =
    "${TelegramTitleParser.signature(baseTitle)}:${season ?: 0}"

@Serializable
data class TelegramWorkSummary(
    val id: String,
    val chatId: Long,
    val workKey: String = "",
    val mediaKind: TelegramMediaKind,
    val title: String,
    val season: Int? = null,
    val coverUrl: String? = null,
    val fileCount: Int = 0,
    val episodeCount: Int = 0,
    val lastFileDate: Long = 0L,
    val resolved: Boolean = false,
    /** Pourquoi l'œuvre n'est pas reconnue (meilleur candidat, erreur réseau…). */
    val reason: String? = null,
    /** Identités des fichiers, utilisées pour dédupliquer une fusion. */
    val fileKeys: List<String> = emptyList(),
    /** Clés d'épisodes uniques, utilisées pour le compteur d'une fusion. */
    val episodeKeys: List<String> = emptyList(),
)

@Serializable
data class TelegramChannelSummary(
    val chatId: Long,
    val title: String,
    val videoWorks: Int = 0,
    val docWorks: Int = 0,
    val videoFiles: Int = 0,
    val docFiles: Int = 0,
    val unknownVideo: Int = 0,
    val unknownDoc: Int = 0,
    val lastSyncAt: Long = 0L,
    val messagesScanned: Int = 0,
    val historyComplete: Boolean = false,
    val isMember: Boolean? = null,
    val isForum: Boolean = false,
    val photoPath: String? = null,
    /** Lecture chronologique : dates (secondes) du premier message, du dernier lu, du dernier du canal. */
    val firstMessageDate: Long = 0L,
    val readUntilDate: Long = 0L,
    val lastMessageDate: Long = 0L,
    /** 0 = ancien résumé sans la liste des œuvres. */
    val summaryVersion: Int = 0,
    val works: List<TelegramWorkSummary> = emptyList(),
)

fun TelegramChannelIndex.toSummary(): TelegramChannelSummary {
    val video = videoWorks
    val document = documentWorks
    val filesByWork = files.groupBy { it.workId }
    return TelegramChannelSummary(
        chatId = chatId,
        title = title,
        videoWorks = video.count { !it.isUnresolved },
        docWorks = document.count { !it.isUnresolved },
        videoFiles = videoFiles.size,
        docFiles = documentFiles.size,
        unknownVideo = video.count { it.isUnresolved },
        unknownDoc = document.count { it.isUnresolved },
        lastSyncAt = lastSyncAt,
        messagesScanned = messagesScanned,
        historyComplete = historyComplete,
        isMember = isMember,
        isForum = isForum,
        photoPath = photoPath,
        firstMessageDate = firstMessageDate,
        readUntilDate = readUntilDate,
        lastMessageDate = lastMessageDate,
        summaryVersion = SUMMARY_VERSION,
        works = works.map { work ->
            val workFiles = filesByWork[work.id].orEmpty()
            TelegramWorkSummary(
                id = work.id,
                chatId = work.chatId,
                workKey = work.aggregationKey(),
                mediaKind = work.mediaKind,
                title = work.displayTitle,
                season = work.season,
                coverUrl = work.coverUrl,
                fileCount = work.fileCount,
                episodeCount = work.episodeCount,
                lastFileDate = work.lastFileDate,
                resolved = !work.isUnresolved,
                reason = work.unresolvedReason(),
                fileKeys = workFiles.map { it.identityKey() }.distinct(),
                episodeKeys = workFiles.map { it.episodeKey() }.distinct(),
            )
        },
    )
}

private const val SUMMARY_VERSION = 7

/** Texte court expliquant pourquoi une œuvre n'a pas de fiche, null si elle est reconnue. */
fun TelegramWorkEntry.unresolvedReason(): String? {
    if (!isUnresolved) return null
    if (matchScore < 0.0) return "Recherche impossible (réseau ou service indisponible), nouvel essai automatique"
    if (title == UNSORTED_TITLE) return "Noms de fichiers inexploitables, regroupés ici"
    val best = candidates.firstOrNull()
    return if (best == null) {
        "Aucune fiche trouvée pour « $baseTitle »"
    } else {
        "Aucune fiche assez proche de « $baseTitle » (meilleur essai : ${best.title}, " +
            "${(best.score * 100).toInt()} %)"
    }
}

/** Titre de l'entrée qui regroupe les fichiers dont le nom est inexploitable. */
const val UNSORTED_TITLE = "À trier"

/**
 * Compteurs d'un canal corrigés par les corrections manuelles.
 *
 * Les résumés sont calculés au moment du scan et ne connaissent pas les
 * overrides : sans cette correction, une œuvre reconnue continuerait
 * d'alimenter « Non reconnus » sur la carte du canal jusqu'au prochain scan.
 */
data class TelegramChannelWorkCounts(
    val videoWorks: Int,
    val docWorks: Int,
    val unknownVideo: Int,
    val unknownDoc: Int,
    val works: List<TelegramWorkSummary>,
    val hasWorkList: Boolean,
)

fun TelegramChannelSummary?.countsWith(overrides: TelegramWorkOverrides): TelegramChannelWorkCounts {
    val allWorks = this?.works.orEmpty()
    // Les anciens résumés n'exposent pas la liste : on garde leurs compteurs.
    if (allWorks.isEmpty()) {
        return TelegramChannelWorkCounts(
            videoWorks = this?.videoWorks ?: 0,
            docWorks = this?.docWorks ?: 0,
            unknownVideo = this?.unknownVideo ?: 0,
            unknownDoc = this?.unknownDoc ?: 0,
            works = emptyList(),
            hasWorkList = false,
        )
    }

    val works = allWorks.filterNot { overrides.isHidden(it.workKey) }
    val video = works.filter { it.mediaKind == TelegramMediaKind.VIDEO }
    val document = works.filter { it.mediaKind == TelegramMediaKind.DOCUMENT }
    val videoResolved = video.count { it.resolved || overrides.isRecognized(it.workKey) }
    val docResolved = document.count { it.resolved || overrides.isRecognized(it.workKey) }
    return TelegramChannelWorkCounts(
        videoWorks = videoResolved,
        docWorks = docResolved,
        unknownVideo = video.size - videoResolved,
        unknownDoc = document.size - docResolved,
        works = works,
        hasWorkList = true,
    )
}

/**
 * Identité stable d'un fichier pour une fusion : deux variantes qui pointent
 * exactement le même fichier ne doivent pas être ajoutées deux fois.
 *
 * On n'utilise pas le fileId seul : Telegram peut donner un identifiant
 * différent au même média forwardé dans deux canaux.
 */
fun TelegramIndexedFile.identityKey(): String = buildString {
    append(fileName.trim().lowercase(Locale.ROOT))
    append('|').append(sizeBytes)
    append('|').append(season ?: 1)
    append('|').append(episode ?: -1)
    append('|').append(episodeEnd ?: -1)
    append('|').append(language.orEmpty().lowercase(Locale.ROOT))
    append('|').append(variant.orEmpty().lowercase(Locale.ROOT))
}

/** Clé d'épisode unique ; un fichier non numéroté compte comme un épisode. */
fun TelegramIndexedFile.episodeKey(): String =
    if (episode != null) {
        "e:${season ?: 1}:$episode"
    } else {
        "f:${identityKey()}"
    }

/**
 * Analyse d'un nom de fichier par le rangement chronologique. [version] change quand l'analyse
 * change : une analyse d'une autre version est refaite.
 */
@Serializable
data class TelegramNameParse(
    val version: Int,
    val volume: Int? = null,
    val start: Int? = null,
    val end: Int? = null,
    val bare: Boolean = false,
    val season: Int? = null,
    val title: String? = null,
    val titled: Boolean = false,
)

@Serializable
data class TelegramIndexedFile(
    val fileId: Int,
    val messageId: Long,
    val chatId: Long,
    val fileName: String,
    val caption: String? = null,
    val sizeBytes: Long,
    val mimeType: String? = null,
    val durationSeconds: Int? = null,
    val date: Long,
    val threadId: Long = 0L,
    val mediaKind: TelegramMediaKind,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeEnd: Int? = null,
    val chapterStart: Int? = null,
    val chapterEnd: Int? = null,
    val language: String? = null,
    val variant: String? = null,
    val workId: String,
    val candidates: List<TelegramWorkCandidate> = emptyList(),
    /** Album Telegram (fichiers envoyés ensemble) ; 0 = fichier seul. */
    val albumId: Long = 0L,
    /** Numéro de tome d'un fichier qui n'a pas de numéro de chapitre. */
    val volume: Int? = null,
    /** Tome ou chapitres déjà présents dans l'œuvre par un fichier publié avant : non listé. */
    val duplicate: Boolean = false,
    /**
     * Ce que la lecture chronologique a tiré du nom (numéros bruts, avant dédoublonnage). Gardé pour
     * qu'une reprise ne réanalyse pas des dizaines de milliers de noms à chaque démarrage.
     */
    val nameParse: TelegramNameParse? = null,
) {
    val episodeNumber: Int?
        get() = episode ?: chapterStart

    val displayLabel: String
        get() = buildString {
            if (!language.isNullOrBlank()) append(language)
            if (!variant.isNullOrBlank()) {
                if (isNotEmpty()) append(" · ")
                append(variant)
            }
        }.ifBlank { mediaKind.name.lowercase() }
}

@Serializable
data class TelegramWorkEntry(
    val id: String,
    val chatId: Long,
    val mediaKind: TelegramMediaKind,
    val title: String,
    val baseTitle: String,
    val season: Int? = null,
    val anilistId: Int? = null,
    /** Fournisseur quand la fiche ne vient pas d'AniList (KITSU, TVMAZE, WIKIPEDIA). */
    val provider: String? = null,
    val providerId: String? = null,
    val coverUrl: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val year: Int? = null,
    val totalEpisodes: Int? = null,
    val status: String? = null,
    val matchScore: Double = 0.0,
    val candidates: List<TelegramWorkCandidate> = emptyList(),
    val fileCount: Int = 0,
    val episodeCount: Int = 0,
    val lastFileDate: Long = 0L,
    /** Autres titres sous lesquels le canal annonce l'œuvre. */
    val aliases: List<String> = emptyList(),
    /** Dates (secondes) des annonces de l'œuvre, dans l'ordre : sert à estimer la prochaine sortie. */
    val announcementDates: List<Long> = emptyList(),
) {
    val displayTitle: String
        get() {
            if (season == null || season < 2) return title
            val alreadyMentioned = title.contains("saison $season", ignoreCase = true) ||
                title.contains("season $season", ignoreCase = true)
            return if (alreadyMentioned) title else "$title — Saison $season"
        }
}

@Serializable
data class TelegramWorkCandidate(
    val anilistId: Int = 0,
    val title: String,
    val score: Double,
    val year: Int? = null,
    val coverUrl: String? = null,
)

/**
 * Résultat de résolution AniList (persisté).
 */
@Serializable
data class TelegramResolvedWork(
    val query: String,
    val anilistId: Int? = null,
    /** Identifiant chez un fournisseur externe (MAL, Kitsu, Shikimori). */
    val providerId: String? = null,
    /** Fournisseur des métadonnées (ANILIST, MAL, KITSU, SHIKIMORI). */
    val provider: String? = null,
    val title: String? = null,
    val coverUrl: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val year: Int? = null,
    val totalEpisodes: Int? = null,
    val status: String? = null,
    val score: Double = 0.0,
    val candidates: List<TelegramWorkCandidate> = emptyList(),
    val failed: Boolean = false,
    val resolvedAt: Long = 0L,
    /** Version de la chaîne de fournisseurs qui a produit ce résultat (0 = AniList seul). */
    val chain: Int = 0,
    /** Faux pour un échec obtenu sans réponse du modèle : retenté dès qu'il répond. */
    val aiChecked: Boolean = true,
)

/** « Lu jusqu'au 12 mars 2023 » : avancement d'une lecture chronologique (date en secondes). */
fun telegramReadUntilLabel(readUntilDate: Long): String? {
    if (readUntilDate <= 0L) return null
    val format = java.text.SimpleDateFormat("d MMMM yyyy", Locale.FRANCE)
    return "Lu jusqu'au ${format.format(java.util.Date(readUntilDate * 1000))}"
}

/** Part de la vie du canal déjà lue (0..1), en jours entre le premier et le dernier message. */
fun telegramReadFraction(readUntilDate: Long, firstDate: Long, lastDate: Long): Float? {
    if (readUntilDate <= 0L || firstDate <= 0L || lastDate <= firstDate) return null
    return ((readUntilDate - firstDate).toFloat() / (lastDate - firstDate)).coerceIn(0f, 1f)
}
