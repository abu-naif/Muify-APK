package com.example.muify

import android.media.MediaDataSource
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.common.PlaybackException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicReference
import okhttp3.Call
import okhttp3.Request

/** One complete original representation, with a one-way change of byte provider. */
internal class HybridBytes(
    private val api: HybridPlaybackApi,
    private val sessionId: String,
    val representation: HybridRepresentation,
    private val directory: File,
    private val diagnostics: HybridDiagnostics? = null
) {
    private data class Server(val path: String, val manifest: HybridManifest, val representationId: String)
    private val lock = Object()
    private var upstreamPaused = false
    private var upstreamFailed = false
    private val previews = mutableMapOf<Int, Pair<Long, String>>()
    private var preview: RandomAccessFile? = null
    private var file: File? = null
    private var used = 0L
    private var server: Server? = null
    private var continuation = emptyMap<Int, ByteArray>()
    private var closed = false
    private val active = mutableSetOf<AtomicReference<Call?>>()
    private var readAt = 0L
    private var seekGeneration = 0L
    private var lastLoggedSeek = -1L
    private var activeProbe: AtomicReference<Call?>? = null

    fun limitUpstream(paused: Boolean) = synchronized(lock) {
        upstreamPaused = paused
        if (!paused) lock.notifyAll()
    }

    fun stopUpstream() = synchronized(lock) {
        upstreamFailed = true
        active.forEach { it.get()?.cancel() }
        lock.notifyAll()
    }

    fun opened(position: Long) = synchronized(lock) {
        readAt = position
        invalidateContinuation()
    }

    fun invalidateContinuation() = synchronized(lock) {
        seekGeneration++
        activeProbe?.get()?.cancel()
    }

    fun read(
        position: Long, target: ByteArray, offset: Int, count: Int,
        call: AtomicReference<Call?>
    ): Int {
        val index = (position / HYBRID_BLOCK_SIZE).toInt()
        val within = (position % HYBRID_BLOCK_SIZE).toInt()
        val size = minOf(count, representation.blockLength(index) - within)
        while (true) {
            val provider = synchronized(lock) {
                ensureOpen()
                readAt = position
                val cached = continuation[index]
                if (cached != null) {
                    diagnostics?.originalSupplied?.addAndGet(size.toLong())
                    cached.copyInto(target, offset, within, within + size)
                    readAt += size
                    return size
                }
                if (server == null) previews[index]?.let { (location, _) ->
                    checkNotNull(preview).apply {
                        seek(location + within)
                        readFully(target, offset, size)
                    }
                    upstreamSupplied(size)
                    readAt += size
                    return size
                }
                while (server == null && !upstreamFailed &&
                    (upstreamPaused || used + representation.blockLength(index) > 16L * 1024 * 1024)) {
                    try {
                        lock.wait()
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IOException("Original audio read cancelled")
                    }
                    ensureOpen()
                }
                if (server == null && upstreamFailed) throw IOException("Original upstream playback abandoned")
                server
            }
            val bytes = try {
                fetch(index, provider, call)
            } catch (error: IOException) {
                if (provider == null && synchronized(lock) { !closed && server != null }) continue
                throw error
            }
            synchronized(lock) {
                ensureOpen()
                if (provider !== server) return@synchronized
                if (provider == null && index !in previews) {
                    if (used + bytes.size > 16L * 1024 * 1024) throw IOException("Original audio preview budget exhausted")
                    val cache = preview ?: openPreview()
                    cache.seek(used)
                    cache.write(bytes)
                    previews[index] = used to hybridSha256(bytes)
                    used += bytes.size
                    diagnostics?.previewBytes = used
                } else if (provider != null) {
                    continuation = (continuation + (index to bytes)).entries
                        .sortedBy { kotlin.math.abs(it.key - index) }.take(16).associate { it.toPair() }
                }
                if (provider == null) upstreamSupplied(size)
                else diagnostics?.originalSupplied?.addAndGet(size.toLong())
                bytes.copyInto(target, offset, within, within + size)
                readAt += size
                return size
            }
        }
    }

    /** Call on an I/O worker. A seek invalidates continuation for the previous position. */
    fun handoff(
        path: String,
        manifest: HybridManifest,
        blockTarget: Int,
        canonical: HybridRepresentation = representation,
        continuationAnchorUs: Long? = null
    ): Boolean {
        if (canonical.length != representation.length || canonical.mimeType != representation.mimeType ||
            manifest.representationId != canonical.id
        ) throw IOException("Original representation metadata differs")
        val provider = Server(path, manifest, canonical.id)
        val (position, generation) = synchronized(lock) {
            ensureOpen()
            if (server != null) return true
            diagnostics?.mode = "HYBRID_VERIFYING"
            diagnostics?.event("HASH_VERIFICATION_STARTED")
            verifyPreview(manifest)
            diagnostics?.event("HASH_VERIFICATION_SUCCESS", "verifiedBlocks=${previews.size}")
            readAt to seekGeneration
        }
        val first = (position / HYBRID_BLOCK_SIZE).toInt()
        diagnostics?.mode = "HYBRID_PREBUFFERING"
        diagnostics?.event("SERVER_PREBUFFER_STARTED", "offset=$position")
        val blocks = mutableMapOf<Int, ByteArray>()
        val coverage = if (continuationAnchorUs == null) {
            for (index in first until minOf(first + blockTarget.coerceIn(1, 16), representation.blockCount)) {
                blocks[index] = fetch(index, provider, AtomicReference())
            }
            null
        } else {
            verifyTimedContinuation(provider, blocks, first, generation, continuationAnchorUs) ?: return false
        }
        return synchronized(lock) {
            ensureOpen()
            if (server != null) return@synchronized true
            val current = (readAt / HYBRID_BLOCK_SIZE).toInt()
            if (generation != seekGeneration || (current !in blocks && readAt != representation.length)) {
                diagnostics?.event("HANDOFF_FAILED", "reason=read_position_changed")
                return@synchronized false
            }
            verifyPreview(manifest)
            diagnostics?.event("SERVER_PREBUFFER_READY", "blocks=${blocks.size} offset=$position " +
                "playableMs=${coverage?.playableUs?.div(1_000) ?: "unmeasured"} endOfTrack=${coverage?.reachedEnd}")
            diagnostics?.event("HANDOFF_STARTED")
            server = provider
            diagnostics?.apply {
                mode = "HYBRID_SERVER_ONLY"
                handoffMs = elapsed()
                event("HANDOFF_SUCCESS", "provider=HYBRID_SERVER_ONLY all_byte_ranges_available=true offset=$readAt")
                event("SERVER_ONLY_MODE")
            }
            continuation = blocks
            active.forEach { it.get()?.cancel() }
            diagnostics?.event("UPSTREAM_FETCH_STOPPED")
            deletePreview()
            lock.notifyAll()
            true
        }
    }

    private fun verifyTimedContinuation(
        provider: Server,
        blocks: MutableMap<Int, ByteArray>,
        first: Int,
        generation: Long,
        anchorUs: Long
    ): ServerAudioCoverage.Result? {
        val worker = Thread.currentThread()
        val request = AtomicReference<Call?>()
        val deadlineNanos = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8)
        synchronized(lock) { activeProbe = request }
        val readFailure = AtomicReference<IOException?>()
        fun fetchBlock(index: Int): ByteArray = synchronized(blocks) {
            synchronized(lock) {
                ensureOpen()
                if (worker.isInterrupted || generation != seekGeneration) {
                    throw IOException("continuation_read_position_changed")
                }
            }
            blocks.getOrPut(index) {
                if (blocks.size >= 16) throw IOException("continuation_probe_budget_exceeded")
                fetch(index, provider, request, deadlineNanos)
            }
        }
        val source = object : MediaDataSource() {
            override fun getSize(): Long = representation.length

            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (size == 0) return 0
                if (position >= representation.length) return -1
                try {
                    if (position < 0) throw IOException("invalid_continuation_position")
                    val requested = minOf(size.toLong(), representation.length - position).toInt()
                    var copied = 0
                    while (copied < requested) {
                        val cursor = position + copied
                        val bytes = fetchBlock((cursor / HYBRID_BLOCK_SIZE).toInt())
                        val within = (cursor % HYBRID_BLOCK_SIZE).toInt()
                        val count = minOf(requested - copied, bytes.size - within)
                        bytes.copyInto(buffer, offset + copied, within, within + count)
                        copied += count
                    }
                    return copied
                } catch (error: IOException) {
                    readFailure.compareAndSet(null, error)
                    throw error
                }
            }

            override fun close() { request.getAndSet(null)?.cancel() }
        }
        try {
            if (first < representation.blockCount) fetchBlock(first)
            val result = ServerAudioCoverage.probe(source, anchorUs, SERVER_CONTINUATION_BUFFER_MS * 1_000)
            readFailure.get()?.let { throw it }
            return result
        } catch (error: IOException) {
            val failure = readFailure.get() ?: error
            if (failure.message == "continuation_read_position_changed" || synchronized(lock) { generation != seekGeneration }) {
                diagnostics?.event("HANDOFF_FAILED", "reason=read_position_changed")
                return null
            }
            throw failure
        } finally {
            source.close()
            synchronized(lock) { if (activeProbe === request) activeProbe = null }
        }
    }

    fun close() = synchronized(lock) {
        closed = true
        active.forEach { it.get()?.cancel() }
        continuation = emptyMap()
        deletePreview()
        lock.notifyAll()
    }

    private fun fetch(index: Int, provider: Server?, slot: AtomicReference<Call?>, deadlineNanos: Long? = null): ByteArray {
        val start = index.toLong() * HYBRID_BLOCK_SIZE
        val size = representation.blockLength(index)
        val end = start + size - 1
        val etag = provider?.manifest?.etag ?: representation.sourceEtag
        val builder = if (provider == null) {
            Request.Builder().url(representation.source ?: throw IOException("Original upstream unavailable"))
        } else {
            api.originalRequest(sessionId, provider.representationId, provider.path)
        }
        val request = builder.header("Range", "bytes=$start-$end")
            .header("Accept-Encoding", "identity").apply {
                if (etag != null) header("If-Match", etag)
            }.build()
        val call = if (provider == null) api.upstreamClient.newCall(request) else api.originalCall(request)
        if (deadlineNanos != null) call.timeout().deadlineNanoTime(deadlineNanos)
        synchronized(lock) {
            ensureOpen()
            if (provider == null && server != null) throw IOException("Original provider changed")
            active.add(slot)
            slot.set(call)
            if (provider == null) diagnostics?.upstreamRequests?.incrementAndGet()
            else diagnostics?.originalRequests?.incrementAndGet()
        }
        val firstUpstream = provider == null && diagnostics?.upstreamRequests?.get() == 1L
        if (firstUpstream) diagnostics?.event("UPSTREAM_FETCH_STARTED", "offset=$start")
        try {
            return call.execute().use { response ->
                if (firstUpstream || provider == null && response.code != 206) {
                    diagnostics?.event("UPSTREAM_HTTP_RESPONSE", "http=${response.code} offset=$start")
                }
                if (provider == null && response.code != 206) diagnostics?.fallbackReason = "upstream_http_${response.code}"
                response.validateHybridRange(start, end, representation, etag)
                val bytes = ByteArray(size)
                val input = response.body?.byteStream() ?: throw IOException("Missing original range body")
                java.io.DataInputStream(input).readFully(bytes)
                if (input.read() != -1) throw IOException("Original range exceeds its declared length")
                if (provider != null && !provider.manifest.matches(index, hybridSha256(bytes))) {
                    throw IOException("Server original range differs from manifest")
                }
                if (provider == null) {
                    val previous = diagnostics?.upstreamReceived?.getAndAdd(size.toLong())
                    if (previous == 0L) diagnostics?.let {
                        it.event("UPSTREAM_FIRST_BYTES", "bytes=$size offset=$start")
                        if (it.nativeExtraction) it.event("NATIVE_UPSTREAM_FIRST_BYTES", "bytes=$size offset=$start")
                    }
                } else {
                    diagnostics?.originalReceived?.addAndGet(size.toLong())
                    if (synchronized(lock) { server != null && lastLoggedSeek != seekGeneration }) {
                        diagnostics?.event("SERVER_RANGE_READ", "offset=$start bytes=$size http=${response.code}")
                        synchronized(lock) { lastLoggedSeek = seekGeneration }
                    }
                }
                bytes
            }
        } catch (_: IOException) {
            throw IOException("Could not retrieve verified original range")
        } finally {
            synchronized(lock) {
                slot.compareAndSet(call, null)
                active.remove(slot)
            }
        }
    }

    private fun upstreamSupplied(size: Int) {
        val d = diagnostics ?: return
        if (d.upstreamSupplied.getAndAdd(size.toLong()) == 0L) {
            d.mode = "HYBRID_UPSTREAM"
            d.event("LOCAL_BUFFER_READY", "evidence=first_verified_range_bytes_supplied bytes=$size")
        }
    }

    private fun verifyPreview(manifest: HybridManifest) {
        if (previews.any { (index, entry) -> !manifest.matches(index, entry.second) }) {
            diagnostics?.event("HASH_VERIFICATION_FAILED", "reason=representation_mismatch")
            diagnostics?.event("HANDOFF_FAILED", "reason=representation_mismatch")
            diagnostics?.fallbackReason = "representation_mismatch"
            throw IOException("Upstream original differs from server manifest")
        }
    }

    private fun ensureOpen() {
        if (closed || Thread.currentThread().isInterrupted) throw IOException("Original playback session closed")
    }

    private fun openPreview(): RandomAccessFile {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create original audio cache")
        val temporary = File.createTempFile("original-", ".cache", directory)
        file = temporary
        return RandomAccessFile(temporary, "rw").also { preview = it }
    }

    private fun deletePreview() {
        runCatching { preview?.close() }
        preview = null
        val deleted = file?.delete()
        if (deleted != null) diagnostics?.event("PREVIEW_CACHE_RELEASED", "deleted=$deleted bytes=$used")
        diagnostics?.previewBytes = 0
        file = null
        previews.clear()
        used = 0
    }
}

@UnstableApi
internal class HybridDataSource(private val bytes: HybridBytes) : BaseDataSource(true) {
    private val call = AtomicReference<Call?>()
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val length = bytes.representation.length
        if (dataSpec.position > length) {
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        position = dataSpec.position
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) length - position
        else minOf(dataSpec.length, length - position)
        bytes.opened(position)
        uri = dataSpec.uri
        transferStarted(dataSpec)
        return if (dataSpec.length == C.LENGTH_UNSET.toLong()) remaining else dataSpec.length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val count = bytes.read(position, buffer, offset, minOf(remaining, length.toLong()).toInt(), call)
        position += count
        remaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        call.getAndSet(null)?.cancel()
        if (uri != null) {
            uri = null
            transferEnded()
        }
    }
}
