package eu.kanade.tachiyomi.data.telegram.index

import eu.kanade.tachiyomi.data.telegram.TelegramLog
import eu.kanade.tachiyomi.data.telegram.TelegramPreferences
import eu.kanade.tachiyomi.data.telegram.parse.TelegramTitleParser
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramChannelInfo
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramChannelScraper
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramFileMetadata
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramMessageFilter
import eu.kanade.tachiyomi.data.telegram.timeline.AliasJudge
import eu.kanade.tachiyomi.data.telegram.timeline.AnnouncementRead
import eu.kanade.tachiyomi.data.telegram.timeline.AnnouncementReader
import eu.kanade.tachiyomi.data.telegram.timeline.RuleAnnouncementReader
import eu.kanade.tachiyomi.data.telegram.timeline.SegmentSource
import eu.kanade.tachiyomi.data.telegram.timeline.TelegramAdaptiveLimiter
import eu.kanade.tachiyomi.data.telegram.timeline.TelegramSegmenter
import eu.kanade.tachiyomi.data.telegram.timeline.TelegramTimelineReader
import eu.kanade.tachiyomi.data.telegram.timeline.TimelineFile
import eu.kanade.tachiyomi.data.telegram.timeline.TimelineMessage
import eu.kanade.tachiyomi.data.telegram.timeline.TimelineUnit
import eu.kanade.tachiyomi.data.telegram.timeline.TimelineWork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Lecture chronologique d'un canal (décidée le 03/12/2026) : du plus ancien message au plus
 * récent, chaque fichier va dans l'œuvre de la dernière annonce publiée avant lui
 * ([TelegramSegmenter]). L'index est écrit au fil de la lecture (au plus toutes les
 * [CHECKPOINT_MS]) avec le point de reprise, donc une interruption ne perd que quelques secondes.
 *
 * Stockage : le même JSON par canal que le reste de l'appli (les sources le lisent tel quel). Une
 * lecture complète prend de l'ordre d'une minute, ce qui fait quelques écritures par canal.
 */
