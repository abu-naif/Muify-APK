package com.example.muify

import org.junit.Assert.assertEquals
import org.junit.Test

class DataSaverPolicyTest {
    @Test
    fun cellularEvictsPartialPlaybackEvenPastHalfway() {
        assertEquals(
            CacheRetentionAction.EVICT,
            decideCacheRetention(
                isMetered = true,
                reachedEnd = false,
                playedMs = 150_000L,
                durationMs = 200_000L,
                playedFromServer = true
            )
        )
        assertEquals(
            CacheRetentionAction.EVICT,
            decideCacheRetention(
                isMetered = true,
                reachedEnd = false,
                playedMs = 180_000L,
                durationMs = 200_000L,
                playedFromServer = false
            )
        )
    }

    @Test
    fun cellularKeepsOnlyFullyPlayedTrackWithoutServerRedownload() {
        assertEquals(
            CacheRetentionAction.KEEP,
            decideCacheRetention(
                isMetered = true,
                reachedEnd = true,
                playedMs = 200_000L,
                durationMs = 200_000L,
                playedFromServer = true
            )
        )
        assertEquals(
            CacheRetentionAction.KEEP,
            decideCacheRetention(
                isMetered = true,
                reachedEnd = false,
                playedMs = 192_000L,
                durationMs = 200_000L,
                playedFromServer = false
            )
        )
    }

    @Test
    fun wifiKeepsAtHalfwayAndNeverRedownloadsNewPipeFromServer() {
        assertEquals(
            CacheRetentionAction.EVICT,
            decideCacheRetention(
                isMetered = false,
                reachedEnd = false,
                playedMs = 80_000L,
                durationMs = 200_000L,
                playedFromServer = true
            )
        )
        assertEquals(
            CacheRetentionAction.KEEP_AND_FINISH_SERVER,
            decideCacheRetention(
                isMetered = false,
                reachedEnd = false,
                playedMs = 100_000L,
                durationMs = 200_000L,
                playedFromServer = true
            )
        )
        assertEquals(
            CacheRetentionAction.KEEP,
            decideCacheRetention(
                isMetered = false,
                reachedEnd = true,
                playedMs = 200_000L,
                durationMs = 200_000L,
                playedFromServer = false
            )
        )
    }
}
