package shiro.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import shiro.desktop.BuildInfo
import shiro.desktop.social.DesktopSocial

private sealed interface SignInPhase {
    data object Idle : SignInPhase
    data object InBrowser : SignInPhase
    data object Working : SignInPhase
    data class Failed(val message: String) : SignInPhase
}

/** Matrix sign-in: in the browser first, as on Android; a password form for other servers. */
@Composable
fun SignInScreen(social: DesktopSocial, openBrowser: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var homeserver by remember { mutableStateOf("https://matrix.org") }
    var userId by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var withPassword by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf<SignInPhase>(SignInPhase.Idle) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun server() = homeserver.trim().let { if (it.startsWith("http")) it else "https://$it" }

    fun browser(create: Boolean) {
        job?.cancel()
        job = scope.launch {
            phase = SignInPhase.Working
            when (val start = social.session.startOAuth(server(), create)) {
                is SocialResult.Failure -> phase = SignInPhase.Failed(start.error.toText())
                is SocialResult.Success -> {
                    phase = SignInPhase.InBrowser
                    openBrowser(start.value)
                    val callback = social.oauthReceiver.awaitCallback()
                    phase = SignInPhase.Working
                    val done = social.session.completeOAuth(callback)
                    social.oauthReceiver.stop()
                    if (done is SocialResult.Failure) phase = SignInPhase.Failed(done.error.toText())
                }
            }
        }
    }

    fun passwordLogin() {
        job?.cancel()
        job = scope.launch {
            phase = SignInPhase.Working
            val result = social.session.login(server(), userId.trim(), password, deviceDisplayName = "Shiro ordinateur")
            password = ""
            if (result is SocialResult.Failure) phase = SignInPhase.Failed(result.error.toText())
        }
    }

    fun cancel() {
        job?.cancel()
        social.oauthReceiver.stop()
        phase = SignInPhase.Idle
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(380.dp)) {
            Image(ShiroLogo, contentDescription = null, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(28.dp))
            Text("Retrouve tes amis", fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                "Connecte le même compte Matrix que sur ton téléphone : tes amis, vos salons et vos messages suivent.",
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(28.dp))

            when (val current = phase) {
                SignInPhase.InBrowser -> Waiting(
                    "Termine la connexion dans ton navigateur. Shiro attend ton retour.",
                    onCancel = ::cancel,
                )
                SignInPhase.Working -> Waiting("Connexion en cours", onCancel = ::cancel)
                else -> {
                    OutlinedTextField(
                        value = homeserver,
                        onValueChange = { homeserver = it },
                        label = { Text("Serveur") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(16.dp))
                    if (!withPassword) {
                        Button(
                            onClick = { browser(create = false) },
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) { Text("Se connecter avec le navigateur", fontWeight = FontWeight.SemiBold) }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { browser(create = true) },
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) { Text("Créer un compte") }
                        TextButton(onClick = { withPassword = true }) {
                            Text("Utiliser un mot de passe", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        OutlinedTextField(
                            value = userId,
                            onValueChange = { userId = it },
                            label = { Text("Identifiant (@toi:serveur)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Mot de passe") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = ::passwordLogin,
                            enabled = userId.isNotBlank() && password.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) { Text("Se connecter", fontWeight = FontWeight.SemiBold) }
                        TextButton(onClick = { withPassword = false }) {
                            Text("Revenir à la connexion par navigateur", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (current is SignInPhase.Failed) {
                        Spacer(Modifier.height(12.dp))
                        Text(current.message, color = ShiroPalette.Seal, fontSize = 13.sp, lineHeight = 19.sp)
                    }
                }
            }
        }
        Text(
            "Shiro ${BuildInfo.VERSION_NAME}",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
        )
    }
}

@Composable
private fun Waiting(text: String, onCancel: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = ShiroPalette.Paper)
        Text(text, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
    }
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = onCancel, colors = ButtonDefaults.outlinedButtonColors()) { Text("Annuler") }
}
