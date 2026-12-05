package shiro.desktop.anime

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import shiro.desktop.ui.ShiroPalette
import shiro.extensions.EpisodeVideos
import shiro.extensions.HosterVideos
import shiro.library.AnimeLibrary
import shiro.library.LibraryCategory
import java.text.DateFormat
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException

private sealed interface Loaded<out T> {
    data object Loading : Loaded<Nothing>
    data class Done<T>(val value: T) : Loaded<T>
    data class Failed(val error: Throwable) : Loaded<Nothing>
}

private suspend fun <T> attempt(block: suspend () -> T): Loaded<T> = try {
    Loaded.Done(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Loaded.Failed(e)
}

/** Details and episodes of one anime. An episode opens its hosters; a video plays. */
@Composable
fun AnimeSheet(
    source: AnimeCatalogueSource,
    anime: SAnime,
    library: AnimeLibrary,
    covers: Covers,
    onBack: () -> Unit,
    playback: Playback,
) {
    var details by remember(anime.url) { mutableStateOf<Loaded<SAnime>>(Loaded.Loading) }
    var episodes by remember(anime.url) { mutableStateOf<Loaded<List<SEpisode>>>(Loaded.Loading) }
    var openEpisode by remember(anime.url) { mutableStateOf<String?>(null) }
    var retry by remember { mutableStateOf(0) }
    LaunchedEffect(anime.url, retry) {
        launch { details = attempt { source.getAnimeDetails(anime) } }
        launch { episodes = attempt { source.getEpisodeList(anime) } }
    }
    val shown = (details as? Loaded.Done)?.value?.let { merged(anime, it) } ?: anime

    val scope = rememberCoroutineScope()
    val stored by remember(source.id, anime.url) { library.observeEntry(source.id, anime.url) }.collectAsState(null)
    val storedId = stored?.id
    val storedEpisodes by remember(storedId) {
        storedId?.let(library::observeEpisodes) ?: flowOf(emptyList())
    }.collectAsState(emptyList())
    val byUrl = storedEpisodes.associateBy { it.url }
    val categories by remember { library.observeCategories() }.collectAsState(emptyList())
    var pickCategories by remember { mutableStateOf(false) }

    // Once stored, the anime follows what the source says (title, cover, new episodes).
    LaunchedEffect(storedId, details, episodes) {
        if (storedId == null) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            (details as? Loaded.Done)?.let { library.upsertAnime(source.id, merged(anime, it.value)) }
            (episodes as? Loaded.Done)?.let { library.syncEpisodes(storedId, it.value) }
        }
    }

    fun addToLibrary(categoryIds: List<Long>) {
        scope.launch(Dispatchers.IO) { library.addToLibrary(source.id, shown, categoryIds) }
    }

    // Plays in the built-in player, from where it stopped, and keeps the progress as Android does.
    fun play(episode: SEpisode, video: Video) {
        val list = (episodes as? Loaded.Done)?.value
        val title = shown.title
        scope.launch {
            val stored = withContext(Dispatchers.IO) {
                list?.let {
                    val id = library.upsertAnime(source.id, shown)
                    library.syncEpisodes(id, it)
                    library.observeEpisodes(id).first().firstOrNull { e -> e.url == episode.url }
                }?.also { library.recordHistory(it.id) }
            }
            val resume = stored?.takeIf { !it.seen && it.totalSeconds > 0 && it.lastSecondSeen < it.totalSeconds * 0.95 }
            playback.play(video, title, episode.name, startAtMs = resume?.lastSecondSeen ?: 0L) { position, duration ->
                stored?.let { s -> playback.io.launch { library.saveProgress(s.id, position, duration) } }
            }
        }
    }

    if (pickCategories) {
        CategoryPicker(
            categories = categories,
            selected = emptySet(),
            onDismiss = { pickCategories = false },
            onConfirm = { ids -> pickCategories = false; addToLibrary(ids) },
        )
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(Modifier.padding(start = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", tint = ShiroPalette.Paper)
                }
                Text(source.name, fontSize = 13.sp, color = ShiroPalette.Mist)
            }
        }
        item { Header(shown, source, covers, details) }
        item {
            val inLibrary = stored?.favorite == true
            Row(Modifier.padding(start = 28.dp, top = 20.dp)) {
                LibraryAction(inLibrary) {
                    when {
                        inLibrary -> storedId?.let { id -> scope.launch(Dispatchers.IO) { library.removeFromLibrary(id) } }
                        categories.isNotEmpty() -> pickCategories = true
                        else -> { addToLibrary(emptyList()); playback.tell("Ajouté à la bibliothèque") }
                    }
                }
            }
        }
        item {
            Row(Modifier.padding(start = 28.dp, end = 28.dp, top = 28.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
                Text("Épisodes", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
                (episodes as? Loaded.Done)?.let {
                    Spacer(Modifier.width(10.dp))
                    Text("${it.value.size}", fontSize = 14.sp, color = ShiroPalette.Mist)
                }
            }
        }
        when (val e = episodes) {
            Loaded.Loading -> item { Spinner() }
            is Loaded.Failed -> item {
                Column(Modifier.padding(horizontal = 28.dp)) {
                    Text(e.error.toText(), color = ShiroPalette.Mist, fontSize = 14.sp)
                    TextButton(onClick = { retry++ }) { Text("Réessayer", color = ShiroPalette.Paper) }
                }
            }
            is Loaded.Done -> {
                if (e.value.isEmpty()) item { Text("Aucun épisode pour l'instant.", Modifier.padding(horizontal = 28.dp), color = ShiroPalette.Mist) }
                items(e.value, key = { it.url }) { episode ->
                    val known = byUrl[episode.url]
                    EpisodeRow(
                        source = source,
                        episode = episode,
                        seen = known?.seen == true,
                        onToggleSeen = known?.let { k -> { scope.launch(Dispatchers.IO) { library.setSeen(listOf(k.id), !k.seen) } } },
                        open = openEpisode == episode.url,
                        onToggle = { openEpisode = if (openEpisode == episode.url) null else episode.url },
                        onPlay = { video -> play(episode, video) },
                    )
                }
            }
        }
    }
}

private fun merged(base: SAnime, details: SAnime): SAnime = SAnime.create().apply {
    url = base.url
    title = details.title.ifBlank { base.title }
    thumbnail_url = details.thumbnail_url ?: base.thumbnail_url
    description = details.description ?: base.description
    genre = details.genre ?: base.genre
    author = details.author ?: base.author
    artist = details.artist ?: base.artist
    status = details.status
}

@Composable
private fun Header(anime: SAnime, source: AnimeCatalogueSource, covers: Covers, details: Loaded<SAnime>) {
    val cover by rememberCover(covers, source, anime.thumbnail_url)
    Row(Modifier.padding(horizontal = 28.dp, vertical = 8.dp)) {
        Box(
            Modifier.width(200.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(ShiroPalette.InkRaised),
        ) {
            cover?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.width(28.dp))
        Column(Modifier.weight(1f)) {
            Text(anime.title, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
            val facts = listOfNotNull(anime.author ?: anime.artist, statusText(anime.status))
            if (facts.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(facts.joinToString(", "), fontSize = 14.sp, color = ShiroPalette.Mist)
            }
            anime.genre?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(14.dp))
                Text(it, fontSize = 13.sp, color = ShiroPalette.Mist)
            }
            Spacer(Modifier.height(18.dp))
            when {
                anime.description != null -> Description(anime.description!!)
                details is Loaded.Loading -> Spinner(start = 0.dp)
                details is Loaded.Failed -> Text(details.error.toText(), fontSize = 14.sp, color = ShiroPalette.Mist)
            }
        }
    }
}

@Composable
private fun Description(text: String) {
    var full by remember(text) { mutableStateOf(false) }
    Text(
        text.trim(),
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = ShiroPalette.Paper.copy(alpha = 0.86f),
        maxLines = if (full) Int.MAX_VALUE else 6,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(640.dp),
    )
    if (text.length > 420) {
        Text(
            if (full) "Réduire" else "Lire la suite",
            fontSize = 13.sp,
            color = ShiroPalette.Paper,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 6.dp).clickable { full = !full },
        )
    }
}

