package shiro.desktop.anime

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import shiro.desktop.ui.NavIcons
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.SAnime
import shiro.desktop.ui.ShiroLogo
import shiro.desktop.ui.ShiroPalette
import shiro.extensions.ExtensionHost
import shiro.library.AnimeLibrary
import shiro.library.LibraryAnime
import shiro.library.LibraryCategory

/**
 * The anime library, laid out like the mobile one: the recent works first, then the
 * collections (categories), then the works that sit in no collection. A collection opens
 * on its own works. A work opens its sheet.
 */
@Composable
fun AnimeLibraryView(
    library: AnimeLibrary,
    host: ExtensionHost,
    covers: Covers,
    openBrowser: (String) -> Unit,
    onExplore: () -> Unit,
) {
    val rows by remember { library.observeLibrary() }.collectAsState(null)
    val categories by remember { library.observeCategories() }.collectAsState(emptyList())
    val installed by host.installed.collectAsState()
    val sources = remember(installed) {
        installed.flatMap { it.sources }.filterIsInstance<AnimeCatalogueSource>().associateBy { it.id }
    }
    val playback = rememberPlayback(openBrowser)
    var openCollection by remember { mutableStateOf<Long?>(null) }
    var openWork by remember { mutableStateOf<LibraryAnime?>(null) }
    var query by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        val work = openWork
        val all = rows
        when {
            work != null -> {
                val source = sources[work.source]
                if (source == null) {
                    MissingSource(work, onBack = { openWork = null }, onExplore = onExplore)
                } else {
                    AnimeSheet(
                        source = source,
                        anime = work.toSAnime(),
                        library = library,
                        covers = covers,
                        onBack = { openWork = null },
                        onPlay = playback::play,
                        onNotice = playback::tell,
                    )
                }
            }
            all == null -> Unit
            all.isEmpty() -> EmptyLibrary(onExplore)
            else -> LibraryGrid(
                rows = all,
                categories = categories,
                sources = sources,
                covers = covers,
                openCollection = categories.firstOrNull { it.id == openCollection },
                query = query,
                onQuery = { query = it },
                onOpenCollection = { openCollection = it },
                onOpenWork = { openWork = it },
            )
        }
        PlaybackNotice(playback)
    }
}

private fun LibraryAnime.toSAnime() = SAnime.create().also {
    it.url = url
    it.title = title
    it.thumbnail_url = thumbnailUrl
}

@Composable
private fun LibraryGrid(
    rows: List<LibraryAnime>,
    categories: List<LibraryCategory>,
    sources: Map<Long, AnimeSource>,
    covers: Covers,
    openCollection: LibraryCategory?,
    query: String?,
    onQuery: (String?) -> Unit,
    onOpenCollection: (Long?) -> Unit,
    onOpenWork: (LibraryAnime) -> Unit,
) {
    // One row per category the anime is in: the works themselves are the distinct ids.
    val works = remember(rows) { rows.distinctBy { it.id } }
    val byCategory = remember(rows) { rows.groupBy { it.category } }
    val searching = query != null

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = 28.dp, end = 28.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Toolbar(
                title = openCollection?.name ?: "Animé",
                onBack = if (openCollection != null) ({ onOpenCollection(null) }) else null,
                query = query,
                onQuery = onQuery,
            )
        }

        when {
            searching -> {
                val needle = query.orEmpty().trim()
                val found = works.filter { needle.isEmpty() || it.title.contains(needle, ignoreCase = true) }
                if (found.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("Aucun titre ne correspond.", fontSize = 14.sp, color = ShiroPalette.Mist, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                workItems(found, sources, covers, onOpenWork)
            }
            openCollection != null -> {
                section("Œuvres")
                workItems(byCategory[openCollection.id].orEmpty(), sources, covers, onOpenWork)
            }
            else -> {
                val recent = works.filter { it.lastSeen > 0 }.sortedByDescending { it.lastSeen }.take(8)
                if (recent.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        RecentRow(recent, sources, covers, onOpenWork)
                    }
                }
                val collections = categories.filter { byCategory[it.id].orEmpty().isNotEmpty() }
                if (collections.isNotEmpty()) {
                    section("Collections")
                    items(collections, key = { "collection_${it.id}" }) { category ->
                        val inside = byCategory[category.id].orEmpty()
                        CollectionCard(
                            name = category.name,
                            works = inside,
                            sources = sources,
                            covers = covers,
                            onClick = { onOpenCollection(category.id) },
                            onWork = onOpenWork,
                        )
                    }
                }
                val loose = byCategory[0L].orEmpty()
                if (loose.isNotEmpty()) {
                    section("Œuvres")
                    workItems(loose, sources, covers, onOpenWork)
                }
            }
        }
    }
}

