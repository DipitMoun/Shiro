package shiro.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.recovery.RecoveryKeys
import eu.kanade.tachiyomi.data.social.matrix.recovery.RecoveryStatus
import kotlinx.coroutines.launch
import shiro.desktop.social.DesktopSocial

/** Key backup: enter the key made on the phone, or make one here when the account has none. */
@Composable
fun RecoverySection(social: DesktopSocial) {
    val status by social.recovery.status.collectAsState()
    var entering by remember { mutableStateOf(false) }
    var newKey by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun make(reset: Boolean) {
        busy = true
        error = null
        social.scope.launch {
            when (val result = if (reset) social.recovery.reset() else social.recovery.enable()) {
                is SocialResult.Success -> newKey = result.value
                is SocialResult.Failure -> error = result.error.toText()
            }
            busy = false
        }
    }

    Section("Sécurité des messages")
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp).widthIn(max = 560.dp)) {
        val text = when (status) {
            RecoveryStatus.ENABLED -> "Sauvegarde des clés active. Les anciens messages chiffrés se lisent sur cet ordinateur."
            RecoveryStatus.INCOMPLETE -> "Ton compte a une clé de récupération. Saisis-la pour lire ici les messages chiffrés envoyés avant ta connexion."
            RecoveryStatus.DISABLED -> "Aucune sauvegarde des clés. Sans elle, un nouvel appareil ne lit pas les anciens messages chiffrés."
            RecoveryStatus.UNKNOWN -> "Vérification de la sauvegarde des clés."
        }
        Text(text, fontSize = 14.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(12.dp))
        Row {
            when (status) {
                RecoveryStatus.INCOMPLETE -> Button(onClick = { entering = true }, enabled = !busy) { Text("Saisir la clé de récupération") }
                RecoveryStatus.DISABLED -> Button(onClick = { make(reset = false) }, enabled = !busy) { Text("Créer une clé de récupération") }
                RecoveryStatus.ENABLED -> OutlinedButton(onClick = { confirmReset = true }, enabled = !busy) { Text("Remplacer la clé") }
                RecoveryStatus.UNKNOWN -> Unit
            }
        }
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = ShiroPalette.Seal, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }

    if (entering) EnterKeyDialog(social, onDone = { entering = false })
    newKey?.let { key -> ShowKeyDialog(key, onDone = { newKey = null }) }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Remplacer la clé de récupération ?") },
            text = { Text("L'ancienne clé ne marchera plus. Les appareils déjà connectés ne sont pas touchés.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    make(reset = true)
                }) { Text("Remplacer") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun EnterKeyDialog(social: DesktopSocial, onDone: () -> Unit) {
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDone() },
        title = { Text("Clé de récupération") },
        text = {
            Column {
                Text(
                    "La clé de 48 caractères notée quand tu as activé la sauvegarde sur ton téléphone.",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = {
                        key = it
                        error = null
                    },
                    placeholder = { Text("EsTj 3yST y93F …") },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = ShiroPalette.Seal, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && RecoveryKeys.looksValid(key),
                onClick = {
                    busy = true
                    social.scope.launch {
                        when (val result = social.recovery.recover(key)) {
                            is SocialResult.Success -> onDone()
                            is SocialResult.Failure -> error = "Clé refusée. Vérifie-la et réessaie."
                        }
                        busy = false
                    }
                },
            ) { Text(if (busy) "Vérification" else "Valider") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDone) { Text("Annuler") } },
    )
}

@Composable
private fun ShowKeyDialog(key: String, onDone: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Note ta clé de récupération") },
        text = {
            Column {
                Text(
                    "Elle ne sera plus affichée. Garde-la dans un gestionnaire de mots de passe ou sur papier : " +
                        "sans elle, un nouvel appareil ne pourra pas lire tes anciens messages chiffrés.",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(16.dp))
                SelectionContainer {
                    Text(
                        key,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 15.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ShiroPalette.InkRaised)
                            .padding(14.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Je l'ai notée") } },
        dismissButton = {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(key))
                copied = true
            }) { Text(if (copied) "Copiée" else "Copier") }
        },
    )
}
