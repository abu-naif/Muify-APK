package org.muify.foundation.shared

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Experimental single-writer snapshot. Atomic replacement must be supported by the filesystem. */
class FoundationStateFile(private val path: Path) {
    fun read(): FoundationState =
        if (Files.exists(path)) Json.decodeFromString(String(Files.readAllBytes(path), Charsets.UTF_8)) else FoundationState()

    fun write(state: FoundationState) {
        val destination = path.toAbsolutePath()
        val directory = destination.parent
        Files.createDirectories(directory)
        val temporary = Files.createTempFile(directory, ".muify-", ".tmp")
        try {
            Files.write(temporary, Json.encodeToString(state).toByteArray(Charsets.UTF_8))
            Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}
