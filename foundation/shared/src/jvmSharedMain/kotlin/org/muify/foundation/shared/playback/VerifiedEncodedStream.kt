package org.muify.foundation.shared.playback

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl

/** Digest table already authenticated by the representation's control plane. */
internal class EncodedManifest(
    val length: Long,
    private val mimeType: String,
    blockHashes: List<ByteArray>,
) {
    private val hashes = blockHashes.map { it.copyOf() }

    init {
        require(length > 0 && (length - 1) / ENCODED_BLOCK_SIZE + 1 == hashes.size.toLong())
        require(hashes.all { it.size == 32 })
    }

    fun block(index: Int, etag: String) = EncodedBlock(length, index, mimeType, etag, hashes[index])
}

/** A single byte cursor with at most one demand read and one staged provider change. */
internal class VerifiedEncodedStream private constructor(
    private val manifest: EncodedManifest,
    initialSource: Source,
    initialPosition: Long,
    initialBytes: EncodedBufferPool.Payload?,
) : PlaybackInput {
    data class Source(val transport: HttpEncodedBlocks, val url: HttpUrl, val etag: String)

    constructor(manifest: EncodedManifest, initialSource: Source) : this(manifest, initialSource, 0, null)

    companion object {
        /** Open with the verified winning block already available at the requested byte offset. */
        suspend fun open(
            manifest: EncodedManifest,
            transport: HttpEncodedBlocks,
            endpoints: Map<HttpUrl, String>,
            position: Long,
        ): VerifiedEncodedStream {
            require(position in 0 until manifest.length)
            val index = (position / ENCODED_BLOCK_SIZE).toInt()
            val selected = transport.race(endpoints.map { (url, etag) ->
                HttpEncodedBlocks.Candidate(url, manifest.block(index, etag))
            })
            val source = Source(transport, selected.candidate.url, selected.candidate.block.strongEtag)
            return VerifiedEncodedStream(manifest, source, position, selected.prefix)
        }
    }

    override val length: Long get() = manifest.length

    private val stateLock = Any()
    private val reads = Mutex()
    private val handoffs = Mutex()
    private var source = initialSource
    private var cursor = initialPosition
    private var generation = 0L
    private var closed = false
    private var cachedIndex = if (initialBytes == null) -1 else blockIndex(initialPosition)
    private var cachedBytes = initialBytes
    private var reading: Job? = null
    private var staging: Job? = null

    override fun seek(position: Long) {
        require(position in 0..length)
        val (read, handoff) = synchronized(stateLock) {
            checkOpen()
            cursor = position
            generation++
            if (position == length || blockIndex(position) != cachedIndex) {
                releaseCached()
            }
            reading to staging
        }
        read?.cancel()
        handoff?.cancel()
    }

    /** Copies only verified bytes. A positive read can stop at a block boundary. */
    override suspend fun read(destination: ByteArray, offset: Int, count: Int): Int {
        require(offset in 0..destination.size && count in 0..destination.size - offset)
        val acceptedGeneration = synchronized(stateLock) {
            checkOpen()
            generation
        }
        return reads.withLock {
            coroutineScope {
                val job = coroutineContext[Job]!!
                val (index, provider) = synchronized(stateLock) {
                    job.ensureActive()
                    if (generation != acceptedGeneration) throw CancellationException("Encoded read superseded")
                    if (count == 0) return@coroutineScope 0
                    if (cursor == length) return@coroutineScope -1
                    val index = blockIndex(cursor)
                    if (cachedIndex == index) {
                        return@coroutineScope copy(checkNotNull(cachedBytes), destination, offset, count)
                    }
                    releaseCached()
                    reading = job
                    index to source
                }
                try {
                    val bytes = provider.fetch(index)
                    var accepted = false
                    try {
                        synchronized(stateLock) {
                            job.ensureActive()
                            if (generation != acceptedGeneration) throw CancellationException("Encoded read superseded")
                            cachedIndex = index
                            cachedBytes = bytes
                            accepted = true
                            copy(bytes, destination, offset, count)
                        }
                    } finally {
                        if (!accepted) bytes.close()
                    }
                } finally {
                    synchronized(stateLock) { reading = null }
                }
            }
        }
    }

    /**
     * Verify the alternate provider's block covering the cursor.
     * Commit at the existing offset if playback is still in that block and intent is unchanged.
     */
    suspend fun continueFrom(alternate: Source): Boolean {
        val epoch = synchronized(stateLock) {
            checkOpen()
            generation
        }
        return handoffs.withLock {
            coroutineScope {
                val job = coroutineContext[Job]!!
                val index = synchronized(stateLock) {
                    if (generation != epoch || cursor == length) return@coroutineScope false
                    staging = job
                    blockIndex(cursor)
                }
                try {
                    val bytes = alternate.fetch(index)
                    var accepted = false
                    try {
                        synchronized(stateLock) {
                            job.ensureActive()
                            if (generation != epoch || reading != null || cursor == length || blockIndex(cursor) != index) {
                                return@coroutineScope false
                            }
                            releaseCached()
                            source = alternate
                            cachedIndex = index
                            cachedBytes = bytes
                            accepted = true
                        }
                        true
                    } finally {
                        if (!accepted) bytes.close()
                    }
                } finally {
                    synchronized(stateLock) { staging = null }
                }
            }
        }
    }

    override fun close() {
        val (read, handoff) = synchronized(stateLock) {
            if (closed) return
            closed = true
            generation++
            releaseCached()
            reading to staging
        }
        read?.cancel()
        handoff?.cancel()
    }

    private suspend fun Source.fetch(index: Int): EncodedBufferPool.Payload =
        transport.read(url, manifest.block(index, etag))

    private fun checkOpen() {
        if (closed) throw IOException("Encoded stream is closed")
    }

    private fun blockIndex(position: Long): Int = (position / ENCODED_BLOCK_SIZE).toInt()

    // Caller holds stateLock and has checked the generation before exposing bytes.
    private fun copy(bytes: EncodedBufferPool.Payload, destination: ByteArray, offset: Int, count: Int): Int {
        val withinBlock = (cursor % ENCODED_BLOCK_SIZE).toInt()
        val copied = minOf(count, bytes.length - withinBlock)
        bytes.copyInto(destination, offset, withinBlock, withinBlock + copied)
        cursor += copied
        if (withinBlock + copied == bytes.length) releaseCached()
        return copied
    }

    private fun releaseCached() {
        val previous = cachedBytes
        cachedBytes = null
        cachedIndex = -1
        previous?.close()
    }
}
