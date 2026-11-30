package eu.kanade.tachiyomi.ui.social.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.social.matrix.DeliveryState
import eu.kanade.tachiyomi.data.social.matrix.SocialTimelineItem
import eu.kanade.tachiyomi.ui.social.ChatBubble
import eu.kanade.tachiyomi.ui.social.ChatBubbleContent
import eu.kanade.tachiyomi.ui.social.ChatComposer
import eu.kanade.tachiyomi.ui.social.ChatDayDivider
import eu.kanade.tachiyomi.ui.social.ChatImagePreparer
import eu.kanade.tachiyomi.ui.social.ChatBackground
import eu.kanade.tachiyomi.ui.social.ChatMessageActionsSheet
import eu.kanade.tachiyomi.ui.social.ChatRow
import eu.kanade.tachiyomi.ui.social.ParticipantAvatar
import eu.kanade.tachiyomi.ui.social.ReplyComposerBanner
import eu.kanade.tachiyomi.ui.social.MiniCover
import eu.kanade.tachiyomi.ui.social.SocialChatFriend
import eu.kanade.tachiyomi.ui.social.SocialChatMedium
import eu.kanade.tachiyomi.ui.social.SocialChatScreen
import eu.kanade.tachiyomi.ui.social.SocialNotificationState
import eu.kanade.tachiyomi.ui.social.buildChatRows
import eu.kanade.tachiyomi.ui.social.fallbackParticipant
import kotlinx.coroutines.launch

/**
 * The home room of a person: the conversation of their friends, and above it the works they have a
 * thread for, with their cover. A thread opens as the chat of that work.
 */
