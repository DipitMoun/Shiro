package eu.kanade.tachiyomi.data.telegram.tdlib

import eu.kanade.tachiyomi.data.telegram.TelegramLog
import eu.kanade.tachiyomi.data.telegram.index.TelegramContextEntry
import eu.kanade.tachiyomi.data.telegram.timeline.TelegramTimelineReader
import eu.kanade.tachiyomi.data.telegram.timeline.TimelineFloodWait
import eu.kanade.tachiyomi.data.telegram.timeline.TimelinePage
import eu.kanade.tachiyomi.data.telegram.timeline.TimelinePageSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Lit l'historique d'un canal Telegram et expose les fichiers téléchargeables.
 *
 * L'extension fournit une référence de canal :
 * - identifiant numérique TDLib ;
 * - @username ;
 * - https://t.me/username ;
 * - lien d'invitation privé si le compte est déjà membre.
 */
class TelegramChannelScraper(
    private val authManager: TelegramAuthManager,
) {

    /**
     * Résout une référence de canal en chatId TDLib. Un lien d'invitation n'est
     * accepté que si le compte a déjà rejoint le canal.
     */
    suspend fun resolveChannelId(channelRef: String): Long = withContext(Dispatchers.IO) {
        val ref = channelRef.trim()
        if (ref.isEmpty()) {
            throw TelegramTdlibException(0, "Référence de canal vide.")
        }

        if (NUMERIC_CHANNEL_ID.matches(ref)) {
            val chatId = try {
                ref.toLong()
            } catch (t: NumberFormatException) {
                throw TelegramTdlibException(0, "Identifiant de canal invalide: $ref")
            }

            // GetChat valide l'existence du canal et les droits d'accès du compte.
            authManager.requireClient().sendAwait<TdApi.Chat>(TdApi.GetChat(chatId))
            return@withContext chatId
        }

        if (isInviteLink(ref)) {
            val inviteLink = normalizeInviteLink(ref)
            val info = authManager.requireClient().sendAwait<TdApi.ChatInviteLinkInfo>(
                TdApi.CheckChatInviteLink(inviteLink),
            )

            if (info.chatId == 0L) {
                throw TelegramTdlibException(
                    0,
                    "Le compte n'est pas encore membre de ce canal privé. " +
                        "Rejoignez-le dans Telegram puis réessayez.",
                )
            }

            return@withContext info.chatId
        }

        val username = extractUsername(ref)
            ?: throw TelegramTdlibException(0, "Référence de canal invalide: $ref")

        val chat = authManager.requireClient().sendAwait<TdApi.Chat>(
            TdApi.SearchPublicChat(username),
        )
        chat.id
    }

    /**
     * Retourne les informations de base du canal, y compris l'appartenance du
     * compte et le type « forum ».
     */
    suspend fun getChannelInfo(channelId: Long): TelegramChannelInfo = withContext(Dispatchers.IO) {
        val client = authManager.requireClient()
        val chat = client.sendAwait<TdApi.Chat>(TdApi.GetChat(channelId))
        TelegramLog.d(
            "scraper",
            "GetChat chatId=$channelId type=${chat.type::class.java.simpleName} titre=${TelegramLog.clip(chat.title)} " +
                "dernierMessage=${chat.lastMessage?.id} nonLus=${chat.unreadCount} photo=${chat.photo != null}",
        )

        var isMember = true
        var isForum = false

        when (val type = chat.type) {
            is TdApi.ChatTypeSupergroup -> {
                val supergroup = runCatching {
                    client.sendAwait<TdApi.Supergroup>(TdApi.GetSupergroup(type.supergroupId))
                }.getOrNull()
                if (supergroup != null) {
                    isMember = supergroup.status.isActiveMember()
                    isForum = supergroup.isForum
                }
            }
            is TdApi.ChatTypeBasicGroup -> {
                val group = runCatching {
                    client.sendAwait<TdApi.BasicGroup>(TdApi.GetBasicGroup(type.basicGroupId))
                }.getOrNull()
                if (group != null) {
                    isMember = group.status.isActiveMember()
                }
            }
            else -> Unit
        }

        TelegramChannelInfo(
            id = chat.id,
            title = chat.title,
            isChannel = (chat.type as? TdApi.ChatTypeSupergroup)?.isChannel ?: false,
            isMember = isMember,
            isForum = isForum,
            photoPath = chatPhotoPath(client, chat),
        )
    }

    /**
     * Photo du canal (grande taille), téléchargée dans le cache TDLib. Null si
     * le canal n'en a pas ou si le téléchargement échoue : la bannière de repli
     * prend alors le relais.
     */
    private suspend fun chatPhotoPath(client: Client, chat: TdApi.Chat): String? {
        val file = chat.photo?.big ?: run {
            TelegramLog.d("scraper", "photo chatId=${chat.id}: le canal n'a pas de photo")
            return null
        }
        if (file.local.isDownloadingCompleted && file.local.path.isNotBlank()) {
            TelegramLog.d("scraper", "photo chatId=${chat.id}: déjà en cache ${file.local.path} (${file.size} o)")
            return file.local.path
        }
        val start = System.nanoTime()
        var failure: Throwable? = null
        val downloaded = withTimeoutOrNull(PHOTO_TIMEOUT_MS) {
            runCatching {
                client.sendAwait<TdApi.File>(TdApi.DownloadFile(file.id, 1, 0, 0, true))
            }.onFailure { failure = it }.getOrNull()
        }
        val path = downloaded?.local?.path?.takeIf { it.isNotBlank() }
        val ms = (System.nanoTime() - start) / 1_000_000
        when {
            path != null -> TelegramLog.i("scraper", "photo chatId=${chat.id}: téléchargée en $ms ms → $path (${downloaded?.size} o)")
            failure != null -> TelegramLog.w("scraper", "photo chatId=${chat.id}: ERREUR TDLib après $ms ms: ${failure?.message}", failure)
            downloaded == null -> TelegramLog.w("scraper", "photo chatId=${chat.id}: DÉLAI dépassé (${PHOTO_TIMEOUT_MS} ms)")
            else -> TelegramLog.w("scraper", "photo chatId=${chat.id}: téléchargement terminé mais chemin vide (completed=${downloaded.local.isDownloadingCompleted})")
        }
        return path
    }

    /** Rejoint un canal public (ou un groupe) avec le compte connecté. */
    suspend fun joinChannel(channelId: Long) = withContext(Dispatchers.IO) {
        if (channelId == 0L) throw TelegramTdlibException(0, "chatId TDLib invalide.")
        authManager.requireClient().sendAwait<TdApi.ChatJoinResult>(TdApi.JoinChat(channelId))
        Unit
    }

    private fun TdApi.ChatMemberStatus.isActiveMember(): Boolean = when (this) {
        is TdApi.ChatMemberStatusMember,
        is TdApi.ChatMemberStatusAdministrator,
        is TdApi.ChatMemberStatusCreator,
        -> true
        is TdApi.ChatMemberStatusRestricted -> isMember
        else -> false
    }

    /**
     * Parcourt l'historique du canal et retourne les fichiers trouvés.
     *
     * @param messageLimit nombre maximum de messages examinés, pas nombre de fichiers.
     *        TDLib limite chaque appel à 100 messages ; la pagination est gérée ici.
     * @param fromMessageId point de départ ; 0 = message le plus récent. Sert de
     *        curseur pour reprendre un historique entamé.
     * @param sinceMessageId arrête le parcours dès qu'un message plus ancien que cet
     *        identifiant est rencontré (synchronisation incrémentale).
     */
    suspend fun scan(
        channelId: Long,
        messageLimit: Int = DEFAULT_MESSAGE_LIMIT,
        fromMessageId: Long = 0L,
        sinceMessageId: Long = 0L,
        onProgress: ((messagesScanned: Int) -> Unit)? = null,
    ): TelegramScanResult = withContext(Dispatchers.IO) {
        if (channelId == 0L) {
            throw TelegramTdlibException(0, "chatId TDLib invalide.")
        }
        if (messageLimit <= 0) {
            return@withContext TelegramScanResult(
                files = emptyList(),
                messagesScanned = 0,
                oldestMessageId = fromMessageId,
                newestMessageId = fromMessageId,
                reachedStart = false,
            )
        }

        val client = authManager.requireClient()
        val files = mutableListOf<TelegramFileMetadata>()
        val contexts = mutableListOf<TelegramContextEntry>()
        val seenMessageIds = mutableSetOf<Long>()

        // from_message_id = 0 ne renvoie que le dernier message dans cette
        // version de TDLib : on part explicitement de son identifiant.
        var cursor = fromMessageId
        if (cursor == 0L) {
            val chat = client.sendAwait<TdApi.Chat>(TdApi.GetChat(channelId))
            cursor = chat.lastMessage?.id ?: 0L
            if (cursor == 0L) {
                return@withContext TelegramScanResult(
                    files = emptyList(),
                    messagesScanned = 0,
                    oldestMessageId = 0L,
                    newestMessageId = 0L,
                    reachedStart = true,
                )
            }
        }

        var scannedMessages = 0
        var oldestMessageId = Long.MAX_VALUE
        var newestMessageId = 0L
        var reachedStart = false
        var reachedKnownHistory = false
        var pages = 0
        var stopReason = "limite de messages atteinte"
        val contentTypes = HashMap<String, Int>()
        TelegramLog.i(
            "scraper",
            "scan chatId=$channelId DÉBUT curseur=$cursor limite=$messageLimit since=$sinceMessageId from=$fromMessageId",
        )

        while (scannedMessages < messageLimit && !reachedKnownHistory) {
            val pageSize = minOf(MAX_PAGE_SIZE, messageLimit - scannedMessages)
            val pageStart = System.nanoTime()
            val page = client.sendAwait<TdApi.Messages>(
                TdApi.GetChatHistory(
                    channelId,
                    cursor,
                    0,
                    pageSize,
                    false,
                ),
            )
            pages++
            TelegramLog.d(
                "scraper",
                "scan chatId=$channelId page=$pages curseur=$cursor demandés=$pageSize reçus=${page.messages.size} " +
                    "en ${(System.nanoTime() - pageStart) / 1_000_000} ms",
            )

            if (page.messages.isEmpty()) {
                reachedStart = true
                stopReason = "page vide (début de l'historique)"
                break
            }

            var pageOldest = Long.MAX_VALUE

            for (message in page.messages) {
                pageOldest = minOf(pageOldest, message.id)
                oldestMessageId = minOf(oldestMessageId, message.id)
                newestMessageId = maxOf(newestMessageId, message.id)

                if (sinceMessageId > 0L && message.id <= sinceMessageId) {
                    reachedKnownHistory = true
                    break
                }

                if (!seenMessageIds.add(message.id)) {
                    continue
                }

                scannedMessages++
                message.toContext()?.let { contexts.add(it) }
                val metadata = message.toFileMetadata()
                if (metadata != null) {
                    files.add(metadata)
                } else {
                    val type = message.content::class.java.simpleName
                    contentTypes[type] = (contentTypes[type] ?: 0) + 1
                }
            }

            onProgress?.invoke(scannedMessages)
            if (reachedKnownHistory) {
                stopReason = "historique déjà connu atteint (since=$sinceMessageId)"
                break
            }

            // Ne pas conclure « début d'historique » sur une page incomplète :
            // TDLib peut renvoyer moins de messages que demandé alors qu'il en
            // reste. On continue tant qu'un message plus ancien est renvoyé.
            //
            // Sécurité anti-boucle : ne pas redemander indéfiniment le même message.
            if (pageOldest == Long.MAX_VALUE || pageOldest == cursor) {
                reachedStart = true
                stopReason = "garde anti-boucle (même message redemandé: pageOldest=$pageOldest curseur=$cursor)"
                break
            }

            cursor = pageOldest
        }

        TelegramLog.i(
            "scraper",
            "scan chatId=$channelId FIN pages=$pages messages=$scannedMessages fichiers=${files.size} " +
                "arrêt=«$stopReason» messages_sans_fichier=$contentTypes",
        )
        TelegramScanResult(
            files = files.distinctBy { it.messageId },
            messagesScanned = scannedMessages,
            oldestMessageId = oldestMessageId.takeIf { it != Long.MAX_VALUE } ?: fromMessageId,
            newestMessageId = newestMessageId,
            reachedStart = reachedStart,
            contexts = contexts.distinctBy { it.messageId },
        )
    }

    /**
     * Lit un canal par type de message (documents, vidéos ou images d'annonce) grâce à la
     * recherche filtrée de Telegram : seuls les messages de ce type sont renvoyés, sans les
     * discussions ni les stickers. Parcours du plus récent au plus ancien.
     *
     * @param fromMessageId point de départ ; 0 = message le plus récent. C'est le curseur de reprise.
     * @param stopAtOrBelow s'arrête en atteignant un message déjà connu (lecture des nouveautés).
     * @param maxMessages nombre maximal de messages lus dans cet appel (la suite reprend au curseur).
     */
    suspend fun crawl(
        channelId: Long,
        filter: TelegramMessageFilter,
        fromMessageId: Long,
        stopAtOrBelow: Long = 0L,
        maxMessages: Int,
        onPage: ((read: Int) -> Unit)? = null,
    ): TelegramCrawlResult = withContext(Dispatchers.IO) {
        val client = authManager.requireClient()
        val files = mutableListOf<TelegramFileMetadata>()
        val contexts = mutableListOf<TelegramContextEntry>()
        var cursor = fromMessageId
        var read = 0
        var oldest = Long.MAX_VALUE
        var newest = 0L
        var reachedStart = false
        var reachedKnown = false
        var pages = 0
        while (read < maxMessages) {
            val page = client.sendAwait<TdApi.FoundChatMessages>(
                TdApi.SearchChatMessages(
                    channelId,
                    null,
                    "",
                    null,
                    cursor,
                    0,
                    MAX_PAGE_SIZE,
                    filter.toTdApi(),
                ),
            )
            pages++
            if (page.messages.isEmpty()) {
                reachedStart = true
                break
            }
            for (message in page.messages) {
                if (stopAtOrBelow > 0L && message.id <= stopAtOrBelow) {
                    reachedKnown = true
                    break
                }
                read++
                oldest = minOf(oldest, message.id)
                newest = maxOf(newest, message.id)
                if (filter == TelegramMessageFilter.PHOTO) {
                    message.toContext()?.let(contexts::add)
                } else {
                    message.toFileMetadata()?.let(files::add)
                }
            }
            onPage?.invoke(read)
            if (reachedKnown) break
            val next = page.nextFromMessageId
            if (next == 0L || next == cursor) {
                reachedStart = true
                break
            }
            cursor = next
        }
        TelegramLog.i(
            "scraper",
            "lecture chatId=$channelId type=$filter depuis=$fromMessageId pages=$pages lus=$read fichiers=${files.size} " +
                "annonces=${contexts.size} début=$reachedStart déjà_connu=$reachedKnown",
        )
        TelegramCrawlResult(
            files = files.distinctBy { it.messageId },
            contexts = contexts.distinctBy { it.messageId },
            read = read,
            oldestMessageId = oldest.takeIf { it != Long.MAX_VALUE } ?: 0L,
            newestMessageId = newest,
            reachedStart = reachedStart,
        )
    }

    /** Dernier message du canal (identifiant et date en secondes), ou null pour un canal vide. */
    suspend fun lastMessage(channelId: Long): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        val chat = authManager.requireClient().sendAwait<TdApi.Chat>(TdApi.GetChat(channelId))
        chat.lastMessage?.let { it.id to it.date.toLong() }
    }

    /** Premier message du canal (identifiant et date en secondes) : le jour de création, en pratique. */
    suspend fun firstMessage(channelId: Long): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        val client = authManager.requireClient()
        // Les messages plus récents que le message serveur n° 1, en partant de lui.
        val page = client.sendAwait<TdApi.Messages>(
            TdApi.GetChatHistory(channelId, TelegramTimelineReader.MESSAGE_STEP, -99, 100, false),
        )
        page.messages.minByOrNull { it.id }?.let { it.id to it.date.toLong() }
    }

    /**
     * Accès filtré « vers l'avant » pour la lecture chronologique : les messages d'un type plus
     * récents que l'identifiant donné. Un « attends » de Telegram devient [TimelineFloodWait].
     */
    fun timelineSource(channelId: Long): TimelinePageSource<TelegramTimelineItem> =
        object : TimelinePageSource<TelegramTimelineItem> {
            override suspend fun page(filter: String, fromId: Long): TimelinePage<TelegramTimelineItem> {
                val type = TelegramMessageFilter.valueOf(filter)
                val found = try {
                    authManager.requireClient().sendAwait<TdApi.FoundChatMessages>(
                        TdApi.SearchChatMessages(channelId, null, "", null, fromId, -99, 100, type.toTdApi()),
                    )
                } catch (e: TelegramTdlibException) {
                    if (e.code != 429) throw e
                    val seconds = RETRY_AFTER.find(e.message)?.groupValues?.get(1)?.toLongOrNull() ?: 5L
                    throw TimelineFloodWait(seconds)
                }
                return TimelinePage(found.messages.map { it.toTimelineItem() })
            }

            override fun idOf(message: TelegramTimelineItem): Long = message.id
        }

    private fun TdApi.Message.toTimelineItem(): TelegramTimelineItem {
        val topic = (topicId as? TdApi.MessageTopicForum)?.forumTopicId?.toLong() ?: 0L
        val photo = content as? TdApi.MessagePhoto
        return TelegramTimelineItem(
            id = id,
            date = date.toLong(),
            threadId = topic,
            albumId = mediaAlbumId,
            image = photo != null,
            caption = photo?.caption?.text?.trim()?.take(TIMELINE_CAPTION_CHARS).orEmpty(),
            file = if (photo == null) toFileMetadata() else null,
        )
    }

    /** Nombre de messages d'un type dans le canal, selon Telegram (approximatif), ou null. */
    suspend fun count(channelId: Long, filter: TelegramMessageFilter): Int? = withContext(Dispatchers.IO) {
        runCatching {
            authManager.requireClient()
                .sendAwait<TdApi.Count>(TdApi.GetChatMessageCount(channelId, null, filter.toTdApi(), false))
                .count
        }.onFailure {
            TelegramLog.w("scraper", "comptage impossible chatId=$channelId type=$filter: ${it.message}")
        }.getOrNull()
    }

    private fun TelegramMessageFilter.toTdApi(): TdApi.SearchMessagesFilter = when (this) {
        TelegramMessageFilter.DOCUMENT -> TdApi.SearchMessagesFilterDocument()
        TelegramMessageFilter.VIDEO -> TdApi.SearchMessagesFilterVideo()
        TelegramMessageFilter.PHOTO -> TdApi.SearchMessagesFilterPhoto()
    }

    /** Le texte d'un message d'annonce (texte seul, ou légende d'une image), sinon null. */
    private fun TdApi.Message.toContext(): TelegramContextEntry? {
        val text = when (val c = content) {
            is TdApi.MessageText -> c.text.text
            is TdApi.MessagePhoto -> c.caption.text
            else -> return null
        }.trim()
        if (text.length < 3) return null
        return TelegramContextEntry(
            messageId = id,
            text = text.take(CONTEXT_MAX_CHARS),
            threadId = (topicId as? TdApi.MessageTopicForum)?.forumTopicId?.toLong() ?: 0L,
        )
    }

    /**
     * Relit les messages d'annonce entre [newestMessageId] et [oldestMessageId] (bornes comprises),
     * sans rien d'autre : sert à retrouver l'œuvre des fichiers orphelins d'un index déjà construit.
     */
    suspend fun scanContexts(
        channelId: Long,
        newestMessageId: Long,
        oldestMessageId: Long,
        maxPages: Int = 80,
    ): List<TelegramContextEntry> = withContext(Dispatchers.IO) {
        val client = authManager.requireClient()
        val found = LinkedHashMap<Long, TelegramContextEntry>()
        var cursor = newestMessageId
        repeat(maxPages) {
            val page = client.sendAwait<TdApi.Messages>(
                TdApi.GetChatHistory(channelId, cursor, 0, MAX_PAGE_SIZE, false),
            )
            if (page.messages.isEmpty()) return@withContext found.values.toList()
            var pageOldest = Long.MAX_VALUE
            for (message in page.messages) {
                pageOldest = minOf(pageOldest, message.id)
                if (message.id in oldestMessageId..newestMessageId) {
                    message.toContext()?.let { found[it.messageId] = it }
                }
            }
            if (pageOldest <= oldestMessageId || pageOldest == cursor) return@withContext found.values.toList()
            cursor = pageOldest
        }
        found.values.toList()
    }

    /**
     * Diagnostic : décrit les messages autour de [messageId] (type, texte ou nom de fichier), y
     * compris ceux sans fichier que le scan ignore. Sert à comprendre où se trouve le nom de l'œuvre
     * d'un chapitre orphelin. Lecture seule, une ligne par message, du plus récent au plus ancien.
     */
    suspend fun describeAround(
        channelId: Long,
        messageId: Long,
        newer: Int = 12,
        older: Int = 6,
    ): List<String> = withContext(Dispatchers.IO) {
        val client = authManager.requireClient()
        val page = client.sendAwait<TdApi.Messages>(
            TdApi.GetChatHistory(channelId, messageId, -newer, newer + older + 1, false),
        )
        page.messages.map { message ->
            val text = when (val c = message.content) {
                is TdApi.MessageText -> "texte=" + c.text.text
                is TdApi.MessagePhoto -> "légende=" + c.caption.text
                is TdApi.MessageDocument -> "nom=" + c.document.fileName + " légende=" + c.caption.text
                is TdApi.MessageVideo -> "nom=" + c.video.fileName + " légende=" + c.caption.text
                else -> ""
            }
            val mark = if (message.id == messageId) "*" else " "
            "$mark msg=${message.id} ${message.content::class.java.simpleName} " +
                TelegramLog.clip(text.replace('\n', ' '), 160)
        }
    }

    /**
     * Recherche les messages contenant [query] dans un canal, via l'index de
     * recherche de Telegram (pas de parcours d'historique).
     *
     * Telegram ne renvoie que des messages correspondants : c'est ce qui
     * remplace le scan aveugle pour la recherche à la demande.
     */
    suspend fun searchFiles(
        channelId: Long,
        query: String,
        limit: Int = SEARCH_LIMIT,
    ): TelegramSearchResult = withContext(Dispatchers.IO) {
        if (channelId == 0L || query.isBlank()) {
            return@withContext TelegramSearchResult(emptyList(), hasMore = false)
        }

        val client = authManager.requireClient()
        val files = mutableListOf<TelegramFileMetadata>()
        var fromMessageId = 0L
        var fetched = 0
        var hasMore = false

        while (fetched < limit) {
            val pageSize = minOf(MAX_PAGE_SIZE, limit - fetched)
            val page = client.sendAwait<TdApi.FoundChatMessages>(
                TdApi.SearchChatMessages(
                    channelId,
                    null,
                    query,
                    null,
                    fromMessageId,
                    0,
                    pageSize,
                    TdApi.SearchMessagesFilterEmpty(),
                ),
            )

            if (page.messages.isEmpty()) break

            fetched += page.messages.size
            page.messages.forEach { message ->
                message.toFileMetadata()?.let(files::add)
            }

            val next = page.nextFromMessageId
            if (next == 0L || next == fromMessageId) {
                hasMore = fetched >= limit
                break
            }
            fromMessageId = next
        }

        TelegramSearchResult(
            files = files.distinctBy { it.messageId },
            hasMore = hasMore,
        )
    }

    private fun TdApi.Message.toFileMetadata(): TelegramFileMetadata? {
        val file: TdApi.File
        val fileName: String
        val kind: TelegramFileKind
        val mimeType: String?
        val duration: Int?
        val width: Int?
        val height: Int?
        val caption: String?

        when (val content = content) {
            is TdApi.MessageVideo -> {
                file = content.video.video
                fileName = content.video.fileName
                kind = TelegramFileKind.VIDEO
                mimeType = content.video.mimeType
                duration = content.video.duration
                width = content.video.width
                height = content.video.height
                caption = content.caption.text
            }

            is TdApi.MessageDocument -> {
                file = content.document.document
                fileName = content.document.fileName
                kind = TelegramFileKind.DOCUMENT
                mimeType = content.document.mimeType
                duration = null
                width = null
                height = null
                caption = content.caption.text
            }

            is TdApi.MessageAnimation -> {
                file = content.animation.animation
                fileName = content.animation.fileName
                kind = TelegramFileKind.ANIMATION
                mimeType = content.animation.mimeType
                duration = content.animation.duration
                width = content.animation.width
                height = content.animation.height
                caption = content.caption.text
            }

            is TdApi.MessageAudio -> {
                file = content.audio.audio
                fileName = content.audio.fileName
                kind = TelegramFileKind.AUDIO
                mimeType = content.audio.mimeType
                duration = content.audio.duration
                width = null
                height = null
                caption = content.caption.text
            }

            is TdApi.MessagePhoto -> {
                val largest = content.photo.sizes.maxByOrNull {
                    it.width.toLong() * it.height.toLong()
                } ?: return null

                file = largest.photo
                fileName = "photo_$id.jpg"
                kind = TelegramFileKind.PHOTO
                mimeType = "image/jpeg"
                duration = null
                width = largest.width
                height = largest.height
                caption = content.caption.text
            }

            is TdApi.MessageVideoNote -> {
                file = content.videoNote.video
                fileName = "video_note_$id.mp4"
                kind = TelegramFileKind.VIDEO_NOTE
                mimeType = "video/mp4"
                duration = content.videoNote.duration
                width = content.videoNote.length
                height = content.videoNote.length
                caption = null
            }

            is TdApi.MessageVoiceNote -> {
                file = content.voiceNote.voice
                fileName = "voice_$id.ogg"
                kind = TelegramFileKind.VOICE_NOTE
                mimeType = "audio/ogg"
                duration = content.voiceNote.duration
                width = null
                height = null
                caption = content.caption.text
            }

            else -> return null
        }

        return TelegramFileMetadata(
            chatId = chatId,
            messageId = id,
            fileId = file.id,
            fileName = sanitizeFileName(
                fileName.ifBlank { defaultFileName(kind, id) },
            ),
            sizeBytes = maxOf(file.size, file.expectedSize),
            mimeType = mimeType?.takeIf { it.isNotBlank() },
            caption = caption?.takeIf { it.isNotBlank() },
            durationSeconds = duration?.takeIf { it > 0 },
            width = width?.takeIf { it > 0 },
            height = height?.takeIf { it > 0 },
            kind = kind,
            date = date.toLong(),
            messageThreadId = (topicId as? TdApi.MessageTopicForum)?.forumTopicId?.toLong() ?: 0L,
            isChannelPost = isChannelPost,
            albumId = mediaAlbumId,
        )
    }

    private fun defaultFileName(kind: TelegramFileKind, messageId: Long): String {
        val extension = when (kind) {
            TelegramFileKind.VIDEO -> "mp4"
            TelegramFileKind.DOCUMENT -> "bin"
            TelegramFileKind.ANIMATION -> "mp4"
            TelegramFileKind.AUDIO -> "mp3"
            TelegramFileKind.PHOTO -> "jpg"
            TelegramFileKind.VIDEO_NOTE -> "mp4"
            TelegramFileKind.VOICE_NOTE -> "ogg"
        }
        return "${kind.name.lowercase()}_$messageId.$extension"
    }

    private fun sanitizeFileName(name: String): String {
        return name
            .replace(INVALID_FILENAME_CHARS, "_")
            .trim()
            .trimEnd('.')
            .take(MAX_FILENAME_LENGTH)
            .ifBlank { "telegram_file" }
    }

    private fun isInviteLink(ref: String): Boolean {
        return ref.startsWith("+") ||
            ref.contains("t.me/+") ||
            ref.contains("t.me/joinchat/")
    }

    private fun normalizeInviteLink(ref: String): String {
        return when {
            ref.startsWith("https://") || ref.startsWith("http://") -> ref
            ref.startsWith("t.me/") -> "https://$ref"
            ref.startsWith("+") -> "https://t.me/$ref"
            else -> ref
        }
    }

    private fun extractUsername(ref: String): String? {
        TME_USERNAME.matchEntire(ref)?.groupValues?.getOrNull(1)?.let { return it }
        return AT_USERNAME.matchEntire(ref)?.groupValues?.getOrNull(1)
    }

    private companion object {
        const val DEFAULT_MESSAGE_LIMIT = 200
        const val PHOTO_TIMEOUT_MS = 15_000L
        const val MAX_PAGE_SIZE = 100
        const val CONTEXT_MAX_CHARS = 300
        const val TIMELINE_CAPTION_CHARS = 1000
        val RETRY_AFTER = Regex("""retry after (\d+)""", RegexOption.IGNORE_CASE)
        const val SEARCH_LIMIT = 200
        const val MAX_FILENAME_LENGTH = 180

        val NUMERIC_CHANNEL_ID = Regex("""^-?\d+$""")
        val TME_USERNAME = Regex(
            """^(?:https?://)?(?:www\.)?t\.me/([A-Za-z0-9_]{4,32})(?:[/?#].*)?$""",
        )
        val AT_USERNAME = Regex("""^@?([A-Za-z0-9_]{4,32})$""")
        val INVALID_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
    }
    suspend fun getUserChats(limit: Int = 100): List<TelegramChatInfo> = withContext(Dispatchers.IO) {
        val client = authManager.requireClient()

        // TDLib API: GetChats(chatList, limit, offsetOrder, offsetChatId, offsetTopicId)
        val chats = client.sendAwait<TdApi.Chats>(
            TdApi.GetChats(TdApi.ChatListMain(), limit),
        )

        val result = mutableListOf<TelegramChatInfo>()
        for (chatId in chats.chatIds) {
            runCatching {
                val chat = client.sendAwait<TdApi.Chat>(TdApi.GetChat(chatId))
                if (chat.type is TdApi.ChatTypeSupergroup || chat.type is TdApi.ChatTypeBasicGroup) {
                    val isChannel = (chat.type as? TdApi.ChatTypeSupergroup)?.isChannel ?: false
                    result.add(
                        TelegramChatInfo(
                            id = chat.id,
                            title = chat.title,
                            isChannel = isChannel,
                        ),
                    )
                }
            }
        }
        result.sortedBy { it.title }
    }
}

