package eu.kanade.shared.i18n

import dev.icerock.moko.resources.PluralsResource
import dev.icerock.moko.resources.StringResource

/**
 * Texts outside composition (screen models, snackbars). Android reads them through the
 * application context, the desktop through the resource bundles.
 */
expect fun localize(resource: StringResource, vararg args: Any): String

expect fun localizePlural(resource: PluralsResource, count: Int, vararg args: Any): String