class HomeRoomScreen(
    private val roomId: String,
    private val ownerMxid: String,
    private val ownerName: String? = null,
) : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = androidx.compose.ui.platform.LocalContext.current
        val model = rememberScreenModel { HomeRoomScreenModel() }
        val state by model.state.collectAsStateWithLifecycle()
        val friends by model.friends.collectAsStateWithLifecycle()
        val selfAvatar by model.selfAvatar.collectAsStateWithLifecycle()
        val listedCards by model.threadCards.collectAsStateWithLifecycle()
        val account = state.account
        val openMention = rememberWorkMentionHandler()
        val scope = androidx.compose.runtime.rememberCoroutineScope()

        LaunchedEffect(account?.userId) {
            val self = account?.userId ?: return@LaunchedEffect
            model.open(roomId, ownerMxid, self)
        }
        DisposableEffect(roomId) {
            SocialNotificationState.activeRoomId = roomId
            onDispose { SocialNotificationState.activeRoomId = null }
        }

        val items = state.roomTimeline?.items.orEmpty()
        val selfMxid = account?.userId.orEmpty()
        // The thread list of the server can lag or fail: the roots seen in the conversation count too.
        val cards = remember(items, listedCards) {
            val known = listedCards.map { it.thread.workId }.toSet()
            val seen = items.mapNotNull { item ->
                val reply = item as? SocialTimelineItem.ReplyItem ?: return@mapNotNull null
                if (reply.sender != ownerMxid) return@mapNotNull null
                val workId = eu.kanade.tachiyomi.data.social.home.WorkThreadRoot.workIdOf(reply.body) ?: return@mapNotNull null
                if (workId in known) return@mapNotNull null
                WorkThreadCard(
                    thread = eu.kanade.tachiyomi.data.social.home.WorkThread(
                        ownerMxid = ownerMxid,
                        roomId = roomId,
                        workId = workId,
                        title = eu.kanade.tachiyomi.data.social.home.WorkThreadRoot.titleOf(reply.body),
                        rootEventId = reply.eventId,
                        replies = 0,
                        latestAtMillis = reply.sentAt.toEpochMilli(),
                    ),
                    entry = model.entryOf(workId.value),
                )
            }.distinctBy { it.thread.workId }
            listedCards + seen
        }
        val participants = remember(friends, account?.userId, account?.displayName, selfAvatar) {
            buildMap {
                friends.forEach { put(it.mxid, it) }
                account?.let {
                    put(it.userId, SocialChatFriend(it.userId, it.displayName ?: "Moi", selfAvatar))
                }
            }
        }
        val rows = remember(items, participants, selfMxid) { buildChatRows(items, selfMxid, participants, null) }
        val pending = remember { mutableStateListOf<Pair<String, String>>() }
        val listState = rememberLazyListState()
        // A thread opens over this page, not as a new one: the room stays where it was underneath.
        var opened by remember { mutableStateOf<WorkThreadCard?>(null) }
        var lastOpened by remember { mutableStateOf<WorkThreadCard?>(null) }
        val openThread: (WorkThreadCard) -> Unit = { card ->
            lastOpened = card
            opened = card
        }
        LaunchedEffect(opened) {
            // The chat of a thread clears the active room when it leaves: it is this room again.
            if (opened == null) SocialNotificationState.activeRoomId = roomId
        }
        val ownerParticipant = participants[ownerMxid]
        val title = ownerName ?: ownerParticipant?.name ?: ownerMxid.substringBefore(':').removePrefix("@")
        val isOwn = ownerMxid == selfMxid
        val messageById = remember(items) { items.associateBy { it.eventId } }
        var actionItem by remember { mutableStateOf<SocialTimelineItem?>(null) }
        var replyTarget by remember { mutableStateOf<SocialTimelineItem?>(null) }
        var customReactionTarget by remember { mutableStateOf<SocialTimelineItem?>(null) }
        var customReactionText by remember { mutableStateOf("") }
        var recentReactions by remember(context) {
            mutableStateOf(eu.kanade.tachiyomi.ui.social.loadRecentReactions(context).ifEmpty { eu.kanade.tachiyomi.ui.social.defaultReactions })
        }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current

        // What was sent shows at once; it goes when the room gives it back.
        LaunchedEffect(items) {
            val sent = items.mapNotNull { (it as? SocialTimelineItem.ReplyItem)?.body }.toSet()
            pending.removeAll { (_, text) -> text in sent }
        }
        LaunchedEffect(rows.size, pending.size) {
            val total = rows.size + pending.size
            if (total > 0) listState.animateScrollToItem(total - 1)
        }
        val newestEventId = items.lastOrNull()?.eventId
        LaunchedEffect(newestEventId) {
            if (newestEventId != null) model.markRead(roomId, newestEventId)
        }
        // A new message may be a thread root or a reply: read the thread list again.
        LaunchedEffect(newestEventId, account?.userId) {
            if (newestEventId != null) model.reloadThreads(ownerMxid)
        }

        val pickImage = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val image = ChatImagePreparer.prepare(context, uri)
                if (image == null) {
                    android.widget.Toast.makeText(context, "Image illisible ou trop lourde", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    model.sendImage(image)
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
        // The room of a person has their photo as background, like a work chat has its cover.
        ChatBackground(posterUrl = ownerParticipant?.avatarBytes)
        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ParticipantAvatar(
                                participant = ownerParticipant ?: fallbackParticipant(ownerMxid),
                                size = 40.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = if (isOwn) "Mon salon" else "Salon de $title",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isOwn) {
                                Text(
                                    text = "Tes amis y écrivent. Un fil s'ouvre quand tu écris depuis la fiche d'une œuvre.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                )
                            }
                        }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = navigator::pop) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding(),
            ) {
                if (cards.isNotEmpty()) {
                    ThreadBubbles(cards = cards, onOpen = { card -> openThread(card) })
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(rows, key = { it.key }) { row ->
                        when (row) {
                            is ChatRow.Day -> ChatDayDivider(row.date)
                            ChatRow.NewMarker -> Unit
                            is ChatRow.Message -> {
                                val item = row.item
                                val reply = item as? SocialTimelineItem.ReplyItem
                                val rootWork = reply?.takeIf { it.sender == ownerMxid }
                                    ?.let { eu.kanade.tachiyomi.data.social.home.WorkThreadRoot.workIdOf(it.body) }
                                if (rootWork != null) {
                                    ThreadStartCard(
                                        card = cards.firstOrNull { it.thread.workId == rootWork },
                                        fallbackTitle = eu.kanade.tachiyomi.data.social.home.WorkThreadRoot.titleOf(reply.body),
                                        onOpen = { card -> openThread(card) },
                                    )
                                } else Box(Modifier.padding(top = if (row.first) 6.dp else 0.dp)) {
                                    ChatBubble(
                                        participant = participants[item.sender] ?: fallbackParticipant(item.sender),
                                        content = ChatBubbleContent(
                                            text = reply?.body.orEmpty(),
                                            moments = emptyList(),
                                            replyTarget = reply?.inReplyToEventId?.let(messageById::get),
                                            image = reply?.media,
                                            mentions = reply?.mentions.orEmpty(),
                                        ),
                                        timestamp = item.sentAt,
                                        mine = item.sender == selfMxid,
                                        first = row.first,
                                        last = row.last,
                                        medium = SocialChatMedium.ANIME,
                                        posterUrl = null,
                                        participants = participants,
                                        selfMxid = selfMxid,
                                        reactions = item.reactions,
                                        readers = row.readers,
                                        seen = row.seen,
                                        state = item.deliveryState,
                                        onOpenMoment = { _, _, _ -> },
                                        onJumpTo = { id ->
                                            rows.indexOfFirst { (it as? ChatRow.Message)?.item?.eventId == id }
                                                .takeIf { it >= 0 }
                                                ?.let { index -> scope.launch { listState.animateScrollToItem(index) } }
                                        },
                                        onReply = { replyTarget = item },
                                        onLongPress = { actionItem = item },
                                        onReaction = { key -> model.react(item.eventId, key) },
                                        onOpenMention = openMention,
                                    )
                                }
                            }
                        }
                    }
                    items(pending, key = { it.first }) { (_, text) ->
                        Box(Modifier.padding(top = 6.dp)) {
                            ChatBubble(
                                participant = participants[selfMxid] ?: SocialChatFriend(selfMxid, "Moi", null),
                                content = ChatBubbleContent(text = text, moments = emptyList(), replyTarget = null),
                                timestamp = null,
                                mine = true,
                                first = true,
                                last = true,
                                medium = SocialChatMedium.ANIME,
                                posterUrl = null,
                                participants = participants,
                                selfMxid = selfMxid,
                                reactions = emptyList(),
                                readers = emptyList(),
                                seen = false,
                                state = DeliveryState.PENDING,
                                onOpenMoment = { _, _, _ -> },
                                onJumpTo = {},
                                onReply = {},
                                onLongPress = null,
                                onReaction = null,
                            )
                        }
                    }
                }

                state.lastError?.let { error ->
                    Text(
                        text = if (error is eu.kanade.tachiyomi.data.social.matrix.SocialError.Auth) {
                            "Ta session Matrix a expiré : ouvre l'onglet Social et reconnecte-toi."
                        } else {
                            "Matrix : $error"
                        },
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }

                replyTarget?.let { target ->
                    ReplyComposerBanner(
                        target = target,
                        participants = participants,
                        onDismiss = { replyTarget = null },
                    )
                }
                ChatComposer(
                    draftKey = "home-$roomId",
                    chips = emptyList(),
                    medium = SocialChatMedium.ANIME,
                    onRemoveChip = {},
                    onCommands = {},
                    onTimecodeRequest = {},
                    onTyping = {},
                    onAttach = {
                        pickImage.launch(
                            androidx.activity.result.PickVisualMediaRequest(
                                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly,
                            ),
                        )
                    },
                    onSend = { text, mentions ->
                        pending += "pending-${System.nanoTime()}" to text.trim()
                        model.send(text, mentions, replyTarget?.eventId)
                        replyTarget = null
                    },
                    mentionSource = model::suggest,
                    showCommands = false,
                )
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = opened != null,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) +
                androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(260), initialScale = 0.9f),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) +
                androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(180), targetScale = 0.94f),
        ) {
            lastOpened?.let { card ->
                val screen = remember(card.thread.workId, card.thread.ownerMxid) {
                    SocialChatScreen(model.chatContextFor(card))
                }
                androidx.compose.runtime.DisposableEffect(screen) {
                    onDispose { cafe.adriel.voyager.core.model.ScreenModelStore.onDispose(screen) }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    screen.ChatContent(onClose = { opened = null })
                }
            }
        }
        }

        actionItem?.let { item ->
            ChatMessageActionsSheet(
                item = item,
                mine = item.sender == selfMxid,
                reactions = recentReactions,
                onReact = { key ->
                    model.react(item.eventId, key)
                    recentReactions = eu.kanade.tachiyomi.ui.social.rememberRecentReaction(context, key)
                    actionItem = null
                },
                onMoreReactions = {
                    customReactionTarget = item
                    customReactionText = ""
                    actionItem = null
                },
                onCopy = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(eu.kanade.tachiyomi.ui.social.messageText(item)))
                    actionItem = null
                },
                onReply = {
                    replyTarget = item
                    actionItem = null
                },
                onDelete = {
                    model.redact(item.eventId)
                    actionItem = null
                },
                onDismiss = { actionItem = null },
            )
        }

        customReactionTarget?.let { target ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { customReactionTarget = null },
                title = { Text("Ajouter une réaction") },
                text = {
                    androidx.compose.material3.OutlinedTextField(
                        value = customReactionText,
                        onValueChange = { customReactionText = it.take(16) },
                        label = { Text("Emoji ou texte") },
                        singleLine = true,
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        enabled = customReactionText.isNotBlank(),
                        onClick = {
                            val key = customReactionText.trim()
                            model.react(target.eventId, key)
                            recentReactions = eu.kanade.tachiyomi.ui.social.rememberRecentReaction(context, key)
                            customReactionTarget = null
                        },
                    ) { Text("Ajouter") }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { customReactionTarget = null }) { Text("Annuler") }
                },
            )
        }
    }
}

