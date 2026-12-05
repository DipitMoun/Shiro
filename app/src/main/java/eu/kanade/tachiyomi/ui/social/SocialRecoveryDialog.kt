package eu.kanade.tachiyomi.ui.social

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.recovery.RecoveryKeys
import eu.kanade.tachiyomi.data.social.matrix.recovery.RecoveryStatus
import eu.kanade.tachiyomi.data.social.matrix.recovery.SocialRecovery
import kotlinx.coroutines.launch

/** Subtitle of the settings entry. */
fun RecoveryStatus.summary(): String = when (this) {
    RecoveryStatus.ENABLED -> "Active : un nouvel appareil pourra lire tes anciens messages chiffrés"
    RecoveryStatus.INCOMPLETE -> "Ton compte a une clé : saisis-la pour lire ici les anciens messages"
    RecoveryStatus.DISABLED -> "Désactivée : crée une clé pour retrouver tes messages sur l'ordinateur"
    RecoveryStatus.UNKNOWN -> "Vérification"
}

private sealed interface Step {
    data object Overview : Step
    data object Enter : Step
    data class Show(val key: String) : Step
}

/** Key backup: make the recovery key, show it once, or enter one made on another device. */
@Composable
fun SocialRecoveryDialog(recovery: SocialRecovery, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val status by recovery.status.collectAsState()
    var step by remember { mutableStateOf<Step>(Step.Overview) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var typed by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    fun make(reset: Boolean) {
        busy = true
        error = null
        scope.launch {
            when (val result = if (reset) recovery.reset() else recovery.enable()) {
                is SocialResult.Success -> step = Step.Show(result.value)
                is SocialResult.Failure -> error = "La création de la clé a échoué. Réessaie."
            }
            busy = false
        }
    }

    when (val current = step) {
        Step.Overview -> AlertDialog(
            onDismissRequest = { if (!busy) onDismiss() },
            title = { Text("Clé de récupération") },
            text = {
                Column {
                    Text(
                        "Elle sauvegarde tes clés de chiffrement sur le serveur. Avec elle, l'ordinateur ou un nouveau " +
                            "téléphone lit aussi les messages chiffrés d'avant sa connexion.",
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(status.summary(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                when (status) {
                    RecoveryStatus.DISABLED -> TextButton(enabled = !busy, onClick = { make(reset = false) }) { Text("Créer la clé") }
                    RecoveryStatus.INCOMPLETE -> TextButton(enabled = !busy, onClick = { step = Step.Enter }) { Text("Saisir la clé") }
                    RecoveryStatus.ENABLED -> TextButton(enabled = !busy, onClick = { make(reset = true) }) { Text("Remplacer la clé") }
                    RecoveryStatus.UNKNOWN -> Unit
                }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Fermer") } },
        )
        Step.Enter -> AlertDialog(
            onDismissRequest = { if (!busy) onDismiss() },
            title = { Text("Saisir la clé") },
            text = {
                Column {
                    OutlinedTextField(
                        value = typed,
                        onValueChange = {
                            typed = it
                            error = null
                        },
                        placeholder = { Text("48 caractères, en groupes de quatre") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && RecoveryKeys.looksValid(typed),
                    onClick = {
                        busy = true
                        scope.launch {
                            when (recovery.recover(typed)) {
                                is SocialResult.Success -> onDismiss()
                                is SocialResult.Failure -> error = "Clé refusée. Vérifie-la et réessaie."
                            }
                            busy = false
                        }
                    },
                ) { Text("Valider") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Annuler") } },
        )
        is Step.Show -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Note ta clé de récupération") },
            text = {
                Column {
                    Text(
                        "Elle ne sera plus affichée. Garde-la dans un gestionnaire de mots de passe ou sur papier, " +
                            "puis saisis-la sur l'ordinateur dans Réglages.",
                    )
                    Spacer(Modifier.height(12.dp))
                    SelectionContainer {
                        Text(
                            current.key,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Je l'ai notée") } },
            dismissButton = {
                TextButton(onClick = { clipboard.setText(AnnotatedString(current.key)) }) { Text("Copier") }
            },
        )
    }
}
