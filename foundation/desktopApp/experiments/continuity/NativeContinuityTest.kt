package org.muify.foundation.shared.playback

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLClassLoader
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioSystem
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

class NativeContinuityTest {
    private val fixtures = Path.of(System.getProperty("muify.nativeFixtures"))

    @Test
    fun pcmOutputSurvivesProviderChange() = compare("fixture.wav", "audio/wav")

    @Test
    fun aacOutputSurvivesProviderChange() = compare("continuity.m4a", "audio/mp4")

    private fun compare(fixture: String, mime: String) {
        val bytes = Files.readAllBytes(fixtures.resolve(fixture))
        require(bytes.size > 2 * ENCODED_BLOCK_SIZE)
        val sha = MessageDigest.getInstance("SHA-256")
        val manifest = EncodedManifest(bytes.size.toLong(), mime,
            bytes.indices.step(ENCODED_BLOCK_SIZE).map { start ->
                sha.update(bytes, start, minOf(ENCODED_BLOCK_SIZE, bytes.size - start))
                sha.digest()
            })
        val primaryReads = ConcurrentLinkedQueue<Int>()
        val alternateReads = ConcurrentLinkedQueue<Int>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 4)
        server.createContext("/primary") { serve(it, bytes, mime, "\"primary\"", primaryReads) }
        server.createContext("/alternate") { serve(it, bytes, mime, "\"alternate\"", alternateReads) }
        server.start()
        val output = Files.createTempDirectory("muify-native-continuity")
        val baseline = output.resolve("baseline.wav")
        val switched = output.resolve("switched.wav")
        val client = OkHttpClient()
        try {
            val transport = HttpEncodedBlocks(client, 5_000)
            fun source(name: String) = VerifiedEncodedStream.Source(
                transport,
                HttpUrl.Builder().scheme("http").host("127.0.0.1").port(server.address.port)
                    .addPathSegment(name).build(),
                "\"$name\"",
            )
            val primary = source("primary")
            val alternate = source("alternate")
            URLClassLoader(arrayOf(fixtures.toUri().toURL()), javaClass.classLoader).use { loader ->
                val capture = loader.loadClass("NativePlayback")
                    .getMethod("captureChannel", SeekableByteChannel::class.java, Path::class.java)
                Files.newByteChannel(fixtures.resolve(fixture)).use { capture.invoke(null, it, baseline) }
                VerifiedChannel(VerifiedEncodedStream(manifest, primary), alternate).use { channel ->
                    capture.invoke(null, channel, switched)
                    assertTrue(channel.switched)
                }
            }
            assertTrue(primaryReads.contains(0), "decoder must request bytes from the primary")
            assertTrue(alternateReads.firstOrNull() == ENCODED_BLOCK_SIZE, "handoff must stage the second block")
            assertTrue(alternateReads.distinct().size >= 2, "alternate must serve staging and subsequent demand")
            val expected = samples(baseline)
            assertTrue(expected.isNotEmpty())
            assertContentEquals(expected, samples(switched))
            println("$fixture: matched ${expected.size / 2} decoded samples, provider ranges primary=$primaryReads alternate=$alternateReads")
        } finally {
            server.stop(0)
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
            Files.deleteIfExists(switched)
            Files.deleteIfExists(baseline)
            Files.delete(output)
        }
    }

    private fun samples(path: Path): ByteArray =
        AudioSystem.getAudioInputStream(path.toFile()).use {
            check(it.format.sampleSizeInBits == 16)
            it.readAllBytes()
        }

    private fun serve(exchange: HttpExchange, bytes: ByteArray, mime: String, etag: String, reads: MutableCollection<Int>) {
        exchange.use {
            val range = it.requestHeaders.getFirst("Range").removePrefix("bytes=").split('-')
            val start = range[0].toInt()
            val end = range[1].toInt()
            check(start in bytes.indices && end in start until bytes.size)
            check(it.requestHeaders.getFirst("If-Match") == etag)
            reads.add(start)
            it.responseHeaders.set("Content-Type", mime)
            it.responseHeaders.set("Content-Range", "bytes $start-$end/${bytes.size}")
            it.responseHeaders.set("ETag", etag)
            it.sendResponseHeaders(206, (end - start + 1).toLong())
            it.responseBody.write(bytes, start, end - start + 1)
        }
    }

    // Test bridge only. The engine owns the byte cursor and borrows its output buffer.
    private class VerifiedChannel(
        private val stream: VerifiedEncodedStream,
        private val alternate: VerifiedEncodedStream.Source,
    ) : SeekableByteChannel {
        private val open = AtomicBoolean(true)
        private val scratch = ByteArray(32_768)
        private var offset = 0L
        var switched = false
            private set

        override fun read(dst: ByteBuffer): Int = runBlocking {
            if (!isOpen) throw ClosedChannelException()
            if (!switched && offset == ENCODED_BLOCK_SIZE.toLong()) {
                switched = stream.continueFrom(alternate)
            }
            val count = stream.read(scratch, 0, minOf(dst.remaining(), scratch.size))
            if (count > 0) {
                dst.put(scratch, 0, count)
                offset += count
            }
            count
        }

        override fun position(): Long = offset
        override fun position(newPosition: Long): SeekableByteChannel {
            stream.seek(newPosition)
            offset = newPosition
            return this
        }
        override fun size(): Long = stream.length
        override fun isOpen(): Boolean = open.get()
        override fun close() {
            if (open.compareAndSet(true, false)) stream.close()
        }
        override fun write(src: ByteBuffer): Int = throw NonWritableChannelException()
        override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()
    }
}
