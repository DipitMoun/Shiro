package eu.kanade.tachiyomi.data.social.story

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AnimeThemesVideoOrderTest {

    private val raw = """
        {"data":{"findAnimeByExternalSite":[{
          "title":{"romaji":"X","english":null},
          "images":{"nodes":[]},
          "animethemes":[{"id":1,"slug":"OP1","type":"OP","sequence":1,
            "song":{"title":{"romaji":"S","native":null},"performances":[]},
            "animethemeentries":[{"videos":{"nodes":[
              {"link":"https://v/X-OP1.webm","resolution":1080,"nc":false,"audio":{"link":"https://a/X-OP1.ogg"}},
              {"link":"https://v/X-OP1-NC.webm","resolution":1080,"nc":true,"audio":{"link":"https://a/X-OP1.ogg"}},
              {"link":"https://v/X-OP1-480.webm","resolution":480,"nc":false,"audio":{"link":"https://a/X-OP1.ogg"}},
              {"link":"https://v/X-OP1-720.webm","resolution":720,"nc":true,"audio":{"link":"https://a/X-OP1.ogg"}}]}}]}]
        }]}}
    """.trimIndent()

    @Test
    fun `the lightest file comes first and every file is kept`() {
        val theme = AnimeThemesGraphQl.parseBundle(raw)!!.themes.single()
        assertEquals(
            listOf("https://v/X-OP1-480.webm", "https://v/X-OP1-720.webm", "https://v/X-OP1-NC.webm", "https://v/X-OP1.webm"),
            theme.videos.map { it.link },
        )
        assertEquals("https://v/X-OP1-480.webm", theme.videoLink)
        assertEquals(listOf(480, 720, 1080, 1080), theme.videos.map { it.height })
    }
}
