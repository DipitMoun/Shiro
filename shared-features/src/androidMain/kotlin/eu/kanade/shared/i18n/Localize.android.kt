package eu.kanade.shared.i18n

import android.app.Application
import dev.icerock.moko.resources.PluralsResource
import dev.icerock.moko.resources.StringResource
import tachiyomi.core.common.i18n.pluralStringResource
import tachiyomi.core.common.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

actual fun localize(resource: StringResource, vararg args: Any): String =
    Injekt.get<Application>().stringResource(resource, *args)

actual fun localizePlural(resource: PluralsResource, count: Int, vararg args: Any): String =
    Injekt.get<Application>().pluralStringResource(resource, count, *args)
