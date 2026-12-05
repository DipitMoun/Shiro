package shiro.extensions

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import java.io.File

/** What Shiro needs from an extension's AndroidManifest.xml. */
data class ApkManifest(
    val packageName: String,
    val versionCode: Long,
    val versionName: String?,
    /** `<meta-data>` of the application; typed values written as text ("16", "true"). */
    val metaData: Map<String, String>,
    /** `<uses-feature android:name>` values. */
    val features: List<String>,
)

/**
 * Reads the binary XML (AXML) of an APK manifest. Only what extensions need: the manifest
 * attributes, uses-feature names and application meta-data. Attributes are matched by
 * their framework resource id when the string pool has no name for them (aapt2 can strip it).
 */
object AxmlParser {
    private const val RES_STRING_POOL = 0x0001
    private const val RES_XML_RESOURCE_MAP = 0x0180
    private const val RES_XML_START_ELEMENT = 0x0102

    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_STRING = 0x03
    private const val TYPE_FLOAT = 0x04
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12

    private val ATTR_BY_RES_ID = mapOf(
        0x01010003 to "name",
        0x01010024 to "value",
        0x0101021b to "versionCode",
        0x0101021c to "versionName",
    )

    fun fromApk(apk: File): ApkManifest = ZipFile(apk).use { zip ->
        val entry = zip.getEntry("AndroidManifest.xml") ?: throw IllegalArgumentException("No AndroidManifest.xml in ${apk.name}")
        parse(zip.getInputStream(entry).use { it.readBytes() })
    }

    fun parse(bytes: ByteArray): ApkManifest {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(buf.getShort(0).toInt() == 0x0003) { "Not a binary XML file" }
        var strings = emptyList<String>()
        var resMap = IntArray(0)
        var pkg: String? = null
        var versionCode = 0L
        var versionName: String? = null
        val meta = LinkedHashMap<String, String>()
        val features = mutableListOf<String>()

        var pos = buf.getShort(2).toInt() and 0xFFFF
        while (pos + 8 <= bytes.size) {
            val type = buf.getShort(pos).toInt() and 0xFFFF
            val headerSize = buf.getShort(pos + 2).toInt() and 0xFFFF
            val size = buf.getInt(pos + 4)
            if (size <= 0) break
            when (type) {
                RES_STRING_POOL -> strings = readStringPool(buf, pos)
                RES_XML_RESOURCE_MAP -> resMap = IntArray((size - headerSize) / 4) { buf.getInt(pos + headerSize + it * 4) }
                RES_XML_START_ELEMENT -> {
                    val ext = pos + headerSize
                    val name = strings.getOrNull(buf.getInt(ext + 4)) ?: ""
                    val attrStart = buf.getShort(ext + 8).toInt() and 0xFFFF
                    val attrSize = buf.getShort(ext + 10).toInt() and 0xFFFF
                    val attrCount = buf.getShort(ext + 12).toInt() and 0xFFFF
                    val attrs = HashMap<String, String>()
                    for (i in 0 until attrCount) {
                        val a = ext + attrStart + i * attrSize
                        val nameIdx = buf.getInt(a + 4)
                        val attrName = strings.getOrNull(nameIdx)?.takeIf { it.isNotEmpty() }
                            ?: resMap.getOrNull(nameIdx)?.let(ATTR_BY_RES_ID::get)
                            ?: continue
                        val raw = buf.getInt(a + 8)
                        val dataType = buf.get(a + 15).toInt() and 0xFF
                        val data = buf.getInt(a + 16)
                        val value = when (dataType) {
                            TYPE_STRING -> strings.getOrNull(if (raw >= 0) raw else data)
                            TYPE_INT_DEC, TYPE_INT_HEX -> data.toString()
                            TYPE_INT_BOOLEAN -> (data != 0).toString()
                            TYPE_FLOAT -> java.lang.Float.intBitsToFloat(data).toString()
                            TYPE_REFERENCE -> "@0x" + Integer.toHexString(data)
                            else -> strings.getOrNull(raw)
                        } ?: continue
                        attrs[attrName] = value
                    }
                    when (name) {
                        "manifest" -> {
                            pkg = attrs["package"]
                            versionCode = attrs["versionCode"]?.toLongOrNull() ?: 0L
                            versionName = attrs["versionName"]
                        }
                        "meta-data" -> {
                            val key = attrs["name"]
                            val value = attrs["value"]
                            if (key != null && value != null) meta[key] = value
                        }
                        "uses-feature" -> attrs["name"]?.let(features::add)
                    }
                }
            }
            pos += size
        }
        return ApkManifest(
            packageName = pkg ?: throw IllegalArgumentException("Manifest has no package"),
            versionCode = versionCode,
            versionName = versionName,
            metaData = meta,
            features = features,
        )
    }

    private fun readStringPool(buf: ByteBuffer, pos: Int): List<String> {
        val count = buf.getInt(pos + 8)
        val utf8 = buf.getInt(pos + 16) and 0x100 != 0
        val stringsStart = pos + buf.getInt(pos + 20)
        val headerSize = buf.getShort(pos + 2).toInt() and 0xFFFF
        return List(count) { i ->
            var p = stringsStart + buf.getInt(pos + headerSize + i * 4)
            if (utf8) {
                // UTF-16 length then UTF-8 length, each on one or two bytes.
                p += if (buf.get(p).toInt() and 0x80 != 0) 2 else 1
                val b0 = buf.get(p).toInt() and 0xFF
                val len = if (b0 and 0x80 != 0) {
                    ((b0 and 0x7F) shl 8) or (buf.get(p + 1).toInt() and 0xFF).also { p++ }
                } else {
                    b0
                }
                p++
                String(ByteArray(len) { buf.get(p + it) }, Charsets.UTF_8)
            } else {
                val u0 = buf.getShort(p).toInt() and 0xFFFF
                val len = if (u0 and 0x8000 != 0) {
                    ((u0 and 0x7FFF) shl 16) or (buf.getShort(p + 2).toInt() and 0xFFFF).also { p += 2 }
                } else {
                    u0
                }
                p += 2
                String(CharArray(len) { buf.getChar(p + it * 2) })
            }
        }
    }
}
