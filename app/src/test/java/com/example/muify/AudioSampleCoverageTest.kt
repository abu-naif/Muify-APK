package com.example.muify

import org.junit.Assert.*
import org.junit.Test

class AudioSampleCoverageTest {
    @Test fun requiresFiveSecondsPastAnchorAndCoverageAtAnchor() {
        val coverage = AudioSampleCoverage(10_000_000, 5_000_000)
        assertFalse(coverage.targetReached(9_980_000, 14_999_999))
        assertTrue(coverage.targetReached(9_980_000, 15_000_000))
        assertFalse(coverage.targetReached(10_000_001, 15_000_000))
    }

    @Test fun distinguishesShortTailFromUnrelatedSamplesAndRejectsGaps() {
        val coverage = AudioSampleCoverage(33_000_000, 5_000_000)
        assertTrue(coverage.canReachEnd(32_990_000, 34_990_000))
        assertFalse(coverage.targetReached(32_990_000, 34_990_000))
        assertFalse(coverage.canReachEnd(30_000_000, 31_000_000))
        assertFalse(coverage.adjacent(33_000_000, 33_300_000))
        assertFalse(coverage.adjacent(33_000_000, 32_999_999))
    }
}
