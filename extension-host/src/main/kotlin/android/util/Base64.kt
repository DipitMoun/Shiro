package android.util

object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8

    @JvmStatic fun decode(str: String, flags: Int): ByteArray = decode(str.toByteArray(), flags)
    @JvmStatic fun decode(input: ByteArray, flags: Int): ByteArray {
        val clean = String(input).filterNot { it.isWhitespace() }
        return if (flags and URL_SAFE != 0) java.util.Base64.getUrlDecoder().decode(clean) else java.util.Base64.getMimeDecoder().decode(clean)
    }
    @JvmStatic fun encode(input: ByteArray, flags: Int): ByteArray = encodeToString(input, flags).toByteArray()
    @JvmStatic fun encodeToString(input: ByteArray, flags: Int): String {
        var enc = if (flags and URL_SAFE != 0) java.util.Base64.getUrlEncoder() else java.util.Base64.getEncoder()
        if (flags and NO_PADDING != 0) enc = enc.withoutPadding()
        val s = enc.encodeToString(input)
        return if (flags and NO_WRAP != 0) s else s.chunked(76).joinToString("\n", postfix = "\n")
    }
}
