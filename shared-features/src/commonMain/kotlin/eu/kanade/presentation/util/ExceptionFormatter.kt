package eu.kanade.presentation.util

import aniyomi.core.common.torrent.DisabledTorrServerException
import eu.kanade.shared.i18n.localize
import eu.kanade.tachiyomi.network.HttpException
import tachiyomi.domain.items.chapter.model.NoChaptersException
import tachiyomi.domain.items.episode.model.NoEpisodesException
import tachiyomi.domain.source.anime.model.AnimeSourceNotInstalledException
import tachiyomi.domain.source.manga.model.SourceNotInstalledException
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import java.net.UnknownHostException

val Throwable.formattedMessage: String
    get() {
        when (this) {
            is DisabledTorrServerException -> return localize(AYMR.strings.torrserver_disabled)
            is HttpException -> return localize(MR.strings.exception_http, code)
            is UnknownHostException -> {
                return if (!isNetworkOnline()) {
                    localize(MR.strings.exception_offline)
                } else {
                    localize(MR.strings.exception_unknown_host, message ?: "")
                }
            }
            is NoChaptersException, is NoEpisodesException -> return localize(MR.strings.no_results_found)
            is SourceNotInstalledException, is AnimeSourceNotInstalledException -> return localize(
                MR.strings.loader_not_implemented_error,
            )
        }
        return when (val className = this::class.simpleName) {
            "Exception", "IOException" -> message ?: className
            else -> "$className: $message"
        }
    }

/** Whether the device has a network connection; tells "offline" apart from a dead host. */
internal expect fun isNetworkOnline(): Boolean
