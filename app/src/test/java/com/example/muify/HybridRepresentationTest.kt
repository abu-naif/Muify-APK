package com.example.muify

import java.io.IOException
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class HybridRepresentationTest {
    private val original = HybridRepresentation("original", "audio/webm", 65_539, null, null)
    private val first = hybridSha256(ByteArray(65_536))
    private val last = hybridSha256(byteArrayOf(1, 2, 3))
    private val fileHash = "a".repeat(64)
    private val etag = "\"sha256-$fileHash\""

    private fun manifest(
        id: String = original.id,
        length: Long = original.length,
        hashes: List<String> = listOf(first, last)
    ) = buildJsonObject {
        put("representationId", id)
        put("contentLength", length)
        put("blockSize", 65_536)
        put("hashAlgorithm", "SHA-256")
        put("fileSha256", fileHash)
        put("blockHashes", JsonArray(hashes.map(::JsonPrimitive)))
    }

    @Test fun acceptsAlignedAndShortFinalBlocks() {
        val verified = HybridManifest.parse(manifest(), original, etag)
        assertEquals(2, original.blockCount)
        assertEquals(65_536, original.blockLength(0))
        assertEquals(3, original.blockLength(1))
        assertTrue(verified.matches(0, first))
        assertTrue(verified.matches(1, last))
        assertFalse(verified.matches(1, hybridSha256(byteArrayOf(1, 2, 4))))
    }

    @Test fun rejectsWrongIdentityLengthCountAndEtag() {
        val bad = listOf(manifest(id = "converted"), manifest(length = 65536), manifest(hashes = listOf(first)))
        for (payload in bad) {
            assertThrows(IOException::class.java) { HybridManifest.parse(payload, original, etag) }
        }
        assertThrows(IOException::class.java) { HybridManifest.parse(manifest(), original, "wrong") }
    }
}
