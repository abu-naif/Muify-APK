package com.example.muify

import java.io.IOException
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class HttpsAudioExtractorTest {
    private val videoId = "AAAAAAAAAAA"
    private val extractor = HttpsAudioExtractor("https://audio.example/lookup".toHttpUrl(), OkHttpClient())

    @Test fun prefersHintAndPreservesLongOffsets() {
        val selected = extractor.parse(payload(format("139"), format("140")), videoId, "140", 10)
        assertEquals("140", selected.formatId)
        assertEquals(35_000L, selected.durationMs)
        assertEquals(64_000L, selected.bitrate)
        assertEquals(0L..510L, selected.initializationRange)
        assertEquals(511L..900L, selected.indexRange)
    }

    @Test fun rejectsExpiryForeignHostsBadRangesAndWrongIdentity() {
        val foreign = JsonObject(format("140") + ("url" to JsonPrimitive("https://elsewhere.example/song")))
        val badRange = JsonObject(format("140") + ("indexRange" to buildJsonObject {
            put("start", 5L)
            put("end", Long.MAX_VALUE)
        }))
        assertThrows(IOException::class.java) { extractor.parse(payload(foreign), videoId, null, 10) }
        assertThrows(IOException::class.java) { extractor.parse(payload(badRange), videoId, null, 10) }
        assertThrows(IOException::class.java) { extractor.parse(payload(format("140")), videoId, null, 1_000) }
        assertThrows(IOException::class.java) { extractor.parse(payload(format("140")), "BBBBBBBBBBB", null, 10) }
    }

    @Test fun nativeStartupUsesPlayableDurationAndAllowsCompleteShortTracks() {
        assertFalse(nativeStartupReady(9_999_999, 35_000_000, 0))
        assertTrue(nativeStartupReady(10_000_000, 35_000_000, 0))
        assertFalse(nativeStartupReady(2_999_999, 3_000_000, 0))
        assertTrue(nativeStartupReady(3_000_000, 3_000_000, 0))
    }

    private fun payload(vararg formats: JsonObject) = buildJsonObject {
        put("videoId", videoId)
        put("audio", JsonArray(formats.toList()))
    }

    private fun format(id: String) = buildJsonObject {
        put("formatId", id)
        put("container", "m4a")
        put("codec", "aac")
        put("mimeType", "audio/mp4")
        put("url", "https://audio.example/song.m4a")
        put("contentLength", 128_000L)
        put("expiresAtMs", 1_000L)
        put("durationMs", 35_000L)
        put("bitrate", 64_000L)
        put("initializationRange", buildJsonObject { put("start", 0L); put("end", 510L) })
        put("indexRange", buildJsonObject { put("start", 511L); put("end", 900L) })
    }
}
