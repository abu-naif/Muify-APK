package org.muify.foundation.shared.playback

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.sync.Semaphore

/** Counts fixed-size payload buffers from HTTP admission through decoder consumption. */
internal class EncodedBufferPool(capacity: Int) {
    companion object {
        val process = EncodedBufferPool(16) // 1 MiB of encoded payload storage
    }

    private val permits = Semaphore(capacity)
    private val idle = ArrayDeque<ByteArray>()

    suspend fun acquire(length: Int): Payload {
        require(length in 1..ENCODED_BLOCK_SIZE)
        permits.acquire()
        try {
            val buffer = synchronized(idle) { idle.removeLastOrNull() } ?: ByteArray(ENCODED_BLOCK_SIZE)
            return Payload(this, buffer, length)
        } catch (failure: Throwable) {
            permits.release()
            throw failure
        }
    }

    private fun recycle(buffer: ByteArray) {
        synchronized(idle) { idle.addLast(buffer) }
        permits.release()
    }

    /** Single-owner handle. A closed payload gives up access to its reusable storage. */
    class Payload internal constructor(
        private val pool: EncodedBufferPool,
        buffer: ByteArray,
        val length: Int,
    ) : AutoCloseable {
        private val owned = AtomicReference<ByteArray?>(buffer)
        internal fun buffer(): ByteArray = checkNotNull(owned.get())

        fun copyInto(destination: ByteArray, offset: Int, start: Int, end: Int) {
            require(start in 0..end && end <= length)
            buffer().copyInto(destination, offset, start, end)
        }

        override fun close() {
            owned.getAndSet(null)?.let(pool::recycle)
        }
    }
}
