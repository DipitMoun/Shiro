package eu.kanade.tachiyomi.data.telegram.timeline

import eu.kanade.tachiyomi.data.telegram.TelegramFileHeuristics
import eu.kanade.tachiyomi.data.telegram.parse.TelegramTitleParser

/**
 * Un message utile d'un canal, dans l'ordre chronologique : une image (annonce possible) ou un
 * fichier (chapitre, tome, épisode).
 */
data class TimelineMessage(
    val id: Long,
    val date: Long,
    val image: Boolean,
    val caption: String = "",
    val fileName: String = "",
    val albumId: Long = 0L,
    val topicId: Long = 0L,
    /** Fichier vidéo (épisode) : numéroté par saison et épisode, jamais en tomes. */
    val video: Boolean = false,
)

/** Ce qu'une légende d'image annonce, selon les règles ou l'IA. */
data class AnnouncementRead(
    /** Faux pour une pub, des vœux, une discussion. */
    val isAnnouncement: Boolean,
    val title: String = "",
    /** Autres titres de la même œuvre présents dans la légende. */
    val aliases: List<String> = emptyList(),
)

/** Lit une légende d'image. Les règles d'abord, l'IA ensuite. */
fun interface AnnouncementReader {
    fun read(caption: String): AnnouncementRead
}

/** « Ces deux titres sont-ils la même œuvre ? » Vrai, faux, ou null sans réponse. */
fun interface AliasJudge {
    fun sameWork(announced: String, work: String): Boolean?
}

/** Un fichier rangé, avec son numéro tiré du nom. */
data class TimelineFile(
    val message: TimelineMessage,
    val volume: Int?,
    val chapterStart: Int?,
    val chapterEnd: Int?,
    /** Numéro nu, sans « T », « Tome » ni « Chapitre » : tome ou chapitre selon l'œuvre. */
    val bare: Boolean = false,
    /** Saison d'un épisode, quand le nom la donne. Pour une vidéo, chapterStart/End = épisodes. */
    val season: Int? = null,
    /** Titre d'œuvre porté par le nom, déjà calculé quand [titled] (préparation en parallèle). */
    val title: String? = null,
    val titled: Boolean = false,
)

/** Un fichier gardé dans une œuvre, avec ce qu'il couvre. */
data class TimelineUnit(
    val file: TimelineFile,
    val volume: Int?,
    val chapterStart: Int?,
    val chapterEnd: Int?,
) {
    val key: String
        get() = when {
            file.message.video -> "s${file.season ?: 1}e$chapterStart-${chapterEnd ?: chapterStart}"
            volume != null -> "t$volume"
            else -> "c$chapterStart-${chapterEnd ?: chapterStart}"
        }
}

enum class SegmentSource {
    /** Image avec une légende qui annonce l'œuvre. */
    CAPTION,

    /** Image sans légende (ou légende de bruit) suivie de fichiers portant un autre titre. */
    SILENT,

    /** Fichiers avant toute annonce. */
    UNSORTED,
}

/** Une annonce et les fichiers publiés après elle, jusqu'à l'annonce suivante. */
class TimelineSegment(
    val announcementId: Long,
    val date: Long,
    val title: String,
    val source: SegmentSource,
    val work: TimelineWork?,
) {
    val files = mutableListOf<TimelineFile>()
}

/** Une œuvre du canal : toutes ses annonces, ses titres, ses fichiers sans doublon. */
class TimelineWork(var title: String) {
    val titles = LinkedHashMap<String, Int>()
    val segments = mutableListOf<TimelineSegment>()

    /** Tous les fichiers rangés dans l'œuvre, dans l'ordre de publication. */
    val files = mutableListOf<TimelineFile>()

    private var cache: Contents? = null

    private class Contents(val units: List<TimelineUnit>, val duplicates: Int, val unnumbered: List<TimelineFile>)

    /**
     * Un fichier par tome, et pour les chapitres un fichier tant qu'il apporte au moins un chapitre
     * pas encore couvert (« 01-10 » puis « 05-12 » : le second apporte 11 et 12, « 03 » n'apporte
     * rien). Le premier publié est gardé.
     */
    val units: List<TimelineUnit> get() = contents().units

    /** Fichiers écartés parce que leur tome ou leurs chapitres sont déjà là. */
    val duplicates: Int get() = contents().duplicates