class TelegramTimelineIndexer(
    private val scraper: TelegramChannelScraper,
    private val store: TelegramIndexStore,
    private val preferences: TelegramPreferences,
    private val resolver: TelegramWorkResolver,
    /** Classement d'un fichier (vidéo, document, rejeté), commun avec l'ancien parcours. */
    private val classify: (TelegramFileMetadata, TelegramMediaKind?, String?) -> TelegramIndexedFile?,
) {
    private val ai: TelegramAiMatcher get() = resolver.ai

    /**
     * Un seul réglage pour toute l'appli : une fois que Telegram a demandé d'attendre, le palier
     * retenu vaut pour les canaux suivants.
     */
    private val limiter = TelegramAdaptiveLimiter(log = { TelegramLog.i("timeline", it) })

    /** Dernier canal rangé, gardé en mémoire : une synchro des nouveautés ne rejoue pas tout. */
    private var live: Channel? = null

    /** Ménages forcés de la mémoire native depuis le démarrage (voir [relieveNativeHeap]). */
    @Volatile
    private var nativeReliefs = 0

    /** Mémoire native restée après le dernier ménage. */
    @Volatile
    private var nativeFloorMb = 0L

    /** Ce qu'on sait d'un canal pendant la lecture : messages utiles et rangement en cours. */
    private class Channel(
        val chatId: Long,
        var cursor: Long,
        val files: HashMap<Long, TelegramIndexedFile>,
        val contexts: HashMap<Long, TelegramContextEntry>,
        val aliasAnswers: HashMap<String, Boolean>,
        var segmenter: TelegramSegmenter,
        var readUntilDate: Long,
        /** Sujets dont le dernier message rangé est une image : le fichier suivant aura besoin de son titre. */
        val afterImage: HashSet<Long> = HashSet(),
    )

    /** Avancement d'une lecture, pour l'écran et la notification. */
    data class Progress(val readUntilDate: Long, val firstDate: Long, val lastDate: Long, val files: Int)

    class Outcome(val index: TelegramChannelIndex, val newFiles: Int, val complete: Boolean)

    /**
     * Lit [chatId] depuis le point de reprise jusqu'au dernier message, ou jusqu'à [budgetMs]. Un
     * index d'un ancien parcours est ignoré : le canal est relu depuis le premier message.
     */
    suspend fun sync(
        chatId: Long,
        info: TelegramChannelInfo,
        existing: TelegramChannelIndex?,
        filters: List<TelegramMessageFilter>,
        kindHint: TelegramMediaKind?,
        budgetMs: Long,
        progress: (Progress) -> Unit,
    ): Outcome {
        val start = System.currentTimeMillis()
        val resume = existing?.takeIf { it.crawlVersion == CRAWL_VERSION }
        val (lastId, lastDate) = scraper.lastMessage(chatId) ?: (0L to 0L)
        // Rien de nouveau depuis la dernière lecture complète : ni rejeu ni réécriture.
        if (resume != null && resume.historyComplete && resume.timelineCursor >= lastId) {
            TelegramLog.d("timeline", "chatId=$chatId à jour (dernier message $lastId déjà lu)")
            return Outcome(resume, 0, complete = true)
        }
        val firstDate = resume?.firstMessageDate?.takeIf { it > 0L }
            ?: runCatching { scraper.firstMessage(chatId)?.second }.getOrNull()
            ?: 0L
        val channel = live?.takeIf { resume != null && it.chatId == chatId && it.cursor == resume.timelineCursor }
            ?: restore(chatId, resume)
        live = channel
        TelegramLog.i(
            "timeline",
            "chatId=$chatId DÉBUT reprise=${channel.cursor} dernier=$lastId fichiers_connus=${channel.files.size} " +
                "images_connues=${channel.contexts.size} lectures_simultanées=${limiter.level} types=$filters",
        )

        val filesBefore = channel.files.size
        var lastWrite = System.currentTimeMillis()
        // Un enregistrement coûte de plus en plus cher à mesure que l'index grossit : on en fait au
        // plus un toutes les 15 s, et jamais plus d'un cinquième du temps de lecture.
        var checkpointEvery = CHECKPOINT_MS
        var rangingMs = 0L
        var writingMs = 0L
        var stopped = false
        if (channel.cursor < lastId) {
            val reader = TelegramTimelineReader(
                source = scraper.timelineSource(chatId),
                filters = filters.map { it.name },
                limiter = limiter,
                log = { TelegramLog.i("timeline", "chatId=$chatId $it") },
            )
            try {
                reader.read(channel.cursor, lastId) { windowEnd, items ->
                    val rangingStart = System.currentTimeMillis()
                    val batch = ArrayList<TimelineMessage>(items.size)
                    for (item in items) {
                        if (item.image) {
                            val context = TelegramContextEntry(
                                messageId = item.id,
                                text = item.caption,
                                threadId = item.threadId,
                                image = true,
                                albumId = item.albumId,
                                date = item.date,
                            )
                            channel.contexts[item.id] = context
                            batch += context.toMessage()
                        } else {
                            val file = item.file?.let { classify(it, kindHint, info.username) } ?: continue
                            channel.files[file.messageId] = file
                            batch += file.toMessage()
                        }
                        channel.readUntilDate = maxOf(channel.readUntilDate, item.date)
                    }
                    val prepared = feed(channel.segmenter, batch, channel.afterImage)
                    keepParses(channel.files, batch, prepared)
                    channel.cursor = windowEnd
                    rangingMs += System.currentTimeMillis() - rangingStart
                    progress(Progress(channel.readUntilDate, firstDate, lastDate, channel.files.size))
                    val now = System.currentTimeMillis()
                    if (now - lastWrite >= checkpointEvery) {
                        write(chatId, info, existing, channel, lastId, firstDate, lastDate)
                        lastWrite = System.currentTimeMillis()
                        val cost = lastWrite - now
                        writingMs += cost
                        checkpointEvery = maxOf(CHECKPOINT_MS, cost * 5)
                        TelegramLog.d(
                            "timeline",
                            "chatId=$chatId point de reprise ${channel.cursor} (${channel.files.size} fichiers, enregistré en $cost ms)",
                        )
                    }
                    if (now - start >= budgetMs) throw BudgetReached()
                }
            } catch (_: BudgetReached) {
                stopped = true
                TelegramLog.i("timeline", "chatId=$chatId temps imparti atteint, reprise au prochain passage depuis ${channel.cursor}")
            }
        }
        val index = write(chatId, info, existing, channel, lastId, firstDate, lastDate)
        TelegramLog.i(
            "timeline",
            "chatId=$chatId FIN en ${(System.currentTimeMillis() - start) / 1000} s : fichiers=${index.files.size} " +
                "(+${channel.files.size - filesBefore}) œuvres=${index.works.size} images=${channel.contexts.size} " +
                "complet=${index.historyComplete} rangement=${rangingMs / 1000} s enregistrements=${writingMs / 1000} s " +
                "lectures_simultanées=${limiter.level}${if (limiter.settled) " (palier retenu)" else ""} " +
                "mémoire_native=${NativeHeap.allocatedMb()} Mo ménages=$nativeReliefs",
        )
        channel.segmenter.warnings.takeLast(10).forEach { TelegramLog.d("timeline", "chatId=$chatId alerte: $it") }
        return Outcome(index, channel.files.size - filesBefore, complete = !stopped && index.historyComplete)
    }

    /**
     * Les légendes des images qui précèdent des fichiers, relues par l'IA (titre exact, autres titres,
     * pub ou non), puis les titres que les fichiers rattachent à une œuvre confirmés (« même œuvre ? »).
     * Le canal est ensuite rangé à nouveau. Rien n'est perdu si le service ne répond pas : les règles
     * restent, et la passe reprend plus tard. Retourne vrai si le rangement a changé.
     */
    suspend fun aiPass(chatId: Long, rebuild: suspend (suspend () -> Unit) -> Unit): Boolean {
        val index = store.channel(chatId) ?: return false
        if (index.crawlVersion != CRAWL_VERSION || !index.historyComplete || index.aiPassDone) return false
        if (!ai.available) {
            TelegramLog.d("timeline", "chatId=$chatId IA en pause : passe reportée, rangement inchangé")
            return false
        }
        val start = System.currentTimeMillis()
        val consulted = consultedCaptions(index)
        val pending = consulted.filter { caption -> index.contexts.none { it.text == caption && it.ai != null } }
        TelegramLog.i("timeline", "chatId=$chatId IA: ${consulted.size} légendes d'annonce, ${pending.size} à lire")

        val readings = java.util.concurrent.ConcurrentHashMap<String, TelegramAnnouncementAi>()
        val interrupted = java.util.concurrent.atomic.AtomicBoolean(false)
        coroutineScope {
            val gate = Semaphore(AI_CONCURRENCY)
            pending.chunked(TelegramAiMatcher.ANNOUNCE_BATCH).map { batch ->
                async {
                    gate.withPermit {
                        if (interrupted.get()) return@withPermit
                        val answers = ai.readAnnouncements(batch)
                        if (answers == null) {
                            interrupted.set(true)
                            return@withPermit
                        }
                        batch.forEachIndexed { i, caption ->
                            val r = answers[i] ?: return@forEachIndexed
                            if (!r.ok) return@forEachIndexed
                            readings[caption] = TelegramAnnouncementAi(r.a, r.t, r.al)
                        }
                    }
                }
            }.awaitAll()
        }
        val known = HashMap<String, TelegramAnnouncementAi>()
        index.contexts.forEach { c -> c.ai?.let { known[c.text] = it } }
        known.putAll(readings)
        val failed = interrupted.get()
        val differs = readings.count { (caption, r) ->
            val rule = RuleAnnouncementReader.read(caption)
            rule.isAnnouncement != r.announces || (r.announces && rule.title != r.title)
        }
        TelegramLog.i(
            "timeline",
            "chatId=$chatId IA: ${readings.size} lues en ${(System.currentTimeMillis() - start) / 1000} s, " +
                "$differs différentes des règles${if (failed) " (service interrompu, suite plus tard)" else ""}",
        )
        readings.entries.filter { (caption, r) -> RuleAnnouncementReader.read(caption).title != r.title }.take(15).forEach { (caption, r) ->
            TelegramLog.d(
                "timeline",
                "chatId=$chatId IA « ${TelegramLog.clip(caption.replace('\n', ' '), 70)} » → " +
                    "${if (r.announces) "« ${r.title} »" else "pas une annonce"} (règles : « ${RuleAnnouncementReader.read(caption).title} »)",
            )
        }

        // Les lectures sont enregistrées tout de suite : une passe coupée pendant les questions qui
        // suivent (budget du passage, appli tuée) ne les perd pas.
        if (readings.isNotEmpty()) {
            rebuild {
                val latest = store.channel(chatId) ?: return@rebuild
                val contexts = latest.contexts.map { c -> if (c.ai == null) readings[c.text]?.let { c.copy(ai = it) } ?: c else c }
                store.writeChannel(latest.copy(contexts = contexts))
                // Rangé tout de suite, mémoire comprise : une mise à jour des fiches par palier repart
                // de la mémoire et effacerait sinon ces lectures.
                rebuildLocked(chatId, resegment = true)
            }
        }

        // Titres que les fichiers rattachent à une œuvre : l'IA confirme, puis on range à nouveau.
        val answers = HashMap(index.aliasAnswers)
        // Trouver les titres à rattacher demande un rangement complet (plusieurs secondes) : seulement
        // si le service répond encore.
        val questions = if (!ai.available) {
            emptyList()
        } else {
            segment(index.files, index.contexts, known, answers).aliasCandidates
                .map { (work, title) -> title to work.title }.distinct()
                .filter { (title, work) -> "$title|$work" !in answers }
                .take(MAX_ALIAS_QUESTIONS)
        }
        for ((title, work) in questions) {
            val verdict = ai.sameWork(work, title, TelegramMediaKind.DOCUMENT) ?: break
            answers["$title|$work"] = verdict
        }
        if (questions.isNotEmpty()) {
            TelegramLog.i("timeline", "chatId=$chatId IA: ${questions.size} titres à rattacher, oui=${answers.values.count { it }}")
        }

        // Rien de nouveau : ni réécriture ni nouveau rangement (avant, chaque passage rejouait tout).
        if (readings.isEmpty() && answers == index.aliasAnswers) {
            if (!failed) {
                rebuild {
                    store.channel(chatId)?.takeIf { !it.aiPassDone }?.let { store.writeChannel(it.copy(aiPassDone = true)) }
                }
            }
            return false
        }

        var changed = false
        rebuild {
            val latest = store.channel(chatId) ?: return@rebuild
            val contexts = latest.contexts.map { c -> if (c.ai == null) readings[c.text]?.let { c.copy(ai = it) } ?: c else c }
            val updated = latest.copy(
                contexts = contexts,
                aliasAnswers = answers,
                aiPassDone = !failed,
            )
            store.writeChannel(updated)
            // Les lectures sont déjà rangées : un second rangement seulement pour de nouvelles réponses.
            if (answers != index.aliasAnswers) rebuildLocked(chatId, resegment = true)
            changed = readings.isNotEmpty() || questions.isNotEmpty()
        }
        return changed
    }

    /**
     * Range à nouveau un canal depuis son index, sans réseau : après la passe IA, après une
     * reconnaissance (fusion des œuvres de même fiche AniList), après un changement de réglage.
     * Appelé sous le verrou du gestionnaire.
     */
    suspend fun rebuildLocked(chatId: Long, resegment: Boolean = false) {
        val index = store.channel(chatId) ?: return
        if (index.crawlVersion != CRAWL_VERSION) return
        // Après une reconnaissance, seules les fiches changent : le rangement en mémoire reste bon, on
        // ne refait que les œuvres. Il n'est rejoué que si l'IA a changé la lecture des annonces.
        val current = live?.takeIf { !resegment && it.chatId == chatId && it.cursor == index.timelineCursor }
        if (current != null) TelegramLog.d("timeline", "chatId=$chatId rangement en mémoire réutilisé (fiches seules)")
        val channel = current ?: restore(chatId, index)
        live = channel
        val info = TelegramChannelInfo(
            id = chatId,
            title = index.title,
            username = index.username,
            isChannel = index.isChannel,
            isMember = index.isMember ?: true,
            isForum = index.isForum,
            photoPath = index.photoPath,
        )
        write(chatId, info, index, channel, index.lastMessageId, index.firstMessageDate, index.lastMessageDate)
    }

    /** Oublie l'état en mémoire (canal supprimé, remise à zéro). */
    fun forget(chatId: Long? = null) {
        if (chatId == null || live?.chatId == chatId) live = null
    }

    // ------------------------------------------------------------------
    // Rangement
    // ------------------------------------------------------------------

    private suspend fun restore(chatId: Long, index: TelegramChannelIndex?): Channel {
        if (index == null) {
            return Channel(chatId, 0L, HashMap(), HashMap(), HashMap(), newSegmenter(emptyMap(), emptyMap()), 0L)
        }
        val start = System.currentTimeMillis()
        val files = index.files.associateByTo(HashMap()) { it.messageId }
        val contexts = index.contexts.filter { it.image }.associateByTo(HashMap()) { it.messageId }
        val ai = HashMap<String, TelegramAnnouncementAi>()
        contexts.values.forEach { c -> c.ai?.let { ai[c.text] = it } }
        val answers = HashMap(index.aliasAnswers)
        val afterImage = HashSet<Long>()
        val reused = files.values.count { it.nameParse?.version == PARSE_VERSION }
        val segmenter = segment(files.values.toList(), contexts.values, ai, answers, afterImage) { messages, prepared ->
            keepParses(files, messages, prepared)
        }
        TelegramLog.d(
            "timeline",
            "chatId=$chatId rangement rejoué : ${files.size} fichiers ($reused analyses reprises), ${contexts.size} images " +
                "en ${System.currentTimeMillis() - start} ms ($lastFeedTiming), mémoire native ${NativeHeap.allocatedMb()} Mo",
        )
        return Channel(chatId, index.timelineCursor, files, contexts, answers, segmenter, index.readUntilDate, afterImage)
    }

    private suspend fun segment(
        files: Collection<TelegramIndexedFile>,
        contexts: Collection<TelegramContextEntry>,
        ai: Map<String, TelegramAnnouncementAi>,
        answers: Map<String, Boolean>,
        afterImage: HashSet<Long> = HashSet(),
        onPrepared: (List<TimelineMessage>, Array<TimelineFile?>) -> Unit = { _, _ -> },
    ): TelegramSegmenter {
        val messages = ArrayList<TimelineMessage>(files.size + contexts.size)
        val known = HashMap<Long, TelegramNameParse>()
        files.forEach { file ->
            messages += file.toMessage()
            file.nameParse?.takeIf { it.version == PARSE_VERSION }?.let { known[file.messageId] = it }
        }
        contexts.forEach { if (it.image) messages += it.toMessage() }
        messages.sortBy { it.id }
        val segmenter = newSegmenter(ai, answers)
        onPrepared(messages, feed(segmenter, messages, afterImage, known::get))
        return segmenter
    }

    /** Garde l'analyse de chaque nom avec son fichier, pour la prochaine reprise. */
    private fun keepParses(
        files: HashMap<Long, TelegramIndexedFile>,
        messages: List<TimelineMessage>,
        prepared: Array<TimelineFile?>,
    ) {
        messages.forEachIndexed { i, m ->
            val tf = prepared[i] ?: return@forEachIndexed
            val file = files[m.id] ?: return@forEachIndexed
            val parse = tf.toParse()
            if (file.nameParse != parse) files[m.id] = file.copy(nameParse = parse)
        }
    }

    /**
     * Range [messages] (dans l'ordre) : l'analyse des noms de fichiers, la partie lente, se fait en
     * parallèle sur tous les cœurs ; seul l'enchaînement des annonces reste séquentiel.
     */
    private suspend fun feed(
        segmenter: TelegramSegmenter,
        messages: List<TimelineMessage>,
        afterImage: HashSet<Long>,
        known: (Long) -> TelegramNameParse? = { null },
    ): Array<TimelineFile?> {
        val prepared = arrayOfNulls<TimelineFile>(messages.size)
        if (messages.isEmpty()) return prepared
        val needsTitle = BooleanArray(messages.size)
        messages.forEachIndexed { i, m ->
            if (m.image) {
                afterImage += m.topicId
            } else {
                needsTitle[i] = afterImage.remove(m.topicId)
            }
        }
        // Par blocs : entre deux blocs, la mémoire native laissée par les regex (rendue seulement au
        // passage du ramasse-miettes) est contrôlée avant de continuer.
        val t0 = System.currentTimeMillis()
        var reliefMs = 0L
        for (blockStart in messages.indices step PREPARE_BLOCK) {
            val block = blockStart until minOf(blockStart + PREPARE_BLOCK, messages.size)
            withContext(Dispatchers.Default) {
                block.chunked(PREPARE_CHUNK).map { chunk ->
                    async {
                        for (i in chunk) {
                            val m = messages[i]
                            if (m.image) continue
                            val reused = known(m.id)?.toFile(m)
                            prepared[i] = when {
                                reused == null -> segmenter.prepare(m, needsTitle[i])
                                needsTitle[i] -> segmenter.titled(reused)
                                else -> reused
                            }
                        }
                    }
                }.awaitAll()
            }
            val r = System.currentTimeMillis()
            relieveNativeHeap()
            reliefMs += System.currentTimeMillis() - r
        }
        val t1 = System.currentTimeMillis()
        messages.forEachIndexed { i, m -> segmenter.accept(m, prepared[i]) }
        lastFeedTiming = "analyse ${t1 - t0 - reliefMs} ms, ménage $reliefMs ms, enchaînement ${System.currentTimeMillis() - t1} ms"
        return prepared
    }

    /** Détail du dernier rangement, pour le journal. */
    @Volatile
    private var lastFeedTiming = ""

    /**
     * Les regex d'Android (ICU) allouent hors du tas Java et ne rendent cette mémoire qu'au passage
     * du ramasse-miettes, qui ne la voit presque pas : en rangeant des dizaines de milliers de noms
     * d'affilée, elle montait à 1 Go et Android tuait l'appli. Au-delà du seuil, on force le passage.
     */
    private suspend fun relieveNativeHeap() {
        val before = NativeHeap.allocatedMb()
        // Ce que le ménage ne rend pas (TDLib, caches) forme un plancher : on ne réagit qu'à ce qui
        // s'accumule au-dessus.
        if (before < maxOf(NATIVE_SOFT_LIMIT_MB, nativeFloorMb + NATIVE_GROWTH_MB)) return
        for (attempt in 1..3) {
            Runtime.getRuntime().gc()
            delay(NATIVE_RELIEF_WAIT_MS)
            if (NativeHeap.allocatedMb() < before - NATIVE_GROWTH_MB / 2) break
        }
        nativeFloorMb = NativeHeap.allocatedMb()
        nativeReliefs++
        if (nativeReliefs == 1 || nativeReliefs % 20 == 0) {
            TelegramLog.d("timeline", "mémoire native $before Mo → ${NativeHeap.allocatedMb()} Mo après ménage (fois=$nativeReliefs)")
        }
    }

    private fun newSegmenter(ai: Map<String, TelegramAnnouncementAi>, answers: Map<String, Boolean>): TelegramSegmenter {
        val reader = AnnouncementReader { caption ->
            val read = ai[caption]
            when {
                read == null -> RuleAnnouncementReader.read(caption)
                !read.announces -> AnnouncementRead(false)
                else -> AnnouncementRead(true, read.title, read.aliases)
            }
        }
        return TelegramSegmenter(reader, AliasJudge { announced, work -> answers["$announced|$work"] })
    }

    /** Légendes des images suivies d'un fichier (avant l'image suivante du même sujet) : ce sont elles qui comptent. */
    private fun consultedCaptions(index: TelegramChannelIndex): List<String> {
        val messages = ArrayList<TimelineMessage>()
        index.files.forEach { messages += it.toMessage() }
        index.contexts.forEach { if (it.image) messages += it.toMessage() }
        messages.sortBy { it.id }
        val pendingByTopic = HashMap<Long, MutableList<String>>()
        val lastAlbum = HashMap<Long, Long>()
        val out = LinkedHashSet<String>()
        for (m in messages) {
            if (m.image) {
                val list = pendingByTopic[m.topicId]
                val sameAlbum = list != null && m.albumId != 0L && lastAlbum[m.topicId] == m.albumId
                if (sameAlbum) list!! += m.caption else pendingByTopic[m.topicId] = mutableListOf(m.caption)
                lastAlbum[m.topicId] = m.albumId
            } else {
                pendingByTopic.remove(m.topicId)?.forEach { if (it.isNotBlank()) out += it }
            }
        }
        return out.toList()
    }

    // ------------------------------------------------------------------
    // Index
    // ------------------------------------------------------------------

    private fun write(
        chatId: Long,
        info: TelegramChannelInfo,
        existing: TelegramChannelIndex?,
        channel: Channel,
        lastId: Long,
        firstDate: Long,
        lastDate: Long,
    ): TelegramChannelIndex {
        val (works, files) = buildWorks(chatId, channel, existing)
        val complete = channel.cursor >= lastId
        val index = TelegramChannelIndex(
            chatId = chatId,
            title = info.title,
            username = info.username,
            isChannel = info.isChannel,
            lastMessageId = lastId,
            lastSyncAt = System.currentTimeMillis(),
            indexVersion = TelegramIndexManager.INDEX_VERSION,
            newestScannedMessageId = channel.cursor,
            oldestScannedMessageId = 0L,
            messagesScanned = channel.files.size + channel.contexts.size,
            historyComplete = complete,
            isMember = info.isMember,
            isForum = info.isForum,
            needsRescan = false,
            photoPath = info.photoPath ?: existing?.photoPath,
            files = files.sortedByDescending { it.date },
            works = works.sortedBy { it.title.lowercase() },
            contexts = channel.contexts.values.sortedBy { it.messageId },
            contextsScanned = true,
            crawlVersion = CRAWL_VERSION,
            expectedFiles = 0,
            timelineCursor = channel.cursor,
            firstMessageDate = firstDate,
            readUntilDate = if (complete) maxOf(channel.readUntilDate, lastDate) else channel.readUntilDate,
            lastMessageDate = lastDate,
            aiPassDone = existing?.takeIf { it.crawlVersion == CRAWL_VERSION && it.timelineCursor == channel.cursor }?.aiPassDone == true,
            aliasAnswers = channel.aliasAnswers,
        )
        store.writeChannel(index)
        return index
    }

    /** Un fichier rangé, prêt pour l'index. */
    private class Placed(
        val file: TelegramIndexedFile,
        val unitKey: String?,
        var duplicate: Boolean,
    )

    private class Group(
        val id: String,
        val firstAnnouncement: Long,
        val work: TimelineWork?,
        val title: String,
        val season: Int?,
        val kind: TelegramMediaKind,
        val placed: MutableList<Placed>,
        var metadata: TelegramResolvedWork,
        val aliases: MutableSet<String>,
        val dates: MutableSet<Long>,
    )

    private fun buildWorks(
        chatId: Long,
        channel: Channel,
        existing: TelegramChannelIndex?,
    ): Pair<List<TelegramWorkEntry>, List<TelegramIndexedFile>> {
        val forced = preferences.forcedWork(chatId)
        val previous = existing?.works.orEmpty().associateBy { it.id }
        val seasonOfTitle = HashMap<String, Int?>()
        fun announcedSeason(title: String) = seasonOfTitle.getOrPut(title) {
            TelegramTitleParser.parse(null, title, TelegramTitleParser.Kind.VIDEO).season
        }

        fun withoutSeason(title: String): String {
            val parsed = TelegramTitleParser.parse(null, title, TelegramTitleParser.Kind.VIDEO)
            return if (parsed.season != null && parsed.title.isNotBlank()) parsed.title else title
        }

        val groups = LinkedHashMap<String, Group>()
        fun groupFor(work: TimelineWork?, firstId: Long, kind: TelegramMediaKind, season: Int?): Group {
            // Un épisode porte sa saison à part : « Jigokuraku saison 02 VF » devient « Jigokuraku », saison 2.
            val title = forced ?: work?.title?.let { if (kind == TelegramMediaKind.VIDEO) withoutSeason(it) else it }?.let(::tidy) ?: UNSORTED_TITLE
            val prefix = if (kind == TelegramMediaKind.VIDEO) "v" else "w"
            val slug = when {
                forced != null -> TelegramTitleParser.slug(forced)
                work == null -> TelegramTitleParser.slug(UNSORTED_TITLE)
                else -> "$prefix$firstId"
            }
            val id = "$chatId:$slug:${season ?: 0}"
            return groups.getOrPut(id) {
                Group(id, firstId, work, title, season, kind, mutableListOf(), TelegramResolvedWork(query = title, title = title), LinkedHashSet(), LinkedHashSet())
            }
        }

        val unitsByWork = HashMap<TimelineWork, Map<Long, TimelineUnit>>()
        val unnumberedByWork = HashMap<TimelineWork, Set<Long>>()
        for (segment in channel.segmenter.segments) {
            val work = segment.work
            val units = work?.let { w -> unitsByWork.getOrPut(w) { w.units.associateBy { it.file.message.id } } }
            val unnumbered = work?.let { w -> unnumberedByWork.getOrPut(w) { w.unnumbered.mapTo(HashSet()) { it.message.id } } }
            val firstId = work?.segments?.first()?.announcementId ?: 0L
            for (tf in segment.files) {
                val file = channel.files[tf.message.id] ?: continue
                val season = if (file.mediaKind == TelegramMediaKind.VIDEO) {
                    file.season ?: tf.season ?: announcedSeason(segment.title)
                } else {
                    null
                }
                val group = groupFor(work, firstId, file.mediaKind, season)
                val unit = units?.get(tf.message.id)
                group.placed += Placed(
                    file = placedFile(file, tf, unit, season),
                    unitKey = unit?.key,
                    duplicate = work != null && unit == null && tf.message.id !in unnumbered!!,
                )
                if (work != null) {
                    group.aliases += work.titles.keys
                    if (segment.source != SegmentSource.UNSORTED) group.dates += segment.date
                }
            }
        }

        // Fiches déjà connues (cache du résolveur, index précédent) : aucun appel réseau ici.
        for (group in groups.values) {
            if (group.work == null) continue
            val candidates = listOf(group.title) + group.aliases.filter { it != group.title }
            // Fiche retirée (choix du modèle trop peu sûr) : l'index précédent ne la redonne pas.
            val revoked = candidates.any { resolver.revoked(it, group.season, group.kind, forced) }
            val previousWork = previous[group.id]?.takeIf { !revoked }
            val prior = previousWork?.takeIf { it.anilistId != null || it.providerId != null }
            group.metadata = prior?.toResolved()
                ?: candidates.asSequence()
                    .mapNotNull { resolver.peek(it, group.season, group.kind, forced) }
                    .firstOrNull { it.anilistId != null || it.providerId != null }
                ?: resolver.peek(group.title, group.season, group.kind, forced)
                ?: previousWork?.toResolved()
                ?: if (revoked) TelegramResolvedWork(query = group.title, title = group.title) else group.metadata
        }

        // Deux œuvres du canal qui pointent vers la même fiche sont la même œuvre : la plus ancienne garde l'identifiant.
        val merged = groups.values
            .groupBy { g ->
                val m = g.metadata
                when {
                    g.work == null -> "id:${g.id}"
                    m.anilistId != null -> "${g.kind}:a:${m.anilistId}:${g.season ?: 0}"
                    m.providerId != null -> "${g.kind}:${m.provider}:${m.providerId}:${g.season ?: 0}"
                    else -> "id:${g.id}"
                }
            }
            .values
            .map { same ->
                if (same.size == 1) return@map same.first()
                val head = same.minBy { it.firstAnnouncement }
                same.filter { it !== head }.forEach { other ->
                    head.placed += other.placed
                    head.aliases += other.aliases
                    head.aliases += other.title
                    head.dates += other.dates
                }
                // Un tome ou des chapitres présents dans les deux : le premier publié reste.
                head.placed.sortBy { it.file.messageId }
                val seen = HashSet<String>()
                head.placed.forEach { p -> if (!p.duplicate && p.unitKey != null && !seen.add(p.unitKey)) p.duplicate = true }
                head
            }

        val files = ArrayList<TelegramIndexedFile>(channel.files.size)
        val works = merged.map { group ->
            val kept = group.placed.filterNot { it.duplicate }
            group.placed.forEach { p -> files += p.file.copy(workId = group.id, title = group.title, duplicate = p.duplicate) }
            val meta = group.metadata
            TelegramWorkEntry(
                id = group.id,
                chatId = chatId,
                mediaKind = group.kind,
                title = meta.title?.takeIf { it.isNotBlank() && group.work != null } ?: group.title,
                baseTitle = group.title,
                season = group.season,
                anilistId = meta.anilistId,
                provider = meta.provider,
                providerId = meta.providerId,
                coverUrl = meta.coverUrl,
                description = meta.description,
                genres = meta.genres,
                year = meta.year,
                totalEpisodes = meta.totalEpisodes,
                status = meta.status,
                matchScore = if (meta.failed) -1.0 else meta.score,
                candidates = meta.candidates,
                fileCount = kept.size,
                episodeCount = kept.mapNotNull { it.unitKey }.distinct().size + kept.count { it.unitKey == null },
                lastFileDate = group.placed.maxOfOrNull { it.file.date } ?: 0L,
                aliases = group.aliases.map(::tidy).filter { it.isNotBlank() && !isNumbered(it, group.title) }.distinct().take(MAX_ALIASES),
                announcementDates = group.dates.sorted(),
            )
        }.filter { it.fileCount > 0 }
        return works to files
    }

    /** Numéros lus par le rangement (un numéro nu dans une œuvre en tomes devient un tome). */
    private fun placedFile(
        file: TelegramIndexedFile,
        tf: TimelineFile,
        unit: TimelineUnit?,
        season: Int?,
    ): TelegramIndexedFile = if (file.mediaKind == TelegramMediaKind.VIDEO) {
        file.copy(season = season, episode = file.episode ?: tf.chapterStart, episodeEnd = file.episodeEnd ?: tf.chapterEnd)
    } else {
        file.copy(
            volume = unit?.volume ?: tf.volume,
            chapterStart = if (unit != null) unit.chapterStart else tf.chapterStart,
            chapterEnd = if (unit != null) unit.chapterEnd else tf.chapterEnd,
        )
    }

    private fun tidy(title: String) = title.trim().trim('.', ',', ' ')

    /** « Berserk T36 », « Berserk chapitre 381 », « Berserk 1-42 » : le titre lui-même avec un numéro, pas un autre titre. */
    private fun isNumbered(alias: String, title: String): Boolean {
        if (alias.equals(title, ignoreCase = true)) return true
        if (!alias.startsWith(title, ignoreCase = true)) return false
        return NUMBERED_REST.matches(alias.substring(title.length))
    }

    private fun TelegramWorkEntry.toResolved() = TelegramResolvedWork(
        query = baseTitle,
        anilistId = anilistId,
        providerId = providerId,
        provider = provider,
        title = title,
        coverUrl = coverUrl,
        description = description,
        genres = genres,
        year = year,
        totalEpisodes = totalEpisodes,
        status = status,
        score = matchScore,
        candidates = candidates,
        resolvedAt = 1L,
    )

    private class BudgetReached : RuntimeException()

    companion object {
        /** Version du parcours chronologique : un index plus ancien est relu depuis le premier message. */
        const val CRAWL_VERSION = 2

        /** Écriture de l'index au plus toutes les 15 s pendant une lecture. */
        const val CHECKPOINT_MS = 15_000L

        /** Appels simultanés à la passerelle IA pendant la relecture des légendes. */
        const val AI_CONCURRENCY = 4
        const val MAX_ALIAS_QUESTIONS = 60
        const val MAX_ALIASES = 8

        /** Fichiers analysés par tâche parallèle. */
        const val PREPARE_CHUNK = 256

        /** Fichiers analysés entre deux contrôles de la mémoire native. */
        const val PREPARE_BLOCK = 2048

        /** Version de l'analyse des noms gardée dans l'index ([TelegramNameParse]) : à changer avec le parser. */
        const val PARSE_VERSION = 1

        /** Mémoire native au-delà de laquelle le rangement force un passage du ramasse-miettes. */
        const val NATIVE_SOFT_LIMIT_MB = 160L
        const val NATIVE_RELIEF_WAIT_MS = 60L

        /** Croissance au-dessus du plancher qui déclenche un ménage. */
        const val NATIVE_GROWTH_MB = 128L
        private val NUMBERED_REST = Regex("""(?i)^[\s\-–:]*(?:t|tome|tomes|vol|volume|ch|chap|chapitre|chapter|c|#)?\.?\s*\d[\d\s\-–]*$""")
    }
}

