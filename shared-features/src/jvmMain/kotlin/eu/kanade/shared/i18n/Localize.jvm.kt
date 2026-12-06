package eu.kanade.shared.i18n

import dev.icerock.moko.resources.PluralsResource
import dev.icerock.moko.resources.StringResource
import tachiyomi.presentation.core.i18n.pluralMessage
import java.util.Locale

actual fun localize(resource: StringResource, vararg args: Any): String =
    resource.localized(Locale.getDefault(), *args)

actual fun localizePlural(resource: PluralsResource, count: Int, vararg args: Any): String {
    val locale = Locale.getDefault()
    return String.format(locale, pluralMessage(resource, count, locale), *args)
}
