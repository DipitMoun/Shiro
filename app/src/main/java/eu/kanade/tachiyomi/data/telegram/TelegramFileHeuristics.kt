package eu.kanade.tachiyomi.data.telegram

import eu.kanade.tachiyomi.data.telegram.parse.TelegramTitleParser

/**
 * Détecte les fichiers qui ressemblent à des captures/exports de téléphone
 * (`VID_2026...`, `YouCut_...`) plutôt qu'à de vrais épisodes. Ces fichiers
 * sont fréquemment des pubs ou des enregistrements d'écran sans rapport avec
 * le titre annoncé dans la légende.
 */
object TelegramFileHeuristics {

    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "webm", "mov", "m4v", "ts", "m2ts")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif", "heic")

    private val GENERIC_RECORDING = Regex(
        """(?i)^(?:vid|youcut|img|pxl|screen[\s_-]?rec|whatsapp|telegram|trim|export)""" +
            """[\s_-]*\d.*\.(?:mp4|mkv|mov|avi|webm|m4v|ts)$""",
    )

    private val GENERIC_TITLE = Regex(
        """^(?:vid|youcut|img|pxl|screen|whatsapp|telegram|trim|export)-?\d.*$""",
    )
    private val GENERIC_VIDEO_TITLE = Regex(
        """^generic-video(?:-expires)?(?:-\d.*)?$""",
    )

    private val DOC_EXTENSIONS = setOf("cbz", "zip", "pdf", "epub", "rar", "7z", "cbr")
    private val UNSUPPORTED_EXTENSIONS = setOf(
        "apk", "xapk", "apks", "exe", "msi", "bat", "cmd", "sh", "jar", "vbs", "scr",
        "com", "bin", "iso", "dmg", "pkg", "deb", "rpm", "msix", "appx", "torrent",
        "url", "html", "htm", "php", "js",
    )
    private val DOC_MIME_TYPES = setOf(
        "application/pdf",
        "application/zip",
        "application/x-cbz",
        "application/vnd.comicbook+zip",
        "application/epub+zip",
    )

    fun isVideoFile(fileName: String, mimeType: String?): Boolean {
        val mime = mimeType.orEmpty().lowercase()
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return mime.startsWith("video/") || extension in VIDEO_EXTENSIONS
    }

    fun isImageFile(fileName: String, mimeType: String?): Boolean {
        val mime = mimeType.orEmpty().lowercase()
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return mime.startsWith("image/") || extension in IMAGE_EXTENSIONS
    }

    fun isComicDocument(fileName: String, mimeType: String?): Boolean {
        val mime = mimeType.orEmpty().lowercase()
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return isImageFile(fileName, mimeType) ||
            extension in DOC_EXTENSIONS ||
            mime in DOC_MIME_TYPES
    }

    /** APK, exécutables et fichiers publicitaires : jamais des œuvres. */
    fun isUnsupportedFile(fileName: String, mimeType: String?): Boolean {
        val mime = mimeType.orEmpty().lowercase()
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return extension in UNSUPPORTED_EXTENSIONS ||
            mime == "application/vnd.android.package-archive" ||
            mime == "application/x-msdownload" ||
            mime == "application/x-msi" ||
            mime == "application/x-bittorrent" ||
            mime == "application/x-sh"
    }

    /** Vrai si le fichier est un export générique sans le titre de l'œuvre. */
    fun isSuspect(fileName: String, title: String): Boolean = isSuspect(fileName, null, title)

    /**
     * La légende Telegram porte souvent le vrai titre quand le fichier s'appelle
     * `VID_...` ou `YouCut_...`. Elle doit donc servir de preuve, sinon les
     * épisodes JoJo Steel Ball Run sont tous rejetés.
     */
    fun isSuspect(fileName: String, caption: String?, title: String): Boolean {
        val name = fileName.trim()
        val titleKey = TelegramTitleParser.slug(TelegramTitleParser.canonicalTitle(title))

        // Le titre lui-même est un nom d'export (VID 2026..., YouCut...).
        if (titleKey.isNotBlank() && (GENERIC_TITLE.matches(titleKey) || GENERIC_VIDEO_TITLE.matches(titleKey))) {
            return true
        }

        if (!GENERIC_RECORDING.matches(name)) return false
        if (titleKey.isBlank()) return true

        val captionKey = TelegramTitleParser.slug(TelegramTitleParser.canonicalTitle(caption.orEmpty()))
        return !captionKey.contains(titleKey) && !TelegramTitleParser.slug(name).contains(titleKey)
    }

    /** Vrai si le titre lui-même est un nom de fichier d'export. */
    fun isGenericTitle(title: String): Boolean {
        val key = TelegramTitleParser.slug(title)
        return GENERIC_TITLE.matches(key) || GENERIC_VIDEO_TITLE.matches(key) || isGibberish(title) || isJunkTitle(title)
    }

    /**
     * Mot qui n'est jamais le nom d'une œuvre : un reste de nom de fichier (« ed2 », « T10 »,
     * « Chapitre 86 », « IMG »), un seul caractère, ou un identifiant hexadécimal en minuscules
     * (« dfc », « ecebbc »). Ces fichiers vont dans « À trier », jamais dans une fiche à eux.
     */
    fun isJunkTitle(title: String): Boolean {
        val t = title.trim()
        if (t.isEmpty()) return true
        if (t.count { it.isLetterOrDigit() } <= 1) return true
        if (JUNK_WORD.matches(t) || SECTION_HEADING.matches(t)) return true
        // Une phrase de publicité ou d'aide n'est pas un titre d'œuvre.
        // Les titres de light novels sont longs (« Hello, I am a Witch and my Crush Wants me to Make a
        // Love Potion ») : seule une vraie page de texte ne peut pas être un titre.
        if (t.length > 220 || t.split(' ').size > 32 || AD_TEXT.containsMatchIn(t)) return true
        if (t.length == 2 && t.any { it.isDigit() }) return true
        if (HEX_LOWER.matches(t)) {
            val vowels = t.count { it in "aeiou" }
            if (t.length >= 5 || vowels <= 1) return true
        }
        return false
    }

    /**
     * Identifiant aléatoire pris pour un titre (« 5nfjur9 ») : un seul mot
     * alphanumérique d'au moins 5 caractères dont les lettres et les chiffres
     * alternent au moins deux fois. « 7seeds » ou « re0 » ne passent pas.
     */
    fun isGibberish(title: String): Boolean {
        val t = title.trim()
        if (t.length < 4 || t.length > 16 || !GIBBERISH_SHAPE.matches(t)) return false
        // Numéro seul (« 152521 ») ou identifiant hexadécimal (« bbbdc4 », « a8c8 »).
        if (t.length >= 5 && t.all { it.isDigit() }) return true
        if (HEX_ID.matches(t) && t.any { it.isDigit() } && t.any { it.isLetter() }) return true
        if (t.length < 5) return false
        var transitions = 0
        for (i in 1 until t.length) {
            if (t[i - 1].isDigit() != t[i].isDigit()) transitions++
        }
        return transitions >= 2
    }

    private val JUNK_WORD = Regex(
        """(?iu)^(?:ed|op|nced|ncop|ending|opening|oad|ova|oav|sp|pv|cm|ep|episodes?|img|image|images|video|vid|photo|""" +
            """screenshot|chap(?:itre|ter)?|ch|saisons?|seasons?|tomes?|volumes?|vol|part|partie|t|v|c|e|s)""" +
            """[\s._-]*\d*$""",
    )
    /** Rubriques d'une fiche (« SYNOPSIS », « Titre original ») : jamais un nom d'œuvre. */
    private val SECTION_HEADING = Regex(
        """(?iu)^(?:titre(?:\s+(?:original|alternatif))?|synopsis|r[ée]sum[ée]|sommaire|infos?|informations?|""" +
            """description|genres?|statuts?|auteurs?|pays|origine|diffusion|distribution|ann[ée]e|studio|dur[ée]e|""" +
            """format|note)[\s:._-]*$""",
    )
    private val AD_TEXT = Regex(
        """(?iu)\b(?:parrainage|gagnez|abonne[zr]?|rejoin\w*|cliquez|comment\s+rechercher|dans\s+le\s+groupe)\b|vite\s*:|http|t\.me""",
    )
    private val HEX_LOWER =Regex("^[a-f]{3,12}$")
    private val GIBBERISH_SHAPE = Regex("^[A-Za-z0-9]+$")
    private val HEX_ID = Regex("^[0-9a-fA-F]{4,12}$")
}
