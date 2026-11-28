package eu.kanade.tachiyomi.ui.social.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import eu.kanade.tachiyomi.ui.social.ChatRow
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
        val cards by model.threadCards.collectAsStateWithLifecycle()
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
        val title = ownerName ?: participants[ownerMxid]?.name ?: ownerMxid.substringBefore(':').removePrefix("@")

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

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Salon de $title", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (ownerMxid == selfMxid) {
                                Text(
                                    text = "Tes amis y écrivent. Un fil s'ouvre quand tu écris depuis la fiche d'une œuvre.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                )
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
                    WorksStrip(
                        cards = cards,
                        onOpen = { card -> model.chatContextFor(card)?.let { navigator.push(SocialChatScreen(it)) } },
                    )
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
                                        onOpen = { card -> model.chatContextFor(card).let { navigator.push(SocialChatScreen(it)) } },
                                    )
                                } else Box(Modifier.padding(top = if (row.first) 6.dp else 0.dp)) {
                                    ChatBubble(
                                        participant = participants[item.sender] ?: fallbackParticipant(item.sender),
                                        content = ChatBubbleContent(
                                            text = reply?.body.orEmpty(),
                                            moments = emptyList(),
                                            replyTarget = null,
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
                                        onJumpTo = {},
                                        onReply = {},
                                        onLongPress = null,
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
                        model.send(text, mentions)
                    },
                    mentionSource = model::suggest,
                    showCommands = false,
                )
            }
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

/** The works this person has a thread for: the cover, the title, how many replies. */
@Composable
private fun WorksStrip(cards: List<WorkThreadCard>, onOpen: (WorkThreadCard) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = "Œuvres",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(cards, key = { it.thread.workId.value }) { card ->
                Column(
                    modifier = Modifier
                        .width(78.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onOpen(card) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        MiniCover(card.entry?.coverUrl, width = 70)
                        if (card.thread.replies > 0) {
                            Badge(modifier = Modifier.align(Alignment.TopEnd).padding(2.dp)) { Text(card.thread.replies.toString()) }
                        }
                    }
                    Text(
                        text = card.title,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}
