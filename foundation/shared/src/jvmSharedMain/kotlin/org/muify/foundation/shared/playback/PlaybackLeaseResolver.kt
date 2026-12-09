package org.muify.foundation.shared.playback

import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink

/** The verified original-audio path using a client bound to one account's credentials. */
internal class PlaybackLeaseResolver(
    private val origin: HttpUrl,
    authenticatedClient: OkHttpClient,
    private val account: String,
    private val clientName: String,
    formats: Set<String>,
    private val onReleaseFailure: (IOException) -> Unit,
    private val requestTimeoutMillis: Long = 10_000,
    private val prepareTimeoutMillis: Long = 90_000,
    private val heartbeatMillis: Long = 30_000,
) {
    private val formats = formats.toSet()
    private val client = authenticatedClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
    private val blocks = HttpEncodedBlocks(client, requestTimeoutMillis)

    init {
        require(origin.isHttps || origin.host == "127.0.0.1" || origin.host == "::1")
        require(origin.username.isEmpty() && origin.password.isEmpty())
        require(account.isNotEmpty() && clientName.isNotEmpty() && this.formats.isNotEmpty())
        require(requestTimeoutMillis > 0 && prepareTimeoutMillis > 0 && heartbeatMillis > 0)
    }

    suspend fun prepare(track: PlaybackCoordinator.Track): PlaybackCoordinator.Prepared {
        require(track.account == account && VIDEO_ID.matches(track.id))
        val payload = buildJsonObject {
            put("requestId", UUID.randomUUID().toString())
            put("client", clientName)
            put("hybridVersion", 1)
            put("supportedRepresentations", JsonArray(formats.map(::JsonPrimitive)))
        }
        var session: String? = null
        var stream: VerifiedEncodedStream? = null
        try {
            return withTimeoutOrNull(prepareTimeoutMillis) {
                // Let the one bounded POST return its session ID even if selection is superseded.
                // Keeping this ownership step together permits release after a late successful mutation.
                var status = withContext(NonCancellable) {
                    request("POST", "/api/playback/prepare/${track.id}", payload).also {
                        session = it.text("sessionId")?.let(::checkedId)
                    }
                }
                currentCoroutineContext().ensureActive()
                val id = session ?: throw IOException("Playback response has no session")
                var interval = 500L
                while (true) {
                    if (status.text("videoId") != track.id ||
                        status.text("sessionId")?.let { it != id } == true ||
                        status.text("trackId").isNullOrEmpty()
                    ) throw IOException("Invalid playback session status")

                    val original = status["original"] as? JsonObject
                    if (original?.text("status") == "ready") {
                        stream = openOriginal(id, status, original)
                        break
                    }
                    if (status.text("state") in setOf("failed", "fallback", "ready") ||
                        original?.text("status") == "failed"
                    ) throw IOException("Verified original audio is unavailable")

                    delay(interval)
                    interval = (interval + 250).coerceAtMost(2_500)
                    status = request("GET", sessionPath(id))
                }
                PlaybackCoordinator.Prepared(
                    input = checkNotNull(stream),
                    maintainLease = { maintain(id) },
                    releaseLease = { release(id) },
                )
            } ?: throw IOException("Playback preparation timed out")
        } catch (failure: Throwable) {
            try {
                stream?.close()
            } finally {
                session?.let { id ->
                    withContext(NonCancellable) {
                        try {
                            release(id)
                        } catch (error: IOException) {
                            onReleaseFailure(error)
                        }
                    }
                }
            }
            throw failure
        }
    }

    private suspend fun openOriginal(id: String, status: JsonObject, original: JsonObject): VerifiedEncodedStream {
        val representation = status["representation"] as? JsonObject ?: throw IOException("Missing representation")
        val representationId = checkedId(representation.text("id"))
        val format = "${representation.text("container")}/${representation.text("codec")}"
        val mime = when (format) {
            "m4a/aac" -> "audio/mp4"
            "webm/opus" -> "audio/webm"
            else -> throw IOException("Unsupported original format")
        }
        val length = representation.number("contentLength")
        if (format !in formats || mime != representation.text("mimeType") ||
            length !in 1..MAX_REPRESENTATION_BYTES || representation.number("blockSize") != ENCODED_BLOCK_SIZE.toLong()
        ) throw IOException("Invalid original representation")
        val manifestPath = "${sessionPath(id)}/manifest"
        val streamPath = "/api/stream/original/$id/$representationId"
        if (original.text("manifestUrl") != manifestPath || original.text("streamUrl") != streamPath) {
            throw IOException("Unexpected original audio endpoint")
        }

        val manifest = request("GET", manifestPath)
        val digest = manifest.text("fileSha256").orEmpty()
        val etag = "\"sha256-$digest\""
        val hashes = manifest["blockHashes"] as? JsonArray
        if (!DIGEST.matches(digest) || original.text("etag") != etag ||
            manifest.text("representationId") != representationId || manifest.text("hashAlgorithm") != "SHA-256" ||
            manifest.number("contentLength") != length || manifest.number("blockSize") != ENCODED_BLOCK_SIZE.toLong() ||
            hashes == null || hashes.size.toLong() != (length - 1) / ENCODED_BLOCK_SIZE + 1
        ) throw IOException("Invalid original manifest")
        val parsed = EncodedManifest(length, mime, hashes.map { hash ->
            val hex = (hash as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            if (!DIGEST.matches(hex)) throw IOException("Invalid manifest block digest")
            ByteArray(32) { index -> ((hex[index * 2].digitToInt(16) shl 4) or hex[index * 2 + 1].digitToInt(16)).toByte() }
        })
        return VerifiedEncodedStream.open(parsed, blocks, mapOf(url(streamPath) to etag), 0L)
    }

    private suspend fun maintain(id: String) {
        while (true) {
            delay(heartbeatMillis)
            try {
                request("POST", "${sessionPath(id)}/heartbeat", expectJson = false)
            } catch (failure: HttpFailure) {
                if (failure.status in setOf(401, 403, 404, 410)) throw failure
            } catch (_: IOException) {
                // The original client retries renewal at the next interval after transport failures.
            }
        }
    }

    private suspend fun release(id: String) {
        request("DELETE", sessionPath(id), expectJson = false)
    }

    private suspend fun request(method: String, path: String, json: JsonObject? = null, expectJson: Boolean = true): JsonObject =
        withTimeoutOrNull(requestTimeoutMillis) {
            suspendCancellableCoroutine { continuation ->
                val body = if (method == "GET") null else OneShotBody(json?.toString()?.toRequestBody(JSON))
                val call = client.newCall(Request.Builder().url(url(path))
                    .header("Cache-Control", "no-cache, no-store").method(method, body).build())
                call.timeout().timeout(requestTimeoutMillis, TimeUnit.MILLISECONDS)
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) =
                        continuation.resumeWithException(IOException("Playback control request failed"))

                    override fun onResponse(call: Call, response: Response) {
                        continuation.resumeWith(runCatching {
                            response.use {
                                if (!it.isSuccessful) throw HttpFailure(it.code)
                                if (expectJson) parse(it) else EMPTY
                            }
                        })
                    }
                })
            }
        } ?: throw IOException("Playback control request timed out")

    private fun parse(response: Response): JsonObject {
        val source = response.body.source()
        if (source.request(MAX_JSON_BYTES + 1)) throw IOException("Playback response exceeds size limit")
        return try {
            Json.parseToJsonElement(source.readUtf8()) as? JsonObject
                ?: throw IOException("Playback response must be an object")
        } catch (_: SerializationException) {
            throw IOException("Invalid playback JSON")
        }
    }

    private fun url(path: String): HttpUrl =
        origin.newBuilder().encodedPath(path).query(null).fragment(null).build()

    private fun sessionPath(id: String) = "/api/playback/sessions/$id"

    private fun checkedId(value: String?): String =
        value?.takeIf { ID.matches(it) } ?: throw IOException("Invalid playback identifier")

    private fun JsonObject.text(key: String): String? =
        (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.number(key: String): Long =
        (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull ?: -1

    private class HttpFailure(val status: Int) : IOException("Playback endpoint returned HTTP $status")

    private class OneShotBody(private val body: RequestBody?) : RequestBody() {
        override fun contentType() = body?.contentType()
        override fun contentLength() = body?.contentLength() ?: 0L
        override fun isOneShot() = true
        override fun writeTo(sink: BufferedSink) {
            body?.writeTo(sink)
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val EMPTY = JsonObject(emptyMap())
        val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
        val ID = Regex("[A-Za-z0-9_-]{1,128}")
        val DIGEST = Regex("[0-9a-f]{64}")
        const val MAX_JSON_BYTES = 128L * 1024
        const val MAX_REPRESENTATION_BYTES = 64L * 1024 * 1024
    }
}
