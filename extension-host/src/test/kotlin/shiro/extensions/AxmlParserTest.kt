package shiro.extensions

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import shiro.extensions.AxmlWriter.Attr
import shiro.extensions.AxmlWriter.Bool
import shiro.extensions.AxmlWriter.Element
import shiro.extensions.AxmlWriter.IntValue
import shiro.extensions.AxmlWriter.Str

class AxmlParserTest {
    private fun manifest(writer: AxmlWriter) = writer.write(
        Element(
            "manifest",
            listOf(
                Attr("versionCode", IntValue(42)),
                Attr("versionName", Str("16.7")),
                Attr("package", Str("eu.kanade.tachiyomi.animeextension.fr.franime"), android = false),
            ),
            listOf(
                Element("uses-feature", listOf(Attr("name", Str("tachiyomi.animeextension")))),
                Element(
                    "application",
                    emptyList(),
                    listOf(
                        Element("meta-data", listOf(Attr("name", Str("tachiyomi.animeextension.class")), Attr("value", Str(".FrAnime")))),
                        Element("meta-data", listOf(Attr("name", Str("aniyomix.extensionLib")), Attr("value", IntValue(16)))),
                        Element("meta-data", listOf(Attr("name", Str("tachiyomi.animeextension.nsfw")), Attr("value", IntValue(0x1, hex = true)))),
                        Element("meta-data", listOf(Attr("name", Str("aniyomix.torrent")), Attr("value", Bool(false)))),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `reads package, version and metadata`() {
        val m = AxmlParser.parse(manifest(AxmlWriter()))
        m.packageName shouldBe "eu.kanade.tachiyomi.animeextension.fr.franime"
        m.versionCode shouldBe 42L
        m.versionName shouldBe "16.7"
        m.metaData shouldBe mapOf(
            "tachiyomi.animeextension.class" to ".FrAnime",
            "aniyomix.extensionLib" to "16",
            "tachiyomi.animeextension.nsfw" to "1",
            "aniyomix.torrent" to "false",
        )
        m.features shouldBe listOf("tachiyomi.animeextension")
    }

    @Test
    fun `attribute names known only by resource id still resolve`() {
        val m = AxmlParser.parse(manifest(AxmlWriter(resourceIdAttributesOnly = true)))
        m.versionCode shouldBe 42L
        m.metaData["tachiyomi.animeextension.class"] shouldBe ".FrAnime"
    }
}
