package shiro.desktop.shared

import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import shiro.desktop.anime.toText
import shiro.extensions.LoadResult
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import eu.kanade.presentation.browse.anime.ExtensionSourcePickerDialog
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreenModel
import tachiyomi.domain.source.anime.interactor.GetRemoteAnime
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import eu.kanade.presentation.browse.anime.AnimeExtensionsActions
import eu.kanade.presentation.browse.anime.AnimeExtensionsSectionDialogs
import eu.kanade.presentation.browse.anime.animeExtensionsSection
import eu.kanade.presentation.browse.anime.rememberAnimeExtensionsSection
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionsScreenModel
import shiro.desktop.anime.rememberCover
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import eu.kanade.presentation.browse.anime.AnimeDiscoverScreen
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.ui.browse.anime.source.discover.AnimeDiscoverScreenModel
import shiro.desktop.anime.Covers
import shiro.desktop.anime.Playback
import shiro.extensions.ExtensionHost
import shiro.library.AnimeLibrary
import tachiyomi.presentation.core.components.material.Scaffold

/**
 * Explorer, as on the phone: the mobile discovery page (catalogue carousel, recommendations).
 * A work opens as a multi-source anime on the PC work sheet. Telegram and local files are not on
 * the PC, so their cards are hidden. The mobile extensions section follows, with the phone's
 * extension page, repositories and source browsing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedExplore(
    extensions: ExtensionHost,
    library: AnimeLibrary,
    covers: Covers,
    playback: Playback,
    onEditCategories: () -> Unit,
) {
    val screenModel = remember { AnimeDiscoverScreenModel() }
    DisposableEffect(Unit) { onDispose { screenModel.dispose() } }
    LaunchedEffect(Unit) { screenModel.load() }
    val state by screenModel.state.collectAsState()
    var openAnimeId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(state.openAnimeId) {
        state.openAnimeId?.let {
            openAnimeId = it
            screenModel.consumeOpen()
        }
    }
    val listState = rememberLazyListState()
    var showStores by remember { mutableStateOf(false) }
    var detailsPkg by remember { mutableStateOf<String?>(null) }
    var showLanguages by remember { mutableStateOf(false) }
    val failed by extensions.failed.collectAsState()
    var removeFailed by remember { mutableStateOf<LoadResult.Error?>(null) }
    val scope = rememberCoroutineScope()
    var browseSourceId by remember { mutableStateOf<Long?>(null) }
    var pickSourceOf by remember { mutableStateOf<AnimeExtension.Installed?>(null) }
    // Kept while a work opened from the listing is shown, so coming back keeps the page.
    val browseModel = remember(browseSourceId) {
        browseSourceId?.let { BrowseAnimeSourceScreenModel(it, GetRemoteAnime.QUERY_POPULAR) }
    }
    DisposableEffect(browseModel) { onDispose { browseModel?.dispose() } }

    // The phone's extensions section, under the discovery page as on the phone.
    val extensionsModel = remember { AnimeExtensionsScreenModel() }
    DisposableEffect(Unit) { onDispose { extensionsModel.dispose() } }
    val extensionsState by extensionsModel.state.collectAsState()
    val uriHandler = LocalUriHandler.current
    val extensionsSection = rememberAnimeExtensionsSection(
        state = extensionsState,
        actions = AnimeExtensionsActions(
            onSearch = extensionsModel::search,
            onLongClickItem = { extension ->
                when (extension) {
                    is AnimeExtension.Available -> extensionsModel.installExtension(extension)
                    else -> extensionsModel.uninstallExtension(extension)
                }
            },
            onClickItemCancel = extensionsModel::cancelInstallUpdateExtension,
            onOpenWebView = { extension -> extension.sources.firstOrNull()?.let { uriHandler.openUri(it.baseUrl) } },
            onInstallExtension = extensionsModel::installExtension,
            onUninstallExtension = extensionsModel::uninstallExtension,
            onUpdateExtension = extensionsModel::updateExtension,
            onTrustExtension = extensionsModel::trustExtension,
            onOpenExtension = { detailsPkg = it.pkgName },
            onClickUpdateAll = extensionsModel::updateAllExtensions,
            onBrowseExtension = { extension ->
                when (extension.sources.size) {
                    0 -> Unit
                    1 -> browseSourceId = extension.sources.first().id
                    else -> pickSourceOf = extension
                }
            },
            onOpenFilter = { showLanguages = true },
            onOpenRepos = { showStores = true },
            icon = { extension, modifier -> ExtensionIcon(extension, extensionsState, covers, modifier) },
        ),
    )

    val animeId = openAnimeId
    if (animeId != null) {
        AnimeWork(animeId, library, playback, onBack = { openAnimeId = null })
        return
    }
    if (browseModel != null) {
        TachiyomiTheme {
            SharedBrowseSource(
                screenModel = browseModel,
                onBack = { browseSourceId = null },
                onOpenAnime = { openAnimeId = it },
                onEditCategories = onEditCategories,
            )
        }
        return
    }
    detailsPkg?.let { pkg ->
        TachiyomiTheme {
            SharedExtensionDetails(
                pkgName = pkg,
                icon = { extension, modifier -> ExtensionIcon(extension, extensionsState, covers, modifier) },
                onBack = { detailsPkg = null },
            )
        }
        return
    }
    if (showLanguages) {
        TachiyomiTheme { SharedExtensionLanguages(onBack = { showLanguages = false }) }
        return
    }
    if (showStores) {
        TachiyomiTheme { SharedExtensionStores(onBack = { showStores = false; extensionsModel.findAvailableExtensions() }) }
        return
    }
    TachiyomiTheme {
        Scaffold(topBar = { AppBar(title = "Explorer", scrollBehavior = it) }) { contentPadding ->
            AnimeDiscoverScreen(
                state = state,
                contentPadding = contentPadding,
                listState = listState,
                onRetry = screenModel::retry,
                onOpenTelegramSource = null,
                onOpenLocalSource = null,
                onOpenWork = screenModel::open,
                extras = {
                    animeExtensionsSection(extensionsSection)
                    // PC only: an extension can be on disk and fail to convert or load.
                    items(failed, key = { "failed:" + it.pkgName }) { error ->
                        TextPreferenceWidget(
                            title = error.pkgName.substringAfterLast('.'),
                            subtitle = "Ne se charge pas : " + error.reason.toText(),
                            icon = Icons.Outlined.Extension,
                            onPreferenceClick = { removeFailed = error },
                        )
                    }
                },
            )
            AnimeExtensionsSectionDialogs(extensionsSection)
            removeFailed?.let { error ->
                AlertDialog(
                    onDismissRequest = { removeFailed = null },
                    title = { Text(error.pkgName) },
                    text = { Text(error.reason.toText()) },
                    confirmButton = {
                        TextButton(onClick = {
                            removeFailed = null
                            scope.launch { extensions.uninstall(error.pkgName) }
                        }) { Text(stringResource(MR.strings.ext_remove)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { removeFailed = null }) { Text(stringResource(MR.strings.action_cancel)) }
                    },
                )
            }
            pickSourceOf?.let { extension ->
                ExtensionSourcePickerDialog(
                    extension = extension,
                    onDismissRequest = { pickSourceOf = null },
                    onPick = { browseSourceId = it },
                )
            }
        }
    }
}

/** The repository icon of an extension (an installed one takes the icon its repository lists). */
@Composable
private fun ExtensionIcon(
    extension: AnimeExtension,
    state: AnimeExtensionsScreenModel.State,
    covers: Covers,
    modifier: Modifier,
) {
    val url = when (extension) {
        is AnimeExtension.Available -> extension.iconUrl
        else -> state.items.values.flatten().map { it.extension }.filterIsInstance<AnimeExtension.Available>()
            .firstOrNull { it.pkgName.substringBeforeLast('-') == extension.pkgName }?.iconUrl
    }
    val bitmap by rememberCover(covers, null, url?.takeIf { it.isNotBlank() })
    val image = bitmap
    if (image != null) {
        Image(bitmap = image, contentDescription = null, modifier = modifier.clip(MaterialTheme.shapes.extraSmall))
    } else {
        Icon(Icons.Outlined.Extension, contentDescription = null, modifier = modifier)
    }
}
