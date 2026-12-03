package eu.kanade.tachiyomi.data.telegram

import android.content.Context
import androidx.core.content.edit
import eu.kanade.tachiyomi.data.telegram.index.TelegramMediaKind
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class TelegramPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("telegram_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    var videoChats: Set<Long>
        get() = prefs.getStringSet("video_chats", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        set(value) = prefs.edit { putStringSet("video_chats", value.map { it.toString() }.toSet()) }

    var docChats: Set<Long>
        get() = prefs.getStringSet("doc_chats", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        set(value) = prefs.edit { putStringSet("doc_chats", value.map { it.toString() }.toSet()) }

    /**
     * Canaux désactivés dans la partie Animés : ils restent connus et
     * réactivables, mais ne sont plus synchronisés pour ce type.
     */
    var disabledVideoChats: Set<Long>
        get() = readLongSet("disabled_video_chats")
        set(value) = writeLongSet("disabled_video_chats", value)

    /** Canaux désactivés dans la partie Mangas (même principe). */
    var disabledDocChats: Set<Long>
        get() = readLongSet("disabled_doc_chats")
        set(value) = writeLongSet("disabled_doc_chats", value)

    /** Les catégories Telegram existantes ont été regroupées une fois : plus jamais. */
    var categoriesMigrated: Boolean
        get() = prefs.getBoolean("categories_migrated", false)
        set(value) = prefs.edit { putBoolean("categories_migrated", value) }

    /** Les entrées aux titres génériques ont été retirées de la bibliothèque une fois. */
    var genericWorksCleaned: Boolean
        get() = prefs.getBoolean("generic_works_cleaned", false)
        set(value) = prefs.edit { putBoolean("generic_works_cleaned", value) }

    init {
        migrateModes()
    }

    /**
     * Passage de l'ancien modèle (une liste de canaux désactivés commune) au
     * modèle par type. Un canal connu sans mode (anciennes versions) reste
     * visible dans les deux parties : l'absence d'œuvres du bon type le masquera.
     */
    private fun migrateModes() {
        if (prefs.getBoolean("modes_migrated_v2", false)) return
        val legacyDisabled = readLongSet("disabled_chats")
        val video = videoChats
        val doc = docChats
        val titled = channelTitles.keys
        val orphans = titled - video - doc
        videoChats = video + orphans
        docChats = doc + orphans
        disabledVideoChats = legacyDisabled.intersect(videoChats)
        disabledDocChats = legacyDisabled.intersect(docChats)
        TelegramLog.i(
            "prefs",
            "migration des modes: ancienne liste désactivés=$legacyDisabled vidéo=$video doc=$doc " +
                "orphelins_ajoutés_aux_deux=$orphans → vidéo=$videoChats doc=$docChats " +
                "désactivés_vidéo=$disabledVideoChats désactivés_doc=$disabledDocChats",
        )
        prefs.edit {
            remove("disabled_chats")
            putBoolean("modes_migrated_v2", true)
        }
    }

    /** Canaux suivis pour un type, y compris ceux désactivés. */
    fun chatsFor(kind: TelegramMediaKind): Set<Long> =
        if (kind == TelegramMediaKind.DOCUMENT) docChats else videoChats

    /** Canaux désactivés pour un type. */
    fun disabledFor(kind: TelegramMediaKind): Set<Long> =
        if (kind == TelegramMediaKind.DOCUMENT) disabledDocChats else disabledVideoChats

    /** Canaux réellement synchronisés et visibles pour un type. */
    fun enabledChatsFor(kind: TelegramMediaKind): Set<Long> = chatsFor(kind) - disabledFor(kind)

    fun setEnabled(kind: TelegramMediaKind, chatId: Long, enabled: Boolean) {
        if (kind == TelegramMediaKind.DOCUMENT) {
            disabledDocChats = if (enabled) disabledDocChats - chatId else disabledDocChats + chatId
        } else {
            disabledVideoChats = if (enabled) disabledVideoChats - chatId else disabledVideoChats + chatId
        }
    }

    var notificationsEnabled: Boolean
        get() = prefs.getBoolean("notifications_enabled", true)
        set(value) = prefs.edit { putBoolean("notifications_enabled", value) }

    var autoSyncEnabled: Boolean
        get() = prefs.getBoolean("auto_sync_enabled", true)
        set(value) = prefs.edit { putBoolean("auto_sync_enabled", value) }

    /** Passe des mangas avant celle des animés au prochain passage (alterne à chaque fois). */
    var crawlDocumentsFirst: Boolean
        get() = prefs.getBoolean("crawl_documents_first", false)
        set(value) = prefs.edit { putBoolean("crawl_documents_first", value) }

    var lastGlobalSync: Long
        get() = prefs.getLong("last_global_sync", 0L)
        set(value) = prefs.edit { putLong("last_global_sync", value) }

    var isConnected: Boolean
        get() = prefs.getBoolean("is_connected", false)
        set(value) = prefs.edit { putBoolean("is_connected", value) }

    /** Les anciennes URLs d'épisodes (fileId seul) ont été régénérées avec messageId. */
    var episodeUrlsMigrated: Boolean
        get() = prefs.getBoolean("episode_urls_migrated", false)
        set(value) = prefs.edit { putBoolean("episode_urls_migrated", value) }

    /** Version de la réparation locale des œuvres Telegram déjà importées. */
    var savedWorksRepairVersion: Int
        get() = prefs.getInt("saved_works_repair_version", 0)
        set(value) = prefs.edit { putInt("saved_works_repair_version", value) }

    /** Temps passé au premier plan par la lecture de fond dans la fenêtre de 24 h en cours. */
    var foregroundWindowStart: Long
        get() = prefs.getLong("foreground_window_start", 0L)
        set(value) = prefs.edit { putLong("foreground_window_start", value) }

    var foregroundUsedMs: Long
        get() = prefs.getLong("foreground_used_ms", 0L)
        set(value) = prefs.edit { putLong("foreground_used_ms", value) }

    /** Remise à zéro de la lecture chronologique déjà faite (version). */
    var timelineResetVersion: Int
        get() = prefs.getInt("timeline_reset_version", 0)
        set(value) = prefs.edit { putInt("timeline_reset_version", value) }

    /** Version du dernier re-parsing local complet des index Telegram. */
    var indexRepairVersion: Int
        get() = prefs.getInt("index_repair_version", 0)
        set(value) = prefs.edit { putInt("index_repair_version", value) }

    /** Titres des canaux connus, même avant le premier index. */
    var channelTitles: Map<Long, String>
        get() = readLongMap(KEY_CHANNEL_TITLES)
        set(value) = writeLongMap(KEY_CHANNEL_TITLES, value)

    /** Œuvre forcée par canal (canaux mono-œuvre). */
    var forcedWorks: Map<Long, String>
        get() = readLongMap(KEY_FORCED_WORKS)
        set(value) = writeLongMap(KEY_FORCED_WORKS, value)

    fun forcedWork(chatId: Long): String? = forcedWorks[chatId]?.takeIf { it.isNotBlank() }

    fun setForcedWork(chatId: Long, title: String?) {
        val updated = forcedWorks.toMutableMap()
        if (title.isNullOrBlank()) {
            updated.remove(chatId)
        } else {
            updated[chatId] = title.trim()
        }
        forcedWorks = updated
    }

    fun channelTitle(chatId: Long): String? = channelTitles[chatId]?.takeIf { it.isNotBlank() }

    fun rememberChannel(chatId: Long, title: String) {
        if (title.isBlank()) return
        val updated = channelTitles.toMutableMap()
        updated[chatId] = title
        channelTitles = updated
    }

    fun forgetChannel(chatId: Long) {
        val titles = channelTitles.toMutableMap()
        titles.remove(chatId)
        channelTitles = titles
        val forced = forcedWorks.toMutableMap()
        forced.remove(chatId)
        forcedWorks = forced
        videoChats = videoChats - chatId
        docChats = docChats - chatId
        disabledVideoChats = disabledVideoChats - chatId
        disabledDocChats = disabledDocChats - chatId
    }

    fun removeAll() {
        prefs.edit {
            remove(KEY_CHANNEL_TITLES)
            remove(KEY_FORCED_WORKS)
            remove("video_chats")
            remove("doc_chats")
            remove("disabled_video_chats")
            remove("disabled_doc_chats")
            remove("omdb_api_key")
            remove("index_repair_version")
            remove("last_global_sync")
            remove(KEY_CHAT_ORDER)
            putBoolean("is_connected", false)
        }
    }

    /**
     * [ids] dans l'ordre où les canaux ont été activés. Un canal jamais vu est ajouté à la fin ;
     * l'ordre est mémorisé pour que la lecture reprenne toujours par le même canal.
     */
    fun ordered(ids: Collection<Long>): List<Long> {
        val stored = prefs.getString(KEY_CHAT_ORDER, null)
            ?.split(',')
            ?.mapNotNull { it.toLongOrNull() }
            .orEmpty()
        val missing = ids.filterNot { it in stored }.sortedBy { channelTitle(it)?.lowercase() ?: "" }
        val order = stored + missing
        if (missing.isNotEmpty()) prefs.edit { putString(KEY_CHAT_ORDER, order.joinToString(",")) }
        return order.filter { it in ids }
    }

    /** Tous les canaux suivis, tous types confondus, y compris les désactivés. */
    val knownChatIds: Set<Long>
        get() = videoChats + docChats

    /** Canaux réellement synchronisés : actifs dans au moins un des deux types. */
    val allChatIds: Set<Long>
        get() = enabledChatsFor(TelegramMediaKind.VIDEO) + enabledChatsFor(TelegramMediaKind.DOCUMENT)

    private fun readLongSet(key: String): Set<Long> =
        prefs.getStringSet(key, emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()

    private fun writeLongSet(key: String, value: Set<Long>) {
        prefs.edit { putStringSet(key, value.map { it.toString() }.toSet()) }
    }

    private fun readLongMap(key: String): Map<Long, String> {
        val raw = prefs.getString(key, null) ?: return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, String>>(raw)
                .mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    private fun writeLongMap(key: String, value: Map<Long, String>) {
        val raw = json.encodeToString(value.mapKeys { it.key.toString() })
        prefs.edit { putString(key, raw) }
    }

    companion object {
        private const val KEY_CHANNEL_TITLES = "channel_titles"
        private const val KEY_FORCED_WORKS = "forced_works"
        private const val KEY_CHAT_ORDER = "chat_order"
    }
}

/**
 * Canaux réellement sélectionnés pour la recherche : mode Vidéo ou Documents,
 * jamais un canal simplement connu, jamais un canal désactivé.
 *
 * Fonction pure pour être testable sans Android.
 */
fun selectedTelegramChatIds(
    videoChats: Set<Long>,
    docChats: Set<Long>,
    disabledVideoChats: Set<Long>,
    disabledDocChats: Set<Long>,
): Set<Long> = (videoChats - disabledVideoChats) + (docChats - disabledDocChats)
