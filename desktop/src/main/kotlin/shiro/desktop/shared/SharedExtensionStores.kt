package shiro.desktop.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import eu.kanade.presentation.more.settings.screen.browse.AnimeExtensionStoreDialog
import eu.kanade.presentation.more.settings.screen.browse.AnimeExtensionStoreScreenState
import eu.kanade.presentation.more.settings.screen.browse.AnimeExtensionStoresScreenModel
import eu.kanade.presentation.more.settings.screen.browse.components.anime.AnimeExtensionStoreConfirmDialog
import eu.kanade.presentation.more.settings.screen.browse.components.anime.AnimeExtensionStoreCreateDialog
import eu.kanade.presentation.more.settings.screen.browse.components.anime.AnimeExtensionStoreDeleteDialog
import eu.kanade.presentation.more.settings.screen.browse.components.anime.AnimeExtensionStoresScreen
import eu.kanade.shared.model.dispose

/** The phone's extension repositories page, on the PC repositories. */
@Composable
fun SharedExtensionStores(onBack: () -> Unit) {
    val screenModel = remember { AnimeExtensionStoresScreenModel() }
    DisposableEffect(Unit) { onDispose { screenModel.dispose() } }
    val state by screenModel.state.collectAsState()
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current

    val success = state as? AnimeExtensionStoreScreenState.Success
    if (success == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    AnimeExtensionStoresScreen(
        state = success,
        onClickCreate = { screenModel.showDialog(AnimeExtensionStoreDialog.Create()) },
        onCopy = { clipboard.setText(AnnotatedString(it.indexUrl)) },
        onOpenWebsite = { uriHandler.openUri(it.contact.website) },
        onOpenDiscord = { store -> store.contact.discord?.let(uriHandler::openUri) },
        onClickDelete = { screenModel.showDialog(AnimeExtensionStoreDialog.Delete(it)) },
        onClickRefresh = { screenModel.refreshRepos() },
        navigateUp = onBack,
    )

    when (val dialog = success.dialog) {
        null -> {}
        is AnimeExtensionStoreDialog.Create -> AnimeExtensionStoreCreateDialog(
            onDismissRequest = screenModel::dismissDialog,
            onCreate = { screenModel.createRepo(it) },
            storeIndexUrls = success.stores.map { it.indexUrl }.toSet(),
            processing = dialog.processing,
            errorMessage = dialog.errorMessage,
        )
        is AnimeExtensionStoreDialog.Delete -> AnimeExtensionStoreDeleteDialog(
            onDismissRequest = screenModel::dismissDialog,
            onDelete = { screenModel.deleteRepo(dialog.store.indexUrl) },
            storeName = dialog.store.name,
            storeIndexUrl = dialog.store.indexUrl,
        )
        is AnimeExtensionStoreDialog.Confirm -> AnimeExtensionStoreConfirmDialog(
            onDismissRequest = screenModel::dismissDialog,
            onCreate = { screenModel.createRepo(dialog.url) },
            storeIndexUrl = dialog.url,
            storeAlreadyExists = dialog.alreadyExists,
            processing = dialog.processing,
            errorMessage = dialog.errorMessage,
        )
    }
}
