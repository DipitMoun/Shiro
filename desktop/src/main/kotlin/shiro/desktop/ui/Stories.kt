package shiro.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.social.story.StoryContent
import eu.kanade.tachiyomi.data.social.story.StoryItem
import eu.kanade.tachiyomi.data.social.story.StoryReel
import kotlinx.coroutines.delay
import shiro.desktop.social.DesktopSocial
import java.time.Instant

/** The reels of the user and the friends, as round avatars; a seal-red ring marks what is new. */
@Composable
fun StoriesStrip(reels: List<StoryReel>, names: Names, social: DesktopSocial, onOpen: (StoryReel) -> Unit) {
    if (reels.isEmpty()) return
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(bottom = 8.dp),
    ) {
        items(reels, key = { it.authorMxid }) { reel ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(68.dp).clickable { onOpen(reel) },
            ) {
                Box(
                    Modifier.size(64.dp).border(2.dp, if (reel.hasUnseen) ShiroPalette.Seal else ShiroPalette.InkLine, CircleShape)
                        .padding(4.dp),
                ) {
                    Avatar(reel.authorMxid, names.of(reel.authorMxid), 56.dp) { social.avatars.loadProfileAvatar(reel.authorMxid) }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    names.of(reel.authorMxid),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (reel.hasUnseen) ShiroPalette.Paper else ShiroPalette.Mist,
                )
            }
        }
    }
}

/** Full-window viewer: photos play for a few seconds each, arrows and the keyboard move, Esc closes. */
@Composable
fun StoryViewer(reel: StoryReel, names: Names, social: DesktopSocial, onClose: () -> Unit) {
    val items = reel.items.sortedBy { it.postedAtMillis }
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val firstUnseen = items.indexOfFirst { it.postedAtMillis > social.stories.seenUpTo(reel.authorMxid) }
    var index by remember(reel.authorMxid) { mutableStateOf(if (firstUnseen >= 0) firstUnseen else 0) }
    val item = items[index.coerceIn(items.indices)]
    val focus = remember { FocusRequester() }

    fun next() = if (index < items.lastIndex) index++ else onClose()
    fun previous() { if (index > 0) index-- }

    LaunchedEffect(item.eventId) {
        social.stories.markSeen(reel.authorMxid, item.postedAtMillis)
        focus.requestFocus()
        // Photos move on by themselves; the rest waits for the user.
        if (item.content is StoryContent.Media && !(item.content as StoryContent.Media).isVideo) {
            delay(PHOTO_MS)
            next()
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color(0xF20B0E12))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.Escape -> onClose()
                    Key.DirectionRight, Key.Spacebar -> next()
                    Key.DirectionLeft -> previous()
                    else -> return@onKeyEvent false
                }
                true
            },
    ) {
        Column(
            Modifier.align(Alignment.Center).widthIn(max = 460.dp).fillMaxHeight().padding(vertical = 24.dp),
        ) {
            // One bar per story, the past ones filled.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items.forEachIndexed { i, _ ->
                    Box(
                        Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(if (i <= index) ShiroPalette.Paper else ShiroPalette.InkLine),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(reel.authorMxid, names.of(reel.authorMxid), 32.dp) { social.avatars.loadProfileAvatar(reel.authorMxid) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(names.of(reel.authorMxid), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(ago(item.postedAtMillis), fontSize = 12.sp, color = ShiroPalette.Mist)
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Fermer", tint = ShiroPalette.Paper) }
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ShiroPalette.InkRaised),
                contentAlignment = Alignment.Center,
            ) {
                StoryBody(item, social)
            }
            item.caption?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            }
        }
        IconButton(onClick = ::previous, enabled = index > 0, modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Précédente", tint = ShiroPalette.Paper, modifier = Modifier.size(36.dp))
        }
        IconButton(onClick = ::next, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Suivante", tint = ShiroPalette.Paper, modifier = Modifier.size(36.dp))
        }
    }
}

@Composable
private fun StoryBody(item: StoryItem, social: DesktopSocial) {
    when (val content = item.content) {
        is StoryContent.Media -> if (content.isVideo) {
            NotHereYet("Vidéo", "La lecture des vidéos arrive avec le lecteur de l'ordinateur. Elle se regarde sur le téléphone en attendant.")
        } else {
            var image by remember(item.eventId) { mutableStateOf<ImageBitmap?>(null) }
            var failed by remember(item.eventId) { mutableStateOf(false) }
            LaunchedEffect(item.eventId) {
                val decoded = decodeImage(social.stories.loadMedia(item))
                if (decoded == null) failed = true else image = decoded
            }
            val bitmap = image
            when {
                bitmap != null -> Image(bitmap, contentDescription = item.caption, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                failed -> Text("Photo indisponible", color = ShiroPalette.Mist, fontSize = 14.sp)
                else -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = ShiroPalette.Paper)
            }
        }
        is StoryContent.Music -> NotHereYet(
            content.theme.label ?: "Extrait musical",
            "L'écoute des extraits arrive avec le lecteur de l'ordinateur. Il s'écoute sur le téléphone en attendant.",
        )
    }
}

@Composable
private fun NotHereYet(title: String, text: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = ShiroPalette.Mist, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, fontSize = 13.sp, lineHeight = 19.sp, color = ShiroPalette.Mist, textAlign = TextAlign.Center)
    }
}

private fun ago(epochMs: Long): String {
    val minutes = (System.currentTimeMillis() - epochMs) / 60_000
    return when {
        minutes < 1 -> "À l'instant"
        minutes < 60 -> "Il y a $minutes min"
        else -> "Il y a ${minutes / 60} h"
    }
}

private const val PHOTO_MS = 6_000L
