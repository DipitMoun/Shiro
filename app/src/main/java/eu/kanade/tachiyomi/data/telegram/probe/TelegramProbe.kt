package eu.kanade.tachiyomi.data.telegram.probe

import eu.kanade.tachiyomi.data.telegram.TelegramLog
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramTdlibException
import eu.kanade.tachiyomi.data.telegram.tdlib.sendAwait
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sonde de lecture d'un canal : mesure, ne modifie rien.
 *
 * 1. Infos du canal et nombres de messages par type selon Telegram.
 * 2. Premier message (date de création) et test de la lecture vers l'avant (du plus ancien au plus
 *    récent), avec et sans filtre.
 * 3. Montée en lectures simultanées (1, 2, 4, 8, 16) jusqu'au premier « attends » de Telegram ou
 *    jusqu'à ce que le débit cesse de progresser.
 * 4. Export de la chronologie complète (images avec leur légende, fichiers avec leur nom) au palier
 *    retenu, avec redescente d'un cran à chaque « attends ».
 *
 * Tout est écrit dans le journal Telegram (zone « sonde ») et dans `files/telegram-probe/`.
 */
class TelegramProbe(
    private val client: Client,
    private val chatId: Long,
    private val outDir: File,
    private val onProgress: (String) -> Unit = {},
) {

    private val report = StringBuilder()

    private val floodEvents = AtomicInteger()
    private val pauseMutex = Mutex()

    @Volatile
    private var pausedUntil = 0L

    suspend fun run() {
        outDir.mkdirs()
        val start = System.currentTimeMillis()
        line("Sonde du canal $chatId, ${stamp(start / 1000)}")

        // 1. Infos et comptages.
        val chat = client.sendAwait<TdApi.Chat>(TdApi.GetChat(chatId))
        val lastId = chat.lastMessage?.id ?: 0L
        var isForum = false
        (chat.type as? TdApi.ChatTypeSupergroup)?.let { type ->
            isForum = runCatching {
                client.sendAwait<TdApi.Supergroup>(TdApi.GetSupergroup(type.supergroupId)).isForum
            }.getOrDefault(false)
        }
        line("Titre : ${chat.title} | type=${chat.type::class.java.simpleName} forum=$isForum")
        line("Dernier message : id=$lastId (n° serveur ${lastId shr 20}, ≈ nombre de messages publiés depuis la création, supprimés compris)")
        val counts = LinkedHashMap<ProbeFilter, Int?>()
        for (filter in ProbeFilter.entries) {
            counts[filter] = runCatching {
                client.sendAwait<TdApi.Count>(TdApi.GetChatMessageCount(chatId, null, filter.toTdApi(), false)).count
            }.getOrNull()
        }
        line("Comptages Telegram : " + counts.entries.joinToString { "${it.key.label}=${it.value ?: "?"}" })

        // 2. Premier message et sens de lecture.
        val first = firstMessage()
        if (first == null) {
            line("ÉCHEC : impossible de trouver le premier message, arrêt de la sonde.")
            save()
            return
        }
        line("Premier message : id=${first.id} le ${stamp(first.date.toLong())} (${first.content::class.java.simpleName})")
        val days = ((chat.lastMessage?.date ?: first.date) - first.date) / 86_400
        line("Âge du canal : $days jours")

        val fileFilter = if ((counts[ProbeFilter.VIDEO] ?: 0) > (counts[ProbeFilter.DOCUMENT] ?: 0)) {
            ProbeFilter.VIDEO
        } else {
            ProbeFilter.DOCUMENT
        }
        val forward = testForward(first.id, lastId, fileFilter)
        line(
            if (forward) {
                "Lecture filtrée vers l'avant : OK, la chronologie peut se lire du plus ancien au plus récent."
            } else {
                "Lecture filtrée vers l'avant : NON. Repli : lecture filtrée vers l'arrière par tranches (même volume)."
            },
        )

        // 3. Montée en lectures simultanées.
        val level = ramp(first.id, lastId, fileFilter, forward)
        line("Palier retenu : $level lectures simultanées")

        // 4. Export complet.
        export(first.id, lastId, listOf(ProbeFilter.PHOTO, fileFilter), forward, level, counts)

        line("Durée totale de la sonde : ${(System.currentTimeMillis() - start) / 1000} s, « attends » reçus : ${floodEvents.get()}")
        save()
    }

    // --- 2. Premier message, sens de lecture ---------------------------------------------------

    private suspend fun firstMessage(): TdApi.Message? {
        // Identifiant TDLib du message serveur n° 1 : on demande les messages plus récents que lui.
        for (from in listOf(1L shl 20, 1L)) {
            val page = runCatching {
                call { client.sendAwait<TdApi.Messages>(TdApi.GetChatHistory(chatId, from, -99, 100, false)) }
            }.onFailure { line("GetChatHistory depuis $from : erreur ${it.message}") }.getOrNull() ?: continue
            line("GetChatHistory vers l'avant depuis $from : ${page.messages.size} messages, ids ${page.messages.minOfOrNull { it.id }}..${page.messages.maxOfOrNull { it.id }}")
            page.messages.minByOrNull { it.id }?.let { return it }
        }
        return null
    }

    private suspend fun testForward(firstId: Long, lastId: Long, filter: ProbeFilter): Boolean {
        var ok = true
        for ((label, from) in listOf("début" to firstId, "milieu" to firstId + (lastId - firstId) / 2)) {
            val t0 = System.nanoTime()
            val page = runCatching {
                call { search(filter, from, forward = true) }
            }.onFailure { line("Test vers l'avant ($label, ${filter.label}) : erreur ${it.message}") }.getOrNull()
            if (page == null) {
                ok = false
                continue
            }
            val ids = page.messages.map { it.id }
            val newer = ids.count { it > from }
            val older = ids.count { it < from }
            line(
                "Test vers l'avant ($label, ${filter.label}) depuis $from : ${ids.size} reçus, $newer plus récents, $older plus anciens, " +
                    "${(System.nanoTime() - t0) / 1_000_000} ms, suivant=${page.nextFromMessageId}",
            )
            if (newer == 0) ok = false
        }
        return ok
    }

    // --- 3. Montée en lectures simultanées -------------------------------------------------------

    private suspend fun ramp(firstId: Long, lastId: Long, filter: ProbeFilter, forward: Boolean): Int {
        val levels = listOf(1, 2, 4, 8, 16)
        val slots = levels.sum() + 1
        val width = (lastId - firstId) / slots
        var slot = 0
        var best = 0.0
        var chosen = 1
        line("Montée : ${levels.joinToString(" → ")} lectures, $RAMP_PAGES pages chacune, ${filter.label}, zones distinctes à chaque palier")
        for (level in levels) {
            val floodsBefore = floodEvents.get()
            val latencies = mutableListOf<Long>()
            val latencyMutex = Mutex()
            val read = AtomicInteger()
            val pages = AtomicInteger()
            val errors = AtomicInteger()
            val t0 = System.nanoTime()
            coroutineScope {
                repeat(level) {
                    val zoneStart = firstId + width * slot
                    val zoneEnd = zoneStart + width
                    slot++
                    launch {
                        runCatching {
                            readRange(filter, zoneStart, zoneEnd, forward, RAMP_PAGES, stopOnFlood = true) { msgs, ms ->
                                read.addAndGet(msgs.size)
                                pages.incrementAndGet()
                                latencyMutex.withLock { latencies += ms }
                            }
                        }.onFailure {
                            if (errors.incrementAndGet() == 1 && !(it is TelegramTdlibException && it.code == 429)) {
                                line("Palier $level : erreur ${it.message}")
                            }
                        }
                    }
                }
            }
            val wallMs = (System.nanoTime() - t0) / 1_000_000
            val rate = read.get() * 1000.0 / wallMs.coerceAtLeast(1)
            val sorted = latencies.sorted()
            val floods = floodEvents.get() - floodsBefore
            line(
                "Palier $level : ${pages.get()} pages, ${read.get()} messages en $wallMs ms → ${"%.0f".format(rate)} messages/s | " +
                    "latence page médiane ${sorted.pct(50)} ms, p90 ${sorted.pct(90)} ms, max ${sorted.lastOrNull() ?: 0} ms | " +
                    "« attends » $floods, erreurs ${errors.get()}",
            )
            onProgress("Montée : palier $level, ${"%.0f".format(rate)} messages/s")
            if (floods > 0) {
                line("Telegram demande d'attendre au palier $level : on redescend d'un cran.")
                break
            }
            if (errors.get() > floods) {
                line("Erreurs au palier $level : on garde le palier précédent ($chosen).")
                break
            }
            if (rate < best * RAMP_MIN_GAIN) {
                line("Le palier $level n'apporte pas assez (moins de ${((RAMP_MIN_GAIN - 1) * 100).toInt()} % de mieux) : on s'arrête.")
                if (rate > best) chosen = level
                break
            }
            best = rate
            chosen = level
        }
        return chosen
    }

    // --- 4. Export de la chronologie -------------------------------------------------------------

    private suspend fun export(
        firstId: Long,
        lastId: Long,
        filters: List<ProbeFilter>,
        forward: Boolean,
        startLevel: Int,
        counts: Map<ProbeFilter, Int?>,
    ) {
        val entries = HashMap<Long, JSONObject>()
        val entriesMutex = Mutex()
        val queue = ArrayDeque<Slice>()
        val sliceWidth = (lastId - firstId) / EXPORT_SLICES + 1
        for (filter in filters) {
            var s = firstId
            while (s <= lastId) {
                queue += Slice(filter, s, minOf(s + sliceWidth, lastId + 1))
                s += sliceWidth
            }
        }
        val queueMutex = Mutex()
        val levels = listOf(1, 2, 4, 8, 16)
        val limit = AtomicInteger(startLevel)
        val pages = AtomicInteger()
        val perFilter = filters.associateWith { AtomicInteger() }
        val t0 = System.nanoTime()
        line("Export : ${queue.size} tranches, ${filters.joinToString { it.label }}, départ à ${limit.get()} lectures simultanées")

        coroutineScope {
            repeat(levels.last()) { worker ->
                launch {
                    while (true) {
                        if (worker >= limit.get()) {
                            if (queueMutex.withLock { queue.isEmpty() }) break
                            delay(300)
                            continue
                        }
                        val slice = queueMutex.withLock { queue.removeFirstOrNull() } ?: break
                        val floodsBefore = floodEvents.get()
                        var resumeFrom: Long? = null
                        readRange(
                            slice.filter,
                            slice.start,
                            slice.end,
                            forward,
                            Int.MAX_VALUE,
                            stopOnFlood = false,
                            shouldYield = { worker >= limit.get() },
                            onYield = { cursor -> resumeFrom = cursor },
                        ) { msgs, _ ->
                            pages.incrementAndGet()
                            perFilter.getValue(slice.filter).addAndGet(msgs.size)
                            val done = entriesMutex.withLock {
                                for (m in msgs) entries.getOrPut(m.id) { m.toJson() }
                                entries.size
                            }
                            if (pages.get() % 20 == 0) {
                                onProgress("Export : $done messages, ${limit.get()} lectures simultanées")
                            }
                        }
                        if (floodEvents.get() > floodsBefore) {
                            val current = limit.get()
                            val lower = levels.lastOrNull { it < current } ?: 1
                            if (lower < current && limit.compareAndSet(current, lower)) {
                                line("Export : « attends » reçu, palier $current → $lower")
                            }
                        }
                        resumeFrom?.let { cursor ->
                            val rest = if (forward) Slice(slice.filter, cursor, slice.end) else Slice(slice.filter, slice.start, cursor)
                            queueMutex.withLock { queue.addFirst(rest) }
                        }
                    }
                }
            }
        }
        val wallMs = (System.nanoTime() - t0) / 1_000_000
        line(
            "Export terminé en ${wallMs / 1000} s : ${entries.size} messages uniques, ${pages.get()} pages, palier final ${limit.get()} | " +
                perFilter.entries.joinToString { "${it.key.label} lus=${it.value.get()} (Telegram en compte ${counts[it.key] ?: "?"})" },
        )
        val photos = entries.values.filter { it.getString("k") == "photo" }
        line("Images : ${photos.size}, dont ${photos.count { it.optString("c").isBlank() }} sans légende")

        val file = File(outDir, "${chatId}-timeline.jsonl")
        file.bufferedWriter().use { w ->
            entries.toSortedMap().values.forEach { w.write(it.toString()); w.newLine() }
        }
        line("Chronologie écrite : ${file.absolutePath} (${file.length() / 1024} Ko)")
    }

    // --- Lecture d'une zone ----------------------------------------------------------------------

    /**
     * Lit les messages d'un type entre [start] (inclus) et [end] (exclu), vers l'avant si [forward],
     * sinon vers l'arrière. [onPage] reçoit les messages de la zone et la latence de la page.
     */
    private suspend fun readRange(
        filter: ProbeFilter,
        start: Long,
        end: Long,
        forward: Boolean,
        maxPages: Int,
        stopOnFlood: Boolean,
        shouldYield: () -> Boolean = { false },
        onYield: (Long) -> Unit = {},
        onPage: suspend (List<TdApi.Message>, Long) -> Unit,
    ) {
        // TDLib n'accepte qu'un identifiant au format d'un message (n° serveur × 2^20) : on aligne.
        var cursor = if (forward) maxOf(MESSAGE_STEP, alignDown(start) - MESSAGE_STEP) else alignDown(end)
        var pages = 0
        while (pages < maxPages) {
            if (shouldYield()) {
                onYield(if (forward) cursor + 1 else cursor)
                return
            }
            val t0 = System.nanoTime()
            val page = call(stopOnFlood) { search(filter, cursor, forward) }
            val ms = (System.nanoTime() - t0) / 1_000_000
            pages++
            val inZone = page.messages.filter { it.id in start until end }
            val next = if (forward) {
                page.messages.filter { it.id > cursor }.maxOfOrNull { it.id }
            } else {
                page.messages.filter { it.id < cursor }.minOfOrNull { it.id }
            }
            onPage(inZone, ms)
            if (next == null) return
            if (forward && next >= end) return
            if (!forward && next < start) return
            cursor = next
        }
    }

    private suspend fun search(filter: ProbeFilter, from: Long, forward: Boolean): TdApi.FoundChatMessages =
        client.sendAwait(
            TdApi.SearchChatMessages(
                chatId,
                null,
                "",
                null,
                from,
                if (forward) -99 else 0,
                100,
                filter.toTdApi(),
            ),
        )

    /**
     * Appel TDLib qui respecte les « attends X secondes » de Telegram : toutes les lectures se
     * mettent en pause jusqu'à l'heure demandée. Avec [stopOnFlood], l'erreur remonte au lieu
     * d'attendre (mesure de la montée).
     */
    private suspend fun <T> call(stopOnFlood: Boolean = false, block: suspend () -> T): T {
        var attempts = 0
        while (true) {
            val wait = pausedUntil - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            try {
                return block()
            } catch (e: TelegramTdlibException) {
                if (e.code != 429) throw e
                val seconds = RETRY_AFTER.find(e.message)?.groupValues?.get(1)?.toLongOrNull() ?: 5L
                floodEvents.incrementAndGet()
                pauseMutex.withLock {
                    pausedUntil = maxOf(pausedUntil, System.currentTimeMillis() + seconds * 1000)
                }
                line("« attends » de Telegram : ${seconds} s (${e.message})")
                if (stopOnFlood || ++attempts > MAX_FLOOD_RETRIES) throw e
            }
        }
    }

    // --- Utilitaires -----------------------------------------------------------------------------

    private fun TdApi.Message.toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("d", date)
        val topic = (topicId as? TdApi.MessageTopicForum)?.forumTopicId ?: 0
        if (topic != 0) o.put("t", topic)
        if (mediaAlbumId != 0L) o.put("a", mediaAlbumId.toString())
        when (val c = content) {
            is TdApi.MessagePhoto -> {
                o.put("k", "photo")
                o.put("c", c.caption.text.take(CAPTION_MAX))
            }
            is TdApi.MessageDocument -> {
                o.put("k", "doc")
                o.put("n", c.document.fileName)
                o.put("s", c.document.document.size)
                if (c.caption.text.isNotBlank()) o.put("c", c.caption.text.take(CAPTION_MAX))
            }
            is TdApi.MessageVideo -> {
                o.put("k", "video")
                o.put("n", c.video.fileName)
                o.put("s", c.video.video.size)
                if (c.caption.text.isNotBlank()) o.put("c", c.caption.text.take(CAPTION_MAX))
            }
            else -> o.put("k", content::class.java.simpleName)
        }
        return o
    }

    private fun alignDown(id: Long): Long = maxOf(MESSAGE_STEP, (id shr 20) shl 20)

    private fun List<Long>.pct(p: Int): Long = if (isEmpty()) 0 else this[((size - 1) * p / 100)]

    private fun stamp(epochSeconds: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE)
        .apply { timeZone = TimeZone.getDefault() }
        .format(Date(epochSeconds * 1000))

    private fun line(text: String) {
        TelegramLog.i("sonde", text)
        synchronized(report) { report.append(text).append('\n') }
    }

    private fun save() {
        val file = File(outDir, "${chatId}-summary.txt")
        file.writeText(synchronized(report) { report.toString() })
        TelegramLog.i("sonde", "Résumé écrit : ${file.absolutePath}")
    }

    private data class Slice(val filter: ProbeFilter, val start: Long, val end: Long)

    enum class ProbeFilter(val label: String) {
        DOCUMENT("documents"),
        VIDEO("vidéos"),
        PHOTO("images"),
        ;

        fun toTdApi(): TdApi.SearchMessagesFilter = when (this) {
            DOCUMENT -> TdApi.SearchMessagesFilterDocument()
            VIDEO -> TdApi.SearchMessagesFilterVideo()
            PHOTO -> TdApi.SearchMessagesFilterPhoto()
        }
    }

    private companion object {
        const val MESSAGE_STEP = 1L shl 20
        const val RAMP_PAGES = 8
        const val RAMP_MIN_GAIN = 1.15
        const val EXPORT_SLICES = 48
        const val MAX_FLOOD_RETRIES = 8
        const val CAPTION_MAX = 2000
        val RETRY_AFTER = Regex("""retry after (\d+)""", RegexOption.IGNORE_CASE)
    }
}
