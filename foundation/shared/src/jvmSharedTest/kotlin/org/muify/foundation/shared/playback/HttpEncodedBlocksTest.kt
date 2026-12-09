package org.muify.foundation.shared.playback

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

class HttpEncodedBlocksTest {
    private val bytes = byteArrayOf(10, 20, 30)
    private val block = EncodedBlock(
        65_539, 1, "audio/mp4", "\"fixture\"",
        MessageDigest.getInstance("SHA-256").digest(bytes),
    )
    private val headers = "HTTP/1.1 206 Partial Content\r\n" +
        "Content-Range: bytes 65536-65538/65539\r\nContent-Length: 3\r\n" +
        "Content-Type: audio/mp4\r\nETag: \"fixture\"\r\n"

    @Test
    fun returnsVerifiedTailFromHttpResponse() {
        exchange({ socket, request ->
            assertEquals("bytes=65536-65538", request["range"])
            assertEquals("\"fixture\"", request["if-match"])
            assertEquals("identity", request["accept-encoding"])
            socket.send(headers + "\r\n", bytes)
        }) { url ->
            HttpEncodedBlocks(OkHttpClient(), 5_000).read(url, block).use {
                assertContentEquals(bytes, it.contents())
            }
        }
    }

    @Test
    fun rejectsDuplicateRangeHeader() {
        exchange({ socket, _ ->
            socket.send(headers + "Content-Range: bytes 0-2/65539\r\n\r\n", bytes)
        }) { url ->
            assertFailsWith<IOException> { HttpEncodedBlocks(OkHttpClient(), 5_000).read(url, block) }
        }
    }

    @Test
    fun verifiedWinnerCancelsStalledCandidate() {
        val loserStarted = CountDownLatch(1)
        fixture({ socket, _ ->
            loserStarted.countDown()
            assertEquals(-1, socket.getInputStream().read())
        }) { loser ->
            exchange({ socket, _ ->
                check(loserStarted.await(5, TimeUnit.SECONDS))
                socket.send(headers + "\r\n", bytes)
            }) { winner ->
                val selection = HttpEncodedBlocks(OkHttpClient(), 20_000).race(
                    listOf(HttpEncodedBlocks.Candidate(loser, block), HttpEncodedBlocks.Candidate(winner, block)),
                )
                selection.use {
                    assertEquals(winner, it.candidate.url)
                    assertContentEquals(bytes, it.prefix.contents())
                }
            }
        }
    }

    @Test
    fun failedCandidateDoesNotPreventVerifiedWinner() {
        val corruptSent = CountDownLatch(1)
        fixture({ socket, _ ->
            socket.send(headers + "\r\n", byteArrayOf(10, 20, 31))
            corruptSent.countDown()
        }) { corrupt ->
            exchange({ socket, _ ->
                check(corruptSent.await(5, TimeUnit.SECONDS))
                socket.send(headers + "\r\n", bytes)
            }) { valid ->
                val selection = HttpEncodedBlocks(OkHttpClient(), 5_000).race(
                    listOf(HttpEncodedBlocks.Candidate(corrupt, block), HttpEncodedBlocks.Candidate(valid, block)),
                )
                selection.use { assertEquals(valid, it.candidate.url) }
            }
        }
    }

    @Test
    fun allFailedCandidatesPreserveFailureCauses() {
        exchange({ socket, _ -> socket.send(headers + "\r\n", byteArrayOf(10, 20, 31)) }) { corrupt ->
            val failure = assertFailsWith<HttpEncodedBlocks.CandidatesFailed> {
                HttpEncodedBlocks(OkHttpClient(), 5_000)
                    .race(listOf(HttpEncodedBlocks.Candidate(corrupt, block)))
            }
            assertEquals(1, failure.failures.size)
        }
    }

    @Test
    fun deadlineIncludesDispatcherQueueWait() {
        val ready = CompletableDeferred<Unit>()
        val client = OkHttpClient.Builder().dispatcher(Dispatcher().apply { maxRequests = 1 }).build()
        exchange({ socket, _ ->
            ready.complete(Unit)
            assertEquals(-1, socket.getInputStream().read())
        }) { url ->
            val first = async { HttpEncodedBlocks(client, 30_000).read(url, block) }
            ready.await()
            try {
                val failure = assertFailsWith<IOException> { HttpEncodedBlocks(client, 250).read(url, block) }
                assertEquals("Encoded block request timed out", failure.message)
            } finally {
                first.cancelAndJoin()
            }
        }
    }

    @Test
    fun openRetainsRacedBlockAtNonzeroOffset() {
        exchange({ socket, _ -> socket.send(headers + "\r\n", bytes) }) { url ->
            VerifiedEncodedStream.open(manifest(), HttpEncodedBlocks(OkHttpClient(), 5_000),
                mapOf(url to "\"fixture\""), position = 65_537).use { stream ->
                val output = ByteArray(2)
                assertEquals(2, stream.read(output, 0, 2))
                assertContentEquals(bytes.copyOfRange(1, 3), output)
            }
        }
    }

