package org.muify.foundation.shared.playback

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class PlaybackQueueFileTest {
    private val saved = PlaybackQueueFile.Saved(
        account = "local-document", trackIds = listOf("document:a", "document:a", "document:b"),
        index = 1, positionMillis = 1234, repeat = PlaybackCoordinator.Repeat.All,
        shuffled = true, order = listOf(1, 2, 0),
    )

    @Test
    fun atomicSnapshotPreservesDuplicateEntriesOrderAndPositionAndExplicitClear() = directory { path ->
        val file = PlaybackQueueFile(path, saved.account)
        assertNull(file.read())
        file.write(saved)
        assertEquals(saved, file.read())
        file.write(saved.copy(positionMillis = 2345))
        assertEquals(2345L, file.read()?.positionMillis)
        Files.list(path.parent).use { assertEquals(1, it.count().toInt()) }
        file.write(null)
        assertNull(file.read())
    }

    @Test
    fun corruptionAndFutureVersionAreReportedWithoutChangingTheFile() = directory { path ->
        val file = PlaybackQueueFile(path, saved.account)
        for (content in listOf("{broken", Json.encodeToString(saved.copy(version = 2)))) {
            Files.writeString(path, content)
            assertFailsWith<IOException> { file.read() }
            assertEquals(content, Files.readString(path))
        }
    }

    @Test
    fun accountMismatchAndInvalidTraversalCannotReplaceCommittedSnapshot() = directory { path ->
        val file = PlaybackQueueFile(path, saved.account)
        file.write(saved)
        assertFailsWith<IOException> { PlaybackQueueFile(path, "other").read() }
        for (bad in listOf(saved.copy(account = "other"), saved.copy(index = -1),
            saved.copy(positionMillis = -1), saved.copy(order = listOf(0, 0, 1)),
            saved.copy(shuffled = false), saved.copy(trackIds = emptyList()))) {
            assertFailsWith<IOException> { file.write(bad) }
            assertEquals(saved, file.read())
        }
    }

    @Test
    fun oversizedSnapshotIsRejectedBeforeParsing() = directory { path ->
        Files.newOutputStream(path).use { out ->
            val chunk = ByteArray(8192) { ' '.code.toByte() }
            repeat(513) { out.write(chunk) }
        }
        assertFailsWith<IOException> { PlaybackQueueFile(path, saved.account).read() }
        assertEquals(513L * 8192, Files.size(path))
    }

    private fun directory(test: (Path) -> Unit) {
        val directory = Files.createTempDirectory("muify-queue-test")
        try { test(directory.resolve("queue.json")) } finally {
            Files.walk(directory).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }
}
