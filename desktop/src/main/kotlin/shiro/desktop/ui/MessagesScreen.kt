package shiro.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.social.matrix.DeliveryState
import eu.kanade.tachiyomi.data.social.matrix.SocialCommand
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.SocialThreadTimeline
import eu.kanade.tachiyomi.data.social.matrix.SocialTimelineItem
import eu.kanade.tachiyomi.data.social.matrix.TimelineStatus
import eu.kanade.tachiyomi.data.social.matrix.inbox.SocialConversation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.matrix.rustcomponents.sdk.ReceiptType
import shiro.desktop.social.DesktopSocial
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Who someone is, for the lists: the friend's name, or the handle of the mxid. */
class Names(private val self: String, private val selfName: String?, private val friends: Map<String, String?>) {
    fun of(mxid: String): String = when (mxid) {
        self -> selfName?.takeIf { it.isNotBlank() } ?: shortHandle(mxid)
        else -> friends[mxid]?.takeIf { it.isNotBlank() } ?: shortHandle(mxid)
    }
}

@Composable
fun rememberNames(social: DesktopSocial, self: String, selfName: String?): Names {
    val friends by social.friends.friends.collectAsState()
    return remember(friends, self, selfName) { Names(self, selfName, friends.associate { it.mxid to it.displayName }) }
}

@Composable
fun MessagesScreen(
    social: DesktopSocial,
    self: String,
    names: Names,
    openRoomId: String?,
    onOpenRoom: (String?) -> Unit,
) {
    val conversations by social.inbox.conversations.collectAsState()
    // The inbox is read from the local store: cheap enough to keep fresh while it is on screen.
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { social.inbox.refresh() }
            delay(4_000)
        }
    }
    val list = conversations
    val open = list?.firstOrNull { it.roomId == openRoomId }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(320.dp).fillMaxHeight()) {
            PaneTitle("Messages")
            when {
                list == null -> Hint("Chargement des salons")
                list.isEmpty() -> Hint(
                    "Aucun salon pour l'instant. Ajoute un ami : son salon apparaîtra ici dès qu'il accepte.",
                )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.roomId }) { conversation ->
                        ConversationRow(
                            conversation = conversation,
                            names = names,
                            self = self,
                            selected = conversation.roomId == openRoomId,
                            social = social,
                            onClick = { onOpenRoom(conversation.roomId) },
                        )
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(ShiroPalette.InkLine))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (open == null) {
                Hint("Choisis un salon pour lire et répondre.", Modifier.align(Alignment.Center))
            } else {
                ConversationPane(social, open, self, names)
            }
        }
    }
}

@Composable
fun PaneTitle(text: String, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 20.dp, vertical = 8.dp).widthIn(max = 360.dp),
    )
}

