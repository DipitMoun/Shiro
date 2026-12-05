package eu.kanade.presentation.library.manga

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
import eu.kanade.presentation.library.components.CollectionToolbar
import eu.kanade.presentation.library.components.LibraryToolbar
import eu.kanade.presentation.library.manga.MangaLibraryContent
import eu.kanade.presentation.library.manga.MangaLibraryNavigation
import eu.kanade.presentation.library.manga.MangaLibraryScreen
import eu.kanade.presentation.library.manga.MangaLibrarySettingsDialog
import eu.kanade.presentation.more.onboarding.GETTING_STARTED_URL
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryScreenModel
import eu.kanade.tachiyomi.ui.library.manga.MangaLibrarySettingsScreenModel
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.library.manga.LibraryManga
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.PlatformBackHandler

/** What the manga library screen asks of the app hosting it. */
class MangaLibraryNavigation(
    val openManga: (id: Long) -> Unit,
    val readChapter: suspend (Chapter) -> Unit,
    val globalSearch: (query: String) -> Unit,
    val editCategories: () -> Unit,
    /** Starts a library update of [Category] (all when null); false if one is already running. */
    val refresh: (Category?) -> Boolean,
    val onSelectionModeChange: suspend (Boolean) -> Unit = {},
    val onLoaded: () -> Unit = {},
    /** Back arrow in the toolbar, when the manga library is opened from More. */
    val navigateUp: (() -> Unit)? = null,
)

/** The manga library: toolbar, collections, selection menu and dialogs. Shared by both apps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangaLibraryScreen(
    screenModel: MangaLibraryScreenModel,
    settingsScreenModel: MangaLibrarySettingsScreenModel,
    navigation: MangaLibraryNavigation,
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val state by screenModel.state.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val updatingCategory = stringResource(MR.strings.updating_category)
    val updateAlreadyRunning = stringResource(MR.strings.update_already_running)
    val noEntriesFound = stringResource(MR.strings.information_no_entries_found)
    val noNextChapter = stringResource(MR.strings.no_next_chapter)

    val onClickRefresh: (Category?) -> Boolean = { category ->
        val started = navigation.refresh(category)
        scope.launch {
            snackbarHostState.showSnackbar(if (started) updatingCategory else updateAlreadyRunning)
        }
        started
    }

    val navigateUp = navigation.navigateUp

    val defaultTitle = stringResource(AYMR.strings.label_manga_library)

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
                            val randomItem = screenModel.getRandomLibraryItemForCurrentCategory()
                            if (randomItem != null) {
                                navigation.openManga(randomItem.libraryManga.manga.id)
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
                            val randomItem = screenModel.getRandomLibraryItemForCurrentCategory()
                            if (randomItem != null) {
                                navigation.openManga(randomItem.libraryManga.manga.id)
                            } else {
                                snackbarHostState.showSnackbar(noEntriesFound)
                            }
                        }
                    },
                    searchQuery = state.searchQuery,
                    onSearchQueryChange = screenModel::search,
                    scrollBehavior = scrollBehavior.takeIf { !tabVisible },
                    navigateUp = if (currentCategory != null) navigateUpFromCollection else navigateUp,
                )
            }
        },
        bottomBar = {
            LibraryBottomActionMenu(
                visible = state.selectionMode,
                onChangeCategoryClicked = screenModel::openChangeCategoryDialog,
                onMarkAsViewedClicked = { screenModel.markReadSelection(true) },
                onMarkAsUnviewedClicked = { screenModel.markReadSelection(false) },
                onDownloadClicked = screenModel::runDownloadActionSelection
                    .takeIf { state.selection.fastAll { it.manga.source != 0L } },
                onDeleteClicked = screenModel::openDeleteMangaDialog,
                isManga = true,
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
                MangaLibraryContent(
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
                    onMangaClicked = { navigation.openManga(it) },
                    onContinueReadingClicked = { it: LibraryManga ->
                        scope.launchIO {
                            val chapter = screenModel.getNextUnreadChapter(it.manga)
                            if (chapter != null) {
                                navigation.readChapter(chapter)
                            } else {
                                snackbarHostState.showSnackbar(noNextChapter)
                            }
                        }
                        Unit
                    },
                    showGridContinueButton = state.showMangaContinueButton,
                    onToggleSelection = screenModel::toggleSelection,
                    onToggleRangeSelection = {
                        screenModel.toggleRangeSelection(it)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onRefresh = onClickRefresh,
                    onGlobalSearchClicked = {
                        navigation.globalSearch(screenModel.state.value.searchQuery ?: "")
                    },
                    getNumberOfMangaForCategory = { state.getMangaCountForCategory(it) },
                    getDisplayMode = { screenModel.getDisplayMode() },
                    getColumnsForOrientation = {
                        screenModel.getColumnsPreferenceForCurrentOrientation(
                            it,
                        )
                    },
                    gridState = gridState,
                    showEditDialog = showCollectionEdit,
                    onDismissEditDialog = { showCollectionEdit = false },
                    getLibraryForPage = { state.getLibraryItemsByPage(it) },
                )
            }
        }
    }

    val onDismissRequest = screenModel::closeDialog
    when (val dialog = state.dialog) {
        is MangaLibraryScreenModel.Dialog.SettingsSheet -> run {
            val category = state.categories.getOrNull(screenModel.activeCategoryIndex)
            if (category == null) {
                onDismissRequest()
                return@run
            }
            MangaLibrarySettingsDialog(
                onDismissRequest = onDismissRequest,
                screenModel = settingsScreenModel,
                category = category,
            )
        }
        is MangaLibraryScreenModel.Dialog.ChangeCategory -> {
            ChangeCategoryDialog(
                initialSelection = dialog.initialSelection,
                onDismissRequest = onDismissRequest,
                onEditCategories = {
                    screenModel.clearSelection()
                    navigation.editCategories()
                },
                onConfirm = { include, exclude ->
                    screenModel.clearSelection()
                    screenModel.setMangaCategories(dialog.manga, include, exclude)
                },
            )
        }
        is MangaLibraryScreenModel.Dialog.DeleteManga -> {
            DeleteLibraryEntryDialog(
                containsLocalEntry = dialog.manga.any { it.source == 0L },
                onDismissRequest = onDismissRequest,
                onConfirm = { deleteManga, deleteChapter ->
                    screenModel.removeMangas(dialog.manga, deleteManga, deleteChapter)
                    screenModel.clearSelection()
                },
                isManga = true,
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
