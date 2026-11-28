package eu.kanade.tachiyomi.ui.social.home

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.social.MissingExtensionDialog
import eu.kanade.presentation.social.SocialWorkOpener
import eu.kanade.presentation.social.SourceOpenResult
import eu.kanade.tachiyomi.data.social.ExtensionInstallHelper
import eu.kanade.tachiyomi.data.social.WorkSourceRef
import eu.kanade.tachiyomi.data.social.home.WorkMention
import kotlinx.coroutines.launch

/**
 * What a tap on a work mention does: open that exact work (the extension and source of whoever shared
 * it), offer to install the extension when it is missing, search by title when nothing else is known.
 * The dialog of the missing extension is shown by the call itself.
 */
@Composable
internal fun rememberWorkMentionHandler(): (WorkMention) -> Unit {
    val navigator = LocalNavigator.currentOrThrow
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var missing by remember { mutableStateOf<Pair<WorkSourceRef, WorkMention>?>(null) }
    var installing by remember { mutableStateOf(false) }

    suspend fun byTitle(mention: WorkMention) {
        val screen = SocialWorkOpener().open(mention.title, isManga = mention.kind == WorkSourceRef.MANGA)
        if (screen != null) {
            navigator.push(screen)
        } else {
            Toast.makeText(context, "Œuvre introuvable", Toast.LENGTH_SHORT).show()
        }
    }

    missing?.let { (ref, mention) ->
        MissingExtensionDialog(
            ref = ref,
            installing = installing,
            onInstall = {
                installing = true
                scope.launch {
                    val started = runCatching { ExtensionInstallHelper.install(ref) }.getOrDefault(false)
                    installing = false
                    missing = null
                    Toast.makeText(
                        context,
                        if (started) {
                            "Installation de l'extension lancée, rouvre l'œuvre ensuite"
                        } else {
                            "Extension introuvable dans tes dépôts : ajoute le bon dépôt d'abord"
                        },
                        Toast.LENGTH_LONG,
                    ).show()
                }
            },
            onSearchInstead = {
                missing = null
                scope.launch { byTitle(mention) }
            },
            onDismiss = { missing = null },
        )
    }

    return remember {
        { mention: WorkMention ->
            scope.launch {
                val exact = mention.source?.let { SocialWorkOpener().openBySource(it) }
                when (exact) {
                    is SourceOpenResult.Open -> navigator.push(exact.screen)
                    is SourceOpenResult.MissingExtension -> missing = exact.ref to mention
                    null -> byTitle(mention)
                }
            }
            Unit
        }
    }
}
