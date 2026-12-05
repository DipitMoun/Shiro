package shiro.desktop.anime

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.SAnime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import shiro.desktop.ui.ShiroPalette
import kotlin.coroutines.cancellation.CancellationException

enum class CatalogueMode(val label: String) { Popular("Populaires"), Latest("Récents"), Search("Recherche") }

/** One source's catalogue, kept while the user opens an anime and comes back. */
class CatalogueState(val source: AnimeCatalogueSource) {
    var mode by mutableStateOf(CatalogueMode.Popular)
        private set
    var query by mutableStateOf("")
    val items = mutableStateListOf<SAnime>()
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var hasNext by mutableStateOf(true)
        private set
    val grid = LazyGridState()
    private var page = 0
    private var job: Job? = null

    fun show(mode: CatalogueMode, scope: CoroutineScope) {
        if (mode == CatalogueMode.Search && query.isBlank()) return
        this.mode = mode
        job?.cancel()
        items.clear()
        page = 0
        hasNext = true
        error = null
        loadNext(scope)
    }

    fun loadNext(scope: CoroutineScope) {
        if (loading || !hasNext) return
        loading = true
        error = null
        job = scope.launch {
            try {
                val next = page + 1
                val result = when (mode) {
                    CatalogueMode.Popular -> source.getPopularAnime(next)
                    CatalogueMode.Latest -> source.getLatestUpdates(next)
                    CatalogueMode.Search -> source.getSearchAnime(next, query.trim(), AnimeFilterList())
                }
                val known = items.mapTo(HashSet()) { it.url }
                items.addAll(result.animes.filter { known.add(it.url) })
                page = next
                hasNext = result.hasNextPage && result.animes.isNotEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = e
            } finally {
                loading = false
            }
        }
    }
}

@Composable
fun CatalogueView(state: CatalogueState, covers: Covers, onOpen: (SAnime) -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(state) {
        if (state.items.isEmpty() && state.error == null) state.loadNext(scope)
    }
    // Next page when the last rows come into view.
    LaunchedEffect(state) {
        snapshotFlow { state.grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= state.items.size - 8 && state.items.isNotEmpty()) state.loadNext(scope) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 20.dp, top = 20.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(state.source.name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    val modes = buildList {
                        add(CatalogueMode.Popular)
                        if (state.source.supportsLatest) add(CatalogueMode.Latest)
                        if (state.mode == CatalogueMode.Search) add(CatalogueMode.Search)
                    }
                    modes.forEach { mode -> ModeTab(mode.label, selected = state.mode == mode) { state.show(mode, scope) } }
                }
            }
            SearchField(state.query, onQuery = { state.query = it }, onSearch = { state.show(CatalogueMode.Search, scope) }, onClear = {
                state.query = ""
                if (state.mode == CatalogueMode.Search) state.show(CatalogueMode.Popular, scope)
            })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(152.dp),
                state = state.grid,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 28.dp, end = 28.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                itemsIndexed(state.items, key = { _, anime -> anime.url }) { _, anime ->
                    AnimeTile(anime, state.source, covers) { onOpen(anime) }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                        when {
                            state.loading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = ShiroPalette.Mist)
                            state.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(state.error!!.toText(), color = ShiroPalette.Mist, fontSize = 14.sp)
                                TextButton(onClick = { state.loadNext(scope) }) { Text("Réessayer", color = ShiroPalette.Paper) }
                            }
                            state.items.isEmpty() -> Text(
                                if (state.mode == CatalogueMode.Search) "Rien trouvé pour « ${state.query.trim()} »." else "Cette source ne renvoie rien pour l'instant.",
                                color = ShiroPalette.Mist,
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) ShiroPalette.Paper else ShiroPalette.Mist,
        )
        Spacer(Modifier.height(4.dp))
        Box(Modifier.width(18.dp).height(2.dp).background(if (selected) ShiroPalette.Seal else ShiroPalette.Ink))
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, onSearch: () -> Unit, onClear: () -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text("Chercher un anime", color = ShiroPalette.Mist, fontSize = 14.sp) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = ShiroPalette.Mist, modifier = Modifier.size(18.dp)) },
        trailingIcon = if (query.isNotEmpty()) {
            { IconButton(onClick = onClear) { Icon(Icons.Filled.Clear, contentDescription = "Effacer", tint = ShiroPalette.Mist, modifier = Modifier.size(18.dp)) } }
        } else {
            null
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = Modifier.width(300.dp).onPreviewKeyEvent { event ->
            if (event.key == Key.Enter && event.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) {
                onSearch()
                true
            } else {
                false
            }
        },
    )
}

@Composable
fun AnimeTile(anime: SAnime, source: AnimeCatalogueSource, covers: Covers, onClick: () -> Unit) {
    val cover by rememberCover(covers, source, anime.thumbnail_url)
    Column(Modifier.clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(ShiroPalette.InkRaised),
            contentAlignment = Alignment.Center,
        ) {
            cover?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                ?: Text(anime.title.take(1).uppercase(), fontSize = 28.sp, color = ShiroPalette.InkLine, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            anime.title,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            color = ShiroPalette.Paper,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
