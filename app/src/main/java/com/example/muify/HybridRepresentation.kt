package com.example.muify

import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.serialization.json.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Response

internal const val HYBRID_BLOCK_SIZE = 65_536
private const val MAX_ORIGINAL_LENGTH = 64L * 1024 * 1024
private val digestPattern = Regex("[0-9a-f]{64}")

internal data class HybridRepresentation(
    val id: String,
    val mimeType: String,
    val length: Long,
    val source: HttpUrl?,
    val sourceEtag: String?
) {
    val blockCount: Int get() = ((length + HYBRID_BLOCK_SIZE - 1) / HYBRID_BLOCK_SIZE).toInt()

    fun blockLength(index: Int): Int {
        require(index in 0 until blockCount)
        return minOf(HYBRID_BLOCK_SIZE.toLong(), length - index.toLong() * HYBRID_BLOCK_SIZE).toInt()
    }

    companion object {
        fun parse(json: JsonObject, formats: Set<String>, nowMs: Long): HybridRepresentation {
            val id = json.hybridText("id").orEmpty()
            val format = "${json.hybridText("container")}/${json.hybridText("codec")}"
            val mime = when (format) {
                "m4a/aac" -> "audio/mp4"
                "webm/opus" -> "audio/webm"
                else -> throw IOException("Unsupported original audio format")
            }
            val length = json.hybridNumber("contentLength")
            if (!id.matches(Regex("[A-Za-z0-9_-]{1,128}")) || format !in formats ||
                mime != json.hybridText("mimeType") || length !in 1..MAX_ORIGINAL_LENGTH ||
                json.hybridNumber("blockSize") != HYBRID_BLOCK_SIZE.toLong()
            ) throw IOException("Invalid original audio representation")

            val source = json.hybridText("sourceUrl")?.toHttpUrlOrNull()?.takeIf {
                val expiry = json.hybridText("expiresAt")?.let { value ->
                    runCatching {
                        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT).apply {
                            isLenient = false
                        }.parse(value)?.time
                    }.getOrNull()
                }
                it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() &&
                    (it.host == "googlevideo.com" || it.host.endsWith(".googlevideo.com")) &&
                    expiry != null && expiry > nowMs &&
                    (json["sourceHeaders"] as? JsonObject)?.isEmpty() == true
            }
            val validator = json.hybridText("upstreamValidator")
            if (validator != null && !validator.matches(Regex("\"[!#-~]*\""))) {
                throw IOException("Invalid upstream validator")
            }
            return HybridRepresentation(id, mime, length, source, validator)
        }
    }
}

internal class HybridManifest private constructor(
    val representationId: String, val etag: String, private val hashes: List<String>
) {
    fun matches(index: Int, digest: String): Boolean = hashes.getOrNull(index) == digest

    companion object {
        fun parse(json: JsonObject, representation: HybridRepresentation, etag: String?): HybridManifest {
            val file = json.hybridText("fileSha256").orEmpty()
            val blocks = json["blockHashes"] as? JsonArray
            if (json.hybridText("representationId") != representation.id ||
                json.hybridNumber("contentLength") != representation.length ||
                json.hybridNumber("blockSize") != HYBRID_BLOCK_SIZE.toLong() ||
                json.hybridText("hashAlgorithm") != "SHA-256" || !digestPattern.matches(file) ||
                etag != "\"sha256-$file\"" || blocks?.size != representation.blockCount
            ) throw IOException("Invalid original audio manifest")
            val hashes = blocks.map {
                val hash = (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.contentOrNull
                if (hash == null || !digestPattern.matches(hash)) throw IOException("Invalid manifest block digest")
                hash
            }
            return HybridManifest(representation.id, etag, hashes)
        }
    }
}

internal fun hybridSha256(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return buildString(digest.size * 2) {
        val hex = "0123456789abcdef"
        for (byte in digest) {
            val value = byte.toInt() and 255
            append(hex[value ushr 4])
            append(hex[value and 15])
        }
    }
}

internal fun Response.validateHybridRange(
    start: Long, end: Long, representation: HybridRepresentation, etag: String?
) {
    val encoding = header("Content-Encoding")
    if (code != 206 || header("Content-Range") != "bytes $start-$end/${representation.length}" ||
        header("Content-Length")?.toLongOrNull() != end - start + 1 ||
        header("Content-Type")?.substringBefore(';')?.trim()?.equals(representation.mimeType, true) != true ||
        (encoding != null && !encoding.equals("identity", true)) ||
        (etag != null && header("ETag") != etag)
    ) throw IOException("Invalid original audio range response")
}

internal fun JsonObject.hybridText(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.contentOrNull

private fun JsonObject.hybridNumber(key: String): Long =
    (get(key) as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.longOrNull ?: -1
