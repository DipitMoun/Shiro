package eu.kanade.tachiyomi.data.social.util

import java.io.ByteArrayOutputStream

/** Percent-encoding with the rules of android.net.Uri, so links stay identical across platforms. */
internal object UriCodec {
    private const val KEPT = "_-!.~'()*"
    private const val HEX = "0123456789ABCDEF"

    fun encode(value: String): String = buildString {
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val c = (byte.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in KEPT) {
                append(c)
            } else {
                append('%').append(HEX[(byte.toInt() shr 4) and 0xF]).append(HEX[byte.toInt() and 0xF])
            }
        }
    }

    /** Decodes %XX sequences as UTF-8; [plusAsSpace] for query values, like Uri.getQueryParameter. */
    fun decode(value: String, plusAsSpace: Boolean = false): String {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hi = Character.digit(value[i + 1], 16)
                val lo = Character.digit(value[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    out.write(hi shl 4 or lo)
                    i += 3
                    continue
                }
            }
            if (plusAsSpace && c == '+') out.write(' '.code) else out.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
