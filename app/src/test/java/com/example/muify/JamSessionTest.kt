package com.example.muify

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JamSessionTest {

    @Test
    fun jamRuntimeActiveFlagTogglesCleanly() {
        JamRuntime.active = false
        assertFalse(JamRuntime.active)
        JamRuntime.active = true
        assertTrue(JamRuntime.active)
        JamRuntime.active = false
        assertFalse(JamRuntime.active)
    }
}
