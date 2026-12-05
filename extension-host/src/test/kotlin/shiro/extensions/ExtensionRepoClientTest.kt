package shiro.extensions

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ExtensionRepoClientTest {
    private val base = "https://raw.githubusercontent.com/someone/extensions/repo"

    @Test
    fun `repo urls are reduced to their base`() {
        ExtensionRepoClient.baseUrl(" $base/index.min.json ") shouldBe base
        ExtensionRepoClient.baseUrl("$base/index.json") shouldBe base
        ExtensionRepoClient.baseUrl("$base/repo.json") shouldBe base
        ExtensionRepoClient.baseUrl("$base/") shouldBe base
        ExtensionRepoClient.baseUrl(base) shouldBe base
    }

    @Test
    fun `reads the legacy index like the phone does`() {
        val index = """
            [
              {"name":"Aniyomi: FRAnime","pkg":"eu.kanade.tachiyomi.animeextension.fr.franime",
               "apk":"aniyomi-fr.franime-v16.32.apk","lang":"fr","code":32,"version":"16.32","nsfw":1,
               "sources":[{"name":"FRAnime","lang":"fr","id":"3074980924810171824","baseUrl":"https://franime.fr"}],
               "hasReadme":0},
              {"name":"Aniyomi: Old","pkg":"eu.kanade.tachiyomi.animeextension.all.old",
               "apk":"old.apk","lang":"all","code":3,"version":"14.3","nsfw":0}
            ]
        """.trimIndent()
        val list = ExtensionRepoClient.parseIndex(base, index)
        list shouldHaveSize 2
        val fr = list[0]
        fr.name shouldBe "FRAnime"
        fr.pkgName shouldBe "eu.kanade.tachiyomi.animeextension.fr.franime"
        fr.apkUrl shouldBe "$base/apk/aniyomi-fr.franime-v16.32.apk"
        fr.iconUrl shouldBe "$base/icon/eu.kanade.tachiyomi.animeextension.fr.franime.png"
        fr.versionCode shouldBe 32L
        fr.libVersion shouldBe 16.0
        fr.isNsfw shouldBe true
        fr.repoUrl shouldBe base
        fr.sources.single().id shouldBe 3074980924810171824L
        list[1].sources shouldBe emptyList()
        list[1].isNsfw shouldBe false
    }

    @Test
    fun `keeps the newest version of a package found in several repos`() {
        val a = ExtensionRepoClient.parseIndex("https://a", """[{"name":"X","pkg":"p","apk":"x.apk","lang":"fr","code":3,"version":"16.3","nsfw":0}]""")
        val b = ExtensionRepoClient.parseIndex("https://b", """[{"name":"X","pkg":"p","apk":"x.apk","lang":"fr","code":5,"version":"16.5","nsfw":0}]""")
        ExtensionRepoClient.newestPerPackage(a + b).single().repoUrl shouldBe "https://b"
    }
}
