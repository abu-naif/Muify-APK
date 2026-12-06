package com.example.muify

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.IOException
import java.net.InetSocketAddress
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeAudioResolverTest {
    @get:Rule val temporary = TemporaryFolder()
    private val video = "AAAAAAAAAAA"
    private val audio = resource("tone.m4a").use { it.readBytes() }
    private val grant = buildJsonObject {
        put("allowed", true)
        put("preferredContainer", "m4a")
        put("preferredCodec", "aac")
        put("preferredFormatId", "140")
        put("expiresAt", "2035-01-01T00:00:00+00:00")
    }

    private fun status(native: JsonObject? = grant, state: String = "preparing") = buildJsonObject {
        put("state", state)
        put("videoId", video)
        put("sessionId", "session")
        if (native != null) put("nativeExtraction", native)
    }

    @Test fun independentlyResolvedAacHandsOffToCanonicalHttpsResource() = runBlocking {
        val keyStore = KeyStore.getInstance("PKCS12")
        val password = "test-only".toCharArray()
        resource("localhost.p12").use { keyStore.load(it, password) }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(keyStore, password)
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trust.init(keyStore)
        val tls = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, trust.trustManagers, null) }
        val client = OkHttpClient.Builder()
            .sslSocketFactory(tls.socketFactory, trust.trustManagers.single() as X509TrustManager).build()
        val originServer = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        originServer.httpsConfigurator = HttpsConfigurator(tls)
        val upstreamRequests = AtomicInteger()
        val proxyRequests = AtomicInteger()
        val preparePayload = AtomicReference<JsonObject>()
        val probeSentCredentials = java.util.concurrent.atomic.AtomicBoolean()
        val invalidProbe = java.util.concurrent.atomic.AtomicBoolean()
        val slowRequestStarted = CompletableDeferred<Unit>()
        val unblockSlowRequest = java.util.concurrent.CountDownLatch(1)
        val fileDigest = hybridSha256(audio)
        val etag = "\"sha256-$fileDigest\""
        val path = "/api/stream/original/session/canonical"
        originServer.createContext("/api/playback/prepare/") { exchange ->
            preparePayload.set(Json.parseToJsonElement(exchange.requestBody.bufferedReader().use { it.readText() }).jsonObject)
            val body = status().toString().toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        originServer.createContext("/timeout-player") { exchange ->
            java.util.concurrent.CountDownLatch(1).await(1, java.util.concurrent.TimeUnit.SECONDS)
            exchange.close()
        }
        originServer.createContext("/slow-player") { exchange ->
            slowRequestStarted.complete(Unit)
            unblockSlowRequest.await(5, java.util.concurrent.TimeUnit.SECONDS)
            exchange.close()
        }
        originServer.createContext("/player") { exchange ->
            if (exchange.requestHeaders.getFirst("Authorization") != "fixture-only" &&
                exchange.requestHeaders.getFirst("X-YouTube-Client-Name") != "99") {
                exchange.sendResponseHeaders(401, -1)
                exchange.close()
            } else {
                val id = exchange.requestBody.bufferedReader().use {
                    Json.parseToJsonElement(it.readText()).jsonObject.hybridText("video_id")
                }
                val body = buildJsonObject {
                    putJsonObject("playabilityStatus") { put("status", "OK") }
                    putJsonObject("videoDetails") { put("videoId", id) }
                    putJsonObject("streamingData") {
                        put("expiresInSeconds", "30")
                        putJsonArray("adaptiveFormats") {
                            addJsonObject {
                                put("itag", 140)
                                put("url", "https://localhost:${originServer.address.port}/upstream")
                                put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                put("contentLength", audio.size.toString())
                            }
                        }
                    }
                }.toString().toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        originServer.createContext("/metadata") { exchange ->
            proxyRequests.incrementAndGet()
            assertEquals("videoId=$video", exchange.requestURI.query)
            val url = "https://localhost:${originServer.address.port}/upstream"
            val payload = buildJsonObject {
                put("videoId", video)
                putJsonArray("audio") {
                    addJsonObject {
                        put("formatId", "140")
                        put("container", "m4a")
                        put("codec", "aac")
                        put("mimeType", "audio/mp4")
                        put("url", url)
                        put("contentLength", audio.size.toLong())
                        put("durationMs", 35_000)
                        put("expiresAtMs", Long.MAX_VALUE)
                    }
                }
            }.toString().toByteArray()
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        originServer.createContext("/") { exchange ->
            val upstream = exchange.requestURI.path == "/upstream"
            if (upstream) {
                upstreamRequests.incrementAndGet()
                if (exchange.requestHeaders.containsKey("Authorization") ||
                    exchange.requestHeaders.containsKey("Cookie")) probeSentCredentials.set(true)
            }
            val (start, end) = exchange.requestHeaders.getFirst("Range").removePrefix("bytes=")
                .split('-').map(String::toInt)
            exchange.responseHeaders.add("Content-Type", "audio/mp4")
            exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${audio.size}")
            if (!upstream) exchange.responseHeaders.add("ETag", etag)
            exchange.sendResponseHeaders(if (upstream && invalidProbe.get()) 200 else 206, (end - start + 1).toLong())
            exchange.responseBody.use { it.write(audio, start, end - start + 1) }
        }
        originServer.start()
        try {
            val origin = "https://localhost:${originServer.address.port}/".toHttpUrl()
            val api = HybridPlaybackApi(origin, client)
            val context = buildJsonObject { putJsonObject("client") { put("clientName", "TEST_FIXTURE") } }
            val directRequests = AtomicInteger()
            fun direct(path: String = "player", authenticated: Boolean = true, timeout: Long = 5_000) =
                DirectPlayerAudioExtractor(DirectPlayerAudioExtractor.PlayerAccess(
                    origin.resolve(path)!!, context, "localhost", origin.port,
                    headers = okhttp3.Headers.Builder().apply {
                        if (authenticated) add("Authorization", "fixture-only")
                    }.build()), client, timeoutMs = timeout, requestStarted = { directRequests.incrementAndGet() })

            val directConfig = buildJsonObject {
                put("endpoint", origin.resolve("player").toString())
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", "TEST_FIXTURE")
                        put("clientVersion", "1.0")
                    }
                }
                putJsonArray("domains") { add("localhost") }
                putJsonObject("headers") { put("X-YouTube-Client-Name", "99") }
            }
            val metadataUrl = origin.resolve("metadata").toString()
            fun selection(enabled: Boolean, config: String) = PlaybackAudioResolvers.fromValues(
                PlaybackAudioResolvers.Mode.NATIVE_DIRECT, enabled, config, metadataUrl, origin.port)
            assertEquals("direct_feature_disabled", selection(false, directConfig.toString()).fallbackReason)
            assertNull(selection(true, "").resolver(api.upstreamClient))
            val secretHeaders = JsonObject(directConfig + ("headers" to buildJsonObject {
                put("Authorization", "fixture-secret")
            }))
            assertEquals("direct_public_configuration_rejected", selection(true, secretHeaders.toString()).fallbackReason)
            val configured = selection(true, directConfig.toString())
            assertEquals(PlaybackAudioResolvers.Mode.NATIVE_DIRECT, configured.selected)
            val resolverFromServiceConfig = configured.resolver(api.upstreamClient,
                requestStarted = { directRequests.incrementAndGet() })!!
            val denied = status(JsonObject(grant + ("allowed" to JsonPrimitive(false))))
            assertEquals(NativeAudioResolver.Selection.Server("server"),
                resolverFromServiceConfig.race(video, denied, System::currentTimeMillis) { "server" })
            assertEquals(0, directRequests.get())
            val chosen = kotlinx.coroutines.withTimeout(6_000) {
                resolverFromServiceConfig.race(video, status(), System::currentTimeMillis) { awaitCancellation() }
            } as NativeAudioResolver.Selection.Native
            assertEquals(0, proxyRequests.get())
            assertEquals("140", chosen.audio.formatId)
            assertEquals(2, directRequests.get())
            assertFalse(probeSentCredentials.get())
            invalidProbe.set(true)
            val badRange = runCatching { direct().resolve(video, null) }.exceptionOrNull()
                as DirectPlayerAudioExtractor.ExtractionException
            assertEquals(DirectPlayerAudioExtractor.Failure.INVALID_RANGE, badRange.failure)
            invalidProbe.set(false)
            val unauthorized = runCatching { direct(authenticated = false).resolve(video, null) }.exceptionOrNull()
                as DirectPlayerAudioExtractor.ExtractionException
            assertEquals(DirectPlayerAudioExtractor.Failure.AUTHORIZATION_REQUIRED, unauthorized.failure)
            assertEquals(401, unauthorized.httpStatus)
            val beforeCancellation = upstreamRequests.get()
            kotlinx.coroutines.coroutineScope {
                val cancelled = launch { direct("slow-player").resolve(video, null) }
                try {
                    kotlinx.coroutines.withTimeout(5_000) { slowRequestStarted.await() }
                    cancelled.cancelAndJoin()
                    assertTrue(cancelled.isCancelled)
                    assertEquals(beforeCancellation, upstreamRequests.get())
                } finally {
                    unblockSlowRequest.countDown()
                }
            }
            val timeout = runCatching { direct("timeout-player", timeout = 100).resolve(video, null) }
                .exceptionOrNull() as DirectPlayerAudioExtractor.ExtractionException
            assertEquals(DirectPlayerAudioExtractor.Failure.TIMEOUT, timeout.failure)
            assertEquals(beforeCancellation, upstreamRequests.get())
            upstreamRequests.set(0)
            assertEquals(status(), api.prepare(video, listOf("m4a/aac"), UUID.randomUUID(), true))
            assertEquals("2", preparePayload.get()["hybridVersion"]?.jsonPrimitive?.content)
            assertEquals("true", preparePayload.get()["nativeExtractionSupported"]?.jsonPrimitive?.content)
            api.prepare(video, listOf("m4a/aac"), UUID.randomUUID())
            assertEquals("1", preparePayload.get()["hybridVersion"]?.jsonPrimitive?.content)
            assertNull(preparePayload.get()["nativeExtractionSupported"])

            val local = HybridRepresentation("provisional", "audio/mp4", audio.size.toLong(),
                origin.resolve("upstream"), null)
            val extractor = HttpsAudioExtractor(origin.resolve("metadata")!!, api.upstreamClient)
            val pollStarted = CompletableDeferred<Unit>()
            val resolver = NativeAudioResolver(origin, { id, format ->
                pollStarted.await()
                assertEquals(video, id)
                assertEquals("140", format)
                extractor.resolve(id, format)
            })
            val selected = resolver.race(video, status(), { 0L }) {
                pollStarted.complete(Unit)
                awaitCancellation()
            } as NativeAudioResolver.Selection.Native

            val descriptor = selected.audio.copy(resource = local.copy(id = "canonical", source = null))
            assertThrows(IOException::class.java) {
                selected.audio.canonicalResource(descriptor.copy(formatId = "141"))
            }
            val canonical = selected.audio.canonicalResource(descriptor)
            val hashes = (0 until canonical.blockCount).map { index ->
                val start = index * HYBRID_BLOCK_SIZE
                JsonPrimitive(hybridSha256(audio.copyOfRange(start, start + canonical.blockLength(index))))
            }
            val manifest = HybridManifest.parse(buildJsonObject {
                put("representationId", canonical.id)
                put("contentLength", canonical.length)
                put("blockSize", HYBRID_BLOCK_SIZE)
                put("hashAlgorithm", "SHA-256")
                put("fileSha256", fileDigest)
                put("blockHashes", JsonArray(hashes))
            }, canonical, etag)

            val bytes = HybridBytes(api, "session", selected.audio.resource, temporary.root)
            try {
                val output = ByteArray(16)
                bytes.read(0, output, 0, output.size, AtomicReference<Call?>())
                assertArrayEquals(audio.copyOf(16), output)
                assertTrue(bytes.handoff(path, manifest, 2, canonical))
                val upstreamAtHandoff = upstreamRequests.get()
                for (position in listOf(0, 16_000, 90_000)) {
                    bytes.opened(position.toLong())
                    bytes.read(position.toLong(), output, 0, output.size, AtomicReference())
                    assertArrayEquals(audio.copyOfRange(position, position + 16), output)
                }
                assertEquals(2, upstreamAtHandoff)
                assertEquals(upstreamAtHandoff, upstreamRequests.get())
                assertTrue(temporary.root.listFiles().orEmpty().isEmpty())
            } finally {
                bytes.close()
            }
        } finally {
            originServer.stop(0)
        }
    }

    @Test fun permanentLegacyAndDeniedResponsesSkipLookup() = runBlocking {
        val resolver = NativeAudioResolver("https://localhost/".toHttpUrl(), { _, _ ->
            error("Lookup should not run")
        })
        val denied = JsonObject(grant + ("allowed" to JsonPrimitive(false)))
        for (response in listOf(status(state = "ready"), status(null), status(denied))) {
            assertEquals(NativeAudioResolver.Selection.Server("server"),
                resolver.race(video, response, { 0L }) { "server" })
        }
    }

    @Test fun serverWinCancelsNativeLookup() = runBlocking {
        val nativeStarted = CompletableDeferred<Unit>()
        val nativeCancelled = CompletableDeferred<Unit>()
        val resolver = NativeAudioResolver("https://localhost/".toHttpUrl(), { _, _ ->
            nativeStarted.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                nativeCancelled.complete(Unit)
            }
        })
        val selected = resolver.race(video, status(), { 0L }) {
            nativeStarted.await()
            "server"
        }
        assertEquals(NativeAudioResolver.Selection.Server("server"), selected)
        assertTrue(nativeCancelled.isCompleted)
    }

    @Test fun timeoutAndLookupFailureKeepTheServerResult() = runBlocking {
        for (timesOut in listOf(false, true)) {
            val nativeStopped = CompletableDeferred<Unit>()
            val resolver = NativeAudioResolver("https://localhost/".toHttpUrl(), { _, _ ->
                try {
                    if (timesOut) awaitCancellation()
                    throw IOException("Fixture metadata unavailable")
                } finally {
                    nativeStopped.complete(Unit)
                }
            }, deadlineMs = 50)
            val result = resolver.race(video, status(), { 0L }) {
                nativeStopped.await()
                "server"
            }
            assertEquals(NativeAudioResolver.Selection.Server("server"), result)
        }
    }

    private fun resource(name: String) = checkNotNull(javaClass.getResourceAsStream("/native-audio/$name"))
}