private fun LazyGridScope.section(title: String) {
    item(span = { GridItemSpan(maxLineSpan) }) {
        // A thin line, then the title: the mobile library's section separator.
        Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(ShiroPalette.InkLine))
            Spacer(Modifier.height(12.dp))
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
        }
    }
}

private fun LazyGridScope.workItems(
    works: List<LibraryAnime>,
    sources: Map<Long, AnimeSource>,
    covers: Covers,
    onOpenWork: (LibraryAnime) -> Unit,
) {
    items(works, key = { "work_${it.id}" }) { work ->
        WorkCard(work, sources[work.source], covers) { onOpenWork(work) }
    }
}

@Composable
private fun Toolbar(title: String, onBack: (() -> Unit)?, query: String?, onQuery: (String?) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", tint = ShiroPalette.Paper)
            }
            Spacer(Modifier.width(4.dp))
        }
        if (query == null) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper, modifier = Modifier.weight(1f))
            IconButton(onClick = { onQuery("") }) {
                Icon(Icons.Filled.Search, contentDescription = "Rechercher", tint = ShiroPalette.Paper)
            }
        } else {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Row(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(8.dp)).background(ShiroPalette.InkRaised).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = ShiroPalette.Mist, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Rechercher dans la bibliothèque", fontSize = 14.sp, color = ShiroPalette.Mist)
                    BasicTextField(
                        value = query,
                        onValueChange = { onQuery(it) },
                        singleLine = true,
                        textStyle = TextStyle(color = ShiroPalette.Paper, fontSize = 14.sp),
                        cursorBrush = SolidColor(ShiroPalette.Paper),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
            }
            IconButton(onClick = { onQuery(null) }) {
                Icon(Icons.Filled.Close, contentDescription = "Fermer la recherche", tint = ShiroPalette.Paper)
            }
        }
    }
}

