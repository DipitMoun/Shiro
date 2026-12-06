package eu.kanade.presentation.browse.anime

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/** Which source to browse, for an extension that has several. */
@Composable
fun ExtensionSourcePickerDialog(
    extension: AnimeExtension.Installed,
    onDismissRequest: () -> Unit,
    onPick: (sourceId: Long) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(text = stringResource(MR.strings.browse)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                extension.sources.forEach { source ->
                    TextButton(
                        onClick = {
                            onDismissRequest()
                            onPick(source.id)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = source.name, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
    )
}
