package com.example.muify

import kotlinx.serialization.json.*
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import com.example.muify.DirectPlayerAudioExtractor.ExtractionException
import com.example.muify.DirectPlayerAudioExtractor.Failure

class DirectPlayerAudioExtractorTest {
    private val video = "AAAAAAAAAAA"
    private val context = buildJsonObject { putJsonObject("client") { put("clientName", "TEST_FIXTURE") } }
    private val endpoint = "https://player.example.test/player".toHttpUrl()
    private val extractor = DirectPlayerAudioExtractor(
        DirectPlayerAudioExtractor.PlayerAccess(endpoint, context, "audio.example.test",
            headers = Headers.Builder().add("Authorization", "fixture-only").build(), signatureTimestamp = 42),
        OkHttpClient()
    )

    @Test fun postsVideoIdAndSuppliedContextWithoutInventingClientIdentity() {
        val request = extractor.playbackRequest(video)
        assertEquals("POST", request.method)
        assertEquals(endpoint, request.url)
        assertEquals("fixture-only", request.header("Authorization"))
        val body = Buffer().also { request.body!!.writeTo(it) }
        val payload = Json.parseToJsonElement(body.readUtf8()).jsonObject
        assertEquals(video, payload.hybridText("video_id"))
        assertEquals(context, payload["context"])
        assertEquals(42L, payload["playbackContext"]?.jsonObject?.get("contentPlaybackContext")
            ?.jsonObject?.get("signatureTimestamp")?.jsonPrimitive?.long)
        failure(Failure.INVALID_VIDEO_ID) { extractor.playbackRequest("../another") }
    }

    @Test fun selectsHintFromAudioOnlyAdaptiveFormatsAndParsesLongMetadata() {
        val result = extractor.select(response(candidate(140), candidate(141)), video, "141", 1_000_000)
        assertEquals("141", result.formatId)
        assertEquals("aac", result.codec)
        assertEquals("audio/mp4", result.resource.mimeType)
        assertEquals(123_456L, result.resource.length)
        assertEquals(35_000L, result.durationMs)
        assertEquals(128_000L, result.bitrate)
        assertEquals(0L..599L, result.initializationRange)
        assertEquals(600L..899L, result.indexRange)
        assertEquals(1_010_000L, result.expiresAtMs)
        assertEquals(44_100L, result.characteristics?.sampleRateHz)
        assertEquals("140", extractor.select(response(candidate(139), candidate(140)), video, null, 1_000_000).formatId)
    }

    @Test fun usesDirectCandidateWhenPreferredOneNeedsSignatureProcessing() {
        val ciphertext = JsonObject(candidate(140) - "url" + ("signatureCipher" to JsonPrimitive("fixture")))
        val direct = extractor.select(response(ciphertext, candidate(139)), video, "140", 1_000_000)
        assertEquals("139", direct.formatId)
        verifyRejected(ciphertext, Failure.SIGNATURE_REQUIRED)
        verifyRejected(JsonObject(candidate(140) - "url"), Failure.MISSING_DIRECT_URL)
        verifyRejected(candidate(140, "https://audio.example.test/song?expire=1010&n=fixture"),
            Failure.THROTTLING_REQUIRED)
    }

    @Test fun rejectsRestrictedResourcesUnknownLengthsAndInvalidRanges() {
        verifyRejected(candidate(140, "https://audio.example.test.other.test/song?expire=1010"), Failure.INVALID_RESOURCE)
        verifyRejected(candidate(140, "http://audio.example.test/song?expire=1010"), Failure.INVALID_RESOURCE)
        verifyRejected(candidate(140, "https://audio.example.test/song?expire=999"), Failure.EXPIRED_RESOURCE)
        verifyRejected(JsonObject(candidate(140) - "contentLength"), Failure.INVALID_RESOURCE)
        verifyRejected(JsonObject(candidate(140) + ("drmFamilies" to JsonArray(listOf(JsonPrimitive("fixture"))))),
            Failure.RESTRICTED_RESOURCE)
        verifyRejected(JsonObject(candidate(140) + ("indexRange" to buildJsonObject {
            put("start", "100")
            put("end", "123456")
        })), Failure.INVALID_RESOURCE)
        verifyRejected(JsonObject(candidate(140) + ("width" to JsonPrimitive(1024))), Failure.NO_AAC_FORMAT)
    }

    @Test fun rejectsLoginAndWrongIdentityBeforeConsideringTheUrl() {
        failure(Failure.AUTHORIZATION_REQUIRED) {
            extractor.select(response(candidate(140), state = "LOGIN_REQUIRED"), video, null, 1_000_000)
        }
        failure(Failure.VIDEO_ID_MISMATCH) {
            extractor.select(response(candidate(140)), "BBBBBBBBBBB", null, 1_000_000)
        }
        failure(Failure.INVALID_PLAYER_RESPONSE) {
            extractor.select(JsonObject(emptyMap()), video, null, 1_000_000)
        }
    }

    private fun verifyRejected(format: JsonObject, reason: Failure) =
        failure(reason) { extractor.select(response(format), video, null, 1_000_000) }

    private fun failure(reason: Failure, action: () -> Unit) {
        assertEquals(reason, assertThrows(ExtractionException::class.java) { action() }.failure)
    }

    private fun response(vararg formats: JsonObject, state: String = "OK") = buildJsonObject {
        putJsonObject("playabilityStatus") { put("status", state) }
        putJsonObject("videoDetails") { put("videoId", video) }
        putJsonObject("streamingData") {
            put("expiresInSeconds", "30")
            put("adaptiveFormats", JsonArray(formats.toList()))
        }
    }

    private fun candidate(id: Int, url: String = "https://cdn.audio.example.test/song?expire=1010") = buildJsonObject {
        put("itag", id)
        put("url", url)
        put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
        put("contentLength", "123456")
        put("approxDurationMs", "35000")
        put("bitrate", 128_000L)
        put("audioSampleRate", "44100")
        put("audioChannels", 2)
        putJsonObject("initRange") { put("start", "0"); put("end", "599") }
        putJsonObject("indexRange") { put("start", "600"); put("end", "899") }
    }
}
