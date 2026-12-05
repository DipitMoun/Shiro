package tachiyomi.presentation.core.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import dev.icerock.moko.resources.PluralsResource
import dev.icerock.moko.resources.StringResource
import dev.icerock.moko.resources.getResourceBundle
import java.util.Locale

@Composable
@ReadOnlyComposable
actual fun stringResource(resource: StringResource): String = resource.localized(Locale.getDefault())

@Composable
@ReadOnlyComposable
actual fun stringResource(resource: StringResource, vararg args: Any): String =
    resource.localized(Locale.getDefault(), *args)

@Composable
@ReadOnlyComposable
actual fun pluralStringResource(resource: PluralsResource, count: Int): String =
    pluralMessage(resource, count, Locale.getDefault())

@Composable
@ReadOnlyComposable
actual fun pluralStringResource(resource: PluralsResource, count: Int, vararg args: Any): String {
    val locale = Locale.getDefault()
    return String.format(locale, pluralMessage(resource, count, locale), *args)
}

/**
 * moko stores plurals as `key.one`, `key.few`... and picks the form with ICU. The desktop app
 * does not ship ICU (14 MB), so the form is picked here with the CLDR rules of the main app
 * languages; any other language uses one/other, and a missing form falls back to `key.other`.
 */
internal fun pluralMessage(resource: PluralsResource, count: Int, locale: Locale): String {
    val bundle = resource.resourcesClassLoader.getResourceBundle(resource.bundleName, locale)
    val form = "${resource.key}.${pluralCategory(locale.language, count)}"
    return if (bundle.containsKey(form)) bundle.getString(form) else bundle.getString("${resource.key}.other")
}

internal fun pluralCategory(language: String, count: Int): String {
    val n = kotlin.math.abs(count)
    return when (language) {
        // 0 and 1 are singular.
        "fr", "pt", "hi", "bn" -> if (n == 0 || n == 1) "one" else "other"
        // No plural forms.
        "ja", "zh", "ko", "vi", "th", "id", "ms" -> "other"
        "ru", "uk", "be" -> when {
            n % 10 == 1 && n % 100 != 11 -> "one"
            n % 10 in 2..4 && n % 100 !in 12..14 -> "few"
            else -> "many"
        }
        "pl" -> when {
            n == 1 -> "one"
            n % 10 in 2..4 && n % 100 !in 12..14 -> "few"
            else -> "many"
        }
        "cs", "sk" -> when (n) {
            1 -> "one"
            in 2..4 -> "few"
            else -> "other"
        }
        "ar" -> when {
            n == 0 -> "zero"
            n == 1 -> "one"
            n == 2 -> "two"
            n % 100 in 3..10 -> "few"
            n % 100 in 11..99 -> "many"
            else -> "other"
        }
        else -> if (n == 1) "one" else "other"
    }
}
