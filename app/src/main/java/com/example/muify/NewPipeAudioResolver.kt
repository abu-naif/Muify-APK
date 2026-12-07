package com.example.muify

import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamType

/** Resolves candidate metadata, then verifies a direct source when playback is admitted. */
internal object NewPipeAudioResolver {
    private val client = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .authenticator(Authenticator.NONE).proxyAuthenticator(Authenticator.NONE)
        .followRedirects(false).followSslRedirects(false)
        .callTimeout(10, TimeUnit.SECONDS).build()
    private val playbackClient = client.newBuilder().callTimeout(0, TimeUnit.SECONDS).build()

    private val extractorLock = java.util.concurrent.locks.ReentrantLock()
    private val downloader = object : Downloader() {
        override fun execute(request: Request): Response {
            if (Thread.currentThread().isInterrupted) throw IOException("NewPipe lookup cancelled")
            val url = request.url().toHttpUrlOrNull() ?: throw IOException("Invalid NewPipe metadata endpoint")
            if (!url.isPublicHttps() || (url.host !in metadataApiHosts && metadataDomains.none { url.matchesDomain(it) })) {
                throw IOException("Unsupported NewPipe metadata host: ${url.host}")
            }
            val outgoing = okhttp3.Request.Builder().url(url)
            request.headers().forEach { (key, values) ->
                if (key.lowercase() !in privateRequestHeaders) {
                    values.forEach { outgoing.addHeader(key, it) }
                }
            }
            val method = request.httpMethod()
            outgoing.method(method, request.dataToSend()?.toRequestBody())
            val call = client.newCall(outgoing.build())
            val result = java.util.concurrent.CompletableFuture<Response>()
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    result.completeExceptionally(e)
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    try {
                        result.complete(response.use {
                            val body = it.body?.source()
                            if (body?.request(8_388_609L) == true) throw IOException("NewPipe metadata exceeded the size limit")
                            Response(it.code, it.message, it.headers.toMultimap(),
                                body?.readUtf8().orEmpty(), it.request.url.toString())
                        })
                    } catch (error: IOException) {
                        result.completeExceptionally(error)
                    }
                }
            })
            return try {
                result.get()
            } catch (error: InterruptedException) {
                call.cancel()
                Thread.currentThread().interrupt()
                throw java.io.InterruptedIOException("NewPipe lookup cancelled")
            } catch (error: java.util.concurrent.ExecutionException) {
                throw IOException("NewPipe metadata request failed at ${url.host}", error.cause)
            }
        }
    }

    suspend fun lookup(video: String, supportedFormats: Set<String>): List<NativeAudioResolver.ResolvedAudio> =
        runInterruptible(Dispatchers.IO) {
            extractorLock.lockInterruptibly()
            try {
                NewPipe.init(downloader)
                val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$video")
                extractor.fetchPage()
                if (extractor.streamType !in setOf(StreamType.VIDEO_STREAM, StreamType.AUDIO_STREAM)) {
                    throw IOException("Live or unsupported stream")
                }
                extractor.audioStreams.asSequence()
                    .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
                    .mapNotNull { stream ->
                        val (container, codec, mime) = when (stream.format) {
                            MediaFormat.M4A -> Triple("m4a", "aac", "audio/mp4")
                            MediaFormat.WEBMA_OPUS -> Triple("webm", "opus", "audio/webm")
                            else -> return@mapNotNull null
                        }
                        if ("$container/$codec" !in supportedFormats || stream.itag <= 0) return@mapNotNull null
                        val url = stream.content.toHttpUrlOrNull() ?: return@mapNotNull null
                        if (!url.isPublicHttps() || !url.matchesDomain("googlevideo.com")) {
                            return@mapNotNull null
                        }
                        val size = (stream.itagItem?.contentLength?.takeIf { it > 0 }
                            ?: url.queryParameter("clen")?.toLongOrNull())
                            ?.takeIf { it in 1..64L * 1024 * 1024 } ?: return@mapNotNull null
                        val expiry = url.queryParameter("expire")?.toLongOrNull()?.takeIf { it in 1..Long.MAX_VALUE / 1000 }
                            ?.times(1000)?.takeIf { it > System.currentTimeMillis() } ?: return@mapNotNull null
                        NativeAudioResolver.ResolvedAudio(video, stream.itag.toString(), container, codec,
                            HybridRepresentation(UUID.randomUUID().toString(), mime, size, url, null), expiry)
                    }.toList()
            } finally {
                extractorLock.unlock()
            }
        }
    suspend fun verify(candidates: List<NativeAudioResolver.ResolvedAudio>): NativeAudioResolver.ResolvedAudio? {
        for (audio in candidates.sortedByDescending { it.formatId == "140" }.take(3)) {
            if (audio.expiresAtMs <= System.currentTimeMillis()) continue
            val url = checkNotNull(audio.resource.source)
            try {
                HttpsAudioExtractor(url, client).verifyRange(audio.resource)
                if (audio.expiresAtMs > System.currentTimeMillis()) return audio
            } catch (_: IOException) {
                // Try another approved progressive representation.
            }
        }
        return null
    }

    @UnstableApi
    fun source(audio: NativeAudioResolver.ResolvedAudio, log: (String) -> Unit): DataSource.Factory {
        val first = AtomicBoolean(true)
        return DataSource.Factory {
            StandaloneAudioSource(playbackClient, audio) { host ->
                if (first.compareAndSet(true, false)) log("NewPipe: audio bytes arrived from $host.")
            }
        }
    }

    fun failureDetail(error: Exception): String {
        val category = when (error) {
            is ContentNotAvailableException -> "Content unavailable"
            is ExtractionException -> "Stream lookup error"
            is IOException -> "Audio or network error"
            else -> error.javaClass.simpleName
        }
        val details = generateSequence<Throwable>(error) { it.cause }.take(3).mapIndexedNotNull { index, cause ->
            val message = cause.message.orEmpty().lineSequence().firstOrNull()?.trim().orEmpty()
            val safeMessage = message.take(180).takeIf { it.isNotEmpty() && !privateDetail.containsMatchIn(message) }
            if (index == 0) safeMessage else listOfNotNull(cause.javaClass.simpleName, safeMessage).joinToString(": ")
        }.toList()
        return if (details.isEmpty()) category else "$category: ${details.joinToString(" · ")}"
    }

    private val privateDetail = Regex("""(?i)://|[?&]|[{}]|\b(?:cookie|authorization|bearer|token|signature|password|api.?key)\b""")
    private val privateRequestHeaders = setOf("cookie", "authorization", "proxy-authorization", "host")
    private val metadataApiHosts = setOf("youtu.be", "youtubei.googleapis.com", "jnn-pa.googleapis.com")
    private val metadataDomains = setOf("youtube.com", "youtube-nocookie.com", "googlevideo.com", "ytimg.com")

    private fun HttpUrl.isPublicHttps(): Boolean =
        isHttps && port == 443 && username.isEmpty() && password.isEmpty() && fragment == null

    private fun HttpUrl.matchesDomain(domain: String): Boolean = host == domain || host.endsWith(".$domain")
}
