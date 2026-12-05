package android.net

import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * android.net.Uri for extensions on the JVM. Parsing is as lenient as Android's: the
 * string is split with the RFC 3986 regex and never rejected, unlike java.net.URI.
 */
open class Uri private constructor(private val raw: String) {
    private val match = PARTS.matchEntire(raw)
    private fun part(i: Int): String? = match?.groupValues?.get(i)?.takeIf { match.groups[i] != null }

    open val scheme: String? get() = part(2)
    open val encodedAuthority: String? get() = part(4)
    open val authority: String? get() = encodedAuthority?.let(::dec)
    open val host: String? get() = encodedAuthority?.substringAfterLast('@')?.let { a ->
        if (a.startsWith("[")) a.substringBefore(']') + "]" else a.substringBefore(':')
    }
    open val port: Int get() = encodedAuthority?.substringAfterLast('@')?.substringAfterLast(']')
        ?.substringAfter(':', "")?.toIntOrNull() ?: -1
    open val encodedPath: String? get() = part(5)
    open val path: String? get() = encodedPath?.let(::decodePath)
    open val pathSegments: List<String> get() = encodedPath.orEmpty().split('/').filter { it.isNotEmpty() }.map(::decodePath)
    open val lastPathSegment: String? get() = pathSegments.lastOrNull()
    open val encodedQuery: String? get() = part(7)
    open val query: String? get() = encodedQuery?.let(::dec)
    open val encodedFragment: String? get() = part(9)
    open val fragment: String? get() = encodedFragment?.let(::decodePath)
    open val queryParameterNames: Set<String>
        get() = queryPairs().map { it.first }.toCollection(LinkedHashSet())

    open fun getQueryParameter(key: String): String? = queryPairs().firstOrNull { it.first == key }?.second
    open fun getQueryParameters(key: String): List<String> = queryPairs().filter { it.first == key }.map { it.second }
    open fun getBooleanQueryParameter(key: String, defaultValue: Boolean): Boolean =
        getQueryParameter(key)?.let { it != "false" && it != "0" } ?: defaultValue

    private fun queryPairs(): List<Pair<String, String>> = encodedQuery.orEmpty().split('&').filter { it.isNotEmpty() }
        .map { kv -> dec(kv.substringBefore('=')) to dec(kv.substringAfter('=', "")) }

    open fun buildUpon(): Builder = Builder().also { b ->
        b.scheme(scheme)
        b.encodedAuthority(encodedAuthority)
        b.encodedPath(encodedPath)
        b.encodedQuery(encodedQuery)
        b.encodedFragment(encodedFragment)
    }

    override fun toString() = raw
    override fun equals(other: Any?) = other is Uri && other.raw == raw
    override fun hashCode() = raw.hashCode()

    class Builder {
        private var scheme: String? = null
        private var authority: String? = null
        private var path: String? = null
        private var query: String? = null
        private var fragment: String? = null

        fun scheme(scheme: String?) = apply { this.scheme = scheme }
        fun authority(authority: String?) = apply { this.authority = authority?.let(::encodeKeepingColon) }
        fun encodedAuthority(authority: String?) = apply { this.authority = authority }
        fun path(path: String?) = apply { this.path = path?.split('/')?.joinToString("/") { encode(it)!! } }
        fun encodedPath(path: String?) = apply { this.path = path }
        fun appendPath(segment: String) = appendEncodedPath(encode(segment)!!)
        fun appendEncodedPath(segment: String) = apply {
            val current = path.orEmpty()
            path = when {
                current.isEmpty() -> "/$segment"
                current.endsWith("/") -> current + segment
                else -> "$current/$segment"
            }
        }
        fun query(query: String?) = apply { this.query = query?.let { encode(it, "=&") } }
        fun encodedQuery(query: String?) = apply { this.query = query }
        fun appendQueryParameter(key: String, value: String?) = apply {
            val pair = encode(key) + "=" + encode(value.orEmpty())
            query = if (query.isNullOrEmpty()) pair else "$query&$pair"
        }
        fun clearQuery() = apply { query = null }
        fun fragment(fragment: String?) = apply { this.fragment = fragment?.let(::encode) }
        fun encodedFragment(fragment: String?) = apply { this.fragment = fragment }

        fun build(): Uri = Uri(buildString {
            scheme?.let { append(it).append(':') }
            authority?.let { append("//").append(it) }
            path?.let { append(if (authority != null && it.isNotEmpty() && !it.startsWith("/")) "/$it" else it) }
            query?.let { append('?').append(it) }
            fragment?.let { append('#').append(it) }
        })

        private fun encodeKeepingColon(s: String) = encode(s, ":@[]")!!
        override fun toString() = build().toString()
    }

    companion object {
        private val PARTS = Regex("""^(([^:/?#]+):)?(//([^/?#]*))?([^?#]*)(\?([^#]*))?(#(.*))?$""", RegexOption.DOT_MATCHES_ALL)

        @JvmField val EMPTY: Uri = Uri("")

        @JvmStatic fun parse(uriString: String): Uri = Uri(uriString)
        @JvmStatic fun fromFile(file: File): Uri = Uri(file.toURI().toString())
        @JvmStatic fun withAppendedPath(baseUri: Uri, pathSegment: String): Uri =
            baseUri.buildUpon().appendEncodedPath(pathSegment).build()

        /** Percent-encodes everything except unreserved characters and [allow], like Android's Uri.encode. */
        @JvmStatic @JvmOverloads
        fun encode(s: String?, allow: String? = null): String? = s?.let {
            URLEncoder.encode(it, Charsets.UTF_8).replace("+", "%20").replace("%7E", "~").let { e ->
                allow?.fold(e) { acc, c -> acc.replace(URLEncoder.encode(c.toString(), Charsets.UTF_8), c.toString()) } ?: e
            }
        }

        @JvmStatic fun decode(s: String?): String? = s?.let { runCatching { URLDecoder.decode(it, Charsets.UTF_8) }.getOrDefault(it) }

        /** Paths keep '+' as is: only the query uses '+' for a space. */
        private fun decodePath(s: String): String = decode(s.replace("+", "%2B"))!!
        private fun dec(s: String): String = decode(s as String?)!!
    }
}
