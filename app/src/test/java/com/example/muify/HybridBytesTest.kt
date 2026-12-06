package com.example.muify

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HybridBytesTest {
    @get:Rule val temporary = TemporaryFolder()

    private val audio = ByteArray(HYBRID_BLOCK_SIZE * 3 + 7) { (it * 37 + it / 65536).toByte() }
    private val etag = "\"sha256-${hybridSha256(audio)}\""
    private val path = "/api/stream/original/session/representation"

    @Test fun handsOffEveryOffsetAndDeletesPreview() = fixture { bytes, manifest, upstream ->
        fun read(position: Int, length: Int): ByteArray {
            val output = ByteArray(length)
            var copied = 0
            while (copied < length) {
                copied += bytes.read((position + copied).toLong(), output, copied, length - copied,
                    AtomicReference<Call?>())
            }
            return output
        }
        assertArrayEquals(audio.copyOfRange(65530, 65555), read(65530, 25))
        assertArrayEquals(audio.takeLast(7).toByteArray(), read(audio.size - 7, 7))
        assertTrue(temporary.root.listFiles().orEmpty().isNotEmpty())
        assertTrue(bytes.handoff(path, manifest, 2))
        val upstreamAtHandoff = upstream.get()
        assertTrue(temporary.root.listFiles().orEmpty().isEmpty())
        assertArrayEquals(audio, read(0, audio.size))
        assertEquals(upstreamAtHandoff, upstream.get())
    }

    @Test fun rejectsMismatchEvenWhenOnlyNonSequentialBlockWasRead() = fixture(corrupt = true) { bytes, manifest, _ ->
        bytes.read(2L * HYBRID_BLOCK_SIZE, ByteArray(1), 0, 1, AtomicReference())
        assertThrows(IOException::class.java) { bytes.handoff(path, manifest, 2) }
    }

    @Test fun rejectsAnUpstreamResponseThatIgnoresRange() = fixture(ignoreRange = true) { bytes, _, _ ->
        assertThrows(IOException::class.java) {
            bytes.read(HYBRID_BLOCK_SIZE.toLong(), ByteArray(1), 0, 1, AtomicReference())
        }
    }

    private fun fixture(
        corrupt: Boolean = false, ignoreRange: Boolean = false,
        run: (HybridBytes, HybridManifest, AtomicInteger) -> Unit
    ) {
        val count = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val upstream = exchange.requestURI.path == "/upstream"
            if (upstream) count.incrementAndGet()
            val range = exchange.requestHeaders.getFirst("Range").removePrefix("bytes=").split('-')
            val start = range[0].toInt()
            val end = range[1].toInt()
            val payload = audio.copyOfRange(start, end + 1)
            if (upstream && corrupt) payload[0] = (payload[0] + 1).toByte()
            exchange.responseHeaders.add("Content-Type", "audio/webm")
            exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${audio.size}")
            if (!upstream) exchange.responseHeaders.add("ETag", etag)
            exchange.sendResponseHeaders(if (upstream && ignoreRange) 200 else 206, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()
        val origin = "http://127.0.0.1:${server.address.port}/".toHttpUrl()
        val api = HybridPlaybackApi(origin, OkHttpClient())
        val original = HybridRepresentation("representation", "audio/webm", audio.size.toLong(),
            origin.resolve("upstream"), null)
        val hashes = (0 until original.blockCount).map { index ->
            val start = index * HYBRID_BLOCK_SIZE
            JsonPrimitive(hybridSha256(audio.copyOfRange(start, start + original.blockLength(index))))
        }
        val manifest = HybridManifest.parse(buildJsonObject {
            put("representationId", original.id)
            put("contentLength", original.length)
            put("blockSize", HYBRID_BLOCK_SIZE)
            put("hashAlgorithm", "SHA-256")
            put("fileSha256", hybridSha256(audio))
            put("blockHashes", JsonArray(hashes))
        }, original, etag)
        val bytes = HybridBytes(api, "session", original, temporary.root)
        try {
            run(bytes, manifest, count)
        } finally {
            bytes.close()
            server.stop(0)
        }
    }
}
