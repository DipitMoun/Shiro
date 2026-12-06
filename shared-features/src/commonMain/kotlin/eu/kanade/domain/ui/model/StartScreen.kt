package eu.kanade.domain.ui.model

import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR

/** The tab opened at start; each app maps it to its own screen (Android: StartScreenTabs.kt). */
enum class StartScreen(val titleRes: StringResource) {
    ANIME(AYMR.strings.label_anime),
    MANGA(AYMR.strings.manga),
    UPDATES(MR.strings.label_recent_updates),
    HISTORY(MR.strings.label_recent_manga),
    BROWSE(MR.strings.browse),
}
