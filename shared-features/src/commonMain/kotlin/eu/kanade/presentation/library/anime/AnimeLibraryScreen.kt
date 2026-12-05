package eu.kanade.presentation.library.anime

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.util.fastAll
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.entries.components.LibraryBottomActionMenu
import eu.kanade.presentation.library.DeleteLibraryEntryDialog
import eu.kanade.presentation.library.anime.AnimeLibraryContent
import eu.kanade.presentation.library.anime.AnimeLibraryNavigation
import eu.kanade.presentation.library.anime.AnimeLibraryScreen
import eu.kanade.presentation.library.anime.AnimeLibrarySettingsDialog
import eu.kanade.presentation.library.components.CollectionToolbar
import eu.kanade.presentation.library.components.LibraryToolbar
import eu.kanade.presentation.more.onboarding.GETTING_STARTED_URL
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryScreenModel
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibrarySettingsScreenModel
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.library.anime.LibraryAnime
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.PlatformBackHandler

/** What the anime library screen asks of the app hosting it. */
class AnimeLibraryNavigation(
    val openAnime: (id: Long) -> Unit,
    val playEpisode: suspend (Episode) -> Unit,
    val globalSearch: (query: String) -> Unit,
    val editCategories: () -> Unit,
    /** Starts a library update of [Category] (all when null); false if one is already running. */
    val refresh: (Category?) -> Boolean,
    val onSelectionModeChange: suspend (Boolean) -> Unit = {},
    val onLoaded: () -> Unit = {},
)

