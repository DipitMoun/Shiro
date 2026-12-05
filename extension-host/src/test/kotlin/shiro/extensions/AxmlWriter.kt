package shiro.extensions

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Writes a minimal binary AndroidManifest.xml, the way aapt2 lays it out, for parser tests. */
class AxmlWriter(private val resourceIdAttributesOnly: Boolean = false) {
    sealed interface Value
    data class Str(val value: String) : Value
    data class IntValue(val value: Int, val hex: Boolean = false) : Value
    data class Bool(val value: Boolean) : Value

    data class Attr(val name: String, val value: Value, val android: Boolean = true)
    data class Element(val name: String, val attrs: List<Attr>, val children: List<Element> = emptyList())

    private val strings = mutableListOf<String>()
    private fun idx(s: String): Int = strings.indexOf(s).takeIf { it >= 0 } ?: strings.size.also { strings += s }

    private val resIds = mapOf("name" to 0x01010003, "value" to 0x01010024, "versionCode" to 0x0101021b, "versionName" to 0x0101021c)
    private val ns = "http://schemas.android.com/apk/res/android"

    fun write(root: Element): ByteArray {
        // Attribute names with a resource id come first, as aapt2 does, so the resource map lines up.
        resIds.keys.forEach { idx(if (resourceIdAttributesOnly) "" .padEnd(0) + "\u0000$it" else it) }
        val body = ByteArrayOutputStream()
        body.write(chunk(0x0100, 16, le { putInt(-1); putInt(-1); putInt(idx("android")); putInt(idx(ns)) }))
        element(root, body)
        body.write(chunk(0x0101, 16, le { putInt(-1); putInt(-1); putInt(idx("android")); putInt(idx(ns)) }))
        val resMap = chunk(0x0180, 8, le { resIds.values.forEach { putInt(it) } })
        val pool = stringPool()
        val all = pool + resMap + body.toByteArray()
        return le(8 + all.size) { putShort(3); putShort(8); putInt(8 + all.size) } + all
    }

    private fun attrName(a: Attr): Int = if (a.android && a.name in resIds) idx(if (resourceIdAttributesOnly) "\u0000${a.name}" else a.name) else idx(a.name)

    private fun element(e: Element, out: ByteArrayOutputStream) {
        val attrs = e.attrs
        val ext = le(20 + attrs.size * 20) {
            putInt(-1); putInt(idx(e.name)); putShort(20); putShort(20); putShort(attrs.size.toShort()); putShort(0); putShort(0); putShort(0)
            for (a in attrs) {
                putInt(if (a.android) idx(ns) else -1)
                putInt(attrName(a))
                val (raw, type, data) = when (val v = a.value) {
                    is Str -> Triple(idx(v.value), 0x03, idx(v.value))
                    is IntValue -> Triple(-1, if (v.hex) 0x11 else 0x10, v.value)
                    is Bool -> Triple(-1, 0x12, if (v.value) -1 else 0)
                }
                putInt(raw); putShort(8); put(0); put(type.toByte()); putInt(data)
            }
        }
        out.write(chunk(0x0102, 16, le(8) { putInt(1); putInt(-1) } + ext))
        e.children.forEach { element(it, out) }
        out.write(chunk(0x0103, 16, le(16) { putInt(1); putInt(-1); putInt(-1); putInt(idx(e.name)) }))
    }

    private fun stringPool(): ByteArray {
        val data = ByteArrayOutputStream()
        val offsets = strings.map { s ->
            val at = data.size()
            val shown = if (s.startsWith("\u0000")) "" else s
            data.write(le(2 + shown.length * 2 + 2) { putShort(shown.length.toShort()); shown.forEach { putChar(it) }; putShort(0) })
            at
        }
        while (data.size() % 4 != 0) data.write(0)
        val headerSize = 28
        val start = headerSize + strings.size * 4
        val head = le(20 + strings.size * 4) {
            putInt(strings.size); putInt(0); putInt(0); putInt(start); putInt(0)
            offsets.forEach { putInt(it) }
        }
        return chunk(0x0001, headerSize, head + data.toByteArray())
    }

    private fun chunk(type: Int, headerSize: Int, rest: ByteArray): ByteArray =
        le(8) { putShort(type.toShort()); putShort(headerSize.toShort()); putInt(8 + rest.size) } + rest

    private fun le(size: Int = 1024, fill: ByteBuffer.() -> Unit): ByteArray {
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        b.fill()
        return b.array().copyOf(b.position())
    }
}
