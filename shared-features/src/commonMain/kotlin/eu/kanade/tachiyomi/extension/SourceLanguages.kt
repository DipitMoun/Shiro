package eu.kanade.tachiyomi.extension

import eu.kanade.shared.i18n.localize
import tachiyomi.i18n.MR
import java.util.Locale

/** Names and order of the source languages, as Android's LocaleHelper gives them. */
object SourceLanguages {

    /** By display name, "all" (Multi) first. */
    val comparator = Comparator<String> { a, b ->
        when {
            a == "all" -> -1
            b == "all" -> 1
            else -> displayName(a).compareTo(displayName(b))
        }
    }

    fun label(lang: String): String = when (lang) {
        "other" -> localize(MR.strings.other_source)
        "all" -> localize(MR.strings.multi_lang)
        else -> displayName(lang)
    }

    private fun displayName(lang: String): String {
        val locale = when (lang) {
            "zh-CN" -> Locale.forLanguageTag("zh-Hans")
            "zh-TW" -> Locale.forLanguageTag("zh-Hant")
            else -> Locale.forLanguageTag(lang)
        }
        return locale.getDisplayName(locale).replaceFirstChar { it.uppercase(locale) }
    }
}
