package shiro.desktop.ui

import eu.kanade.tachiyomi.data.social.matrix.SocialError

/** What went wrong, said so the user knows what to do next. */
fun SocialError.toText(): String = when (this) {
    is SocialError.Network -> "Le serveur ne répond pas. Vérifie ta connexion et réessaie."
    is SocialError.Auth -> message?.let { "Connexion refusée : $it" } ?: "Identifiant ou mot de passe incorrect."
    is SocialError.Encryption -> "Chiffrement indisponible pour ce salon."
    is SocialError.Permission -> message ?: "Tu n'as pas le droit de faire ça ici."
    is SocialError.RateLimit -> "Trop de demandes d'un coup. Réessaie dans un instant."
    is SocialError.Unknown -> message ?: "Erreur inconnue."
}
