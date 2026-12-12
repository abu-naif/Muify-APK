package com.example.muify

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.addJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsParsingTest {
    @Test fun parsesLrcTimestampsAndSkipsMetadata() {
        val lines = parseLrc(
            """
            [ar:Coldplay]
            [ti:Yellow]
            [00:31.50] Look at the stars
            [00:35.2]Look how they shine for you
            [01:02.345][02:10.00] And everything you do
            [00:40.00]
            """.trimIndent()
        )
        assertEquals(
            listOf(
                LyricLine(31_500, "Look at the stars"),
                LyricLine(35_200, "Look how they shine for you"),
                LyricLine(40_000, ""),
                LyricLine(62_345, "And everything you do"),
                LyricLine(130_000, "And everything you do")
            ),
            lines
        )
    }

    @Test fun lrcRoundTripKeepsTimesToTheCentisecond() {
        val lines = listOf(LyricLine(31_500, "Look at the stars"), LyricLine(62_340, "Yellow"))
        assertEquals(lines, parseLrc(toLrc(lines)))
    }

    @Test fun findsTheLineBeingSung() {
        val lines = listOf(LyricLine(1_000, "a"), LyricLine(5_000, "b"), LyricLine(9_000, "c"))
        assertEquals(-1, activeLyricIndex(lines, 500))
        assertEquals(0, activeLyricIndex(lines, 1_000))
        assertEquals(1, activeLyricIndex(lines, 8_999))
        assertEquals(2, activeLyricIndex(lines, 60_000))
        assertEquals(-1, activeLyricIndex(emptyList(), 1_000))
    }

    @Test fun keepsOnlyLongInstrumentalGaps() {
        val lines = listOf(
            LyricLine(0, ""), LyricLine(12_000, "Verse"), LyricLine(15_000, ""),
            LyricLine(16_000, "Next"), LyricLine(20_000, ""), LyricLine(40_000, "After solo"), LyricLine(44_000, "")
        )
        assertEquals(
            listOf(LyricLine(0, ""), LyricLine(12_000, "Verse"), LyricLine(16_000, "Next"),
                LyricLine(20_000, ""), LyricLine(40_000, "After solo")),
            compactLyricLines(lines)
        )
    }

    @Test fun cleansYouTubeTitles() {
        assertEquals("Believer", cleanLyricsTitle("Imagine Dragons - Believer (Official Music Video)", "Imagine Dragons"))
        assertEquals("Yellow", cleanLyricsTitle("Yellow [Lyrics]", "Coldplay"))
        assertEquals("Stay", cleanLyricsTitle("Stay (feat. Justin Bieber)", "The Kid LAROI"))
        assertEquals("Shape of You", cleanLyricsTitle("Shape of You ft. Someone", "Ed Sheeran"))
        // Version markers that change the lyrics or timing are kept.
        assertEquals("Yellow (Live)", cleanLyricsTitle("Yellow (Live)", "Coldplay"))
    }

    @Test fun usesTheFirstCreditedArtist() {
        assertEquals("Coldplay", primaryArtist("Coldplay - Topic"))
        assertEquals("Marshmello", primaryArtist("Marshmello, Bastille"))
        assertEquals("Calvin Harris", primaryArtist("Calvin Harris & Dua Lipa"))
        assertEquals("Simon and Garfunkel", primaryArtist("Simon and Garfunkel"))
        assertEquals("Lil Nas X", primaryArtist("Lil Nas X"))
    }

    @Test fun picksTheMatchingLrclibResult() {
        val results = listOf(
            result("Believer", "Imagine Dragons", 204.0, synced = false),
            result("Believer", "Imagine Dragons", 204.0, synced = true),
            result("Believer (Remix)", "Imagine Dragons", 260.0, synced = true),
            result("Thunder", "Imagine Dragons", 204.0, synced = true)
        )
        val best = pickLrclibMatch(results, "Believer", "Imagine Dragons", 205)
        assertEquals("[00:01.00]synced", (best?.get("syncedLyrics") as kotlinx.serialization.json.JsonPrimitive).content)
    }

    @Test fun rejectsResultsWithTheWrongLengthOrTitle() {
        val results = listOf(
            result("Believer", "Imagine Dragons", 300.0, synced = true),
            result("Thunder", "Imagine Dragons", 204.0, synced = true)
        )
        assertNull(pickLrclibMatch(results, "Believer", "Imagine Dragons", 204))
    }

    @Test fun readsYouTubeMusicLyricsShelf() {
        val next = buildJsonObject {
            putJsonObject("contents") {
                putJsonArray("tabs") {
                    addJsonObject { putJsonObject("endpoint") { putJsonObject("browseEndpoint") { put("browseId", "MPTRt_queue") } } }
                    addJsonObject { putJsonObject("endpoint") { putJsonObject("browseEndpoint") { put("browseId", "MPLYt_abc") } } }
                }
            }
        }
        assertEquals("MPLYt_abc", findLyricsBrowseId(next))
        val page = buildJsonObject {
            putJsonObject("contents") {
                putJsonObject("musicDescriptionShelfRenderer") {
                    putJsonObject("description") { putJsonArray("runs") { addJsonObject { put("text", "Line one\nLine two") } } }
                    putJsonObject("footer") { putJsonArray("runs") { addJsonObject { put("text", "Source: LyricFind") } } }
                }
            }
        }
        assertEquals("Line one\nLine two" to "LyricFind", parseLyricsShelf(page))
        assertNull(parseLyricsShelf(buildJsonObject { put("contents", "none") }))
    }

    private fun result(name: String, artist: String, duration: Double, synced: Boolean): JsonObject = buildJsonObject {
        put("trackName", name)
        put("artistName", artist)
        put("duration", duration)
        put("instrumental", false)
        put("plainLyrics", "plain")
        if (synced) put("syncedLyrics", "[00:01.00]synced")
    }
}