    val unnumbered: List<TimelineFile> get() = contents().unnumbered

    val announcementDates: List<Long>
        get() = segments.filter { it.source != SegmentSource.UNSORTED }.map { it.date }

    internal fun add(file: TimelineFile) {
        files += file
        cache = null
    }

    private fun contents(): Contents {
        cache?.let { return it }
        // Un numéro nu dans une œuvre publiée en tomes est un tome (« Berserk - 01@BD_fr »).
        val maxVolume = files.mapNotNull { it.volume }.maxOrNull()
        val volumes = HashSet<Int>()
        val chapters = HashSet<Long>()
        val kept = mutableListOf<TimelineUnit>()
        val unnumbered = mutableListOf<TimelineFile>()
        var duplicates = 0
        for (file in files) {
            val asVolume = if (file.message.video) null else file.volume
                ?: file.chapterStart.takeIf {
                    file.bare && maxVolume != null && it != null &&
                        (file.chapterEnd == null || file.chapterEnd == it) && it <= maxVolume
                }
            when {
                asVolume != null -> if (volumes.add(asVolume)) kept += TimelineUnit(file, asVolume, null, null) else duplicates++
                file.chapterStart != null -> {
                    val end = (file.chapterEnd ?: file.chapterStart).coerceAtLeast(file.chapterStart)
                    val range = file.chapterStart..minOf(end, file.chapterStart + MAX_RANGE)
                    // Les épisodes se comptent par saison : l'épisode 1 de la saison 2 n'est pas un doublon.
                    val base = if (file.message.video) (file.season ?: 1) * 1_000_000L else 0L
                    if (range.any { base + it !in chapters }) {
                        range.forEach { chapters += base + it }
                        kept += TimelineUnit(file, null, file.chapterStart, end)
                    } else {
                        duplicates++
                    }
                }
                else -> unnumbered += file
            }
        }
        return Contents(kept, duplicates, unnumbered).also { cache = it }
    }

    /** Chapitres distincts couverts par les fichiers gardés. */
    val chapterCount: Int
        get() = units.filter { it.volume == null }.flatMap { (it.chapterStart!!..it.chapterEnd!!).toList() }.toSet().size

    private companion object {
        const val MAX_RANGE = 2000
    }

    internal fun noteTitle(name: String) {
        titles[name] = (titles[name] ?: 0) + 1
        // Le titre affiché est celui que le canal emploie le plus.
        title = titles.maxBy { it.value }.key
    }
}

/**
 * Range les messages d'un canal, du plus ancien au plus récent : chaque fichier va dans l'œuvre de
 * la dernière annonce publiée avant lui, dans le même sujet.
 *
 * - Une image dont la légende annonce une œuvre ouvre un segment de cette œuvre.
 * - Une image sans légende, ou dont la légende n'est pas une annonce, ne compte que si les fichiers
 *   qui la suivent portent un autre titre que l'œuvre en cours (annonce muette). Sinon c'est une
 *   couverture et l'œuvre en cours continue.
 * - Une image suivie d'aucun fichier ne crée rien.
 * - Le nom du fichier donne son numéro ; il ne crée une œuvre que dans le cas de l'annonce muette.
 *
 * Traitement au fil de l'eau : [accept] peut être appelé paquet par paquet.
 */
