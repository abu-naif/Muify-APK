package org.muify.foundation.shared

import kotlinx.serialization.Serializable

@Serializable
data class FoundationState(val hasStarted: Boolean = false) {
    fun start(): FoundationState = copy(hasStarted = true)
    fun reset(): FoundationState = FoundationState()
}