@Composable
private fun EpisodeRow(
    source: AnimeCatalogueSource,
    episode: SEpisode,
    seen: Boolean,
    onToggleSeen: (() -> Unit)?,
    open: Boolean,
    onToggle: () -> Unit,
    onPlay: (Video) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 28.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(3.dp).height(20.dp).background(if (open) ShiroPalette.Seal else ShiroPalette.Ink))
            Spacer(Modifier.width(12.dp))
            // Seen episodes fade, as on Android.
            val tone = if (seen) 0.45f else 1f
            Column(Modifier.weight(1f)) {
                Text(episode.name, fontSize = 15.sp, color = ShiroPalette.Paper.copy(alpha = tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(
                    episode.date_upload.takeIf { it > 0 }?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) },
                    episode.scanlator?.takeIf { it.isNotBlank() },
                )
                if (meta.isNotEmpty()) Text(meta.joinToString(", "), fontSize = 12.sp, color = ShiroPalette.Mist.copy(alpha = tone))
            }
            if (onToggleSeen != null) {
                IconButton(onClick = onToggleSeen, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.Done,
                        contentDescription = if (seen) "Marquer comme non vu" else "Marquer comme vu",
                        tint = if (seen) ShiroPalette.Paper else ShiroPalette.Mist.copy(alpha = 0.4f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (open) VideoChoices(source, episode, onPlay)
        Box(Modifier.padding(start = 28.dp).fillMaxWidth().height(1.dp).background(ShiroPalette.InkLine))
    }
}

@Composable
private fun VideoChoices(source: AnimeCatalogueSource, episode: SEpisode, onPlay: (Video) -> Unit) {
    var groups by remember(episode.url) { mutableStateOf<Loaded<List<HosterVideos>>>(Loaded.Loading) }
    var retry by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(episode.url, retry) {
        groups = Loaded.Loading
        groups = attempt { EpisodeVideos.load(source, episode) }
    }
    Column(Modifier.padding(start = 43.dp, end = 28.dp, bottom = 14.dp)) {
        when (val g = groups) {
            Loaded.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = ShiroPalette.Mist)
                Spacer(Modifier.width(10.dp))
                Text("Recherche des lecteurs…", fontSize = 13.sp, color = ShiroPalette.Mist)
            }
            is Loaded.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.error.toText(), fontSize = 13.sp, color = ShiroPalette.Mist, modifier = Modifier.weight(1f, fill = false))
                TextButton(onClick = { scope.launch { retry++ } }) { Text("Réessayer", color = ShiroPalette.Paper) }
            }
            is Loaded.Done -> {
                val usable = g.value.filter { it.videos.isNotEmpty() }
                if (usable.isEmpty()) {
                    Text("Aucun lecteur ne répond pour cet épisode.", fontSize = 13.sp, color = ShiroPalette.Mist)
                }
                usable.forEach { group ->
                    if (group.name != Hoster.NO_HOSTER_LIST) {
                        Text(group.name, fontSize = 12.sp, color = ShiroPalette.Mist, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                    }
                    group.videos.forEach { video -> VideoRow(video) { onPlay(video) } }
                }
                val down = g.value.count { it.videos.isEmpty() }
                if (down > 0 && usable.isNotEmpty()) {
                    Text(
                        if (down == 1) "1 lecteur ne répond pas." else "$down lecteurs ne répondent pas.",
                        fontSize = 12.sp,
                        color = ShiroPalette.Mist,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoRow(video: Video, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = ShiroPalette.Paper, modifier = Modifier.size(18.dp))
        Text(video.videoTitle.ifBlank { video.videoUrl }, fontSize = 14.sp, color = ShiroPalette.Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Spinner(start: androidx.compose.ui.unit.Dp = 28.dp) {
    Box(Modifier.padding(start = start, top = 12.dp, bottom = 12.dp)) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = ShiroPalette.Mist)
    }
}

/** The library button of the action row: a heart, filled once the anime is in. */
@Composable
private fun LibraryAction(inLibrary: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            if (inLibrary) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = null,
            tint = if (inLibrary) ShiroPalette.Seal else ShiroPalette.Paper,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (inLibrary) "Dans la bibliothèque" else "Ajouter à la bibliothèque",
            fontSize = 12.sp,
            color = if (inLibrary) ShiroPalette.Paper else ShiroPalette.Mist,
        )
    }
}

/** "Définir la catégorie", as on Android: tick the categories the anime goes into. */
@Composable
fun CategoryPicker(
    categories: List<LibraryCategory>,
    selected: Set<Long>,
    onDismiss: () -> Unit,
    onConfirm: (List<Long>) -> Unit,
) {
    var ticked by remember(selected) { mutableStateOf(selected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ShiroPalette.InkRaised,
        title = { Text("Définir la catégorie", color = ShiroPalette.Paper) },
        text = {
            Column {
                categories.forEach { category ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                            .clickable { ticked = if (category.id in ticked) ticked - category.id else ticked + category.id }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = category.id in ticked,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = ShiroPalette.Paper, checkmarkColor = ShiroPalette.Ink),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(category.name, color = ShiroPalette.Paper, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(categories.map { it.id }.filter { it in ticked }) }) {
                Text("OK", color = ShiroPalette.Paper)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = ShiroPalette.Mist) } },
    )
}