enum class TelegramFileKind {
    VIDEO,
    DOCUMENT,
    ANIMATION,
    AUDIO,
    PHOTO,
    VIDEO_NOTE,
    VOICE_NOTE,
}

data class TelegramFileMetadata(
    val chatId: Long,
    val messageId: Long,
    val fileId: Int,
    val fileName: String,
    val sizeBytes: Long,
    val mimeType: String?,
    val caption: String?,
    val durationSeconds: Int?,
    val width: Int?,
    val height: Int?,
    val kind: TelegramFileKind,
    val date: Long = 0L,
    val messageThreadId: Long = 0L,
    val isChannelPost: Boolean = false,
    /** Fichiers envoyés ensemble (album Telegram) : même valeur non nulle. */
    val albumId: Long = 0L,
)

data class TelegramChannelInfo(
    val id: Long,
    val title: String,
    val username: String? = null,
    val isChannel: Boolean = false,
    val isMember: Boolean = true,
    val isForum: Boolean = false,
    /** Chemin local de la photo du canal (cache TDLib), null si absente. */
    val photoPath: String? = null,
)

/** Résultat d'une passe de lecture d'historique. */
data class TelegramScanResult(
    val files: List<TelegramFileMetadata>,
    /** Messages réellement examinés (fichiers et posts texte). */
    val messagesScanned: Int,
    /** Plus vieux message atteint, à réutiliser comme curseur. */
    val oldestMessageId: Long,
    /** Message le plus récent vu (utile pour la synchro incrémentale). */
    val newestMessageId: Long,
    /** Vrai si le début de l'historique a été atteint (pas une limite). */
    val reachedStart: Boolean,
    /** Messages d'annonce rencontrés (texte, ou image avec légende), sans fichier de lecture. */
    val contexts: List<TelegramContextEntry> = emptyList(),
)