@Composable
private fun ConversationRow(
    conversation: SocialConversation,
    names: Names,
    self: String,
    selected: Boolean,
    social: DesktopSocial,
    onClick: () -> Unit,
) {
    val owner = conversation.ownerMxid
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) ShiroPalette.InkRaised else ShiroPalette.Ink)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(owner, names.of(owner), 40.dp) { social.avatars.loadProfileAvatar(owner) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (owner == self) "Ton salon" else conversation.title,
                    fontSize = 15.sp,
                    fontWeight = if (conversation.unreadCount > 0) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (conversation.lastTimestamp > 0) {
                    Text(shortTime(conversation.lastTimestamp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val preview = conversation.lastBody?.let { body ->
                    val sender = conversation.lastSenderMxid
                    when (sender) {
                        null -> body
                        self -> "Toi : $body"
                        else -> "${conversation.lastSenderName ?: names.of(sender)} : $body"
                    }
                } ?: "Pas encore de message"
                Text(
                    preview,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (conversation.unreadCount > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.heightIn(min = 18.dp).widthIn(min = 18.dp).clip(CircleShape).background(ShiroPalette.Seal)
                            .padding(horizontal = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (conversation.unreadCount > 99) "99+" else conversation.unreadCount.toString(),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ShiroPalette.Paper,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationPane(social: DesktopSocial, conversation: SocialConversation, self: String, names: Names) {
    val scope = rememberCoroutineScope()
    var timeline by remember(conversation.roomId) { mutableStateOf<SocialThreadTimeline?>(null) }
    var failure by remember(conversation.roomId) { mutableStateOf<String?>(null) }
    var draft by remember(conversation.roomId) { mutableStateOf("") }
    var sendError by remember(conversation.roomId) { mutableStateOf<String?>(null) }

    LaunchedEffect(conversation.roomId) {
        social.timelines.observeRoom(conversation.roomId, conversation.ownerMxid).collect { result ->
            when (result) {
                is SocialResult.Success -> {
                    timeline = result.value
                    failure = null
                }
                is SocialResult.Failure -> failure = result.error.toText()
            }
        }
    }
    val items = timeline?.items.orEmpty()
    val newest = items.lastOrNull()?.eventId
    LaunchedEffect(conversation.roomId, newest) {
        if (newest != null) {
            runCatching { social.session.clientOrNull()?.getRoom(conversation.roomId)?.markAsRead(ReceiptType.READ) }
        }
    }

    fun send() {
        val body = draft.trim()
        if (body.isEmpty()) return
        draft = ""
        sendError = null
        scope.launch {
            val result = social.dispatcher.execute(SocialCommand.SendToRoom(conversation.roomId, body))
            if (result is SocialResult.Failure) {
                sendError = result.error.toText()
                if (draft.isEmpty()) draft = body
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(conversation.ownerMxid, names.of(conversation.ownerMxid), 32.dp) {
                social.avatars.loadProfileAvatar(conversation.ownerMxid)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (conversation.ownerMxid == self) "Ton salon" else conversation.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val status = when (timeline?.status) {
                    TimelineStatus.SYNCING, null -> "Synchronisation"
                    TimelineStatus.OFFLINE -> "Hors ligne, messages en cache"
                    else -> null
                }
                if (status != null) Text(status, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HorizontalDivider(color = ShiroPalette.InkLine)

        val listState = rememberLazyListState()
        LaunchedEffect(items.size) {
            if (items.isNotEmpty()) listState.animateScrollToItem(items.size - 1)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                failure != null && items.isEmpty() -> Hint(failure!!, Modifier.align(Alignment.Center))
                timeline == null -> Hint("Chargement des messages", Modifier.align(Alignment.Center))
                items.isEmpty() -> Hint("Aucun message. Écris le premier.", Modifier.align(Alignment.Center))
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(items.size, key = { items[it].eventId }) { index ->
                        val item = items[index]
                        val previous = items.getOrNull(index - 1)
                        val newDay = previous == null || dayOf(previous.sentAt) != dayOf(item.sentAt)
                        if (newDay) DaySeparator(item.sentAt)
                        val grouped = !newDay && previous?.sender == item.sender &&
                            item.sentAt.epochSecond - previous.sentAt.epochSecond < 5 * 60
                        MessageLine(item, mine = item.sender == self, showSender = !grouped, names = names, social = social)
                    }
                }
            }
        }

        if (sendError != null) {
            Text(
                sendError!!,
                color = ShiroPalette.Seal,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        Composer(draft, onDraft = { draft = it }, onSend = ::send)
    }
}

@Composable
private fun DaySeparator(at: Instant) {
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(dayLabel(at), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MessageLine(item: SocialTimelineItem, mine: Boolean, showSender: Boolean, names: Names, social: DesktopSocial) {
    val text = when (item) {
        is SocialTimelineItem.ReplyItem -> when {
            item.media != null && item.body.isBlank() -> "Image"
            item.media != null -> "Image : ${item.body}"
            else -> item.body
        }
        is SocialTimelineItem.MomentItem -> buildString {
            append("Moment")
            item.payload.work.title?.let { append(" · ").append(it) }
            item.payload.episode.number?.let { append(" · ép. ").append(formatNumber(it)) }
            item.payload.note?.takeIf { it.isNotBlank() }?.let { append("\n").append(it) }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(top = if (showSender) 10.dp else 0.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!mine) {
            if (showSender) {
                Avatar(item.sender, names.of(item.sender), 28.dp) { social.avatars.loadProfileAvatar(item.sender) }
            } else {
                Spacer(Modifier.width(28.dp))
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start, modifier = Modifier.widthIn(max = 520.dp)) {
            if (showSender) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!mine) {
                        Text(names.of(item.sender), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(clock(item.sentAt), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(4.dp))
            }
            val shape = RoundedCornerShape(14.dp)
            Box(
                (if (mine) Modifier.clip(shape).background(ShiroPalette.InkRaised) else Modifier.border(1.dp, ShiroPalette.InkLine, shape))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(text, fontSize = 14.sp, lineHeight = 20.sp)
            }
            when (item.deliveryState) {
                DeliveryState.PENDING -> Text("Envoi", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                DeliveryState.FAILED -> Text("Non envoyé", fontSize = 11.sp, color = ShiroPalette.Seal)
                DeliveryState.SENT -> Unit
            }
        }
    }
}

@Composable
private fun Composer(draft: String, onDraft: (String) -> Unit, onSend: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Box(
            Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(ShiroPalette.InkRaised)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (draft.isEmpty()) Text("Écrire un message", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                value = draft,
                onValueChange = onDraft,
                textStyle = TextStyle(color = ShiroPalette.Paper, fontSize = 14.sp, lineHeight = 20.sp),
                cursorBrush = SolidColor(ShiroPalette.Paper),
                maxLines = 6,
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                    // Enter sends, Shift+Enter goes to the next line.
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && !event.isShiftPressed) {
                        onSend()
                        true
                    } else {
                        false
                    }
                },
            )
        }
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onSend, enabled = draft.isNotBlank()) {
            Icon(
                Icons.AutoMirrored.Filled.Send,
                contentDescription = "Envoyer",
                tint = if (draft.isNotBlank()) ShiroPalette.Paper else ShiroPalette.Mist,
            )
        }
    }
}

private val zone: ZoneId get() = ZoneId.systemDefault()
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dayFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.FRENCH)
private val shortDayFormat = DateTimeFormatter.ofPattern("d MMM", java.util.Locale.FRENCH)

private fun dayOf(at: Instant): LocalDate = at.atZone(zone).toLocalDate()

fun clock(at: Instant): String = at.atZone(zone).format(clockFormat)

private fun dayLabel(at: Instant): String {
    val day = dayOf(at)
    val today = LocalDate.now(zone)
    return when (day) {
        today -> "Aujourd'hui"
        today.minusDays(1) -> "Hier"
        else -> day.format(dayFormat).replaceFirstChar { it.uppercase() }
    }
}

fun shortTime(epochMs: Long): String {
    val at = Instant.ofEpochMilli(epochMs)
    return if (dayOf(at) == LocalDate.now(zone)) clock(at) else dayOf(at).format(shortDayFormat)
}

private fun formatNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
