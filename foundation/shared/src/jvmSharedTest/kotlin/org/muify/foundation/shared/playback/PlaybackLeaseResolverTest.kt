package org.muify.foundation.shared.playback

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

class PlaybackLeaseResolverTest {
    private val track = PlaybackCoordinator.Track("fixture-account", "Abcdef01234")
    private val sessionPath = "/api/playback/sessions/session-1"
    private val streamPath = "/api/stream/original/session-1/audio-1"
    private val bytes = byteArrayOf(10, 20, 30)
    private val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val etag = "\"sha256-$digest\""

    @Test
    fun pollsVerifiesRenewsAndReleasesAfterAuthorizationLoss() = runBlocking {
        Fixture().use { fixture ->
            val installed = CompletableDeferred<PlaybackInput>()
            var stopped = 0
            val engine = object : PlaybackCoordinator.Engine {
                override fun install(input: PlaybackInput, intent: PlaybackCoordinator.Intent) {
                    installed.complete(input)
                }
                override fun update(intent: PlaybackCoordinator.Intent, seek: Boolean) = Unit
                override fun stop() { stopped++ }
            }
            val resolver = fixture.resolver(heartbeatMillis = 10)
            val coordinator = PlaybackCoordinator(this, engine, resolver::prepare, 3_000, { throw AssertionError(it) })
            try {
                withTimeout(7_000) {
                    coordinator.setAccount(track.account)
                    coordinator.select(track)
                    val input = installed.await()
                    val result = ByteArray(3)
                    assertEquals(3, input.read(result, 0, result.size))
                    assertContentEquals(bytes, result)
                    fixture.allowHeartbeat.countDown()
                    coordinator.state.first { it.phase == PlaybackCoordinator.Phase.Failed }
                }
            } finally {
                fixture.allowHeartbeat.countDown()
                coordinator.close()
            }
            assertEquals(1, stopped)
            assertEquals(listOf("POST /api/playback/prepare/${track.id}", "GET $sessionPath",
                "GET $sessionPath/manifest", "GET $streamPath", "POST $sessionPath/heartbeat",
                "DELETE $sessionPath"), fixture.requests.toList())
        }
    }

    @Test
    fun cancelledPrepareReleasesLateSessionWithOriginalCredentials() = runBlocking {
        Fixture(holdPrepare = true).use { fixture ->
            val request = async { fixture.resolver().prepare(track) }
            try {
                withTimeout(5_000) { fixture.preparing.await() }
                request.cancel()
            } finally {
                fixture.allowPrepare.countDown()
                request.join()
            }
            assertEquals(listOf("POST /api/playback/prepare/${track.id}", "DELETE $sessionPath"),
                fixture.requests.toList())
        }
    }

    @Test
    fun mismatchedStreamPathReleasesSessionBeforeRequestingMedia() = runBlocking {
        Fixture(wrongOrigin = true).use { fixture ->
            assertFailsWith<IOException> { fixture.resolver().prepare(track) }
            assertEquals(listOf("POST /api/playback/prepare/${track.id}", "GET $sessionPath",
                "DELETE $sessionPath"), fixture.requests.toList())
        }
    }

    @Test
    fun mutationIsNotReplayedOnRetryAfterZero() = runBlocking {
        Fixture(rejectPrepare = true).use { fixture ->
            assertFailsWith<IOException> { fixture.resolver().prepare(track) }
            assertEquals(listOf("POST /api/playback/prepare/${track.id}"), fixture.requests.toList())
        }
    }

