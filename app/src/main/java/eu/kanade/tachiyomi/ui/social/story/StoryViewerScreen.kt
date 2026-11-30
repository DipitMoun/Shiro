package eu.kanade.tachiyomi.ui.social.story

import eu.kanade.tachiyomi.data.social.story.ThemeResolver
import eu.kanade.tachiyomi.data.social.story.ThemePlayback
import android.widget.VideoView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.social.friends.SocialFriendStore
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState
import eu.kanade.tachiyomi.data.social.matrix.media.SocialAvatarLoader
import eu.kanade.tachiyomi.data.social.story.SocialStoryService
import eu.kanade.tachiyomi.data.social.story.StoryContent
import eu.kanade.tachiyomi.data.social.story.StoryExpiry
import eu.kanade.tachiyomi.data.social.story.StoryItem
import eu.kanade.tachiyomi.ui.social.ChatPicture
import eu.kanade.tachiyomi.ui.social.ParticipantAvatar
import eu.kanade.tachiyomi.ui.social.PictureView
import eu.kanade.tachiyomi.ui.social.SocialChatFriend
import eu.kanade.tachiyomi.ui.social.decodeChatPicture
import eu.kanade.tachiyomi.ui.social.home.shortHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import kotlin.math.abs

private const val SWIPE_PX = 110f
private const val PHOTO_MS = 6_000
private const val MUSIC_MS = 15_000
private const val DEFAULT_VIDEO_MS = 8_000

/**
 * Plays the stories of one person, full screen, like Instagram. Swipe sideways to move between the
 * stories (the page follows the finger), then on to the next person when the last one ends; tap the
 * right side for the next story and the left side for the previous one; hold to pause; swipe down
 * to leave.
 */