internal fun TelegramIndexedFile.toMessage() = TimelineMessage(
    id = messageId,
    date = date,
    image = false,
    fileName = fileName,
    albumId = albumId,
    topicId = threadId,
    video = mediaKind == TelegramMediaKind.VIDEO,
)

internal fun TelegramContextEntry.toMessage() = TimelineMessage(
    id = messageId,
    date = date,
    image = true,
    caption = text,
    albumId = albumId,
    topicId = threadId,
)

internal fun TimelineFile.toParse() = TelegramNameParse(
    version = TelegramTimelineIndexer.PARSE_VERSION,
    volume = volume,
    start = chapterStart,
    end = chapterEnd,
    bare = bare,
    season = season,
    title = title,
    titled = titled,
)

internal fun TelegramNameParse.toFile(message: TimelineMessage) = TimelineFile(
    message = message,
    volume = volume,
    chapterStart = start,
    chapterEnd = end,
    bare = bare,
    season = season,
    title = title,
    titled = titled,
)

/** Mémoire native allouée (malloc), en Mo ; 0 hors d'Android (tests JVM). */
private object NativeHeap {
    @Volatile
    private var available = true

    fun allocatedMb(): Long {
        if (!available) return 0L
        return try {
            android.os.Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)
        } catch (_: Throwable) {
            available = false
            0L
        }
    }
}
