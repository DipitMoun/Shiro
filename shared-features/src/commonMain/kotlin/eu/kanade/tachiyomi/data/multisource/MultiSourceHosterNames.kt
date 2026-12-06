package eu.kanade.tachiyomi.data.multisource

/** Names of the hosters exposed by a multi-source work: "Source · Hoster". */
object MultiSourceHosterNames {
    private const val SEPARATOR = " · "

    fun compose(sourceName: String, hosterName: String) = "$sourceName$SEPARATOR$hosterName"

    /** @return (source name or null, hoster name) */
    fun split(name: String): Pair<String?, String> {
        val index = name.indexOf(SEPARATOR)
        return if (index < 0) null to name else name.substring(0, index) to name.substring(index + SEPARATOR.length)
    }
}