    @Test
    fun corruptAlternateDoesNotReplaceActiveSource() {
        val transport = HttpEncodedBlocks(OkHttpClient(), 5_000)
        fixture({ socket, _ -> socket.send(headers + "\r\n", bytes) }) { primary ->
            exchange({ socket, _ -> socket.send(headers + "\r\n", byteArrayOf(10, 20, 31)) }) { alternate ->
                VerifiedEncodedStream(manifest(), source(transport, primary)).use { stream ->
                    stream.seek(65_536)
                    assertFailsWith<IOException> { stream.continueFrom(source(transport, alternate)) }
                    val output = ByteArray(3)
                    assertEquals(3, stream.read(output, 0, 3))
                    assertContentEquals(bytes, output)
                }
            }
        }
    }

    @Test
    fun handoffReusesVerifiedBytesAtExistingOffset() {
        val initial = ByteArray(ENCODED_BLOCK_SIZE) { (it * 29).toByte() }
        val firstHeaders = headers.replace("65536-65538", "0-65535").replace("Length: 3", "Length: 65536")
        val transport = HttpEncodedBlocks(OkHttpClient(), 5_000)
        fixture({ socket, _ -> socket.send(firstHeaders + "\r\n", initial) }) { primary ->
            exchange({ socket, request ->
                assertEquals("bytes=65536-65538", request["range"])
                assertEquals("\"alternate\"", request["if-match"])
                socket.send(headers.replace("\"fixture\"", "\"alternate\"") + "\r\n", bytes)
            }) { alternate ->
                VerifiedEncodedStream(manifest(initial), source(transport, primary)).use { stream ->
                    val output = ByteArray(initial.size + bytes.size)
                    assertEquals(initial.size, stream.read(output, 0, output.size))
                    assertTrue(stream.continueFrom(VerifiedEncodedStream.Source(transport, alternate, "\"alternate\"")))
                    assertEquals(bytes.size, stream.read(output, initial.size, bytes.size))
                    assertEquals(-1, stream.read(output, 0, 1))
                    assertContentEquals(initial + bytes, output)
                }
            }
        }
    }

    @Test
    fun seekInvalidatesStalledHandoffAndPreservesNewOffset() {
        val ready = CompletableDeferred<Unit>()
        val transport = HttpEncodedBlocks(OkHttpClient(), 30_000)
        fixture({ socket, _ -> socket.send(headers + "\r\n", bytes) }) { primary ->
            exchange({ socket, _ ->
                ready.complete(Unit)
                assertEquals(-1, socket.getInputStream().read())
            }) { alternate ->
                VerifiedEncodedStream(manifest(), source(transport, primary)).use { stream ->
                    stream.seek(65_536)
                    val handoff = async { stream.continueFrom(source(transport, alternate)) }
                    ready.await()
                    stream.seek(65_537)
                    assertFailsWith<CancellationException> { handoff.await() }
                    val output = ByteArray(2)
                    assertEquals(2, stream.read(output, 0, 2))
                    assertContentEquals(bytes.copyOfRange(1, 3), output)
                }
            }
        }
    }

    @Test
    fun seekCancelsPendingReadWithoutWritingIntoDecoderBuffer() {
        val ready = CompletableDeferred<Unit>()
        val transport = HttpEncodedBlocks(OkHttpClient(), 30_000)
        exchange({ socket, _ ->
            ready.complete(Unit)
            assertEquals(-1, socket.getInputStream().read())
        }) { url ->
            VerifiedEncodedStream(manifest(), source(transport, url)).use { stream ->
                stream.seek(65_536)
                val output = byteArrayOf(7, 7, 7)
                val read = async { stream.read(output, 0, output.size) }
                ready.await()
                stream.seek(stream.length)
                assertFailsWith<CancellationException> { read.await() }
                assertContentEquals(byteArrayOf(7, 7, 7), output)
                assertEquals(-1, stream.read(output, 0, output.size))
            }
        }
    }

    @Test
    fun cachedBlockCountsAgainstBudgetAcrossClients() {
        val pool = EncodedBufferPool(1)
        val firstClient = HttpEncodedBlocks(OkHttpClient(), 5_000, pool)
        val secondStarted = CompletableDeferred<Unit>()
        val observingClient = OkHttpClient.Builder().eventListener(object : EventListener() {
            override fun callStart(call: Call) {
                secondStarted.complete(Unit)
            }
        }).build()
        val secondClient = HttpEncodedBlocks(observingClient, 5_000, pool)
        fixture({ socket, _ -> socket.send(headers + "\r\n", bytes) }) { primary ->
            exchange({ socket, _ -> socket.send(headers + "\r\n", bytes) }) { other ->
                VerifiedEncodedStream.open(manifest(), firstClient, mapOf(primary to "\"fixture\""), 65_536).use { first ->
                    assertEquals(1, first.read(ByteArray(1), 0, 1))
                    val next = async(start = CoroutineStart.UNDISPATCHED) { secondClient.read(other, block) }
                    assertTrue(!secondStarted.isCompleted)
                    first.close()
                    next.await().use { assertContentEquals(bytes, it.contents()) }
                    assertTrue(secondStarted.isCompleted)
                }
            }
        }
    }

