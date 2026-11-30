package eu.kanade.tachiyomi.ui.browse.manga.source

import eu.kanade.tachiyomi.util.system.isPackageInstalled
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.ui.browse.manga.migration.sources.MigrateMangaSourceScreenModel
import eu.kanade.tachiyomi.ui.browse.manga.migration.manga.MigrateMangaScreen
import eu.kanade.tachiyomi.ui.browse.manga.extension.details.MangaExtensionDetailsScreen
import eu.kanade.tachiyomi.ui.browse.manga.extension.MangaExtensionsScreenModel
import eu.kanade.tachiyomi.ui.browse.manga.extension.MangaExtensionFilterScreen
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.presentation.more.settings.screen.browse.MangaExtensionReposScreen
import eu.kanade.presentation.browse.manga.mangaMigrationSection
import eu.kanade.presentation.browse.manga.rememberMangaExtensionsSection
import eu.kanade.presentation.browse.manga.MangaExtensionsSectionDialogs
import eu.kanade.presentation.browse.manga.mangaExtensionsSection
import eu.kanade.presentation.browse.manga.MangaExtensionsActions
import eu.kanade.presentation.browse.manga.MANGA_EXTENSIONS_HEADER_INDEX
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.manga.MangaDiscoverScreen
import eu.kanade.presentation.browse.manga.components.MangaExtensionIcon
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.data.multisource.MultiSourceMappingStore
import eu.kanade.tachiyomi.data.telegram.index.TelegramMediaKind
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.browse.manga.source.discover.MangaDiscoverScreenModel
import eu.kanade.tachiyomi.ui.browse.manga.search.UnifiedMangaSearchScreen
import eu.kanade.tachiyomi.ui.browse.telegram.TelegramSourceScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Composable
fun Screen.mangaSourcesTab(
    extensionsScreenModel: MangaExtensionsScreenModel,
    onPosterTint: (androidx.compose.ui.graphics.Color?) -> Unit = {},
): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val screenModel = rememberScreenModel { MangaDiscoverScreenModel() }
    val state by screenModel.state.collectAsState()
    val extensionsState by extensionsScreenModel.state.collectAsState()
    val migrationModel = rememberScreenModel { MigrateMangaSourceScreenModel() }
    val migrationState by migrationModel.state.collectAsState()

    val listState = rememberLazyListState()
    var migrationOpen by rememberSaveable { mutableStateOf(false) }
    var privateExtensionToUninstall by remember { mutableStateOf<MangaExtension?>(null) }

    val mappingStore: MultiSourceMappingStore = remember { Injekt.get() }
    val extensionManager: MangaExtensionManager = remember { Injekt.get() }
    val installedExtensions by extensionManager.installedExtensionsFlow.collectAsState(initial = emptyList())

    val allSourceIds = remember(installedExtensions) {
        installedExtensions.flatMap { it.sources }.map { it.id }.toSet()
    }
    var selectedSourceIds by remember(installedExtensions) {
        mutableStateOf(mappingStore.getSelectedMangaSourceIds() ?: allSourceIds)
    }
    var showMappingSources by remember { mutableStateOf(false) }

    val toggleExtension: (MangaExtension.Installed) -> Unit = { extension ->
        val ids = extension.sources.map { it.id }.toSet()
        selectedSourceIds = if (selectedSourceIds.containsAll(ids)) {
            selectedSourceIds - ids
        } else {
            selectedSourceIds + ids
        }
        mappingStore.setSelectedMangaSourceIds(selectedSourceIds)
    }

    val selectAllExtensions = {
        selectedSourceIds = allSourceIds
        mappingStore.setSelectedMangaSourceIds(allSourceIds)
    }

    LaunchedEffect(Unit) {
        screenModel.load()
    }

    LaunchedEffect(state.openMangaId) {
        val mangaId = state.openMangaId ?: return@LaunchedEffect
        screenModel.consumeOpen()
        navigator.push(MangaScreen(mangaId, fromSource = true))
    }

    // "Show the extensions" from a notification or a shortcut: scroll to their section.
    val pendingScroll by BrowseTab.pendingExtensionScroll.collectAsState()
    LaunchedEffect(pendingScroll) {
        if (pendingScroll == BrowseTab.ExtensionScroll.MANGA) {
            listState.animateScrollToItem(MANGA_EXTENSIONS_HEADER_INDEX)
            BrowseTab.clearPendingExtensionScroll()
        }
    }

    val extensionsSection = rememberMangaExtensionsSection(
        state = extensionsState,
        actions = MangaExtensionsActions(
            onSearch = extensionsScreenModel::search,
            onLongClickItem = { extension ->
                when (extension) {
                    is MangaExtension.Available -> extensionsScreenModel.installExtension(extension)
                    else -> {
                        if (context.isPackageInstalled(extension.pkgName)) {
                            extensionsScreenModel.uninstallExtension(extension)
                        } else {
                            privateExtensionToUninstall = extension
                        }
                    }
                }
            },
            onClickItemCancel = extensionsScreenModel::cancelInstallUpdateExtension,
            onOpenWebView = { extension ->
                extension.sources.getOrNull(0)?.let {
                    navigator.push(WebViewScreen(url = it.baseUrl, initialTitle = it.name, sourceId = it.id))
                }
            },
            onInstallExtension = extensionsScreenModel::installExtension,
            onUninstallExtension = { extensionsScreenModel.uninstallExtension(it) },
            onUpdateExtension = extensionsScreenModel::updateExtension,
            onTrustExtension = { extensionsScreenModel.trustExtension(it) },
            onOpenExtension = { navigator.push(MangaExtensionDetailsScreen(it.pkgName)) },
            onClickUpdateAll = extensionsScreenModel::updateAllExtensions,
            onBrowseExtension = { ext ->
                ext.sources.firstOrNull()?.let { source ->
                    navigator.push(BrowseMangaSourceScreen(source.id, null))
                }
            },
            onOpenFilter = { navigator.push(MangaExtensionFilterScreen()) },
            onOpenRepos = { navigator.push(MangaExtensionReposScreen()) },
        ),
    )

    return TabContent(
        titleRes = AYMR.strings.label_manga_sources,
        badgeNumber = extensionsState.updates.takeIf { it > 0 },
        actions = persistentListOf(
            AppBar.Action(
                title = stringResource(MR.strings.action_global_search),
                icon = Icons.Outlined.TravelExplore,
                onClick = { navigator.push(UnifiedMangaSearchScreen()) },
            ),
            AppBar.Action(
                title = "Extensions participantes",
                icon = Icons.Outlined.FilterList,
                onClick = { showMappingSources = true },
            ),
        ),
        content = { contentPadding, _ ->
            MangaDiscoverScreen(
                state = state,
                contentPadding = contentPadding,
                listState = listState,
                onRetry = screenModel::retry,
                onOpenTelegramSource = {
                    navigator.push(TelegramSourceScreen(TelegramMediaKind.DOCUMENT))
                },
                onOpenLocalMangaSource = {
                    navigator.push(
                        BrowseMangaSourceScreen(
                            sourceId = LocalMangaSource.ID,
                            listingQuery = null,
                        ),
                    )
                },
                onOpenWork = screenModel::open,
                onPosterTint = onPosterTint,
                extras = {
                    mangaExtensionsSection(extensionsSection)
                    mangaMigrationSection(
                        state = migrationState,
                        expanded = migrationOpen,
                        onToggleExpanded = { migrationOpen = !migrationOpen },
                        onClickItem = { source -> navigator.push(MigrateMangaScreen(source.id)) },
                        onLongClickItem = { source ->
                            val id = source.id.toString()
                            context.copyToClipboard(id, id)
                        },
                        onToggleSortingMode = migrationModel::toggleSortingMode,
                        onToggleSortingDirection = migrationModel::toggleSortingDirection,
                        onOpenHelp = { uriHandler.openUri("https://github.com/DipitMoun/Shiro/issues") },
                    )
                },
            )

            MangaExtensionsSectionDialogs(extensionsSection)
            privateExtensionToUninstall?.let { extension ->
                AlertDialog(
                    title = { Text(text = stringResource(MR.strings.ext_confirm_remove)) },
                    text = { Text(text = stringResource(MR.strings.remove_private_extension_message, extension.name)) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                extensionsScreenModel.uninstallExtension(extension)
                                privateExtensionToUninstall = null
                            },
                        ) { Text(text = stringResource(MR.strings.ext_remove)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { privateExtensionToUninstall = null }) {
                            Text(text = stringResource(MR.strings.action_cancel))
                        }
                    },
                    onDismissRequest = { privateExtensionToUninstall = null },
                )
            }

            if (showMappingSources) {
                val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ModalBottomSheet(
                    onDismissRequest = { showMappingSources = false },
                    sheetState = sheetState,
                ) {
                    MappingExtensionsSheetContent(
                        extensions = installedExtensions.filter { it.sources.isNotEmpty() },
                        selectedSourceIds = selectedSourceIds,
                        onToggle = toggleExtension,
                        onSelectAll = selectAllExtensions,
                    )
                }
            }
        },
    )
}

@Composable
private fun MappingExtensionsSheetContent(
    extensions: List<MangaExtension.Installed>,
    selectedSourceIds: Set<Long>,
    onToggle: (MangaExtension.Installed) -> Unit,
    onSelectAll: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Extensions participantes au mapping",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSelectAll) {
                Text("Tout activer")
            }
        }
        Text(
            text = "Seules les extensions activées seront interrogées pour attribuer les chapitres. " +
                "Les changements s'appliquent au prochain mapping ou via « Relancer ».",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        LazyColumn(modifier = Modifier.heightIn(max = 480.dp)) {
            items(extensions, key = { it.pkgName }) { extension ->
                val sourceIds = extension.sources.map { it.id }
                val checked = sourceIds.isNotEmpty() && selectedSourceIds.containsAll(sourceIds)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MangaExtensionIcon(
                        extension = extension,
                        modifier = Modifier.size(40.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = extension.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (checked) "Participante" else "Exclue",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = checked,
                        onCheckedChange = { onToggle(extension) },
                    )
                }
                HorizontalDivider()
            }
        }
    }
}
