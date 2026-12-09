package org.muify.foundation.shared

import java.nio.file.Files
import kotlin.test.*

class FoundationStateFileTest {
    @Test fun missingSnapshotDefaultsAndAtomicReplacementRoundTrips() {
        val directory = Files.createTempDirectory("muify-foundation-test")
        try {
            val store = FoundationStateFile(directory.resolve("state.json"))
            assertEquals(FoundationState(), store.read())
            store.write(FoundationState().start())
            assertTrue(store.read().hasStarted)
            store.write(FoundationState())
            assertFalse(store.read().hasStarted)
            Files.list(directory).use { assertEquals(1L, it.count()) }
        } finally {
            Files.walk(directory).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach(Files::delete)
            }
        }
    }
    @Test fun corruptSnapshotIsReportedRatherThanSilentlyOverwritten() {
        val directory = Files.createTempDirectory("muify-foundation-test")
        val path = directory.resolve("state.json")
        try {
            Files.writeString(path, "invalid-json")
            assertFails { FoundationStateFile(path).read() }
            assertEquals("invalid-json", Files.readString(path))
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(directory)
        }
    }
}
