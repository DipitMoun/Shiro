package eu.kanade.tachiyomi.ui.social

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.kanade.tachiyomi.data.social.matrix.SocialError
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import kotlinx.coroutines.launch

/** Quick reactions offered first: one tap and send. They are message text, not icons. */
private val REACTIONS = listOf("😂", "😭", "🔥", "😱", "❤️", "🤯")

/**
 * What the share button of the player and the reader opens: a reaction, a comment, or both. The
 * work, episode and position are already known and are not shown; [onSend] puts the moment in the
 * right thread.
 */
@Composable
internal fun QuickMomentSheet(
    workTitle: String,
    onSend: suspend (note: String) -> SocialResult<String>,
    onSent: () -> Unit,
    onDismiss: () -> Unit,
) {
    var reaction by remember { mutableStateOf<String?>(null) }
    var comment by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val canSend = !sending && (reaction != null || comment.isNotBlank())

    Dialog(onDismissRequest = { if (!sending) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().imePadding().padding(16.dp), contentAlignment = Alignment.Center) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("Partager ce moment", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        workTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        REACTIONS.forEach { emoji ->
                            val selected = reaction == emoji
                            Box(
                                Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .then(
                                        if (selected) {
                                            Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable(enabled = !sending) { reaction = if (selected) null else emoji },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(emoji, fontSize = 24.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it.take(MAX_COMMENT) },
                        placeholder = { Text("Un commentaire (facultatif)") },
                        enabled = !sending,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDismiss, enabled = !sending) { Text("Annuler") }
                        Spacer(Modifier.size(8.dp))
                        Button(
                            enabled = canSend,
                            onClick = {
                                sending = true
                                error = null
                                val note = listOfNotNull(reaction, comment.trim().takeIf { it.isNotEmpty() }).joinToString(" ")
                                scope.launch {
                                    when (val result = onSend(note)) {
                                        is SocialResult.Success -> onSent()
                                        is SocialResult.Failure -> {
                                            sending = false
                                            error = "Pas envoyé : ${reasonOf(result.error)}. Réessaie."
                                        }
                                    }
                                }
                            },
                        ) {
                            if (sending) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Envoyer")
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val MAX_COMMENT = 500

private fun reasonOf(error: SocialError): String = when (error) {
    is SocialError.Network -> "pas de connexion au serveur"
    is SocialError.Auth -> "ta session Social est à reconnecter"
    is SocialError.Permission -> "le serveur a refusé"
    is SocialError.RateLimit -> "trop de messages d'un coup, attends un peu"
    else -> "erreur inattendue"
}
