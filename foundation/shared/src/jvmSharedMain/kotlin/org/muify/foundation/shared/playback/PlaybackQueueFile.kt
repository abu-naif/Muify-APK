package org.muify.foundation.shared.playback

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One account, one writer. Stores logical identities only; never source URLs or leases. */
class PlaybackQueueFile(private val path: Path, private val account: String) {
    @Serializable
    data class Saved(
        val version: Int = 1,
        val account: String,
        val trackIds: List<String>,
        val index: Int,
        val positionMillis: Long,
        val repeat: PlaybackCoordinator.Repeat,
        val shuffled: Boolean,
        val order: List<Int>,
    ) {
        fun tracks() = trackIds.map { PlaybackCoordinator.Track(account, it) }
    }

    fun read(): Saved? {
        if (!Files.exists(path)) return null
        // Enforce the cap while reading as well as before it, including concurrent file growth.
        val bytes = Files.newInputStream(path).use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_BYTES) throw IOException("Playback snapshot is too large")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val saved = try {
            Json.decodeFromString<Saved>(bytes.toString(Charsets.UTF_8))
        } catch (failure: SerializationException) {
            throw IOException("Invalid playback snapshot", failure)
        } catch (failure: IllegalArgumentException) {
            throw IOException("Invalid playback snapshot", failure)
        }
        validate(saved)
        return saved
    }

    /** null means explicit clear. Atomic replacement is required; no unsafe fallback. */
    fun write(saved: Saved?) {
        if (saved == null) {
            Files.deleteIfExists(path)
            return
        }
        validate(saved)
        val bytes = Json.encodeToString(saved).toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) throw IOException("Playback snapshot is too large")
        val destination = path.toAbsolutePath()
        Files.createDirectories(destination.parent)
        val temporary = Files.createTempFile(destination.parent, ".muify-queue-", ".tmp")
        try {
            FileChannel.open(temporary, WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun validate(saved: Saved) {
        if (saved.version != 1 || saved.account != account || saved.trackIds.size !in 1..10_000 ||
            saved.index !in saved.trackIds.indices || saved.positionMillis < 0 ||
            saved.trackIds.any { it.isBlank() || it.length > 8192 } ||
            saved.order.size != saved.trackIds.size || saved.order.toSet() != saved.trackIds.indices.toSet() ||
            (!saved.shuffled && saved.order != saved.trackIds.indices.toList())
        ) throw IOException("Invalid playback snapshot")
    }

    private companion object {
        const val MAX_BYTES = 4 * 1024 * 1024
    }
}