class StoryViewerScreen(
    private val authorMxid: String,
    /** The people whose stories come one after the other, in the order the home page shows them. */
    private val queue: List<String> = emptyList(),
) : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val service = remember { Injekt.get<SocialStoryService>() }
        val session = remember { Injekt.get<MatrixSessionManager>() }
        val friends = remember { Injekt.get<SocialFriendStore>() }
        val avatars = remember { Injekt.get<SocialAvatarLoader>() }
        val scope = rememberCoroutineScope()

        val self = (session.state.value as? SocialSessionState.Authenticated)?.account?.userId
        val isOwn = authorMxid == self
        val reel = remember { service.reels.value.firstOrNull { it.authorMxid == authorMxid } }
        if (reel == null || reel.items.isEmpty()) {
            LaunchedEffect(Unit) { navigator.pop() }
            return
        }

        val name = remember(authorMxid) {
            if (isOwn) "Votre story" else friends.friends.value.firstOrNull { it.mxid == authorMxid }?.displayName
                ?: shortHandle(authorMxid)
        }
        val avatar by produceState<ByteArray?>(null, authorMxid) {
            value = runCatching { avatars.loadProfileAvatar(authorMxid, 96) }.getOrNull()
        }

        var items by remember { mutableStateOf(reel.items) }
        // Starts at the first story the viewer has not seen yet.
        val startIndex = remember {
            val seenUpTo = service.seenUpTo(authorMxid)
            if (isOwn) 0 else reel.items.indexOfFirst { it.postedAtMillis > seenUpTo }.coerceAtLeast(0)
        }
        val pager = rememberPagerState(initialPage = startIndex) { items.size }
        var paused by remember { mutableStateOf(false) }
        var showOptions by remember { mutableStateOf(false) }
        val progress = remember { Animatable(0f) }

        val index = pager.currentPage
        val current = items.getOrNull(index)
        if (current == null) {
            LaunchedEffect(Unit) { navigator.pop() }
            return
        }

        // The person before and after in the queue: the stories go on with them.
        val at = remember(queue) { queue.indexOf(authorMxid) }
        val nextAuthor = if (at >= 0) queue.getOrNull(at + 1) else null
        val previousAuthor = if (at > 0) queue.getOrNull(at - 1) else null

        fun leaveForward() {
            if (nextAuthor != null) navigator.replace(StoryViewerScreen(nextAuthor, queue)) else navigator.pop()
        }

        fun leaveBackward() {
            if (previousAuthor != null) navigator.replace(StoryViewerScreen(previousAuthor, queue)) else scope.launch { progress.snapTo(0f) }
        }

        fun next() {
            if (pager.currentPage < items.lastIndex) scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } else leaveForward()
        }

        fun previous() {
            if (pager.currentPage > 0) scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } else leaveBackward()
        }

        // Frozen while a finger holds the story or drags the page.
        val holding = paused || pager.isScrollInProgress

        LaunchedEffect(current.eventId) { service.markSeen(authorMxid, current.postedAtMillis) }

        var durationMs by remember(current.eventId) { mutableIntStateOf(defaultDuration(current)) }
        LaunchedEffect(current.eventId) { progress.snapTo(0f) }
        LaunchedEffect(current.eventId, holding, durationMs) {
            if (holding) return@LaunchedEffect
            val remaining = ((1f - progress.value) * durationMs).toInt().coerceAtLeast(1)
            progress.animateTo(1f, tween(remaining, easing = LinearEasing))
            next()
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                // Watches the gesture without taking it: down leaves, and a swipe past the first or
                // the last story goes to the previous or the next person.
                .pointerInput(authorMxid) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var dx = 0f
                        var dy = 0f
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull() ?: break
                            val delta = change.positionChange()
                            dx += delta.x
                            dy += delta.y
                            if (!change.pressed) break
                        }
                        when {
                            dy > SWIPE_PX * 1.6f && dy > abs(dx) * 1.5f -> navigator.pop()
                            abs(dx) > abs(dy) && dx < -SWIPE_PX && pager.currentPage == items.lastIndex -> leaveForward()
                            abs(dx) > abs(dy) && dx > SWIPE_PX && pager.currentPage == 0 -> leaveBackward()
                        }
                    }
                }
                .pointerInput(authorMxid) {
                    detectTapGestures(
                        onPress = {
                            paused = true
                            tryAwaitRelease()
                            paused = false
                        },
                        onTap = { offset -> if (offset.x < size.width / 3f) previous() else next() },
                    )
                },
        ) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                key = { page -> items.getOrNull(page)?.eventId ?: page },
            ) { page ->
                val item = items.getOrNull(page)
                if (item != null) {
                    StoryBody(
                        item = item,
                        service = service,
                        paused = holding || page != pager.currentPage,
                        onDuration = { if (page == pager.currentPage) durationMs = it },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                // The page that leaves shrinks and fades a little, like a card put away.
                                val far = abs((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                                scaleX = 1f - 0.08f * far
                                scaleY = 1f - 0.08f * far
                                alpha = 1f - 0.4f * far
                            },
                    )
                }
            }

            // Dark veils so the header and the caption stay readable on any picture.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))),
            )

            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    items.forEachIndexed { i, _ ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.35f)),
                        ) {
                            val fill = when {
                                i < index -> 1f
                                i == index -> progress.value
                                else -> 0f
                            }
                            Box(Modifier.fillMaxHeight().fillMaxWidth(fill).background(Color.White))
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ParticipantAvatar(
                        participant = SocialChatFriend(authorMxid, name, avatar),
                        size = 34.dp,
                    )
                    Text(
                        text = name,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                    Text(
                        text = StoryExpiry.ago(current.postedAtMillis, System.currentTimeMillis()),
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                    Box(Modifier.weight(1f))
                    if (isOwn) {
                        IconButton(onClick = { showOptions = true; paused = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Options", tint = Color.White)
                        }
                    }
                }
            }

            current.caption?.takeIf { it.isNotBlank() }?.let { caption ->
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                ) {
                    Text(caption, color = Color.White, fontSize = 15.sp, lineHeight = 21.sp)
                }
            }
        }

        if (showOptions) {
            ModalBottomSheet(onDismissRequest = { showOptions = false; paused = false }) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(
                        text = "Disparaît dans ${hoursLeft(current)}. L'app la masque puis retire son contenu du message ; " +
                            "le fichier lui-même peut rester sur le serveur.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .pointerInput(current.eventId) {
                                detectTapGestures {
                                    scope.launch {
                                        if (service.delete(current)) {
                                            showOptions = false
                                            val remaining = items.filterNot { it.eventId == current.eventId }
                                            if (remaining.isEmpty()) {
                                                navigator.pop()
                                            } else {
                                                items = remaining
                                                                paused = false
                                            }
                                        }
                                    }
                                }
                            }
                            .padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error)
                        Text(
                            "Supprimer",
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 14.dp),
                        )
                    }
                }
            }
        }
    }

    private fun defaultDuration(item: StoryItem): Int = when (val c = item.content) {
        is StoryContent.Media -> if (c.isVideo) (c.durationMs?.toInt() ?: DEFAULT_VIDEO_MS).coerceAtLeast(2_000) else PHOTO_MS
        is StoryContent.Music -> MUSIC_MS
    }

    private fun hoursLeft(item: StoryItem): String {
        val left = (item.expiresAtMillis - System.currentTimeMillis()).coerceAtLeast(0)
        val hours = left / 3_600_000
        return if (hours >= 1) "$hours h" else "${left / 60_000} min"
    }
}

