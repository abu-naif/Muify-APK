package com.example.muify

import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A configured, authorized metadata endpoint accepts GET with videoId and returns
 * a videoId and audio-only representations for that video. Audio URLs use the same origin.
 */
internal class HttpsAudioExtractor(
    private val endpoint: HttpUrl, private val client: OkHttpClient, private val requestStarted: () -> Unit = {}
) {
    suspend fun resolve(videoId: String, preferred: String?): NativeAudioResolver.ResolvedAudio {
        val url = endpoint.newBuilder().addQueryParameter("videoId", videoId).build()
        val response = readJson(Request.Builder().url(url).build())
        val audio = parse(response, videoId, preferred, System.currentTimeMillis())
        verifyRange(audio.resource)
        return audio
    }

    suspend fun readJson(request: Request): JsonObject = request(request) { response ->
        val body = response.body ?: throw IOException("metadata_missing")
        val source = body.source()
        if (source.request(128 * 1024 + 1L)) throw IOException("metadata_too_large")
        val json = runCatching { Json.parseToJsonElement(source.readUtf8()) as? JsonObject }.getOrNull()
        json ?: throw IOException("invalid_metadata")
    }

    suspend fun verifyRange(resource: HybridRepresentation) {
        val range = Request.Builder().url(checkNotNull(resource.source))
            .header("Range", "bytes=0-0").header("Accept-Encoding", "identity").build()
        request(range) {
            try {
                it.validateHybridRange(0, 0, resource, null)
                val source = it.body?.source() ?: throw IOException()
                source.readByte()
                if (!source.exhausted()) throw IOException()
            } catch (timeout: java.io.InterruptedIOException) {
                throw timeout
            } catch (_: IOException) {
                throw IOException("invalid_range_response")
            }
        }
    }

    internal fun parse(
        response: JsonObject, videoId: String, preferred: String?, now: Long
    ): NativeAudioResolver.ResolvedAudio {
        if (response.hybridText("videoId") != videoId) throw IOException("video_identity_mismatch")
        val formats = response["audio"] as? JsonArray ?: throw IOException("audio_unavailable")
        val candidates = formats.asSequence().filterIsInstance<JsonObject>()
            .filter { it.hybridText("container") == "m4a" && it.hybridText("codec") == "aac" &&
                it.hybridText("mimeType") == "audio/mp4" }.take(32).toList()
        val ordered = candidates.sortedByDescending { it.hybridText("formatId") == preferred }
        for (format in ordered) {
            val source = format.hybridText("url")?.toHttpUrlOrNull() ?: continue
            if (!source.isHttps || source.host != endpoint.host || source.port != endpoint.port ||
                source.username.isNotEmpty() || source.password.isNotEmpty()) continue
            val length = format.number("contentLength") ?: continue
            val expiry = format.number("expiresAtMs") ?: continue
            val id = format.hybridText("formatId")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,32}")) } ?: continue
            if (length !in 1..64L * 1024 * 1024 || expiry <= now || format.containsKey("headers")) continue
            fun range(key: String): LongRange? {
                val value = format[key] as? JsonObject ?: return null
                val start = value.number("start") ?: return null
                val end = value.number("end") ?: return null
                return (start..end).takeIf { start in 0..end && end < length }
            }
            val initialization = range("initializationRange")
            val index = range("indexRange")
            if ((format.containsKey("initializationRange") && initialization == null) ||
                (format.containsKey("indexRange") && index == null)) continue
            return NativeAudioResolver.ResolvedAudio(videoId, id, "m4a", "aac",
                HybridRepresentation(UUID.randomUUID().toString(), "audio/mp4", length, source, null),
                expiry, format.number("durationMs"), format.number("bitrate"), initialization, index,
                (format["audioCharacteristics"] as? JsonObject)?.let(::nativeAudioCharacteristics))
        }
        throw IOException("no_usable_direct_aac")
    }

    private suspend fun <T> request(request: Request, parse: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            requestStarted()
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(
                        if (e is java.io.InterruptedIOException) AudioTransportTimeout() else IOException("network_failure"))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use {
                            if (!it.isSuccessful) throw AudioHttpException(it.code)
                            parse(it)
                        }
                        if (continuation.isActive) continuation.resume(result)
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
        }

    companion object {
        fun configured(value: String): HttpUrl? = value.toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
        }
    }
}

internal class AudioHttpException(val status: Int) : IOException("http_$status")
internal class AudioTransportTimeout : java.io.InterruptedIOException("network_timeout")

private fun JsonObject.number(key: String): Long? = (get(key) as? JsonPrimitive)?.longOrNull
internal fun nativeAudioCharacteristics(value: JsonObject) = NativeAudioResolver.AudioCharacteristics(
    value.hybridText("codecIdentifier"), value.number("sampleRateHz"), value.number("channels"))
