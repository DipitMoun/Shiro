package eu.kanade.tachiyomi.data.telegram.timeline

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Rejoue un canal exporté par la sonde (`files/telegram-probe/<chat>-timeline.jsonl`) et écrit un
 * rapport. Ne tourne que si `SHIRO_TIMELINE` pointe vers un export : les données d'un canal ne
 * sont jamais dans le dépôt.
 */
class TelegramSegmenterRealDataTest {

    @Test
    fun `replay exported channel`() {
        val path = System.getenv("SHIRO_TIMELINE")
        assumeTrue(path != null && File(path).exists(), "SHIRO_TIMELINE absent")
        val messages = File(path!!).readLines().filter { it.isNotBlank() }.map { line ->
            val o = Json.parseToJsonElement(line).jsonObject
            TimelineMessage(
                id = o.long("id"),
                date = o.long("d"),
                image = o.str("k") == "photo",
                caption = o.str("c"),
                fileName = o.str("n"),
                albumId = o.str("a").toLongOrNull() ?: 0L,
                topicId = o.long("t"),
            )
        }.sortedBy { it.id }

        val start = System.nanoTime()
        val s = TelegramSegmenter().apply { accept(messages) }
        val ms = (System.nanoTime() - start) / 1_000_000

        val report = buildString {
            val files = messages.count { !it.image }
            appendLine("messages=${messages.size} fichiers=$files rangés en $ms ms")
            appendLine("œuvres=${s.works.size} segments=${s.segments.size} " + s.segments.groupingBy { it.source }.eachCount())
            appendLine("fichiers non rangés=${s.segments.filter { it.work == null }.sumOf { it.files.size }}")
            appendLine("doublons écartés=${s.works.sumOf { it.duplicates }} fichiers sans numéro=${s.works.sumOf { it.unnumbered.size }}")
            appendLine("alertes=${s.warnings.size}")
            appendLine()
            for (q in WATCH) {
                s.works.filter { w -> w.titles.keys.any { it.contains(q, ignoreCase = true) } }.forEach { w ->
                    appendLine("== ${w.title} : ${w.units.size} fichiers gardés, ${w.chapterCount} chapitres, ${w.units.count { it.volume != null }} tomes, ${w.duplicates} doublons, ${w.unnumbered.size} sans numéro, ${w.segments.size} annonces")
                    appendLine("   titres : ${w.titles}")
                    appendLine("   unités : ${w.units.joinToString(" ") { it.key }}")
                    if (w.unnumbered.isNotEmpty()) appendLine("   sans numéro : ${w.unnumbered.take(5).map { it.message.fileName }}")
                }
            }
            appendLine()
            appendLine("--- alias à confirmer par l'IA (${s.aliasCandidates.size})")
            s.aliasCandidates.forEach { (w, t) -> appendLine("« $t » = « ${w.title} » ?") }
            appendLine()
            appendLine("--- alertes (50 premières)")
            s.warnings.take(50).forEach(::appendLine)
            appendLine()
            appendLine("--- toutes les œuvres (unités | doublons | annonces | titre)")
            s.works.sortedByDescending { it.units.size }.forEach { w ->
                appendLine("${w.units.size} | ${w.duplicates} | ${w.segments.size} | ${w.title}" + if (w.titles.size > 1) "   ${w.titles.keys}" else "")
            }
        }
        val out = System.getenv("SHIRO_TIMELINE_REPORT")?.let(::File) ?: File(File(path).parentFile, "segments-report.txt")
        out.writeText(report)
        println(report.lineSequence().take(60).joinToString("\n"))
    }

    private fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.content.orEmpty()
    private fun JsonObject.long(key: String) = this[key]?.jsonPrimitive?.longOrNull ?: 0L

    private companion object {
        val WATCH = listOf("20th Century", "Absolute Dominion", "Absolute Reign", "Alice in Murderland", "Absolute Sword Sense", "Berserk", "Ore no Genjitsu")
    }
}
