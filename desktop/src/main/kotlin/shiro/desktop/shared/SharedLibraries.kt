package shiro.desktop.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import eu.kanade.presentation.library.anime.AnimeLibraryNavigation
import eu.kanade.presentation.library.anime.AnimeLibraryScreen
import eu.kanade.presentation.library.manga.MangaLibraryNavigation
import eu.kanade.presentation.library.manga.MangaLibraryScreen
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryScreenModel
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibrarySettingsScreenModel
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryScreenModel
import eu.kanade.tachiyomi.ui.library.manga.MangaLibrarySettingsScreenModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import shiro.desktop.anime.AnimeSheet
import shiro.desktop.anime.Covers
import shiro.desktop.anime.Playback
import shiro.extensions.ExtensionHost
import shiro.library.AnimeLibrary
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.anime.model.Anime
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import shiro.desktop.ui.ShiroPalette

/**
 * The mobile anime library screen, as is. The PC only says where its buttons lead: a work opens
 * the PC work sheet (until the work screen is shared too), search goes to Explorer.
 */
@Composable
fun SharedAnimeLibrary(
    extensions: ExtensionHost,
    library: AnimeLibrary,
    covers: Covers,
    playback: Playback,
    updater: AnimeLibraryUpdater,
    onExplore: () -> Unit,
    onEditCategories: () -> Unit,
) {
    val screenModel = remember { AnimeLibraryScreenModel() }
    val settingsScreenModel = remember { AnimeLibrarySettingsScreenModel() }
    DisposableEffect(Unit) {
        onDispose {
            screenModel.dispose()
            settingsScreenModel.dispose()
        }
    }
    var openAnimeId by remember { mutableStateOf<Long?>(null) }

    val animeId = openAnimeId
    if (animeId != null) {
        AnimeWork(animeId, extensions, library, covers, playback, onBack = { openAnimeId = null }, onExplore = onExplore)
        return
    }
    TachiyomiTheme {
        AnimeLibraryScreen(
            screenModel = screenModel,
            settingsScreenModel = settingsScreenModel,
            navigation = AnimeLibraryNavigation(
                openAnime = { openAnimeId = it },
                // The episode's video is resolved on the work sheet, which has the source at hand.
                playEpisode = { openAnimeId = it.animeId },
                globalSearch = { onExplore() },
                editCategories = onEditCategories,
                refresh = updater::start,
            ),
        )
    }
}

/** The mobile manga library screen. No manga sources run on the PC yet, so it lists what a backup brings. */
@Composable
fun SharedMangaLibrary(onExplore: () -> Unit, onEditCategories: () -> Unit) {
    val screenModel = remember { MangaLibraryScreenModel() }
    val settingsScreenModel = remember { MangaLibrarySettingsScreenModel() }
    DisposableEffect(Unit) {
        onDispose {
            screenModel.dispose()
            settingsScreenModel.dispose()
        }
    }
    TachiyomiTheme {
        MangaLibraryScreen(
            screenModel = screenModel,
            settingsScreenModel = settingsScreenModel,
            navigation = MangaLibraryNavigation(
                openManga = {},
                readChapter = {},
                globalSearch = { onExplore() },
                editCategories = onEditCategories,
                refresh = { false },
            ),
        )
    }
}

@Composable
private fun AnimeWork(
    animeId: Long,
    extensions: ExtensionHost,
    library: AnimeLibrary,
    covers: Covers,
    playback: Playback,
    onBack: () -> Unit,
    onExplore: () -> Unit,
) {
    var anime by remember(animeId) { mutableStateOf<Anime?>(null) }
    LaunchedEffect(animeId) { anime = Injekt.get<GetAnime>().await(animeId) }
    val work = anime ?: return
    val installed by extensions.installed.collectAsState()
    val source = remember(installed, work.source) { extensions.source(work.source) }
    if (source == null) {
        MissingSource(work.title, onBack, onExplore)
        return
    }
    AnimeSheet(
        source = source,
        anime = work.toSAnime(),
        library = library,
        covers = covers,
        onBack = onBack,
        playback = playback,
    )
}

/**
 * Library update on the PC: fetches each work's episode list from its source and stores it,
 * like the mobile update job without notifications or downloads.
 */
class AnimeLibraryUpdater(private val extensions: ExtensionHost, private val library: AnimeLibrary) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = Mutex()

    /** False when an update is already running, as the mobile screen expects. */
    fun start(category: Category?): Boolean {
        if (!running.tryLock()) return false
        scope.launch {
            try {
                Injekt.get<GetLibraryAnime>().await()
                    .filter { category == null || it.category == category.id }
                    .distinctBy { it.id }
                    .forEach { item ->
                        val source = extensions.source(item.anime.source) ?: return@forEach
                        runCatching { source.getEpisodeList(item.anime.toSAnime()) }
                            .onSuccess { library.syncEpisodes(item.id, it) }
                    }
            } finally {
                running.unlock()
            }
        }
        return true
    }
}

// Same mapping as the Android app's Anime.toSAnime (app module, not shared yet).
private fun Anime.toSAnime(): SAnime = SAnime.create().also {
    it.url = url
    it.title = title
    it.artist = artist
    it.author = author
    it.description = description
    it.genre = genre.orEmpty().joinToString()
    it.status = status.toInt()
    it.thumbnail_url = thumbnailUrl
    it.background_url = backgroundUrl
    it.fetch_type = fetchType
    it.season_number = seasonNumber
    it.initialized = initialized
    it.memo = memo
}

@Composable
private fun MissingSource(title: String, onBack: () -> Unit, onExplore: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(start = 12.dp, top = 12.dp)) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", tint = ShiroPalette.Paper)
        }
        Column(Modifier.padding(start = 16.dp, top = 8.dp)) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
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
