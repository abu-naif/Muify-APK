package com.example.muify

import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Direct-URL subset of the upstream player protocol. The caller must supply an approved client context. */
internal class DirectPlayerAudioExtractor(
    private val access: PlayerAccess,
    client: OkHttpClient,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val timeoutMs: Long = 2_000,
    requestStarted: () -> Unit = {}
) {
    class PlayerAccess(
        val endpoint: HttpUrl,
        val context: JsonObject,
        val audioDomain: String,
        val audioPort: Int = 443,
        val headers: Headers = Headers.Builder().build(),
        val signatureTimestamp: Long? = null,
        val additionalAudioDomains: Set<String> = emptySet()
    ) {
        init {
            require(endpoint.isHttps && endpoint.username.isEmpty() && endpoint.password.isEmpty() &&
                endpoint.fragment == null)
            require((context["client"] as? JsonObject)?.isNotEmpty() == true)
            require(audioDomain.isNotBlank() && audioDomain == audioDomain.lowercase(Locale.ROOT) &&
                audioDomain.toHttpHost() == audioDomain && audioPort in 1..65535)
            require(signatureTimestamp == null || signatureTimestamp > 0)
            require(additionalAudioDomains.all {
                it.isNotBlank() && it == it.lowercase(Locale.ROOT) && it.toHttpHost() == it
            })
        }

        fun permits(url: HttpUrl): Boolean =
            url.isHttps && url.port == audioPort && url.username.isEmpty() && url.password.isEmpty() &&
                url.fragment == null && (inDomain(url.host, audioDomain) ||
                    additionalAudioDomains.any { inDomain(url.host, it) })

        private fun inDomain(host: String, domain: String) = host == domain || host.endsWith(".$domain")

        private fun String.toHttpHost() = "https://$this/".toHttpUrlOrNull()?.host
    }

    enum class Failure(val code: String) {
        INVALID_VIDEO_ID("invalid_video_id"),
        AUTHORIZATION_REQUIRED("upstream_authorization_required"),
        PLAYBACK_UNAVAILABLE("upstream_playback_unavailable"),
        INVALID_PLAYER_RESPONSE("invalid_player_response"),
        VIDEO_ID_MISMATCH("video_identity_mismatch"),
        NO_AAC_FORMAT("no_direct_aac_format"),
        MISSING_DIRECT_URL("missing_direct_audio_url"),
        SIGNATURE_REQUIRED("unsupported_signature_processing"),
        THROTTLING_REQUIRED("unsupported_throttling_processing"),
        RESTRICTED_RESOURCE("restricted_audio_resource"),
        INVALID_RESOURCE("invalid_audio_resource"),
        EXPIRED_RESOURCE("upstream_url_expired"),
        INVALID_RANGE("invalid_range_response"),
        HTTP_FAILURE("upstream_http_failure"),
        NETWORK_FAILURE("network_failure"),
        TIMEOUT("native_extraction_timeout")
    }

    class ExtractionException(val failure: Failure, val httpStatus: Int? = null) : IOException(failure.code)

    // Share the pool, but use only explicit playback-information credentials. A CDN probe uses none.
    private val transport = HttpsAudioExtractor(access.endpoint, client.newBuilder().apply {
        interceptors().clear()
        networkInterceptors().clear()
    }.cookieJar(CookieJar.NO_COOKIES)
        .authenticator(Authenticator.NONE)
        .proxyAuthenticator(Authenticator.NONE)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .cache(null)
        .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .build(), requestStarted)

    init { require(timeoutMs in 1..10_000) }

    fun asNativeResolver(event: (String, String) -> Unit = { _, _ -> }): NativeAudioResolver =
        NativeAudioResolver(access.endpoint, ::resolve, timeoutMs, event, access::permits)

    suspend fun resolve(videoId: String, preferredFormatId: String?): NativeAudioResolver.ResolvedAudio =
        withTimeoutOrNull(timeoutMs) {
            val startedAt = nowMs()
            val json = try {
                transport.readJson(playbackRequest(videoId))
            } catch (error: ExtractionException) {
                throw error
            } catch (error: AudioHttpException) {
                throw httpFailure(error)
            } catch (_: java.io.InterruptedIOException) {
                throw ExtractionException(Failure.TIMEOUT)
            } catch (error: IOException) {
                throw ExtractionException(if (error.message in setOf("metadata_missing", "metadata_too_large", "invalid_metadata"))
                    Failure.INVALID_PLAYER_RESPONSE else Failure.NETWORK_FAILURE)
            }
            val audio = select(json, videoId, preferredFormatId, startedAt)
            if (audio.expiresAtMs <= nowMs()) throw ExtractionException(Failure.EXPIRED_RESOURCE)
            try {
                transport.verifyRange(audio.resource)
            } catch (error: AudioHttpException) {
                throw httpFailure(error)
            } catch (_: java.io.InterruptedIOException) {
                throw ExtractionException(Failure.TIMEOUT)
            } catch (error: IOException) {
                throw ExtractionException(if (error.message == "invalid_range_response") Failure.INVALID_RANGE
                    else Failure.NETWORK_FAILURE)
            }
            if (audio.expiresAtMs <= nowMs()) throw ExtractionException(Failure.EXPIRED_RESOURCE)
            audio
        } ?: throw ExtractionException(Failure.TIMEOUT)

    internal fun playbackRequest(videoId: String): Request {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) throw ExtractionException(Failure.INVALID_VIDEO_ID)
        val body = buildJsonObject {
            put("video_id", videoId)
            put("context", access.context)
            access.signatureTimestamp?.let { timestamp ->
                putJsonObject("playbackContext") {
                    putJsonObject("contentPlaybackContext") { put("signatureTimestamp", timestamp) }
                }
            }
        }.toString().toRequestBody("application/json".toMediaType())
        return Request.Builder().url(access.endpoint).headers(access.headers).post(body).build()
    }

    internal fun select(
        response: JsonObject, videoId: String, hint: String?, now: Long
    ): NativeAudioResolver.ResolvedAudio {
        when (response.objectAt("playabilityStatus")?.hybridText("status")) {
            "OK" -> Unit
            "LOGIN_REQUIRED", "AGE_CHECK_REQUIRED", "CONTENT_CHECK_REQUIRED" ->
                throw ExtractionException(Failure.AUTHORIZATION_REQUIRED)
            null -> throw ExtractionException(Failure.INVALID_PLAYER_RESPONSE)
            else -> throw ExtractionException(Failure.PLAYBACK_UNAVAILABLE)
        }
        val details = response.objectAt("videoDetails")
        if (details?.hybridText("videoId") != videoId) throw ExtractionException(Failure.VIDEO_ID_MISMATCH)
        if ((details["isLiveContent"] as? JsonPrimitive)?.booleanOrNull == true) {
            throw ExtractionException(Failure.PLAYBACK_UNAVAILABLE)
        }
        val streaming = response.objectAt("streamingData")
        val formats = streaming?.get("adaptiveFormats") as? JsonArray
            ?: throw ExtractionException(Failure.NO_AAC_FORMAT)
        val preferred = hint ?: "140"
        val candidates = formats.asSequence().filterIsInstance<JsonObject>()
            .filter { it.hybridText("mimeType")?.let(AAC_MIME::matches) == true &&
                "width" !in it && "height" !in it && "fps" !in it }
            .take(64).sortedByDescending { it.longAt("itag")?.toString() == preferred }
        var failure: ExtractionException? = null
        for (candidate in candidates) {
            try {
                return parseCandidate(candidate, streaming, details, videoId, now)
            } catch (error: ExtractionException) {
                if (failure == null) failure = error
            }
        }
        throw failure ?: ExtractionException(Failure.NO_AAC_FORMAT)
    }

    private fun parseCandidate(
        data: JsonObject, streaming: JsonObject, details: JsonObject, videoId: String, now: Long
    ): NativeAudioResolver.ResolvedAudio {
        if ("drmFamilies" in data || "licenseInfos" in data || "drmTrackType" in data ||
            data.hybridText("type") == "FORMAT_STREAM_TYPE_OTF") throw ExtractionException(Failure.RESTRICTED_RESOURCE)
        if ("signatureCipher" in data || "cipher" in data) throw ExtractionException(Failure.SIGNATURE_REQUIRED)
        val rawUrl = data.hybridText("url") ?: throw ExtractionException(Failure.MISSING_DIRECT_URL)
        val url = rawUrl.toHttpUrlOrNull()?.takeIf(access::permits)
            ?: throw ExtractionException(Failure.INVALID_RESOURCE)
        if ("n" in url.queryParameterNames) throw ExtractionException(Failure.THROTTLING_REQUIRED)
        val length = data.longAt("contentLength")?.takeIf { it in 1..64L * 1024 * 1024 }
            ?: throw ExtractionException(Failure.INVALID_RESOURCE)
        val itag = data.longAt("itag")?.takeIf { it in 1..Int.MAX_VALUE }
            ?: throw ExtractionException(Failure.INVALID_RESOURCE)
        val expiresAt = expiration(url, streaming, now)
        val codec = AAC_MIME.matchEntire(checkNotNull(data.hybridText("mimeType")))!!.groupValues[1].lowercase(Locale.ROOT)
        fun range(key: String): LongRange? {
            if (key !in data) return null
            val range = data.objectAt(key)
            val start = range?.longAt("start")
            val end = range?.longAt("end")
            if (start == null || end == null || start !in 0..end || end >= length) {
                throw ExtractionException(Failure.INVALID_RESOURCE)
            }
            return start..end
        }
        val duration = data.longAt("approxDurationMs")?.takeIf { it > 0 }
            ?: secondsToMs(details.longAt("lengthSeconds"))
        return NativeAudioResolver.ResolvedAudio(
            videoId, itag.toString(), "m4a", "aac",
            HybridRepresentation(UUID.randomUUID().toString(), "audio/mp4", length, url, null),
            expiresAt, duration, data.longAt("bitrate")?.takeIf { it > 0 }, range("initRange"), range("indexRange"),
            NativeAudioResolver.AudioCharacteristics(codec,
                data.longAt("audioSampleRate")?.takeIf { it > 0 }, data.longAt("audioChannels")?.takeIf { it > 0 })
        )
    }

    private fun expiration(url: HttpUrl, streaming: JsonObject, now: Long): Long {
        val signed = if ("expire" in url.queryParameterNames) {
            secondsToMs(url.queryParameter("expire")?.toLongOrNull())
                ?: throw ExtractionException(Failure.INVALID_RESOURCE)
        } else null
        val relative = if ("expiresInSeconds" in streaming) {
            secondsToMs(streaming.longAt("expiresInSeconds"))?.takeIf { now <= Long.MAX_VALUE - it }
                ?.let { now + it } ?: throw ExtractionException(Failure.INVALID_RESOURCE)
        } else null
        val expiry = minOf(signed ?: Long.MAX_VALUE, relative ?: Long.MAX_VALUE)
        if (expiry == Long.MAX_VALUE) throw ExtractionException(Failure.INVALID_RESOURCE)
        if (expiry <= now) throw ExtractionException(Failure.EXPIRED_RESOURCE)
        return expiry
    }

    private fun secondsToMs(value: Long?) = value?.takeIf { it in 1..Long.MAX_VALUE / 1_000 }?.times(1_000)

    private fun httpFailure(error: AudioHttpException) =
        ExtractionException(if (error.status in listOf(401, 403)) Failure.AUTHORIZATION_REQUIRED
            else Failure.HTTP_FAILURE, error.status)

    private companion object {
        val AAC_MIME = Regex("""audio/mp4\s*;\s*codecs\s*=\s*"(mp4a\.40\.(?:2|5|29))"\s*""", RegexOption.IGNORE_CASE)
    }
}

private fun JsonObject.objectAt(key: String) = this[key] as? JsonObject
private fun JsonObject.longAt(key: String) = (this[key] as? JsonPrimitive)?.longOrNull
