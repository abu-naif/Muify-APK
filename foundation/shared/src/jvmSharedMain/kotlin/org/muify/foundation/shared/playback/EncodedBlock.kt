package org.muify.foundation.shared.playback

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

internal const val ENCODED_BLOCK_SIZE = 65_536

/**
 * One bounded range and its expected digest from the trusted representation manifest.
 * The caller owns the response and limits concurrent block requests.
 */
internal class EncodedBlock(
    private val representationLength: Long,
    index: Int,
    private val mimeType: String,
    val strongEtag: String,
    sha256: ByteArray,
) {
    private val digest = sha256.copyOf()
    val start = index.toLong() * ENCODED_BLOCK_SIZE
    val length: Int
    val endInclusive: Long

    init {
        require(index >= 0 && start < representationLength)
        require(digest.size == 32)
        require(strongEtag.length >= 2 && strongEtag.first() == '"' && strongEtag.last() == '"' &&
            strongEtag.substring(1, strongEtag.lastIndex).all { it == '!' || it in '#'..'~' })
        length = minOf(representationLength - start, ENCODED_BLOCK_SIZE.toLong()).toInt()
        endInclusive = start + length - 1
    }

    /** Return owned bytes only after metadata, length and payload all match. */
    fun readVerified(
        status: Int,
        contentRange: String?,
        contentLength: String?,
        contentType: String?,
        contentEncoding: String?,
        etag: String?,
        body: InputStream,
        bytes: ByteArray,
    ) {
        if (status != 206 || contentRange != "bytes $start-$endInclusive/$representationLength" ||
            contentLength != length.toString() ||
            !mimeType.equals(contentType?.substringBefore(';')?.trim(), ignoreCase = true) ||
            (contentEncoding != null && !contentEncoding.equals("identity", ignoreCase = true)) ||
            etag != strongEtag
        ) {
            throw IOException("Invalid encoded audio range")
        }

        DataInputStream(body).readFully(bytes, 0, length)
        val sha = MessageDigest.getInstance("SHA-256")
        sha.update(bytes, 0, length)
        if (body.read() != -1 || !MessageDigest.isEqual(digest, sha.digest())) {
            throw IOException("Encoded audio block does not match the manifest")
        }
    }
}
