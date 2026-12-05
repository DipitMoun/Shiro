package shiro.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.social.activity.SocialActivityItem
import eu.kanade.tachiyomi.data.social.activity.SocialActivityKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import shiro.desktop.social.DesktopSocial

private val coverCache = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()

/** What friends add to their library, newest first. */
@Composable
fun ActivityScreen(social: DesktopSocial, names: Names) {
    val feed by social.activity.feed.collectAsState()
    val reels by social.stories.reels.collectAsState()
    var openReel by remember { mutableStateOf<eu.kanade.tachiyomi.data.social.story.StoryReel?>(null) }
    LaunchedEffect(Unit) { runCatching { social.activity.refreshFeed() } }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { social.stories.refresh() }
            kotlinx.coroutines.delay(60_000)
        }
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp)) {
        item { PaneTitle("Activité") }
        if (reels.isNotEmpty()) {
            item { StoriesStrip(reels, names, social) { openReel = it } }
        }
        if (feed.isEmpty()) {
            item { Hint("Rien pour l'instant. Quand un ami ajoute un anime ou un manga sur son téléphone, tu le vois ici.") }
        }
        items(feed.sortedByDescending { it.timestamp }, key = { it.eventId }) { item ->
            ActivityRow(social, item, names)
        }
    }
    openReel?.let { reel ->
        // The reel as it is now: a story may have expired while the viewer was open.
        val current = reels.firstOrNull { it.authorMxid == reel.authorMxid } ?: reel
        StoryViewer(current, names, social) { openReel = null }
    }
    }
}

@Composable
private fun ActivityRow(social: DesktopSocial, item: SocialActivityItem, names: Names) {
    val verb = when (item.kind) {
        SocialActivityKind.ANIME_ADDED -> "a ajouté l'anime"
        SocialActivityKind.MANGA_ADDED -> "lit maintenant"
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(social, item.coverUrl)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(item.actorMxid, names.of(item.actorMxid), 20.dp) { social.avatars.loadProfileAvatar(item.actorMxid) }
                Spacer(Modifier.width(8.dp))
                Text(
                    "${names.of(item.actorMxid)} $verb",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(item.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(shortTime(item.timestamp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Cover(social: DesktopSocial, url: String?) {
    var image by remember(url) { mutableStateOf(url?.let { coverCache[it] }) }
    if (url != null && image == null) {
        LaunchedEffect(url) {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    social.http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                        if (response.isSuccessful) response.body.bytes() else null
                    }
                }.getOrNull()
            }
            decodeImage(bytes)?.let {
                coverCache[url] = it
                image = it
            }
        }
    }
    val shape = RoundedCornerShape(6.dp)
    Box(Modifier.size(width = 48.dp, height = 68.dp).clip(shape).background(ShiroPalette.InkRaised)) {
        image?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}
