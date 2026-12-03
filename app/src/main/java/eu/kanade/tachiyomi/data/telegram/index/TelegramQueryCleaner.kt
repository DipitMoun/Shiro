package eu.kanade.tachiyomi.data.telegram.index

/**
 * Prépare un titre de canal pour la recherche d'une fiche.
 *
 * [primary] est le titre débarrassé de ce qui ne fait pas partie du nom de l'œuvre (« - Tome »,
 * « (part 2) », « N art BD », nom de fichier en tirets…) : c'est lui qui est cherché et comparé.
 * [alternatives] sont des morceaux qui peuvent être le vrai nom (texte entre parenthèses, partie
 * avant un sous-titre) : ils élargissent les candidats, mais ne valent jamais acceptation seuls,
 * le modèle tranche (« Teenage Mutant Ninja Turtles - Ghostbusters » n'est pas la série TMNT).
 */
internal data class CleanedQuery(val primary: String, val alternatives: List<String>)

internal object TelegramQueryCleaner {

    fun clean(raw: String): CleanedQuery {
        var s = raw.trim()
        // « rebirth-of-the-eternal-cultivator-cchap » : un nom de fichier, pas un titre.
        if (' ' !in s && SLUG_SEPARATORS.findAll(s).count() >= 2) s = s.replace(SLUG_SEPARATORS, " ")
        s = s.replace(BOX_QUOTES, " ").replace(SPACES, " ").trim()

        val bracketed = BRACKETS.findAll(s).map { it.groupValues.drop(1).first { g -> g.isNotEmpty() }.trim() }
            .filter { inner -> inner.count { it.isLetter() } >= 3 && !JUNK_BRACKET.matches(inner) }
            .toList()
        val withoutBrackets = s.replace(BRACKETS, " ").replace(SPACES, " ").trim()
        if (withoutBrackets.count { it.isLetter() } >= 3) s = withoutBrackets

        // Le reste se coupe en fin de titre, autant de fois qu'il le faut.
        var previous: String
        do {
            previous = s
            s = s.replace(TRAILING_JUNK, "").trim().trimEnd('-', '–', '—', ':', ',', '.', '|').trim()
        } while (s != previous && s.isNotEmpty())
        if (s.count { it.isLetter() } < 2) s = raw.trim()

        val head = SUBTITLE.split(s, limit = 2).first().trim()
        val alternatives = buildList {
            if (head != s && head.count { it.isLetter() } >= 3) add(head)
            addAll(bracketed)
        }.filter { !it.equals(s, ignoreCase = true) }.distinctBy { it.lowercase() }
        return CleanedQuery(s, alternatives)
    }

    /**
     * Pour la comparaison : les romanisations longues s'écrivent de plusieurs façons
     * (« Rettô » / « Rettou », « Shô » / « Shou »).
     */
    fun romanize(value: String): String = value
        .replace("ô", "ou").replace("Ô", "Ou")
        .replace("ō", "ou").replace("Ō", "Ou")
        .replace("û", "uu").replace("Û", "Uu")
        .replace("ū", "uu").replace("Ū", "Uu")

    private val SLUG_SEPARATORS = Regex("""[-_]+""")
    private val SPACES = Regex("""\s+""")
    private val BOX_QUOTES = Regex("""[『』「」【】《》]""")
    // Accolades et crochets échappés partout : dans le moteur d'Android (ICU), « {…} » dans une
    // classe de caractères désigne une chaîne, et « [^{}] » ne compile pas.
    private val BRACKETS = Regex("""\(([^()]*)\)|\[([^\[\]]*)\]|\{([^\{\}]*)\}""")

    /** Ce qui, entre parenthèses, n'est jamais un titre. */
    private val JUNK_BRACKET = Regex(
        """(?i)\s*(?:part(?:ie)?|tome|vol(?:ume)?|saison|season|chap(?:itre)?|ch)\s*\d*\s*|""" +
            """\s*(?:intégrale|integrale|deluxe|upscale|hd|vf|fr|vostfr|raw|complet|fin|end|color|couleur|""" +
            """version de luxe|édition collector|edition collector)\s*|\s*\d[\d\s-]*""",
    )

    /** Suffixes de canal : découpage, éditions, qualité, langue, éditeur de BD. */
    private val TRAILING_JUNK = Regex(
        """(?i)(?:\s*[-–—:|]\s*|\s+)(?:""" +
            """(?:tome|tomes|vol(?:ume)?s?|partie|part|chap(?:itre)?s?|ch|cchap|episode|épisode)(?:\s*\d[\d\s-]*)?|""" +
            // Un nombre seul n'est retiré qu'avec son mot : « Rue 150-1 », « Mob Psycho 100 » restent.
            """\d+\s*(?:tomes?|volumes?|chapitres?)|""" +
            """n\s*art(?:\s+bd)?(?:\s+fr)?|bd(?:\s+fr)?|vf|vostfr|fr|scans?|raw|upscale|hd|""" +
            """intégrale|integrale|deluxe|complet|""" +
            """édition collector|edition collector|version de luxe|""" +
            """taifu comics|urban indies|akileos|delcourt|glénat|glenat|kana|pika|ki-oon|kurokawa""" +
            """)\s*$""",
    )

    /** Un sous-titre après un tiret entouré d'espaces ou deux-points. */
    private val SUBTITLE = Regex("""\s+[-–—]\s+|\s*:\s+""")
}
