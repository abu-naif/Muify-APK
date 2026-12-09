package org.muify.foundation.shared.playback

import java.io.IOException
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class EncodedBlockTest {
    private val bytes = byteArrayOf(10, 20, 30)
    private val block = EncodedBlock(
        65_539, 1, "audio/mp4", "\"fixture\"",
        MessageDigest.getInstance("SHA-256").digest(bytes),
    )

    private fun read(
        status: Int = 206,
        range: String = "bytes 65536-65538/65539",
        length: String = "3",
        type: String = "audio/mp4",
        encoding: String? = null,
        etag: String = "\"fixture\"",
        payload: ByteArray = bytes,
    ) = ByteArray(bytes.size).also {
        block.readVerified(status, range, length, type, encoding, etag, payload.inputStream(), it)
    }

    @Test
    fun readsVerifiedTail() {
        assertContentEquals(bytes, read())
    }

    @Test
    fun rejectsInvalidRangeMetadata() {
        assertFailsWith<IOException> { read(status = 200) }
        assertFailsWith<IOException> { read(range = "bytes 65536-65538/65540") }
        assertFailsWith<IOException> { read(range = "bytes 65535-65537/65539") }
        assertFailsWith<IOException> { read(length = "4") }
        assertFailsWith<IOException> { read(type = "audio/webm") }
        assertFailsWith<IOException> { read(encoding = "gzip") }
        assertFailsWith<IOException> { read(etag = "W/\"fixture\"") }
    }

    @Test
    fun rejectsShortLongAndCorruptBodies() {
        assertFailsWith<IOException> { read(payload = bytes.copyOf(2)) }
        assertFailsWith<IOException> { read(payload = bytes.copyOf(4)) }
        assertFailsWith<IOException> { read(payload = byteArrayOf(10, 20, 31)) }
    }
}