/**
 * Un message de la lecture chronologique : une image (annonce possible, légende éventuellement
 * vide) ou un fichier ; ni l'un ni l'autre pour un contenu inattendu (ignoré).
 */
data class TelegramTimelineItem(
    val id: Long,
    /** Secondes depuis 1970. */
    val date: Long,
    val threadId: Long,
    val albumId: Long,
    val image: Boolean,
    val caption: String,
    val file: TelegramFileMetadata?,
)

/** Types de messages lus séparément : les fichiers, et les images qui annoncent une œuvre. */
enum class TelegramMessageFilter { DOCUMENT, VIDEO, PHOTO }

/** Résultat d'une lecture filtrée ([TelegramChannelScraper.crawl]). */
data class TelegramCrawlResult(
    val files: List<TelegramFileMetadata>,
    val contexts: List<TelegramContextEntry>,
    val read: Int,
    /** Plus vieux message lu : curseur de reprise. 0 si rien n'a été lu. */
    val oldestMessageId: Long,
    val newestMessageId: Long,
    /** Vrai quand le début du canal est atteint pour ce type de message. */
    val reachedStart: Boolean,
)

/** Résultat d'une recherche ciblée dans un canal. */
data class TelegramSearchResult(
    val files: List<TelegramFileMetadata>,
    /** Vrai si la limite a été atteinte et qu'il reste des résultats. */
    val hasMore: Boolean,
)

data class TelegramChatInfo(
    val id: Long,
    val title: String,
    val isChannel: Boolean,
)
