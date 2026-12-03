package eu.kanade.tachiyomi.data.telegram.timeline

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/** Une page de messages d'un type, renvoyée par Telegram (ou par un faux pour les tests). */
class TimelinePage<M>(
    /** Messages de la page, dans n'importe quel ordre. */
    val messages: List<M>,
)

/** Telegram demande d'attendre avant de recommencer (`FLOOD_WAIT`, code 429). */
class TimelineFloodWait(val seconds: Long) : Exception("attendre $seconds s")

/**
 * Accès aux messages d'un canal par type. [forward] : messages plus récents que [fromId] (exclu).
 * Les identifiants passés sont toujours au format d'un message (n° serveur × 2^20).
 */
interface TimelinePageSource<M> {
    suspend fun page(filter: String, fromId: Long): TimelinePage<M>
    fun idOf(message: M): Long
}

/**
 * Nombre de lectures simultanées : monte tant que le débit progresse nettement, redescend d'un cran
 * au premier « attends » de Telegram et s'y tient. Chaque changement est signalé via [log].
 */
class TelegramAdaptiveLimiter(
    start: Int = 2,
    private val levels: List<Int> = listOf(1, 2, 4, 8),
    private val minGain: Double = 1.15,
    private val log: (String) -> Unit = {},
) {
    @Volatile
    var level: Int = start
        private set

    /** Vrai quand le palier est trouvé : plus de montée. */
    @Volatile
    var settled: Boolean = false
        private set

    private var bestRate = 0.0

    /** Fin d'une fenêtre lue sans « attends » : [rate] en messages par seconde. */
    @Synchronized
    fun onWindow(rate: Double) {
        if (settled) return
        if (bestRate > 0.0 && rate < bestRate * minGain) {
            settled = true
            // Le palier précédent allait presque aussi vite : on y revient, moins de pression sur le compte.
            val lower = levels.lastOrNull { it < level }
            if (lower != null) {
                log("lectures simultanées $level → $lower (gain trop faible à $level : ${rate.toInt()} contre ${bestRate.toInt()} messages/s)")
                level = lower
            } else {
                log("lectures simultanées : palier $level retenu (${rate.toInt()} messages/s)")
            }
            return
        }
        bestRate = maxOf(bestRate, rate)
        val higher = levels.firstOrNull { it > level }
        if (higher == null) {
            settled = true
            log("lectures simultanées : palier maximal $level (${rate.toInt()} messages/s)")
        } else {
            log("lectures simultanées $level → $higher (${rate.toInt()} messages/s)")
            level = higher
        }
    }

    /** Telegram a demandé d'attendre : un cran plus bas, et on s'y tient. */
    @Synchronized
    fun onFlood(seconds: Long) {
        val lower = levels.lastOrNull { it < level } ?: level
        log("Telegram demande d'attendre $seconds s : lectures simultanées $level → $lower")
        level = lower
        settled = true
    }
}

/**
 * Lit un canal du plus ancien au plus récent par fenêtres. Une fenêtre est une plage d'identifiants
 * découpée en tranches ; les tranches (× types de message) sont lues en parallèle selon le
 * [limiter], puis la fenêtre est rendue triée par identifiant. La fenêtre suivante ne commence
 * qu'après : l'appelant range les messages dans l'ordre, et peut reprendre après la dernière
 * fenêtre rendue.
 */
