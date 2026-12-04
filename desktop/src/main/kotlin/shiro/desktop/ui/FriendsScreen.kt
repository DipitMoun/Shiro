package shiro.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.social.friends.SocialFriendRecord
import eu.kanade.tachiyomi.data.social.friends.SocialProfileLink
import eu.kanade.tachiyomi.data.social.friends.SocialRoomInvite
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import kotlinx.coroutines.launch
import shiro.desktop.social.DesktopSocial

/** What the user typed to add someone: a Shiro friend link or a plain Matrix id. */
fun parseFriendInput(raw: String): SocialFriendRecord? {
    val text = raw.trim()
    SocialProfileLink.decode(text)?.let { return it }
    return if (SocialProfileLink.isValidMxid(text)) SocialFriendRecord(mxid = text) else null
}

@Composable
fun FriendsScreen(social: DesktopSocial, self: String, selfName: String?, names: Names) {
    val scope = rememberCoroutineScope()
    val friends by social.friends.friends.collectAsState()
    val invites by social.invites.invites.collectAsState()
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(Unit) { runCatching { social.invites.refresh() } }

    fun add() {
        val record = parseFriendInput(input)
        when {
            record == null -> message = "Colle un lien d'ami Shiro ou un identifiant comme @ana:matrix.org."
            record.mxid == self -> message = "C'est ton propre compte."
            friends.any { it.mxid == record.mxid } -> message = "Vous êtes déjà amis."
            else -> {
                busy = true
                scope.launch {
                    try {
                        social.friends.add(record)
                        val name = record.displayName ?: shortHandle(record.mxid)
                        message = when (social.rooms.inviteFriendToOwnRooms(record.mxid, self)) {
                            is SocialResult.Success -> "Demande envoyée à $name."
                            is SocialResult.Failure -> "$name ajouté, mais l'invitation a échoué. Elle repartira toute seule."
                        }
                        input = ""
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp)) {
        item { PaneTitle("Amis") }

        item {
            Column(Modifier.padding(horizontal = 20.dp).widthIn(max = 640.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            message = null
                        },
                        label = { Text("Lien d'ami ou identifiant Matrix") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = ::add, enabled = input.isNotBlank() && !busy, modifier = Modifier.height(48.dp)) {
                        Text("Ajouter", fontWeight = FontWeight.SemiBold)
                    }
                }
                message?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Ton lien, à envoyer à un ami pour qu'il t'ajoute",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(SocialProfileLink.encode(self, selfName)))
                        message = "Lien copié."
                    }) { Text("Copier mon lien") }
                }
            }
        }

        if (invites.isNotEmpty()) {
            item { Section("Demandes reçues") }
            items(invites, key = { "invite:" + it.roomId }) { invite ->
                InviteRow(social, invite) { accepted ->
                    scope.launch {
                        val result = if (accepted) social.invites.accept(invite.roomId) else social.invites.decline(invite.roomId)
                        if (result is SocialResult.Failure) message = result.error.toText()
                    }
                }
            }
        }

        item { Section(if (friends.isEmpty()) "Pas encore d'amis" else "Tes amis") }
        if (friends.isEmpty()) {
            item {
                Hint("Ajoute quelqu'un avec son lien d'ami ou son identifiant Matrix. Ses salons et son activité apparaîtront dès qu'il accepte.")
            }
        }
        items(friends.sortedBy { names.of(it.mxid).lowercase() }, key = { it.mxid }) { friend ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(friend.mxid, names.of(friend.mxid), 40.dp) { social.avatars.loadProfileAvatar(friend.mxid) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(names.of(friend.mxid), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(friend.mxid, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun Section(title: String) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 4.dp)) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = ShiroPalette.InkLine)
    }
}

@Composable
private fun InviteRow(social: DesktopSocial, invite: SocialRoomInvite, onAnswer: (Boolean) -> Unit) {
    val who = invite.inviterDisplayName ?: invite.inviterMxid?.let(::shortHandle) ?: invite.name
    var answered by remember(invite.roomId) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val key = invite.inviterMxid ?: invite.roomId
        Avatar(key, who, 40.dp, load = invite.inviterAvatarUrl?.let { url -> { social.avatars.loadAvatar(url) } })
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(who, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text("veut t'ajouter en ami", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !answered, onClick = {
                answered = true
                onAnswer(false)
            }) { Text("Refuser") }
            Button(enabled = !answered, onClick = {
                answered = true
                onAnswer(true)
            }) { Text("Accepter", fontWeight = FontWeight.SemiBold) }
        }
    }
}
