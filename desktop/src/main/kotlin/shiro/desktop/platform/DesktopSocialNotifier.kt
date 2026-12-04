package shiro.desktop.platform

import eu.kanade.tachiyomi.data.social.activity.SocialActivityItem
import eu.kanade.tachiyomi.data.social.activity.SocialActivityKind
import eu.kanade.tachiyomi.data.social.friends.SocialRoomInvite
import eu.kanade.tachiyomi.data.social.platform.MessageNotification
import eu.kanade.tachiyomi.data.social.platform.SocialNotifier
import java.awt.SystemTray
import java.awt.TrayIcon

/**
 * System notifications of the desktop app, through the tray icon (Windows toasts, macOS
 * notification centre, the Linux notification daemon). Nothing is shown while the user is
 * already reading the conversation in question.
 */
class DesktopSocialNotifier(
    private val tray: () -> TrayIcon?,
    private val foreground: () -> Boolean,
    private val openRoom: () -> String?,
) : SocialNotifier {

    override val isAppForeground: Boolean get() = foreground()
    override val activeRoomId: String? get() = openRoom()

    override fun showMessage(message: MessageNotification) {
        if (isAppForeground && activeRoomId == message.roomId) return
        val title = message.roomTitle?.let { "${message.senderDisplayName} · $it" } ?: message.senderDisplayName
        post(title, message.body)
    }

    override fun showInvite(invite: SocialRoomInvite, requestKey: String, avatarBytes: ByteArray?) {
        val who = invite.inviterDisplayName ?: invite.inviterMxid ?: invite.name
        post("Demande d'ami", "$who veut t'ajouter")
    }

    override fun cancelInvite(requestKey: String) = Unit

    override suspend fun showActivity(activity: SocialActivityItem, actorName: String, avatarBytes: ByteArray?) {
        val verb = when (activity.kind) {
            SocialActivityKind.ANIME_ADDED -> "a ajouté"
            SocialActivityKind.MANGA_ADDED -> "lit maintenant"
        }
        post("$actorName $verb ${activity.title}", "Tu ne l'as pas encore, ça pourrait te plaire")
    }

    override fun showStory(ownerMxid: String, ownerName: String, timestamp: Long, avatarBytes: ByteArray?) =
        post(ownerName, "a publié une story")

    private fun post(title: String, text: String) {
        if (!SystemTray.isSupported()) return
        tray()?.displayMessage(title, text, TrayIcon.MessageType.NONE)
    }
}