class TelegramTimelineReader<M>(
    private val source: TimelinePageSource<M>,
    private val filters: List<String>,
    private val limiter: TelegramAdaptiveLimiter,
    private val sliceWidth: Long = DEFAULT_SLICE_WIDTH,
    private val log: (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {

    @Volatile
    private var pausedUntil = 0L

    /**
     * Lit les messages d'identifiant dans ]after, until] et appelle [onWindow] pour chaque fenêtre,
     * dans l'ordre. [until] = identifiant du dernier message du canal.
     */
    suspend fun read(after: Long, until: Long, onWindow: suspend (windowEnd: Long, messages: List<M>) -> Unit) {
        if (after >= until) return
        // Largeur des tranches : doublée dans les zones presque vides (messages supprimés, canal peu
        // actif), ramenée à la normale dès que les messages redeviennent denses.
        var width = sliceWidth

        class Window(val slices: List<Pair<Long, Long>>, val messages: List<M>, val ms: Long, val flooded: Boolean) {
            val end get() = slices.last().second
        }

        suspend fun readAt(start: Long): Window {
            val slices = mutableListOf<Pair<Long, Long>>()
            var s = start
            repeat(limiter.level * SLICES_PER_LEVEL) {
                if (s >= until) return@repeat
                val e = minOf(until, s + width)
                slices += s to e
                s = e
            }
            val t0 = now()
            val floodsBefore = floods.get()
            val messages = readWindow(slices)
            return Window(slices, messages, (now() - t0).coerceAtLeast(1), floods.get() != floodsBefore)
        }

        // La fenêtre suivante est lue pendant que l'appelant range la précédente : Telegram et le
        // rangement travaillent en même temps au lieu de s'attendre.
        coroutineScope {
            var next: Deferred<Window>? = async { readAt(after) }
            while (next != null) {
                val window = next.await()
                if (!window.flooded) limiter.onWindow(window.messages.size * 1000.0 / window.ms)
                width = when {
                    window.messages.size < window.slices.size * SPARSE_PER_SLICE -> minOf(width * 2, sliceWidth * MAX_WIDTH_FACTOR)
                    window.messages.size > window.slices.size * DENSE_PER_SLICE -> sliceWidth
                    else -> width
                }
                next = if (window.end < until) async { readAt(window.end) } else null
                onWindow(window.end, window.messages)
            }
        }
    }

    private val floods = AtomicInteger()

    private suspend fun readWindow(slices: List<Pair<Long, Long>>): List<M> {
        val tasks = ArrayDeque<Task>()
        for ((a, b) in slices) for (f in filters) tasks += Task(f, a, b)
        val taskMutex = Mutex()
        val out = HashMap<Long, M>()
        val outMutex = Mutex()
        coroutineScope {
            repeat(MAX_WORKERS) { worker ->
                launch {
                    while (true) {
                        if (worker >= limiter.level) {
                            if (taskMutex.withLock { tasks.isEmpty() }) break
                            delay(IDLE_POLL_MS)
                            continue
                        }
                        val task = taskMutex.withLock { tasks.removeFirstOrNull() } ?: break
                        val rest = readTask(task) { worker >= limiter.level }
                        if (rest != null) {
                            taskMutex.withLock { tasks.addFirst(rest) }
                            continue
                        }
                        outMutex.withLock {
                            task.found.forEach { out.putIfAbsent(source.idOf(it), it) }
                        }
                    }
                }
            }
        }
        return out.values.sortedBy(source::idOf)
    }

    /** Lit une tranche ; rend la suite à reprendre si le palier a baissé entre-temps. */
    private suspend fun readTask(task: Task, yieldNow: () -> Boolean): Task? {
        var cursor = task.cursor
        while (true) {
            if (yieldNow()) return task.copyFrom(cursor)
            val page = call { source.page(task.filter, cursor) }
            var next: Long? = null
            for (m in page.messages) {
                val id = source.idOf(m)
                if (id <= cursor) continue
                if (id <= task.end) task.found += m
                if (next == null || id > next) next = id
            }
            if (next == null || next >= task.end) return null
            cursor = next
        }
    }

    private suspend fun <T> call(block: suspend () -> T): T {
        var attempts = 0
        while (true) {
            val wait = pausedUntil - now()
            if (wait > 0) delay(wait)
            try {
                return block()
            } catch (e: TimelineFloodWait) {
                floods.incrementAndGet()
                // Plusieurs lectures reçoivent le même « attends » en même temps : un seul cran de moins.
                val first = synchronized(this) {
                    val fresh = now() >= pausedUntil
                    pausedUntil = maxOf(pausedUntil, now() + e.seconds * 1000)
                    fresh
                }
                if (first) limiter.onFlood(e.seconds)
                if (++attempts > MAX_FLOOD_RETRIES) throw e
            }
        }
    }

    private inner class Task(val filter: String, val start: Long, val end: Long) {
        // 0 voudrait dire « depuis le dernier message » pour Telegram : on part du message n° 1.
        var cursor: Long = maxOf(MESSAGE_STEP, alignDown(start))
        val found = mutableListOf<M>()

        fun copyFrom(at: Long) = Task(filter, start, end).also {
            it.cursor = at
            it.found += found
        }
    }

    companion object {
        /** Identifiant TDLib d'un message serveur : n° × 2^20. */
        const val MESSAGE_STEP = 1L shl 20

        /** 512 messages serveur par tranche. */
        const val DEFAULT_SLICE_WIDTH = 512L * MESSAGE_STEP
        const val SLICES_PER_LEVEL = 4
        const val MAX_WORKERS = 8
        const val MAX_FLOOD_RETRIES = 10
        const val IDLE_POLL_MS = 200L

        /** Moins de messages que ça par tranche : zone clairsemée, tranches doublées (jusqu'à ×64). */
        const val SPARSE_PER_SLICE = 20
        const val DENSE_PER_SLICE = 300
        const val MAX_WIDTH_FACTOR = 64L

        fun alignDown(id: Long): Long = (id shr 20) shl 20
    }
}