    private inner class Fixture(
        private val holdPrepare: Boolean = false,
        private val wrongOrigin: Boolean = false,
        private val rejectPrepare: Boolean = false,
    ) : AutoCloseable {
        val requests = ConcurrentLinkedQueue<String>()
        val preparing = CompletableDeferred<Unit>()
        val allowPrepare = CountDownLatch(1)
        val allowHeartbeat = CountDownLatch(1)
        private val failures = ConcurrentLinkedQueue<Throwable>()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 4)
        private val client = OkHttpClient.Builder().addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer fixture-only").build())
        }.build()

        init {
            server.createContext("/") { exchange ->
                exchange.use {
                    try {
                        handle(it)
                    } catch (failure: Throwable) {
                        failures.add(failure)
                        it.sendResponseHeaders(500, -1)
                    }
                }
            }
            server.start()
        }

        fun resolver(heartbeatMillis: Long = 30_000) = PlaybackLeaseResolver(
            HttpUrl.Builder().scheme("http").host("127.0.0.1").port(server.address.port).build(),
            client, track.account, "android", setOf("m4a/aac"), { throw AssertionError(it) },
            requestTimeoutMillis = 3_000, heartbeatMillis = heartbeatMillis,
        )

        private fun handle(exchange: HttpExchange) {
            assertEquals("Bearer fixture-only", exchange.requestHeaders.getFirst("Authorization"))
            val request = "${exchange.requestMethod} ${exchange.requestURI.path}"
            requests.add(request)
            when (request) {
                "POST /api/playback/prepare/${track.id}" -> {
                    val body = exchange.requestBody.bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }
                    assertEquals("android", body["client"]?.jsonPrimitive?.content)
                    assertEquals(36, body["requestId"]?.jsonPrimitive?.content?.length)
                    if (rejectPrepare) {
                        exchange.responseHeaders.set("Retry-After", "0")
                        exchange.sendResponseHeaders(503, -1)
                        return
                    }
                    preparing.complete(Unit)
                    if (holdPrepare) assertTrue(allowPrepare.await(3, TimeUnit.SECONDS))
                    exchange.json("""{"videoId":"${track.id}","sessionId":"session-1","trackId":"track-1","state":"preparing"}""")
                }
                "GET $sessionPath" -> {
                    val source = if (wrongOrigin) "https://example.invalid/audio" else streamPath
                    exchange.json("""
                        {"videoId":"${track.id}","sessionId":"session-1","trackId":"track-1","state":"hybrid",
                        "original":{"status":"ready","manifestUrl":"$sessionPath/manifest","streamUrl":"$source","etag":${JsonPrimitive(etag)}},
                        "representation":{"id":"audio-1","container":"m4a","codec":"aac","mimeType":"audio/mp4","contentLength":3,"blockSize":65536}}
                    """.trimIndent())
                }
                "GET $sessionPath/manifest" -> exchange.json("""
                    {"representationId":"audio-1","hashAlgorithm":"SHA-256","contentLength":3,"blockSize":65536,
                    "fileSha256":"$digest","blockHashes":["$digest"]}
                """.trimIndent())
                "GET $streamPath" -> {
                    assertEquals("bytes=0-2", exchange.requestHeaders.getFirst("Range"))
                    assertEquals(etag, exchange.requestHeaders.getFirst("If-Match"))
                    exchange.responseHeaders.set("Content-Type", "audio/mp4")
                    exchange.responseHeaders.set("Content-Range", "bytes 0-2/3")
                    exchange.responseHeaders.set("ETag", etag)
                    exchange.sendResponseHeaders(206, 3)
                    exchange.responseBody.write(bytes)
                }
                "POST $sessionPath/heartbeat" -> {
                    assertTrue(allowHeartbeat.await(3, TimeUnit.SECONDS))
                    exchange.sendResponseHeaders(403, -1)
                }
                "DELETE $sessionPath" -> exchange.sendResponseHeaders(204, -1)
                else -> error("Unexpected fixture request: $request")
            }
        }

        override fun close() {
            server.stop(0)
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
            failures.peek()?.let { throw AssertionError("Fixture failure", it) }
        }
    }

    private fun HttpExchange.json(value: String) {
        val payload = value.toByteArray()
        responseHeaders.set("Content-Type", "application/json")
        sendResponseHeaders(200, payload.size.toLong())
        responseBody.write(payload)
    }
}
