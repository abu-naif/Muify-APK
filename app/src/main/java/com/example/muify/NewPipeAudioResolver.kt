package com.example.muify

import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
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
    internal const val NEWPIPE_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
    private const val MAX_SAFE_REDIRECTS = 3
    private const val CACHE_MIN_TTL_MS = 60_000L
    private const val MAX_CACHED_VIDEOS = 24
    internal const val STANDALONE_CHUNK_BYTES = 512L * 1024L

    private val client = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .authenticator(Authenticator.NONE).proxyAuthenticator(Authenticator.NONE)
        .followRedirects(false).followSslRedirects(false)
        .callTimeout(10, TimeUnit.SECONDS).build()
    private val playbackClient = client.newBuilder().callTimeout(0, TimeUnit.SECONDS).build()

    private val extractorLock = java.util.concurrent.locks.ReentrantLock()
    private val initialized = AtomicBoolean(false)
    private val resolvedCache = ConcurrentHashMap<String, NativeAudioResolver.ResolvedAudio>()

    private val downloader = object : Downloader() {
        override fun execute(request: Request): Response {
            if (Thread.currentThread().isInterrupted) throw IOException("NewPipe lookup cancelled")
            var url = request.url().toHttpUrlOrNull() ?: throw IOException("Invalid NewPipe metadata endpoint")
            if (!isAllowedMetadataUrl(url)) {
                throw IOException("Unsupported NewPipe metadata host: ${url.host}")
            }
            val method = request.httpMethod()
            val bodyBytes = request.dataToSend()
            var hops = 0
            while (true) {
                val outgoing = okhttp3.Request.Builder().url(url)
                var hasUserAgent = false
                request.headers().forEach { (key, values) ->
                    val lower = key.lowercase()
                    if (lower !in privateRequestHeaders) {
                        if (lower == "user-agent") hasUserAgent = true
                        values.forEach { outgoing.addHeader(key, it) }
                    }
                }
                if (!hasUserAgent) outgoing.header("User-Agent", NEWPIPE_USER_AGENT)
                outgoing.method(method, bodyBytes?.toRequestBody())
                val rawResponse = executeInterruptible(client, outgoing.build(), "NewPipe metadata request failed at ${url.host}")
                val redirectLocation = if (method in setOf("GET", "HEAD") && rawResponse.code in redirectCodes) {
                    rawResponse.header("Location")
                } else null
                if (redirectLocation != null && hops < MAX_SAFE_REDIRECTS) {
                    val next = url.resolve(redirectLocation)
                    rawResponse.close()
                    if (next == null || !isAllowedMetadataUrl(next)) {
                        throw IOException("Unsupported NewPipe redirect host: ${next?.host ?: "invalid"}")
                    }
                    url = next
                    hops++
                    continue
                }
                return rawResponse.use {
                    val body = it.body?.source()
                    if (body?.request(8_388_609L) == true) throw IOException("NewPipe metadata exceeded the size limit")
                    Response(it.code, it.message, it.headers.toMultimap(),
                        body?.readUtf8().orEmpty(), it.request.url.toString())
                }
            }
        }
    }

    fun warmUp() {
        if (initialized.get()) return
        extractorLock.lock()
        try {
            if (initialized.compareAndSet(false, true)) {
                NewPipe.init(downloader)
            }
        } finally {
            extractorLock.unlock()
        }
    }

    fun cached(video: String, supportedFormats: Set<String>): NativeAudioResolver.ResolvedAudio? {
        val entry = resolvedCache[video] ?: return null
        val now = System.currentTimeMillis()
        if (entry.expiresAtMs <= now + CACHE_MIN_TTL_MS || "${entry.container}/${entry.codec}" !in supportedFormats) {
            resolvedCache.remove(video, entry)
            return null
        }
        return entry
    }

    fun remember(video: String, audio: NativeAudioResolver.ResolvedAudio) {
        val now = System.currentTimeMillis()
        if (resolvedCache.size >= MAX_CACHED_VIDEOS) {
            resolvedCache.entries.removeIf { it.value.expiresAtMs <= now + CACHE_MIN_TTL_MS }
            if (resolvedCache.size >= MAX_CACHED_VIDEOS) {
                resolvedCache.keys.firstOrNull()?.let(resolvedCache::remove)
            }
        }
        resolvedCache[video] = audio
    }

    fun invalidate(video: String) {
        if (video.isNotBlank()) resolvedCache.remove(video)
    }

    suspend fun preResolve(video: String, supportedFormats: Set<String>) {
        if (video.length != 11 || supportedFormats.isEmpty()) return
        if (cached(video, supportedFormats) != null) return
        val candidates = lookup(video, supportedFormats)
        if (candidates.isEmpty()) return
        val verified = verify(candidates)
        if (verified != null) remember(video, verified)
    }

    suspend fun lookup(video: String, supportedFormats: Set<String>): List<NativeAudioResolver.ResolvedAudio> =
        runInterruptible(Dispatchers.IO) {
            extractorLock.lockInterruptibly()
            try {
                if (initialized.compareAndSet(false, true)) {
                    NewPipe.init(downloader)
                }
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
                        if (!isAllowedAudioUrl(url)) {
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

    suspend fun verify(
        candidates: List<NativeAudioResolver.ResolvedAudio>,
        log: (String) -> Unit = {}
    ): NativeAudioResolver.ResolvedAudio? {
        val ranked = candidates.sortedWith(
            compareByDescending<NativeAudioResolver.ResolvedAudio> { it.formatId == "140" }
                .thenByDescending { it.container == "m4a" && it.codec == "aac" }
                .thenByDescending { it.resource.length }
        ).take(3)
        if (ranked.isEmpty()) return null
        return coroutineScope {
            val results = Channel<NativeAudioResolver.ResolvedAudio?>(ranked.size)
            val jobs = ranked.map { audio ->
                launch(Dispatchers.IO) {
                    var winner: NativeAudioResolver.ResolvedAudio? = null
                    try {
                        winner = verifyCandidate(audio)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        log("NewPipe probe itag ${audio.formatId} failed (${probeFailureCode(error)}).")
                    } finally {
                        results.trySend(winner)
                    }
                }
            }
            try {
                repeat(jobs.size) {
                    val found = results.receive()
                    if (found != null) {
                        remember(found.videoId, found)
                        return@coroutineScope found
                    }
                }
                null
            } finally {
                jobs.forEach { it.cancel() }
            }
        }
    }

    private suspend fun verifyCandidate(audio: NativeAudioResolver.ResolvedAudio): NativeAudioResolver.ResolvedAudio {
        if (audio.expiresAtMs <= System.currentTimeMillis()) throw IOException("url_expired")
        var currentUrl = checkNotNull(audio.resource.source)
        var hops = 0
        while (true) {
            val request = okhttp3.Request.Builder().url(currentUrl)
                .header("Range", "bytes=0-0")
                .header("Accept-Encoding", "identity")
                .header("User-Agent", NEWPIPE_USER_AGENT)
                .build()
            val response = awaitCall(client, request)
            if (response.code in redirectCodes) {
                val location = response.header("Location")
                response.close()
                if (location == null || hops >= MAX_SAFE_REDIRECTS) {
                    throw AudioHttpException(response.code)
                }
                val next = currentUrl.resolve(location)
                if (next == null || !isAllowedAudioUrl(next)) {
                    throw IOException("redirect_host_rejected")
                }
                currentUrl = next
                hops++
                continue
            }
            response.use {
                if (!it.isSuccessful) throw AudioHttpException(it.code)
                try {
                    it.validateHybridRange(0, 0, audio.resource, null)
                    val source = it.body?.source() ?: throw IOException("empty_body")
                    source.readByte()
                    if (!source.exhausted()) throw IOException("extra_bytes")
                } catch (timeout: InterruptedIOException) {
                    throw timeout
                } catch (_: IOException) {
                    throw IOException("invalid_range_response")
                }
            }
            if (audio.expiresAtMs <= System.currentTimeMillis()) throw IOException("url_expired")
            return if (currentUrl == audio.resource.source) audio
            else audio.copy(resource = audio.resource.copy(source = currentUrl))
        }
    }

    internal fun executeAudioRange(
        httpClient: OkHttpClient,
        initialUrl: HttpUrl,
        start: Long,
        end: Long,
        userAgent: String?
    ): Pair<okhttp3.Response, HttpUrl> {
        var currentUrl = initialUrl
        var hops = 0
        while (true) {
            val builder = okhttp3.Request.Builder().url(currentUrl)
                .header("Range", "bytes=$start-$end")
                .header("Accept-Encoding", "identity")
            if (!userAgent.isNullOrBlank()) builder.header("User-Agent", userAgent)
            val response = httpClient.newCall(builder.build()).execute()
            if (response.code in redirectCodes) {
                val location = response.header("Location")
                response.close()
                if (location == null || hops >= MAX_SAFE_REDIRECTS) {
                    throw IOException("Audio redirect limit or missing location (HTTP ${response.code})")
                }
                val next = currentUrl.resolve(location)
                if (next == null || !isAllowedAudioUrl(next)) {
                    throw IOException("Audio redirect host rejected")
                }
                currentUrl = next
                hops++
                continue
            }
            return response to currentUrl
        }
    }

    @UnstableApi
    fun source(audio: NativeAudioResolver.ResolvedAudio, log: (String) -> Unit): DataSource.Factory {
        val first = AtomicBoolean(true)
        return DataSource.Factory {
            StandaloneAudioSource(
                client = playbackClient,
                audio = audio,
                userAgent = NEWPIPE_USER_AGENT,
                chunkSizeBytes = STANDALONE_CHUNK_BYTES,
                allowSafeGoogleVideoRedirects = true
            ) { host ->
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

    private fun probeFailureCode(error: IOException): String = when (error) {
        is AudioHttpException -> "HTTP ${error.status}"
        is AudioTransportTimeout, is InterruptedIOException -> "timeout"
        else -> error.message?.takeIf { it.matches(Regex("[a-z0-9_]{1,40}")) } ?: "network_error"
    }

    private fun executeInterruptible(
        httpClient: OkHttpClient,
        request: okhttp3.Request,
        failureMessage: String
    ): okhttp3.Response {
        val call = httpClient.newCall(request)
        val result = java.util.concurrent.CompletableFuture<okhttp3.Response>()
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                result.completeExceptionally(e)
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                result.complete(response)
            }
        })
        return try {
            result.get()
        } catch (error: InterruptedException) {
            call.cancel()
            result.thenAccept { runCatching { it.close() } }
            Thread.currentThread().interrupt()
            throw InterruptedIOException("NewPipe lookup cancelled")
        } catch (error: java.util.concurrent.ExecutionException) {
            throw IOException(failureMessage, error.cause)
        }
    }

    private suspend fun awaitCall(httpClient: OkHttpClient, request: okhttp3.Request): okhttp3.Response =
        suspendCancellableCoroutine { continuation ->
            val call = httpClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            if (e is InterruptedIOException) AudioTransportTimeout() else IOException("network_failure")
                        )
                    }
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    if (continuation.isActive) {
                        continuation.resume(response)
                    } else {
                        response.close()
                    }
                }
            })
        }

    private val redirectCodes = setOf(301, 302, 307, 308)
    private val privateDetail = Regex("""(?i)://|[?&]|[{}]|\b(?:cookie|authorization|bearer|token|signature|password|api.?key)\b""")
    private val privateRequestHeaders = setOf("cookie", "authorization", "proxy-authorization", "host")
    private val metadataApiHosts = setOf("youtu.be", "youtubei.googleapis.com", "jnn-pa.googleapis.com")
    private val metadataDomains = setOf("youtube.com", "youtube-nocookie.com", "googlevideo.com", "ytimg.com")

    private fun isAllowedMetadataUrl(url: HttpUrl): Boolean =
        url.isPublicHttps() && (url.host in metadataApiHosts || metadataDomains.any { url.matchesDomain(it) })

    private fun isAllowedAudioUrl(url: HttpUrl): Boolean =
        url.isPublicHttps() && url.matchesDomain("googlevideo.com")

    private fun HttpUrl.isPublicHttps(): Boolean =
        isHttps && port == 443 && username.isEmpty() && password.isEmpty() && fragment == null

    private fun HttpUrl.matchesDomain(domain: String): Boolean = host == domain || host.endsWith(".$domain")
}