class TelegramSegmenter(
    private val reader: AnnouncementReader = RuleAnnouncementReader,
    /**
     * Confirme qu'un titre d'annonce désigne bien l'œuvre dont les fichiers portent le nom (IA
     * « même œuvre ? »). Null = pas de réponse : le titre n'est pas rattaché, les fichiers restent
     * quand même dans la bonne œuvre.
     */
    private val judge: AliasJudge = AliasJudge { _, _ -> null },
) {

    /** Titres d'annonce que les fichiers rattachent à une œuvre, en attente de confirmation. */
    val aliasCandidates = mutableListOf<Pair<TimelineWork, String>>()

    val works = mutableListOf<TimelineWork>()
    val segments = mutableListOf<TimelineSegment>()

    /** Alertes pour le journal : annonce probablement ratée, fichier sans indice, etc. */
    val warnings = mutableListOf<String>()

    private val byKey = HashMap<String, TimelineWork>()
    private val topics = HashMap<Long, TopicState>()

    private class TopicState {
        var current: TimelineSegment? = null
        var pending: PendingImage? = null
    }

    private class PendingImage(val first: TimelineMessage, var caption: String)

    fun accept(messages: Iterable<TimelineMessage>) = messages.forEach(::accept)

    /**
     * Analyse d'un fichier sans toucher à l'état du rangement : peut tourner en parallèle, avant
     * [accept]. [withTitle] calcule aussi le titre porté par le nom (utile juste après une image).
     */
    fun prepare(message: TimelineMessage, withTitle: Boolean = false): TimelineFile {
        val file = parseFile(message)
        return if (withTitle) titled(file) else file
    }

    /** [file] avec le titre porté par son nom (analyse déjà faite, gardée d'une lecture précédente). */
    fun titled(file: TimelineFile): TimelineFile =
        if (file.titled) file else file.copy(title = fileTitle(file.message.fileName, file.message.video), titled = true)

    fun accept(message: TimelineMessage, prepared: TimelineFile? = null) {
        val state = topics.getOrPut(message.topicId) { TopicState() }
        if (message.image) {
            val pending = state.pending
            if (pending != null && message.albumId != 0L && pending.first.albumId == message.albumId) {
                // Même album : une seule annonce, la légende peut être sur n'importe quelle image.
                if (pending.caption.isBlank()) pending.caption = message.caption
            } else {
                // Une image restée sans fichier derrière elle ne crée rien (discussion, pub, vœux).
                state.pending = PendingImage(message, message.caption)
            }
            return
        }

        val file = prepared ?: parseFile(message)
        state.pending?.let { pending ->
            state.pending = null
            decide(state, pending, file)
        }
        val segment = state.current ?: openUnsorted(state, message)
        segment.files += file
        segment.work?.add(file)
    }

    private fun decide(state: TopicState, image: PendingImage, file: TimelineFile) {
        val current = state.current?.work
        val fileTitle = if (file.titled) file.title else fileTitle(file.message.fileName, file.message.video)
        val read = image.caption.takeIf { it.isNotBlank() }?.let(reader::read)

        if (read != null && read.isAnnouncement && read.title.isNotBlank()) {
            // Garde-fou : une légende sans rapport avec des fichiers qui prolongent nettement l'œuvre
            // en cours est du bruit (pub glissée au milieu d'une série).
            val continuesCurrent = current != null && fileTitle != null && matches(fileTitle, current) &&
                !matchesAny(fileTitle, listOf(read.title) + read.aliases)
            if (continuesCurrent) {
                // Soit une pub glissée dans la série, soit l'œuvre annoncée sous un autre titre
                // (« Le Sens de l'épée » pour Absolute Sword Sense) : les fichiers restent dans l'œuvre
                // en cours, et ce titre lui est rattaché pour les annonces suivantes.
                warnings += "msg ${image.first.id} : légende « ${read.title.take(60)} » ignorée, " +
                    "les fichiers continuent « ${current!!.title} »"
                proposeAlias(current, read)
                return
            }
            // Les fichiers portent nettement le titre d'une autre œuvre déjà connue (« Le Sens de
            // l'épée » suivi de « Absolute Sword Sense 1 - 10.cbz ») : même œuvre, autre titre.
            val known = fileTitle?.takeUnless { matchesAny(it, listOf(read.title) + read.aliases) }
                ?.let { name -> works.firstOrNull { strongly(name, it) } }
            if (known != null) {
                open(state, image.first, known.title, emptyList(), SegmentSource.CAPTION)
                proposeAlias(known, read)
                return
            }
            open(state, image.first, read.title, read.aliases, SegmentSource.CAPTION)
            return
        }

        // Image sans légende, ou légende qui n'annonce rien.
        if (fileTitle != null && (current == null || !matches(fileTitle, current))) {
            open(state, image.first, fileTitle, emptyList(), SegmentSource.SILENT)
        } else if (fileTitle == null && current == null) {
            warnings += "msg ${file.message.id} : « ${file.message.fileName} » sans titre ni annonce"
        }
    }

    private fun open(
        state: TopicState,
        announcement: TimelineMessage,
        title: String,
        aliases: List<String>,
        source: SegmentSource,
    ) {
        val work = findWork(title, aliases) ?: TimelineWork(title).also(works::add)
        work.noteTitle(title)
        addAliases(work, listOf(title) + aliases)
        val segment = TimelineSegment(announcement.id, announcement.date, title, source, work)
        work.segments += segment
        segments += segment
        state.current = segment
    }

    private fun proposeAlias(work: TimelineWork, read: AnnouncementRead) {
        if (read.title in work.titles) return
        when (judge.sameWork(read.title, work.title)) {
            true -> addAliases(work, listOf(read.title) + read.aliases)
            false -> Unit
            null -> aliasCandidates += work to read.title
        }
    }

    private fun addAliases(work: TimelineWork, names: List<String>) {
        for (name in names) {
            if (name.isBlank()) continue
            if (name !in work.titles) work.titles[name] = 0
            keysOf(name).forEach { byKey.putIfAbsent(it, work) }
        }
    }

    private fun openUnsorted(state: TopicState, message: TimelineMessage): TimelineSegment {
        val segment = TimelineSegment(message.id, message.date, "", SegmentSource.UNSORTED, null)
        segments += segment
        state.current = segment
        return segment
    }

    private fun findWork(title: String, aliases: List<String>): TimelineWork? {
        for (name in listOf(title) + aliases) {
            for (key in keysOf(name)) byKey[key]?.let { return it }
        }
        return null
    }

    /**
     * Clés d'une œuvre : la signature du titre tel quel, et celle du titre sans ses numéros explicites
     * (« Berserk T36 », « Berserk chapitre 381 » → « Berserk »). Un nombre nu (« Hell 58 ») reste.
     */
    private fun keysOf(name: String): List<String> = keyCache.getOrPut(name) { computeKeys(name) }

    private fun computeKeys(name: String): List<String> {
        val keys = mutableListOf(TelegramTitleParser.signature(name))
        val parsed = TelegramTitleParser.parse(null, name, TelegramTitleParser.Kind.DOCUMENT)
        val explicit = parsed.volume != null || parsed.confidence == TelegramTitleParser.Confidence.MEDIUM ||
            parsed.confidence == TelegramTitleParser.Confidence.HIGH || parsed.chapterEnd != parsed.chapterStart
        if (explicit && parsed.title.isNotBlank()) keys += TelegramTitleParser.signature(parsed.title)
        // « Jigokuraku saison 02 VF » : une autre saison de la même œuvre (les saisons sont séparées à l'index).
        val video = TelegramTitleParser.parse(null, name, TelegramTitleParser.Kind.VIDEO)
        if (video.season != null && video.title.isNotBlank()) keys += TelegramTitleParser.signature(video.title)
        return keys.filter { it.isNotBlank() }.distinct()
    }

    private fun parseFile(message: TimelineMessage): TimelineFile {
        if (message.video) {
            val video = TelegramTitleParser.parse(message.fileName, null, TelegramTitleParser.Kind.VIDEO)
            return TimelineFile(message, null, video.episode, video.episodeEnd, bare = false, season = video.season)
        }
        val parsed = TelegramTitleParser.parse(message.fileName, null, TelegramTitleParser.Kind.DOCUMENT)
        // Plage commençant à 0 (« 00-05 ») que le parser lit comme un seul chapitre.
        if (parsed.volume == null && parsed.chapterEnd == null) {
            RANGE.findAll(message.fileName.substringBeforeLast('.')).lastOrNull()?.let { m ->
                val start = m.groupValues[1].toInt()
                val end = m.groupValues[2].toInt()
                if (end > start && end - start <= 500 && end < 1900) {
                    return TimelineFile(message, null, start, end, bare = false)
                }
            }
        }
        return TimelineFile(
            message,
            parsed.volume,
            parsed.chapterStart,
            parsed.chapterEnd,
            bare = parsed.confidence == TelegramTitleParser.Confidence.LOW,
        )
    }

    /** Titre d'œuvre porté par un nom de fichier, ou null s'il n'y en a pas (« Chapitre 12 VF.cbz »). */
    private fun fileTitle(fileName: String, video: Boolean = false): String? {
        if (fileName.isBlank()) return null
        if (video) {
            val title = TelegramTitleParser.parse(fileName, null, TelegramTitleParser.Kind.VIDEO).title
                .replace(TRAILING_LANGUAGE, "").trim(' ', '-', '–', ',', '.')
            return title.takeUnless { it.isBlank() || TelegramFileHeuristics.isGenericTitle(it) || tokens(it).isEmpty() }
        }
        // Ce qui suit le numéro (auteur, année, éditeur : « _T01_Isshiki_Takino_2021@N_art_BD_FR ») n'est
        // pas le titre : on coupe au premier marqueur de tome ou de chapitre quand il reste un titre devant.
        val base = fileName.substringBeforeLast('.').replace('_', ' ')
        val cut = NUMBER_MARKER.find(base)?.range?.first?.takeIf { it > 0 }?.let { base.substring(0, it) }
            ?.takeIf { prefix -> prefix.count(Char::isLetter) >= 3 }
        val title = TelegramTitleParser.parse(cut ?: fileName, null, TelegramTitleParser.Kind.DOCUMENT).title
            .replace(TRAILING_LANGUAGE, "")
            .trim(' ', '-', '–', ',', '.')
        if (title.isBlank() || TelegramFileHeuristics.isGenericTitle(title)) return null
        if (tokens(title).isEmpty()) return null
        return title
    }

    private fun matches(name: String, work: TimelineWork): Boolean = matchesAny(name, work.titles.keys)

    /** Correspondance forte : au moins la moitié des mots du plus long des deux titres en commun. */
    private fun strongly(name: String, work: TimelineWork): Boolean {
        val a = tokens(name)
        if (a.size < 2) return false
        return work.titles.keys.any { candidate ->
            val b = tokens(candidate)
            val common = a.count { it in b }
            b.size >= 2 && common * 2 >= maxOf(a.size, b.size)
        }
    }

    private fun matchesAny(name: String, candidates: Collection<String>): Boolean {
        val a = tokens(name)
        if (a.isEmpty()) return false
        return candidates.any { candidate ->
            val b = tokens(candidate)
            if (b.isEmpty()) return@any false
            val common = a.count { it in b }
            common * 2 >= minOf(a.size, b.size) && common > 0
        }
    }

    /**
     * Mots significatifs d'un titre. Gardés en cache : chaque annonce compare son titre à toutes les
     * œuvres déjà vues, ce qui recalculait des millions de fois les mêmes signatures (regex) sur un
     * gros canal. Appelé aussi depuis [prepare], en parallèle.
     */
    private fun tokens(name: String): Set<String> = tokenCache.getOrPut(name) {
        TelegramTitleParser.signature(name)
            .split('-')
            .filter { it.length >= 3 && it.any(Char::isLetter) && it !in FILE_WORDS }
            .toSet()
    }

    private val tokenCache = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()
    private val keyCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    private companion object {
        val NUMBER_MARKER = Regex(
            """(?i)(?:^|[\s\-\[(])(?:t|tome|tomes|vol|volume|ch|chap|chapitre|chapter|c|#)?\.?\s*\d{1,4}(?:\s*-\s*\d{1,4})?(?=$|[\s\-\])@.,])""",
        )
        val RANGE = Regex("""(?<![\d.])(\d{1,4})\s*[-–]\s*(\d{1,4})(?![\d.])""")
        val TRAILING_LANGUAGE = Regex("""(?i)(?:\s*[-–]\s*|\s+)(?:fr|vf|vostfr|vo|eng?|french)$""")
        val FILE_WORDS = setOf(
            "chapitre", "chapter", "chap", "tome", "tomes", "volume", "vol", "cbz", "cbr", "pdf", "zip",
            "scan", "scans", "manga", "manhwa", "webtoon", "integrale", "oneshot", "partie", "part",
        )
    }
}

