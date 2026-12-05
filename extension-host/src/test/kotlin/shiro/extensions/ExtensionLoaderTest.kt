package shiro.extensions

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.io.File

class ExtensionLoaderTest {
    private val pkg = "eu.kanade.tachiyomi.animeextension.fr.franime"

    private fun manifest(meta: Map<String, String>, versionName: String = "16.32") =
        ApkManifest(pkg, 32, versionName, meta, listOf("tachiyomi.animeextension"))

    @Test
    fun `class names are expanded against the package`() {
        ExtensionLoader.sourceClassNames(pkg, mapOf("tachiyomi.animeextension.class" to ".FrAnime; org.other.Source ;"))
            .shouldBe(listOf("$pkg.FrAnime", "org.other.Source"))
        ExtensionLoader.sourceClassNames(pkg, emptyMap()) shouldBe emptyList()
    }

    @Test
    fun `lib version comes from the metadata, else from the version name`() {
        ExtensionLoader.libVersion(mapOf("aniyomix.extensionLib" to "16"), "14.2") shouldBe 16.0
        ExtensionLoader.libVersion(mapOf("aniyomix.extensionLib" to "0"), "14.11") shouldBe 14.0
        ExtensionLoader.libVersion(emptyMap(), "14.11") shouldBe 14.0
        ExtensionLoader.libVersion(emptyMap(), null) shouldBe null
    }

    @Test
    fun `nsfw and torrent flags read both key generations`() {
        ExtensionLoader.isNsfw(mapOf("aniyomix.contentWarning" to "1")) shouldBe true
        ExtensionLoader.isNsfw(mapOf("tachiyomi.animeextension.nsfw" to "1")) shouldBe true
        ExtensionLoader.isNsfw(mapOf("tachiyomi.animeextension.nsfw" to "0", "aniyomix.contentWarning" to "0")) shouldBe false
        ExtensionLoader.isTorrent(mapOf("aniyomix.torrent" to "true")) shouldBe true
        ExtensionLoader.isTorrent(mapOf("tachiyomi.animeextension.torrent" to "1")) shouldBe true
        ExtensionLoader.isTorrent(mapOf("aniyomix.torrent" to "false")) shouldBe false
    }

    @Test
    fun `refuses what Android refuses, before touching the jar`() {
        val noJar = File("does-not-exist.jar")
        val good = mapOf("tachiyomi.animeextension.class" to ".FrAnime", "aniyomix.extensionLib" to "16")

        ExtensionLoader.load(noJar, manifest(good + ("aniyomix.extensionLib" to "13")))
            .shouldBeInstanceOf<LoadResult.Error>().reason shouldBe LoadError.UNSUPPORTED_LIB
        ExtensionLoader.load(noJar, manifest(good + ("aniyomix.torrent" to "true")))
            .shouldBeInstanceOf<LoadResult.Error>().reason shouldBe LoadError.TORRENT
        ExtensionLoader.load(noJar, manifest(good + ("aniyomix.contentWarning" to "1")), allowNsfw = false)
            .shouldBeInstanceOf<LoadResult.Error>().reason shouldBe LoadError.NSFW_HIDDEN
        ExtensionLoader.load(noJar, manifest(good - "tachiyomi.animeextension.class"))
            .shouldBeInstanceOf<LoadResult.Error>().reason shouldBe LoadError.NO_SOURCE_CLASS
        ExtensionLoader.load(noJar, manifest(good).copy(features = emptyList()))
            .shouldBeInstanceOf<LoadResult.Error>().reason shouldBe LoadError.NOT_AN_EXTENSION
    }

    @Test
    fun `name comes from the metadata, then the given label, then the package`() {
        ExtensionLoader.extensionName(manifest(mapOf("aniyomix.name" to "FRAnime")), "Aniyomi: Fr") shouldBe "FRAnime"
        ExtensionLoader.extensionName(manifest(emptyMap()), "Aniyomi: Neko-Sama") shouldBe "Neko-Sama"
        ExtensionLoader.extensionName(manifest(emptyMap()), null) shouldBe "franime"
    }
}
