package shiro.desktop.anime

import eu.kanade.tachiyomi.animesource.model.SAnime
import shiro.extensions.LoadError
import java.io.IOException
import java.net.UnknownHostException

fun LoadError.toText(): String = when (this) {
    LoadError.NOT_AN_EXTENSION -> "Ce fichier n'est pas une extension Aniyomi."
    LoadError.UNSUPPORTED_LIB -> "Version d'extension trop ancienne ou trop récente pour Shiro."
    LoadError.TORRENT -> "Les extensions torrent ne marchent pas encore sur PC."
    LoadError.NSFW_HIDDEN -> "Extension pour adultes masquée par tes réglages."
    LoadError.NO_SOURCE_CLASS -> "Extension incomplète : aucune source déclarée."
    LoadError.CLASS_LOAD_FAILED -> "L'extension n'a pas pu démarrer sur PC."
}

/** A network or site failure, said plainly. */
fun Throwable.toText(): String = when (this) {
    is UnknownHostException -> "Site injoignable (${message?.substringAfterLast('(')?.removeSuffix(")") ?: "adresse inconnue"}). Il est peut-être fermé ou a changé d'adresse."
    is eu.kanade.tachiyomi.network.HttpException -> "Le site a répondu par une erreur ($code)."
    is IOException -> "Pas de réponse du site. Vérifie ta connexion et réessaie."
    is UnsupportedOperationException, is IllegalStateException -> "Cette source ne propose pas cette action."
    else -> message?.take(200) ?: "Erreur inconnue."
}

fun statusText(status: Int): String? = when (status) {
    SAnime.ONGOING -> "En cours"
    SAnime.COMPLETED -> "Terminé"
    SAnime.LICENSED -> "Licencié"
    SAnime.PUBLISHING_FINISHED -> "Diffusion terminée"
    SAnime.CANCELLED -> "Annulé"
    SAnime.ON_HIATUS -> "En pause"
    SAnime.UPCOMING -> "À venir"
    else -> null
}