/** The anime library: toolbar, collections, selection menu and dialogs. Shared by both apps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimeLibraryScreen(
    screenModel: AnimeLibraryScreenModel,
    settingsScreenModel: AnimeLibrarySettingsScreenModel,
    navigation: AnimeLibraryNavigation,
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val state by screenModel.state.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val updatingCategory = stringResource(MR.strings.updating_category)
    val updateAlreadyRunning = stringResource(MR.strings.update_already_running)
    val noEntriesFound = stringResource(MR.strings.information_no_entries_found)

    val onClickRefresh: (Category?) -> Boolean = { category ->
        val started = navigation.refresh(category)
        scope.launch {
            snackbarHostState.showSnackbar(if (started) updatingCategory else updateAlreadyRunning)
        }
        started
    }

    val defaultTitle = stringResource(AYMR.strings.label_anime_library)

    val currentCategory = screenModel.getCurrentCategory()
        ?.let { categoryId -> state.categories.firstOrNull { it.id == categoryId } }
    val navigateUpFromCollection: () -> Unit = {
        screenModel.popCategory()
        val categoryIndex = screenModel.getCurrentCategory()
            ?.let { categoryId -> state.categories.indexOfFirst { it.id == categoryId } }
            ?: -1
        if (categoryIndex >= 0) {
            screenModel.activeCategoryIndex = categoryIndex
        }
    }

    val gridState = rememberLazyGridState()
    var showCollectionEdit by remember { mutableStateOf(false) }
    val isHeaderVisible by remember { derivedStateOf { gridState.firstVisibleItemIndex == 0 } }
    val collectionBarAlpha by animateFloatAsState(
        targetValue = if (isHeaderVisible) 0f else 1f,
        label = "Collection bar alpha",
    )
    LaunchedEffect(currentCategory?.id) {
        showCollectionEdit = false
    }

    Scaffold(
        topBar = { scrollBehavior ->
            val title = state.getToolbarTitle(
                defaultTitle = defaultTitle,
                defaultCategoryTitle = stringResource(MR.strings.label_default),
                page = screenModel.activeCategoryIndex,
            )
            val tabVisible = state.showCategoryTabs && state.categories.size > 1
            if (currentCategory != null && state.selection.isEmpty()) {
                CollectionToolbar(
                    title = currentCategory.name,
                    titleAlpha = collectionBarAlpha,
                    hasActiveFilters = state.hasActiveFilters,
                    navigateUp = navigateUpFromCollection,
                    onEdit = { showCollectionEdit = true },
                    onClickFilter = screenModel::showSettingsDialog,
                    onClickRefresh = { onClickRefresh(currentCategory) },
                    onClickOpenRandomEntry = {
                        scope.launch {
                            val randomItem = screenModel.getRandomAnimelibItemForCurrentCategory()
                            if (randomItem != null) {
                                navigation.openAnime(randomItem.libraryAnime.anime.id)
                            } else {
                                snackbarHostState.showSnackbar(noEntriesFound)
                            }
                        }
                    },
                    scrollBehavior = null,
                )
            } else {
                LibraryToolbar(
                    hasActiveFilters = state.hasActiveFilters,
                    selectedCount = state.selection.size,
                    title = title,
                    onClickUnselectAll = screenModel::clearSelection,
                    onClickSelectAll = { screenModel.selectAll(screenModel.activeCategoryIndex) },
                    onClickInvertSelection = {
                        screenModel.invertSelection(
                            screenModel.activeCategoryIndex,
                        )
                    },
                    onClickFilter = screenModel::showSettingsDialog,
                    onClickRefresh = {
                        onClickRefresh(
                            state.categories[screenModel.activeCategoryIndex],
                        )
                    },
                    onClickGlobalUpdate = { onClickRefresh(null) },
                    onClickOpenRandomEntry = {
                        scope.launch {
                            val randomItem = screenModel.getRandomAnimelibItemForCurrentCategory()
                            if (randomItem != null) {
                                navigation.openAnime(randomItem.libraryAnime.anime.id)
                            } else {
                                snackbarHostState.showSnackbar(noEntriesFound)
                            }
                        }
                    },
                    searchQuery = state.searchQuery,
                    onSearchQueryChange = screenModel::search,
                    scrollBehavior = scrollBehavior.takeIf { !tabVisible }, // For scroll overlay when no tab
                    navigateUp = if (currentCategory != null) navigateUpFromCollection else null,
                )
            }
        },
        bottomBar = {
            LibraryBottomActionMenu(
                visible = state.selectionMode,
                onChangeCategoryClicked = screenModel::openChangeCategoryDialog,
                onMarkAsViewedClicked = { screenModel.markSeenSelection(true) },
                onMarkAsUnviewedClicked = { screenModel.markSeenSelection(false) },
                onDownloadClicked = screenModel::runDownloadActionSelection
                    .takeIf { state.selection.fastAll { it.anime.source != 0L } },
                onDeleteClicked = screenModel::openDeleteAnimeDialog,
                isManga = false,
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { contentPadding ->
        when {
            state.isLoading -> LoadingScreen(Modifier.padding(contentPadding))
            state.searchQuery.isNullOrEmpty() && !state.hasActiveFilters && state.isLibraryEmpty -> {
                val handler = LocalUriHandler.current
                EmptyScreen(
                    stringRes = MR.strings.information_empty_library,
                    modifier = Modifier.padding(contentPadding),
                    actions = persistentListOf(
                        EmptyScreenAction(
                            stringRes = MR.strings.getting_started_guide,
                            icon = Icons.AutoMirrored.Outlined.HelpOutline,
                            onClick = { handler.openUri(GETTING_STARTED_URL) },
                        ),
                    ),
                )
            }
            else -> {
                AnimeLibraryContent(
                    categories = state.categories,
                    searchQuery = state.searchQuery,
                    selection = state.selection,
                    contentPadding = contentPadding,
                    currentCategory = currentCategory,
                    currentPage = { screenModel.activeCategoryIndex },
                    hasActiveFilters = state.hasActiveFilters,
                    showPageTabs = state.showCategoryTabs || !state.searchQuery.isNullOrEmpty(),
                    onChangeCurrentPage = { newPage ->
                        screenModel.activeCategoryIndex = newPage
                    },
                    onCategoryClick = { category ->
                        val index = state.categories.indexOf(category)
                        if (index >= 0) {
                            screenModel.activeCategoryIndex = index
                        }
                        screenModel.pushCategory(category.id)
                    },
                    onAnimeClicked = { navigation.openAnime(it) },
                    onContinueWatchingClicked = { it: LibraryAnime ->
                        scope.launchIO {
                            val episode = screenModel.getNextUnseenEpisode(it.anime)
                            if (episode != null) navigation.playEpisode(episode)
                        }
                        Unit
                    },
                    showGridContinueButton = state.showAnimeContinueButton,
                    onToggleSelection = screenModel::toggleSelection,
                    onToggleRangeSelection = {
                        screenModel.toggleRangeSelection(it)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onRefresh = onClickRefresh,
                    onGlobalSearchClicked = {
                        navigation.globalSearch(screenModel.state.value.searchQuery ?: "")
                    },
                    getNumberOfAnimeForCategory = { state.getAnimeCountForCategory(it) },
                    getDisplayMode = { screenModel.getDisplayMode() },
                    getColumnsForOrientation = {
                        screenModel.getColumnsPreferenceForCurrentOrientation(
                            it,
                        )
                    },
                    gridState = gridState,
                    showEditDialog = showCollectionEdit,
                    onDismissEditDialog = { showCollectionEdit = false },
                    getAnimeLibraryForPage = { state.getAnimelibItemsByPage(it) },
                )
            }
        }
    }

    val onDismissRequest = screenModel::closeDialog
    when (val dialog = state.dialog) {
        is AnimeLibraryScreenModel.Dialog.SettingsSheet -> run {
            val category = state.categories.getOrNull(screenModel.activeCategoryIndex)
            if (category == null) {
                onDismissRequest()
                return@run
            }
            AnimeLibrarySettingsDialog(
                onDismissRequest = onDismissRequest,
                screenModel = settingsScreenModel,
                category = category,
            )
        }
        is AnimeLibraryScreenModel.Dialog.ChangeCategory -> {
            ChangeCategoryDialog(
                initialSelection = dialog.initialSelection,
                onDismissRequest = onDismissRequest,
                onEditCategories = {
                    screenModel.clearSelection()
                    navigation.editCategories()
                },
                onConfirm = { include, exclude ->
                    screenModel.clearSelection()
                    screenModel.setAnimeCategories(dialog.anime, include, exclude)
                },
            )
        }
        is AnimeLibraryScreenModel.Dialog.DeleteAnime -> {
            DeleteLibraryEntryDialog(
                containsLocalEntry = dialog.anime.any { it.source == 0L },
                onDismissRequest = onDismissRequest,
                onConfirm = { deleteAnime, deleteEpisode ->
                    screenModel.removeAnimes(dialog.anime, deleteAnime, deleteEpisode)
                    screenModel.clearSelection()
                },
                isManga = false,
            )
        }
        null -> {}
    }

    PlatformBackHandler(enabled = state.selectionMode || state.searchQuery != null || !screenModel.isAtRoot()) {
        when {
            state.selectionMode -> screenModel.clearSelection()
            state.searchQuery != null -> screenModel.search(null)
            !screenModel.isAtRoot() -> {
                screenModel.popCategory()
                val categoryIndex = screenModel.getCurrentCategory()
                    ?.let { categoryId -> state.categories.indexOfFirst { it.id == categoryId } }
                    ?: -1
                if (categoryIndex >= 0) {
                    screenModel.activeCategoryIndex = categoryIndex
                }
            }
            else -> {
                // At root level - do nothing, let HomeScreen handle going to dashboard
            }
        }
    }

    LaunchedEffect(state.selectionMode, state.dialog) {
        navigation.onSelectionModeChange(state.selectionMode)
    }

    LaunchedEffect(state.isLoading) {
        if (!state.isLoading) navigation.onLoaded()
    }
}