/** What the story shows: the picture, the video, or the extract of an opening. */
@Composable
private fun StoryBody(
    item: StoryItem,
    service: SocialStoryService,
    paused: Boolean,
    onDuration: (Int) -> Unit,
    modifier: Modifier,
) {
    when (val content = item.content) {
        is StoryContent.Media -> Box(modifier) {
            if (content.isVideo) {
                StoryVideo(item, service, paused, content.theme != null, onDuration, Modifier.fillMaxSize())
            } else {
                StoryPhoto(item, service, Modifier.fillMaxSize())
            }
            // A sound chosen by the author plays over the picture, with its card.
            content.theme?.let { theme ->
                // A photo lasts as long as its sound; a video as long as itself.
                StorySoundOverlay(theme, paused, Modifier.align(Alignment.BottomStart), if (content.isVideo) null else onDuration)
            }
        }
        is StoryContent.Music -> StoryMusic(content, paused, modifier, lift = if (item.caption.isNullOrBlank()) 0.dp else 72.dp, onDuration = onDuration)
    }
}

/** The sound of a photo or video story: plays it and shows what it is. */
@Composable
private fun StorySoundOverlay(
    theme: eu.kanade.tachiyomi.data.social.story.ThemeRef,
    paused: Boolean,
    modifier: Modifier,
    onDuration: ((Int) -> Unit)?,
) {
    val sound = rememberThemeSound(theme, paused)
    LaunchedEffect(sound.totalMs) {
        if (onDuration != null && sound.totalMs > 0) onDuration(theme.windowMs(sound.totalMs))
    }
    val meta = sound.playback?.metadata
    val title = meta?.title ?: theme.label ?: "Son"
    val subtitle = listOfNotNull(meta?.artist, meta?.slug ?: theme.slug).joinToString(" · ")
    Row(
        modifier = modifier
            .padding(start = 14.dp, bottom = 96.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            if (meta?.coverUrl != null) {
                coil3.compose.AsyncImage(
                    model = meta.coverUrl,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(Icons.Outlined.MusicNote, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        Column(Modifier.padding(start = 10.dp)) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            val line = if (sound.failed) "Son indisponible" else subtitle
            if (line.isNotBlank()) Text(line, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun StoryPhoto(item: StoryItem, service: SocialStoryService, modifier: Modifier) {
    val picture by produceState<ChatPicture?>(null, item.eventId) {
        value = withContext(Dispatchers.Default) {
            service.loadMedia(item)?.let { decodeChatPicture(it, 2400) } ?: ChatPicture.Broken
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        when (val p = picture) {
            is ChatPicture.Ready -> PictureView(p.drawable, fit = true, modifier = Modifier.fillMaxSize())
            ChatPicture.Broken -> Icon(Icons.Outlined.BrokenImage, "Image indisponible", tint = Color.White.copy(alpha = 0.7f))
            null -> CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun StoryVideo(
    item: StoryItem,
    service: SocialStoryService,
    paused: Boolean,
    muted: Boolean,
    onDuration: (Int) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val file by produceState<File?>(null, item.eventId) {
        value = withContext(Dispatchers.IO) {
            service.loadMedia(item)?.let { bytes ->
                File(context.cacheDir, "story_${item.eventId.hashCode()}.mp4").also { it.writeBytes(bytes) }
            }
        }
    }
    val pausedNow = androidx.compose.runtime.rememberUpdatedState(paused)
    var view by remember { mutableStateOf<VideoView?>(null) }
    LaunchedEffect(paused, view) {
        val v = view ?: return@LaunchedEffect
        if (paused) v.pause() else v.start()
    }
    DisposableEffect(item.eventId) { onDispose { view?.stopPlayback(); file?.delete() } }
    Box(modifier, contentAlignment = Alignment.Center) {
        val ready = file
        if (ready == null) {
            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoPath(ready.absolutePath)
                        setOnPreparedListener { player ->
                            player.isLooping = false
                            // The author's own sound replaces the sound of the clip.
                            if (muted) player.setVolume(0f, 0f)
                            if (duration > 0) onDuration(duration.coerceAtLeast(2_000))
                            if (!pausedNow.value) start()
                        }
                        view = this
                    }
                },
            )
        }
    }
}

/**
 * A story made of an extract of an opening or an ending: the video of the theme from the chosen
 * second, streamed from AnimeThemes (nothing is copied). When the video cannot be played the card
 * stays (artwork, title, artist) with the sound alone, and when AnimeThemes does not answer at all
 * the card comes from AniList and Jikan and only the extract is missing.
 */
@Composable
internal fun StoryMusic(
    content: StoryContent.Music,
    paused: Boolean,
    modifier: Modifier,
    lift: androidx.compose.ui.unit.Dp = 0.dp,
    onDuration: (Int) -> Unit = {},
) {
    val resolver = remember { ThemeResolver(Injekt.get()) }
    val theme = content.theme
    val playback by produceState<ThemePlayback?>(null, theme) { value = runCatching { resolver.resolve(theme) }.getOrNull() }
    var videoFailed by remember(theme) { mutableStateOf(false) }
    var videoReady by remember(theme) { mutableStateOf(false) }
    val videoUrl = playback?.videoUrl
    val useVideo = videoUrl != null && !videoFailed
    // The sound alone only when the video does not play.
    val sound = rememberThemeSound(theme, paused, enabled = playback != null && !useVideo)
    // The story lasts as long as the extract.
    LaunchedEffect(sound.totalMs) {
        if (sound.totalMs > 0) onDuration(theme.windowMs(sound.totalMs))
    }
    val pausedNow = androidx.compose.runtime.rememberUpdatedState(paused)
    var view by remember { mutableStateOf<VideoView?>(null) }
    LaunchedEffect(paused, view, videoReady) {
        val v = view ?: return@LaunchedEffect
        if (!videoReady) return@LaunchedEffect
        if (paused) v.pause() else v.start()
    }
    DisposableEffect(theme) { onDispose { view?.stopPlayback() } }

    val meta = playback?.metadata
    Box(
        modifier.background(Brush.verticalGradient(listOf(Color(0xFF2A1B5E), Color(0xFF0B0B14)))),
        contentAlignment = Alignment.Center,
    ) {
        if (useVideo && videoUrl != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoURI(android.net.Uri.parse(videoUrl))
                        setOnPreparedListener { player ->
                            player.isLooping = false
                            if (theme.startSeconds > 0) player.seekTo(theme.startSeconds * 1000)
                            if (duration > 0) onDuration(theme.windowMs(duration))
                            videoReady = true
                            if (!pausedNow.value) start()
                        }
                        setOnErrorListener { _, _, _ -> videoFailed = true; true }
                        view = this
                    }
                },
            )
            if (!videoReady) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
            // Title and artist over the picture, readable on any scene.
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))))
                    .padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 28.dp + lift),
            ) {
                Column {
                    Text(meta?.title ?: theme.label ?: "Extrait musical", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    val subtitle = listOfNotNull(meta?.artist, meta?.slug ?: theme.slug).joinToString(" · ")
                    if (subtitle.isNotBlank()) Text(subtitle, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                }
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(180.dp).clip(RoundedCornerShape(28.dp)).background(Color.White.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (meta?.coverUrl != null) {
                        coil3.compose.AsyncImage(
                            model = meta.coverUrl,
                            contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Outlined.MusicNote, null, tint = Color.White, modifier = Modifier.size(56.dp))
                    }
                }
                Text(
                    text = meta?.title ?: theme.label ?: "Extrait musical",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 32.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                val subtitle = listOfNotNull(meta?.artist, meta?.slug ?: theme.slug).joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(subtitle, color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp)
                }
                Text(
                    text = when {
                        sound.failed -> "Impossible de charger cet extrait"
                        playback == null -> "Chargement…"
                        else -> "Depuis ${theme.startSeconds / 60}:${"%02d".format(theme.startSeconds % 60)}"
                    },
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 13.sp,
                )
            }
        }
    }
}