/** What stands in the conversation where a thread was opened: the work, with its cover. */
@Composable
private fun ThreadStartCard(card: WorkThreadCard?, fallbackTitle: String?, onOpen: (WorkThreadCard) -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .padding(vertical = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = card != null) { card?.let(onOpen) },
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniCover(card?.entry?.coverUrl, width = 48)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text("Nouveau fil", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(
                    text = card?.title ?: fallbackTitle ?: "Œuvre",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val replies = card?.thread?.replies ?: 0
                Text(
                    text = if (replies > 0) "$replies réponse" + (if (replies > 1) "s" else "") else "Aucune réponse pour l'instant",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The threads of this person as circles that nest into one another: the one with the latest message
 * is the largest and on top, the older ones peek out behind it, smaller and smaller.
 */
@Composable
private fun ThreadBubbles(cards: List<WorkThreadCard>, onOpen: (WorkThreadCard) -> Unit) {
    val ordered = remember(cards) { cards.sortedByDescending { it.thread.latestAtMillis } }
    val lead = ordered.firstOrNull() ?: return
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy((-12).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(ordered, key = { _, card -> card.thread.workId.value }) { index, card ->
                ThreadBubble(
                    card = card,
                    size = bubbleSize(index),
                    leading = index == 0,
                    modifier = Modifier.zIndex((ordered.size - index).toFloat()),
                    onClick = { onOpen(card) },
                )
            }
        }
        Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
            Text(
                text = lead.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val replies = lead.thread.replies
            val ago = android.text.format.DateUtils.getRelativeTimeSpanString(
                lead.thread.latestAtMillis,
                System.currentTimeMillis(),
                android.text.format.DateUtils.MINUTE_IN_MILLIS,
            )
            Text(
                text = (if (replies > 0) "$replies réponse" + (if (replies > 1) "s" else "") + " · " else "") + ago,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The size of the friend circles of the old rail. */
private fun bubbleSize(rank: Int) = 38.dp

@Composable
private fun ThreadBubble(
    card: WorkThreadCard,
    size: androidx.compose.ui.unit.Dp,
    leading: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Box(modifier.size(size)) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(
                    width = if (leading) 2.dp else 1.dp,
                    color = if (leading) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    shape = CircleShape,
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            val cover = card.entry?.coverUrl
            if (cover != null) {
                coil3.compose.AsyncImage(
                    model = cover,
                    contentDescription = card.title,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = card.title.firstOrNull()?.uppercase().orEmpty(),
                    fontSize = (size.value * 0.34f).sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