/**
 * Lecture des légendes par règles : première ligne utile, libellés (« TITRE : »), étiquettes de
 * canal et drapeaux retirés, autres titres séparés par « / ». Sert de repli quand l'IA ne répond pas.
 */
object RuleAnnouncementReader : AnnouncementReader {

    override fun read(caption: String): AnnouncementRead {
        val text = caption.trim()
        if (text.isEmpty()) return AnnouncementRead(false)
        val firstLine = text.lineSequence().map(String::trim).firstOrNull { it.isNotEmpty() && !isDecoration(it) }
            ?: return AnnouncementRead(false)
        if (CHATTER.containsMatchIn(firstLine) || URL.containsMatchIn(firstLine) || firstLine.trimEnd().endsWith("?")) {
            return AnnouncementRead(false)
        }
        val unbracketed = firstLine.replace(BRACKET_TAG, " ").trim()
        val alternative = ALTERNATIVE_LINE.find(unbracketed)?.takeIf { it.range.first == 0 }?.groupValues?.get(1)
        val names = if (alternative != null) {
            // « Titre alternatif : A / B / C » en première ligne : A est le titre.
            alternative.split(ALIAS_LIST_SEPARATOR).map(::clean).filter { it.isNotBlank() }
                .sortedByDescending { name -> name.any { it in 'a'..'z' || it in 'A'..'Z' } }
        } else {
            val labelled = TITLE_LABEL.find(firstLine)?.groupValues?.get(1)
            clean(labelled ?: firstLine).split(ALIAS_SEPARATOR).map(::clean).filter { it.isNotBlank() }
        }
        val title = names.firstOrNull().orEmpty()
        if (title.isBlank() || title.split(' ').size > MAX_TITLE_WORDS || TelegramFileHeuristics.isJunkTitle(title)) {
            return AnnouncementRead(false)
        }
        val aliases = names.drop(1) + alternativeTitles(text)
        return AnnouncementRead(true, title, aliases.filter { it.isNotBlank() && it != title }.distinct())
    }

