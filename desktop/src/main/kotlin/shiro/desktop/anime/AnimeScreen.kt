package shiro.desktop.anime

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.SAnime
import shiro.desktop.ui.ShiroPalette
import shiro.extensions.ExtensionHost
import shiro.library.AnimeLibrary

private sealed interface AnimePane {
    data object Extensions : AnimePane
    data class Catalogue(val sourceId: Long) : AnimePane
}

/** The anime place: sources on the left, a catalogue, an anime or the extensions on the right. */
@Composable
fun AnimeScreen(host: ExtensionHost, library: AnimeLibrary, covers: Covers, openBrowser: (String) -> Unit) {
    val installed by host.installed.collectAsState()
    val sources = remember(installed) {
        installed.flatMap { it.sources }.filterIsInstance<AnimeCatalogueSource>().sortedBy { it.name.lowercase() }
    }
    var pane by remember { mutableStateOf<AnimePane?>(null) }
    var openAnime by remember { mutableStateOf<SAnime?>(null) }
    val catalogues = remember { mutableMapOf<Long, CatalogueState>() }
    val playback = rememberPlayback(openBrowser)

    val current = pane ?: sources.firstOrNull()?.let { AnimePane.Catalogue(it.id) } ?: AnimePane.Extensions

    Row(Modifier.fillMaxSize()) {
        SourcePane(
            sources = sources,
            current = current,
            onSource = { pane = AnimePane.Catalogue(it.id); openAnime = null },
            onExtensions = { pane = AnimePane.Extensions; openAnime = null },
        )
        Box(Modifier.width(1.dp).fillMaxHeight().background(ShiroPalette.InkLine))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            when (current) {
                AnimePane.Extensions -> ExtensionsView(host)
                is AnimePane.Catalogue -> {
                    val source = sources.firstOrNull { it.id == current.sourceId }
                    if (source == null) {
                        ExtensionsView(host)
                    } else {
                        val state = catalogues.getOrPut(source.id) { CatalogueState(source) }
                        val anime = openAnime
                        if (anime != null) {
                            AnimeSheet(source, anime, library, covers, onBack = { openAnime = null }, onPlay = playback::play, onNotice = playback::tell)
                        } else {
                            CatalogueView(state, covers, onOpen = { openAnime = it })
                        }
                    }
                }
            }
            PlaybackNotice(playback)
        }
    }
}

@Composable
private fun SourcePane(
    sources: List<AnimeCatalogueSource>,
    current: AnimePane,
    onSource: (AnimeCatalogueSource) -> Unit,
    onExtensions: () -> Unit,
) {
    Column(Modifier.width(232.dp).fillMaxHeight()) {
        Text("Anime", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper, modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 12.dp))
        LazyColumn(Modifier.weight(1f)) {
            if (sources.isEmpty()) {
                item {
                    Text(
                        "Aucune source. Installe une extension pour parcourir un catalogue.",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = ShiroPalette.Mist,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
            items(sources, key = { it.id }) { source ->
                PaneRow(
                    label = source.name,
                    detail = languageName(source.lang),
                    selected = current is AnimePane.Catalogue && current.sourceId == source.id,
                    onClick = { onSource(source) },
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ShiroPalette.InkLine))
        PaneRow(label = "Extensions", detail = null, selected = current == AnimePane.Extensions, onClick = onExtensions)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PaneRow(label: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(22.dp).background(if (selected) ShiroPalette.Seal else ShiroPalette.Ink))
        Spacer(Modifier.width(17.dp))
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                label,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) ShiroPalette.Paper else ShiroPalette.Paper.copy(alpha = 0.82f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!detail.isNullOrBlank()) Text(detail, fontSize = 11.sp, color = ShiroPalette.Mist)
        }
    }
}