    @Test
    fun cancelledRequestRetainsBudgetUntilResponseCallbackUnwinds() {
        val pool = EncodedBufferPool(1)
        val bodyStarted = CompletableDeferred<Unit>()
        val responseFailing = CompletableDeferred<Unit>()
        val releaseCallback = CountDownLatch(1)
        val client = OkHttpClient.Builder().eventListener(object : EventListener() {
            override fun responseBodyStart(call: Call) {
                bodyStarted.complete(Unit)
            }

            override fun responseFailed(call: Call, ioe: IOException) {
                responseFailing.complete(Unit)
                check(releaseCallback.await(5, TimeUnit.SECONDS))
            }
        }).build()
        exchange({ socket, _ ->
            socket.send(headers + "\r\n", bytes.copyOf(1))
            assertEquals(-1, socket.getInputStream().read())
        }) { url ->
            val pending = async { HttpEncodedBlocks(client, 30_000, pool).read(url, block) }
            try {
                bodyStarted.await()
                pending.cancelAndJoin()
                responseFailing.await()
                val premature = withTimeoutOrNull(100) { pool.acquire(block.length) }
                premature?.close()
                assertEquals(null, premature)
            } finally {
                releaseCallback.countDown()
            }
            pool.acquire(block.length).close()
        }
    }

    private fun manifest(initial: ByteArray = ByteArray(ENCODED_BLOCK_SIZE)): EncodedManifest {
        val sha = MessageDigest.getInstance("SHA-256")
        return EncodedManifest(initial.size.toLong() + bytes.size, "audio/mp4", listOf(sha.digest(initial), sha.digest(bytes)))
    }

    private fun source(transport: HttpEncodedBlocks, url: HttpUrl) =
        VerifiedEncodedStream.Source(transport, url, "\"fixture\"")

    private fun EncodedBufferPool.Payload.contents() =
        ByteArray(length).also { copyInto(it, 0, 0, length) }

    @Test
    fun cancellationClosesRequestWaitingForHeaders() = verifyCancellation(sendBodyPrefix = false)

    @Test
    fun cancellationClosesRequestWaitingForRemainingBody() = verifyCancellation(sendBodyPrefix = true)

    private fun verifyCancellation(sendBodyPrefix: Boolean) {
        val ready = CompletableDeferred<Unit>()
        val client = OkHttpClient.Builder().eventListener(object : EventListener() {
            override fun responseBodyStart(call: Call) {
                if (sendBodyPrefix) ready.complete(Unit)
            }
        }).build()

        exchange({ socket, _ ->
            if (sendBodyPrefix) socket.send(headers + "\r\n", bytes.copyOf(1))
            else ready.complete(Unit)
            assertEquals(-1, socket.getInputStream().read(), "request socket must close")
        }) { url ->
            val request = async { HttpEncodedBlocks(client, 30_000).read(url, block) }
            withTimeout(5_000) { ready.await() }
            request.cancelAndJoin()
        }
    }

    private fun exchange(
        serve: (Socket, Map<String, String>) -> Unit,
        exercise: suspend kotlinx.coroutines.CoroutineScope.(HttpUrl) -> Unit,
    ) = fixture(serve) { url ->
        runBlocking { withTimeout(8_000) { exercise(url) } }
    }

    private fun fixture(
        serve: (Socket, Map<String, String>) -> Unit,
        exercise: (HttpUrl) -> Unit,
    ) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val peer = FutureTask {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                    assertEquals("GET /fixture HTTP/1.1", reader.readLine())
                    val request = mutableMapOf<String, String>()
                    while (true) {
                        val line = reader.readLine() ?: throw IOException("Incomplete request headers")
                        if (line.isEmpty()) break
                        request[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
                    }
                    serve(socket, request)
                }
            }
            Thread(peer, "encoded-block-fixture").apply { isDaemon = true }.start()
            val url = HttpUrl.Builder().scheme("http").host("127.0.0.1")
                .port(server.localPort).addPathSegment("fixture").build()
            exercise(url)
            peer.get(6, TimeUnit.SECONDS)
        }
    }

    private fun Socket.send(header: String, payload: ByteArray) {
        getOutputStream().apply {
            write(header.toByteArray(Charsets.US_ASCII))
            write(payload)
            flush()
        }
    }
}
