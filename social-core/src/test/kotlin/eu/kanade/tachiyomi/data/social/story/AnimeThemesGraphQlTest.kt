package eu.kanade.tachiyomi.data.social.story

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AnimeThemesGraphQlTest {

    // Shortened from a real answer of https://graphql.animethemes.moe/ (AniList id 16498).
    private val real = """
        {"data":{"findAnimeByExternalSite":[{"animethemes":[
          {"id":5279,"slug":"OP1","type":"OP","sequence":1,
           "song":{"title":{"romaji":"Guren no Yumiya","native":null},"performances":[{"artist":{"name":{"main":"Linked Horizon"}}}]},
           "animethemeentries":[{"videos":{"nodes":[{"link":"https://v.animethemes.moe/ShingekiNoKyojin-OP1.webm","audio":{"link":"https://a.animethemes.moe/ShingekiNoKyojin-OP1.ogg"}}]}}]},
          {"id":5282,"slug":"ED2","type":"ED","sequence":2,
           "song":{"title":{"romaji":"great escape","native":null},"performances":[{"artist":{"name":{"main":"Cinema Staff"}}}]},
           "animethemeentries":[{"videos":{"nodes":[{"link":"https://v.animethemes.moe/ShingekiNoKyojin-ED2.webm","audio":{"link":"https://a.animethemes.moe/ShingekiNoKyojin-ED2.ogg"}}]}}]}
        ]}]}}
    """.trimIndent()

    @Test
    fun `the request asks for the anime linked to the AniList id`() {
        val query = AnimeThemesGraphQl.query(16498)
        assertTrue("site: ANILIST, id: [16498]" in query)
        assertTrue("audio { link }" in query)
    }

    @Test
    fun `themes are read with title, artist and links`() {
        val themes = AnimeThemesGraphQl.parse(real)!!
        assertEquals(2, themes.size)
        val op = themes[0]
        assertEquals(5279L, op.id)
        assertEquals("OP1", op.slug)
        assertEquals("Guren no Yumiya", op.songTitle)
        assertEquals("Linked Horizon", op.artist)
        assertEquals("https://a.animethemes.moe/ShingekiNoKyojin-OP1.ogg", op.audioLink)
        assertEquals("https://v.animethemes.moe/ShingekiNoKyojin-OP1.webm", op.videoLink)
    }

    @Test
    fun `the audio file is preferred as the stream`() {
        val details = AnimeThemesGraphQl.parse(real)!![1].toDetails()
        assertTrue(details.stream!!.isAudioOnly)
        assertEquals("https://a.animethemes.moe/ShingekiNoKyojin-ED2.ogg", details.stream!!.streamUrl)
    }

    @Test
    fun `without an audio file the video is the stream`() {
        val raw = """
            {"data":{"findAnimeByExternalSite":[{"animethemes":[{"id":1,"slug":"OP1","type":"OP","sequence":1,
             "song":{"title":{"romaji":"X"},"performances":[]},
             "animethemeentries":[{"videos":{"nodes":[{"link":"https://v.animethemes.moe/a.webm","audio":null}]}}]}]}]}}
        """.trimIndent()
        val theme = AnimeThemesGraphQl.parse(raw)!!.single()
        assertNull(theme.artist)
        assertFalse(theme.toDetails().stream!!.isAudioOnly)
    }

    @Test
    fun `an anime AnimeThemes does not know gives an empty list, not a failure`() {
        assertEquals(emptyList<ParsedTheme>(), AnimeThemesGraphQl.parse("""{"data":{"findAnimeByExternalSite":[]}}"""))
    }

    @Test
    fun `errors and broken answers are failures`() {
        assertNull(AnimeThemesGraphQl.parse("""{"errors":[{"message":"Cannot query field"}]}"""))
        assertNull(AnimeThemesGraphQl.parse("<html>503</html>"))
    }

    @Test
    fun `only http links are accepted`() {
        val raw = """
            {"data":{"findAnimeByExternalSite":[{"animethemes":[{"id":1,"slug":"OP1","type":"OP","sequence":1,
             "song":{"title":{"romaji":"X"},"performances":[]},
             "animethemeentries":[{"videos":{"nodes":[{"link":"javascript:alert(1)","audio":{"link":"file:///etc/passwd"}}]}}]}]}]}}
        """.trimIndent()
        val theme = AnimeThemesGraphQl.parse(raw)!!.single()
        assertNull(theme.audioLink)
        assertNull(theme.videoLink)
        assertNull(theme.toDetails().stream)
    }
}

class AnimeThemesBundleTest {

    @org.junit.jupiter.api.Test
    fun `bundle carries the anime title, cover, types and the clip without credits`() {
        val raw = """
            {"data":{"findAnimeByExternalSite":[{
              "title":{"romaji":"One Piece","english":"ONE PIECE"},
              "images":{"nodes":[{"link":"https://x/large.jpg","facet":"LARGE_COVER"},{"link":"https://x/small.avif","facet":"SMALL_COVER"}]},
              "animethemes":[{"id":950,"slug":"OP1","type":"OP","sequence":1,
                "song":{"title":{"romaji":"We Are!","native":null},"performances":[{"artist":{"name":{"main":"Hiroshi Kitadani"}}}]},
                "animethemeentries":[{"videos":{"nodes":[
                  {"link":"https://v/OnePiece-OP1.webm","audio":{"link":"https://a/OnePiece-OP1.ogg"}},
                  {"link":"https://v/OnePiece-OP1-NCDVD480.webm","audio":{"link":"https://a/OnePiece-OP1.ogg"}}]}}]}]
            }]}}
        """.trimIndent()
        val bundle = AnimeThemesGraphQl.parseBundle(raw)!!
        org.junit.jupiter.api.Assertions.assertEquals("ONE PIECE", bundle.title)
        org.junit.jupiter.api.Assertions.assertEquals("https://x/large.jpg", bundle.coverUrl)
        val theme = bundle.themes.single()
        org.junit.jupiter.api.Assertions.assertEquals("OP", theme.type)
        org.junit.jupiter.api.Assertions.assertEquals("We Are!", theme.songTitle)
        org.junit.jupiter.api.Assertions.assertEquals("https://v/OnePiece-OP1-NCDVD480.webm", theme.videoLink)
    }
}
