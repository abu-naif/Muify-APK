package org.muify.foundation.shared

import kotlin.test.*

class FoundationStateTest {
    @Test fun startIsIdempotentAndDoesNotMutatePreviousSnapshot() {
        val original = FoundationState()
        val started = original.start()
        assertFalse(original.hasStarted)
        assertTrue(started.hasStarted)
        assertEquals(started, started.start())
    }
    @Test fun resetReturnsInitialState() {
        assertEquals(FoundationState(), FoundationState().start().reset())
    }
}
