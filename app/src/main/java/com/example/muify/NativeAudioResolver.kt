package com.example.muify

import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.HttpUrl

internal const val NATIVE_STARTUP_BUFFER_MS = 10_000L
internal const val UPSTREAM_PREVIEW_TARGET_MS = 30_000L
internal const val MAX_UPSTREAM_EXTENSION_MS = 60_000L

/** Coordinates the configured authorized audio source with Muify's existing preparation. */
internal class NativeAudioResolver(
    private val origin: HttpUrl,
    private val lookup: suspend (videoId: String, preferredFormatId: String?) -> ResolvedAudio?,
    private val deadlineMs: Long = 2_000,
    private val event: (String, String) -> Unit = { _, _ -> },
    private val permittedAudioUrl: (HttpUrl) -> Boolean = { it.host == origin.host && it.port == origin.port }
) {
    data class AudioCharacteristics(val codecIdentifier: String?, val sampleRateHz: Long?, val channels: Long?)

    data class ResolvedAudio(
        val videoId: String,
        val formatId: String,
        val container: String,
        val codec: String,
        val resource: HybridRepresentation,
        val expiresAtMs: Long,
        val durationMs: Long? = null,
        val bitrate: Long? = null,
        val initializationRange: LongRange? = null,
        val indexRange: LongRange? = null,
        val characteristics: AudioCharacteristics? = null
    ) {
        /** Bind only the canonical identity. HybridBytes still verifies all contributing blocks. */
        fun canonicalResource(canonical: ResolvedAudio): HybridRepresentation {
            if (videoId != canonical.videoId || formatId != canonical.formatId ||
                container != canonical.container || codec != canonical.codec ||
                resource.mimeType != canonical.resource.mimeType || resource.length != canonical.resource.length ||
                !compatible(characteristics, canonical.characteristics)
            ) throw IOException("native_representation_mismatch")
            return canonical.resource
        }

        private fun compatible(a: AudioCharacteristics?, b: AudioCharacteristics?): Boolean =
            listOf(a?.codecIdentifier to b?.codecIdentifier, a?.sampleRateHz to b?.sampleRateHz,
                a?.channels to b?.channels).all { (left, right) -> left == null || right == null || left == right }
    }

    internal sealed interface Selection<out T> {
        data class Native(val audio: ResolvedAudio) : Selection<Nothing>
        data class Server<T>(val value: T) : Selection<T>
    }

    suspend fun <T> race(
        videoId: String,
        response: JsonObject,
        nowMs: () -> Long,
        server: suspend () -> T
    ): Selection<T> = coroutineScope {
        val grant = response["nativeExtraction"] as? JsonObject
        val expiry = grant?.hybridText("expiresAt")?.let(::parseNativeExpiry)
        val reason = when {
            response.hybridText("videoId") != videoId -> "authorization_video_mismatch"
            response.hybridText("state") == "ready" -> "permanent_ready"
            response.hybridText("sessionId").isNullOrBlank() -> "authorization_session_missing"
            grant == null -> "native_grant_missing"
            (grant["allowed"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull != true ->
                grant.hybridText("reason")?.takeIf { it in DENIAL_REASONS } ?: "native_grant_denied"
            response.hybridText("state") != "preparing" -> "server_source_already_resolved"
            expiry == null || expiry <= nowMs() -> "native_grant_expired_or_invalid"
            grant.hybridText("preferredContainer") != "m4a" ||
                grant.hybridText("preferredCodec") != "aac" -> "native_grant_not_aac"
            else -> null
        }
        if (reason != null) {
            event("NATIVE_RESOLVER_FALLBACK", "reason=$reason")
            return@coroutineScope Selection.Server(server())
        }
        val hint = grant?.hybridText("preferredFormatId")

        event("NATIVE_EXTRACTION_AUTHORIZED", "")
        val backend = async { server() }
        val native = async {
            val started = System.nanoTime()
            var completed = false
            event("NATIVE_EXTRACTION_STARTED", "")
            val result = withTimeoutOrNull(deadlineMs) {
                try {
                    val audio = lookup(videoId, hint)?.takeIf {
                        valid(it, videoId, nowMs())
                    }
                    completed = true
                    if (audio == null) event("NATIVE_EXTRACTION_FAILED", "reason=no_usable_candidate")
                    audio
                } catch (error: CancellationException) {
                    throw error
                } catch (error: IOException) {
                    completed = true
                    val reason = error.message?.takeIf { it.matches(Regex("[a-z0-9_]{1,64}")) } ?: "io_failure"
                    event("NATIVE_EXTRACTION_FAILED", "reason=$reason")
                    null
                }
            }
            val durationMs = (System.nanoTime() - started) / 1_000_000
            if (!completed) event("NATIVE_EXTRACTION_TIMEOUT", "durationMs=$durationMs")
            if (result != null) event("NATIVE_EXTRACTION_COMPLETED", "formatId=${result.formatId} durationMs=$durationMs")
            result
        }
        try {
            select {
                backend.onAwait { Selection.Server(it) }
                native.onAwait { audio ->
                    if (audio == null) Selection.Server(backend.await()) else Selection.Native(audio)
                }
            }
        } finally {
            native.cancel()
            backend.cancel()
        }
    }

    private fun valid(audio: ResolvedAudio, videoId: String, nowMs: Long): Boolean {
        val url = audio.resource.source ?: return false
        return audio.videoId == videoId && audio.formatId.isNotBlank() &&
            audio.container == "m4a" && audio.codec == "aac" && audio.resource.mimeType == "audio/mp4" &&
            audio.resource.length in 1..64L * 1024 * 1024 && audio.expiresAtMs > nowMs &&
            url.isHttps && origin.isHttps && permittedAudioUrl(url) &&
            url.username.isEmpty() && url.password.isEmpty()
    }
}

private val DENIAL_REASONS = setOf(
    "permanent_ready", "native_extraction_disabled", "client_not_opted_in", "unsupported_client",
    "hybrid_disabled", "byte_quota_policy", "playback_paused", "unsupported_representation",
    "session_not_opted_in", "hybrid_unavailable", "stream_lease_unavailable"
)

internal fun parseNativeExpiry(value: String): Long? =
    runCatching {
        val offset = value.replace(Regex("([+-][0-9]{2}):([0-9]{2})$"), "$1$2")
            .replace(Regex("Z$"), "+0000")
        val pattern = if ('.' in offset) "yyyy-MM-dd'T'HH:mm:ss.SSSZ" else "yyyy-MM-dd'T'HH:mm:ssZ"
        SimpleDateFormat(pattern, Locale.ROOT).apply { isLenient = false }.parse(offset)?.time
    }.getOrNull()