    private fun alternativeTitles(text: String): List<String> = ALTERNATIVE_LINE.findAll(text)
        .flatMap { it.groupValues[1].split(ALIAS_LIST_SEPARATOR) }
        .map(::clean)
        .filter { it.length in 2..120 && it.any(Char::isLetter) }
        .toList()

    private fun clean(raw: String): String = raw
        .let { if (LATIN.containsMatchIn(it)) it.replace(CJK, " ") else it }
        .replace(BRACKET_TAG, " ")
        .replace(MENTION, " ")
        .replace(URL, " ")
        .replace(DECORATION_CHARS, " ")
        .replace(LEADING_NOISE, "")
        .replace(SPACES, " ")
        .trim(' ', '-', '–', '—', ':', '|', '.', ',', '/', '×', '•', '*', '«', '»', '"')

    private fun isDecoration(line: String): Boolean = line.none(Char::isLetterOrDigit)

    private const val MAX_TITLE_WORDS = 25
    private val SPACES = Regex("""\s+""")
    private val LATIN = Regex("""[A-Za-z]{2,}""")
    private val CJK = Regex("""[ᄀ-ᇿ぀-ヿ㄰-㆏㐀-䶿一-鿿가-힯ー・～〜]+""")
    private val URL = Regex("""https?://\S+|t\.me/\S+""", RegexOption.IGNORE_CASE)
    private val MENTION = Regex("""[⚜\{]*@\w+[⚜\}]*""")
    private val BRACKET_TAG = Regex("""\[[^\]]{0,24}\]|\{[^\}]{0,24}\}""")
    private val TITLE_LABEL = Regex("""(?iu)\b(?:titre|title|nom)\s*:\s*(.+?)(?=\s*(?:[📝🔰🌐📍📅⚜➣➤]|auteur|score|statut|$))""")
    private val DECORATION_CHARS = Regex("""[\p{So}\p{Sk}\p{Cs}➣➤►▶︎⚜✦★☆●•◆◇■□▪︎─━—_]+""")
    private val LEADING_NOISE = Regex(
        """(?iu)^(?:dans\s*:|nouveau(?:t[ée])?\s*:|new\s*:|(?:manhwa|manhua|manga|webtoon)\s*:)\s*""",
    )
    private val ALIAS_SEPARATOR = Regex("""\s+/{1,2}\s+""")
    private val ALIAS_LIST_SEPARATOR = Regex("""\s*[,;/]\s*""")
    private val ALTERNATIVE_LINE = Regex(
        """(?ium)^[^\p{L}\n]*(?:titres?\s+alternatifs?|nom\(?s?\)?\s+alternatifs?\s*\(?s?\)?|alternative\s+(?:names?|titles?))\s*:\s*(.+)$""",
    )
    private val CHATTER = Regex(
        """(?iu)^\W*(?:svp|stp|merci|bonjour|bonsoir|salut|bonne\s+ann[ée]e|joyeux|joyeuses|rejoignez|rejoins|""" +
            """abonnez|abonne[-\s]toi|partagez|lisez|qui\s|quelqu|pourquoi|c'est\s|ptn|mdr|lol)""",
    )
}