@Composable
private fun RecentRow(recent: List<LibraryAnime>, sources: Map<Long, AnimeSource>, covers: Covers, onOpen: (LibraryAnime) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(recent, key = { "recent_${it.id}" }) { work ->
            Column(Modifier.width(132.dp).clip(RoundedCornerShape(8.dp)).clickable { onOpen(work) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(ShiroPalette.InkRaised)) {
                    CoverImage(covers, sources[work.source], work.thumbnailUrl)
                    ProgressRing(work, Modifier.align(Alignment.BottomEnd).padding(6.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(work.title, fontSize = 13.sp, color = ShiroPalette.Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The mobile compact grid item: the cover, the title over a dark fade, the progress ring. */
@Composable
private fun WorkCard(work: LibraryAnime, source: AnimeSource?, covers: Covers, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(ShiroPalette.InkRaised).clickable(onClick = onClick),
    ) {
        CoverImage(covers, source, work.thumbnailUrl)
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.42f)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)))),
        )
        Text(
            work.title,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        )
        if (work.totalCount > 0) ProgressRing(work, Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
}

@Composable
private fun CollectionCard(
    name: String,
    works: List<LibraryAnime>,
    sources: Map<Long, AnimeSource>,
    covers: Covers,
    onClick: () -> Unit,
    onWork: (LibraryAnime) -> Unit,
) {
    val withCover = works.filter { !it.thumbnailUrl.isNullOrBlank() }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(ShiroPalette.InkRaised)) {
            if (withCover.size >= 3) {
                // Three covers and the cell that opens the collection.
                Column(Modifier.fillMaxSize().padding(3.dp)) {
                    Row(Modifier.weight(1f)) {
                        MosaicCell(Modifier.weight(1f).fillMaxHeight(), onClick = { onWork(withCover[0]) }) { CoverImage(covers, sources[withCover[0].source], withCover[0].thumbnailUrl) }
                        MosaicCell(Modifier.weight(1f).fillMaxHeight(), onClick = { onWork(withCover[1]) }) { CoverImage(covers, sources[withCover[1].source], withCover[1].thumbnailUrl) }
                    }
                    Row(Modifier.weight(1f)) {
                        MosaicCell(Modifier.weight(1f).fillMaxHeight(), onClick = { onWork(withCover[2]) }) { CoverImage(covers, sources[withCover[2].source], withCover[2].thumbnailUrl) }
                        OpenCell(Modifier.weight(1f).fillMaxHeight().padding(2.dp), onClick)
                    }
                }
            } else {
                val first = withCover.firstOrNull()
                if (first != null) {
                    CoverImage(covers, sources[first.source], first.thumbnailUrl)
                } else {
                    Image(ShiroLogo, contentDescription = null, modifier = Modifier.align(Alignment.Center).size(56.dp))
                }
                OpenCell(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(34.dp), onClick)
            }
        }
        Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp, top = 6.dp))
        Text(if (works.size > 1) "${works.size} titres" else "${works.size} titre", fontSize = 12.sp, color = ShiroPalette.Mist, modifier = Modifier.padding(start = 2.dp, top = 2.dp))
    }
}

@Composable
private fun MosaicCell(modifier: Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Box(
        modifier.padding(2.dp).clip(RoundedCornerShape(8.dp)).background(ShiroPalette.Ink)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) { content() }
}

@Composable
private fun OpenCell(modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(NavIcons.More, contentDescription = "Ouvrir la collection", tint = Color.White)
    }
}

@Composable
private fun CoverImage(covers: Covers, source: AnimeSource?, url: String?) {
    val cover by rememberCover(covers, source, url)
    cover?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
}

/** Share of the series already seen, written in the middle like the mobile badge. */
@Composable
private fun ProgressRing(work: LibraryAnime, modifier: Modifier = Modifier) {
    val share = if (work.totalCount > 0) work.seenCount.toFloat() / work.totalCount else 0f
    Box(modifier.size(34.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
            val stroke = 3.dp.toPx()
            val inset = stroke / 2
            val arc = Size(size.width - stroke, size.height - stroke)
            drawArc(Color.White.copy(alpha = 0.22f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
            if (share > 0f) {
                drawArc(Color.White, -90f, 360f * share, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        Text("${(share * 100).toInt()}", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@Composable
private fun EmptyLibrary(onExplore: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Votre bibliothèque est vide", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
        Spacer(Modifier.height(8.dp))
        Text("Ouvrez un anime dans Explorer et ajoutez-le à la bibliothèque.", fontSize = 14.sp, color = ShiroPalette.Mist)
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = onExplore) { Text("Ouvrir Explorer", color = ShiroPalette.Paper, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun MissingSource(work: LibraryAnime, onBack: () -> Unit, onExplore: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(start = 12.dp, top = 12.dp)) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", tint = ShiroPalette.Paper)
        }
        Column(Modifier.padding(start = 16.dp, top = 8.dp)) {
            Text(work.title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
            Spacer(Modifier.height(10.dp))
            Text(
                "La source de cet anime n'est pas installée. Installez son extension depuis Explorer pour le regarder.",
                fontSize = 14.sp,
                color = ShiroPalette.Mist,
            )
            TextButton(onClick = onExplore, contentPadding = PaddingValues(0.dp)) {
                Text("Ouvrir Explorer", color = ShiroPalette.Paper, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
