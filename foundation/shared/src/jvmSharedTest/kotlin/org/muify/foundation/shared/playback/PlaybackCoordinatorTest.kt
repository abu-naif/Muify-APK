package org.muify.foundation.shared.playback

import java.io.IOException
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class PlaybackCoordinatorTest {
    private val a = PlaybackCoordinator.Track("first", "A")
    private val b = PlaybackCoordinator.Track("first", "B")

    @Test
    fun sameTrackReselectionRejectsBothOlderAttempts() = scenario {
        coordinator.select(a)
        val original = pending.receive()
        coordinator.select(b)
        val replaced = pending.receive()
        coordinator.select(a)
        val latest = pending.receive()

        val winner = latest.finish()
        val published = engine.installs.receive()
        assertEquals(winner.input, published.first)
        val oldB = replaced.finish()
        val oldA = original.finish()
        oldB.released.await()
        oldA.released.await()
        assertEquals(1, oldB.input.closes)
        assertEquals(1, oldA.input.closes)
        assertTrue(engine.installs.tryReceive().isFailure)
        assertEquals(a, coordinator.state.value.track)

        coordinator.close()
        assertEquals(1, winner.input.closes)
        assertEquals(1, winner.releases)
        assertEquals(1, engine.stops)
    }

    @Test
    fun installUsesLatestSeekAndPauseAndRejectsOldEngineEvents() = scenario {
        coordinator.select(a)
        val resolution = pending.receive()
        coordinator.seek(500)
        coordinator.seek(1_500)
        coordinator.setPlaying(false)
        resolution.finish()

        val installed = engine.installs.receive().second
        assertEquals(1_500L, installed.seekToMillis)
        assertFalse(installed.play)
        coordinator.seek(3_000)
        coordinator.seek(4_000)
        val current = checkNotNull(coordinator.state.value.intent)
        assertEquals(listOf(3_000L, 4_000L), engine.updates.map { it.seekToMillis })
        coordinator.report(installed.ticket, PlaybackCoordinator.Phase.Ready)
        coordinator.report(engine.updates.first().ticket, PlaybackCoordinator.Phase.Failed)
        assertEquals(PlaybackCoordinator.Phase.Buffering, coordinator.state.value.phase)
        coordinator.report(current.ticket, PlaybackCoordinator.Phase.Ready)
        assertEquals(PlaybackCoordinator.Phase.Ready, coordinator.state.value.phase)
        assertFalse(checkNotNull(coordinator.state.value.intent).play)
    }

    @Test
    fun stopAndAccountSwitchFenceLateResourcesAndFailures() = scenario {
        coordinator.select(a)
        val forStop = pending.receive()
        coordinator.stop()
        val stopped = forStop.finish()
        stopped.released.await()

        coordinator.select(b)
        val forOldAccount = pending.receive()
        coordinator.setAccount("second")
        val newTrack = PlaybackCoordinator.Track("second", b.id)
        coordinator.select(newTrack)
        val current = pending.receive()
        forOldAccount.fail()
        current.finish()
        engine.installs.receive()
        assertEquals(newTrack, coordinator.state.value.track)
        assertEquals(PlaybackCoordinator.Phase.Buffering, coordinator.state.value.phase)
        assertTrue(engine.installs.tryReceive().isFailure)
        assertEquals(1, stopped.input.closes)
    }

    @Test
    fun platformPauseAppliesOnlyToCurrentIntent() = scenario {
        coordinator.select(a)
        pending.receive().finish()
        val old = engine.installs.receive().second.ticket
        coordinator.seek(1_000)
        val current = checkNotNull(coordinator.state.value.intent).ticket
        coordinator.reportPaused(old)
        assertTrue(checkNotNull(coordinator.state.value.intent).play)
        coordinator.reportPaused(current)
        assertFalse(checkNotNull(coordinator.state.value.intent).play)
        assertEquals(1, engine.updates.size)
    }

    @Test
    fun shutdownWaitsForLeaseReleaseAfterLocalTeardown() = scenario {
        coordinator.select(a)
        val cleanupGate = CompletableDeferred<Unit>()
        val resource = pending.receive().finish(cleanupGate)
        engine.installs.receive()
        val shutdown = scope.async { coordinator.close() }
        resource.releasing.await()
        assertEquals(1, resource.input.closes)
        assertEquals(1, engine.stops)
        assertFalse(shutdown.isCompleted)
        cleanupGate.complete(Unit)
        shutdown.await()
        assertEquals(1, resource.releases)
    }

    @Test
    fun accountSwitchStopsInstalledSourceBeforeReleasingLease() = scenario {
        coordinator.select(a)
        val resource = pending.receive().finish()
        val ticket = engine.installs.receive().second.ticket
        coordinator.setAccount("second")
        resource.released.await()
        assertEquals(1, resource.input.closes)
        assertEquals(1, resource.releases)
        assertEquals(1, engine.stops)
        coordinator.report(ticket, PlaybackCoordinator.Phase.Ready)
        assertEquals(PlaybackCoordinator.Snapshot(), coordinator.state.value)
    }

    @Test
    fun currentPreparationFailureCanBeRetriedWithFreshAttempt() = scenario {
        coordinator.select(a)
        val firstTicket = checkNotNull(coordinator.state.value.intent).ticket
        pending.receive().fail()
        coordinator.state.first { it.phase == PlaybackCoordinator.Phase.Failed }
        coordinator.select(a)
        pending.receive().finish()
        val installed = engine.installs.receive().second
        assertTrue(installed.ticket.attempt > firstTicket.attempt)
    }

    @Test
    fun duplicateOccurrencesAdvanceOnceAndStaleEndCannotSkipEntry() = scenario {
        val queue = mutableListOf(a, a, b)
        coordinator.selectQueue(queue)
        queue.clear()
        val first = pending.receive().finish()
        val firstTicket = engine.installs.receive().second.ticket
        coordinator.report(firstTicket, PlaybackCoordinator.Phase.Ended)
        pending.receive().finish()
        val secondTicket = engine.installs.receive().second.ticket
        first.released.await()
        assertEquals(1, coordinator.state.value.index)
        assertEquals(listOf(a, a, b), coordinator.state.value.queue)
        assertTrue(secondTicket.attempt > firstTicket.attempt)
        coordinator.report(firstTicket, PlaybackCoordinator.Phase.Ended)
        assertEquals(1, coordinator.state.value.index)
        assertTrue(pending.tryReceive().isFailure)
        coordinator.report(secondTicket, PlaybackCoordinator.Phase.Ended)
        pending.receive().finish()
        val last = engine.installs.receive().second.ticket
        assertEquals(2, coordinator.state.value.index)
        coordinator.report(last, PlaybackCoordinator.Phase.Ended)
        assertEquals(PlaybackCoordinator.Phase.Ended, coordinator.state.value.phase)
        assertFalse(checkNotNull(coordinator.state.value.intent).play)
    }

    @Test
    fun repeatOneRepeatsOnEndButManualNextAdvancesAndAllWraps() = scenario {
        coordinator.selectQueue(listOf(a, b))
        pending.receive().finish()
        val ticket = engine.installs.receive().second.ticket
        coordinator.setRepeat(PlaybackCoordinator.Repeat.One)
        coordinator.report(ticket, PlaybackCoordinator.Phase.Ended)
        pending.receive().finish()
        val repeated = engine.installs.receive().second.ticket
        assertEquals(0, coordinator.state.value.index)
        assertTrue(repeated.attempt > ticket.attempt)
        coordinator.next()
        pending.receive().finish()
        val last = engine.installs.receive().second.ticket
        assertEquals(1, coordinator.state.value.index)
        coordinator.setRepeat(PlaybackCoordinator.Repeat.All)
        coordinator.report(last, PlaybackCoordinator.Phase.Ended)
        pending.receive().finish()
        engine.installs.receive()
        assertEquals(0, coordinator.state.value.index)
        coordinator.previousEntry()
        pending.receive().finish()
        engine.installs.receive()
        assertEquals(1, coordinator.state.value.index)
    }

    @Test
    fun shuffleVisitsEachOccurrenceOnceAndDisableRestoresManualOrder() = scenario {
        coordinator.selectQueue(listOf(a, a, b, a), index = 2)
        pending.receive().finish()
        engine.installs.receive()
        coordinator.setShuffled(true, kotlin.random.Random(37))
        val visited = mutableSetOf(2)
        repeat(3) {
            coordinator.next()
            pending.receive().finish()
            engine.installs.receive()
            assertTrue(visited.add(coordinator.state.value.index))
        }
        assertEquals(setOf(0, 1, 2, 3), visited)
        coordinator.next()
        assertTrue(pending.tryReceive().isFailure)
        coordinator.setShuffled(false)
        coordinator.jumpTo(1)
        pending.receive().finish()
        engine.installs.receive()
        coordinator.next()
        pending.receive().finish()
        engine.installs.receive()
        assertEquals(2, coordinator.state.value.index)
    }

    @Test
    fun replacingShuffledQueueAnchorsTheSelectedOccurrence() = scenario {
        coordinator.setShuffled(true)
        coordinator.selectQueue(listOf(a, b, a), index = 1)
        pending.receive().finish()
        engine.installs.receive()
        val visited = mutableSetOf(1)
        repeat(2) {
            coordinator.next()
            pending.receive().finish()
            engine.installs.receive()
            assertTrue(visited.add(coordinator.state.value.index))
        }
        assertEquals(setOf(0, 1, 2), visited)
        coordinator.next()
        assertTrue(pending.tryReceive().isFailure)
    }

    @Test
    fun navigationPreservesPauseAndClearFencesLateQueueCompletion() = scenario {
        coordinator.selectQueue(listOf(a, b), play = false)
        val abandoned = pending.receive()
        coordinator.next()
        val latest = pending.receive()
        coordinator.seek(2_000)
        latest.finish()
        val intent = engine.installs.receive().second
        assertFalse(intent.play)
        assertEquals(2_000L, intent.seekToMillis)
        coordinator.stop()
        abandoned.finish().released.await()
        coordinator.report(intent.ticket, PlaybackCoordinator.Phase.Ended)
        assertEquals(PlaybackCoordinator.Snapshot(), coordinator.state.value)
        assertTrue(pending.tryReceive().isFailure)
    }

    @Test
    fun queueRejectsMixedAccountsBeforeReplacingCurrentPlayback() = scenario {
        coordinator.select(a)
        pending.receive().finish()
        val ticket = engine.installs.receive().second.ticket
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            coordinator.selectQueue(listOf(a, PlaybackCoordinator.Track("second", "C")))
        }
        assertEquals(ticket, coordinator.state.value.intent?.ticket)
        assertEquals(0, engine.stops)
    }

    @Test
    fun restorationIsPausedAndRetainsExactShuffleOrder() = scenario {
        val generation = coordinator.restorationGeneration()
        assertTrue(coordinator.restoreQueue(generation, listOf(a, a, b), 1, 1234,
            PlaybackCoordinator.Repeat.All, true, listOf(1, 2, 0)))
        pending.receive().finish()
        val restored = engine.installs.receive().second
        assertFalse(restored.play)
        assertEquals(1234L, restored.seekToMillis)
        assertEquals(listOf(1, 2, 0), coordinator.state.value.shuffleOrder)
        coordinator.next()
        pending.receive().finish()
        engine.installs.receive()
        assertEquals(2, coordinator.state.value.index)
    }

    @Test
    fun stopSelectionAndAccountChangeEachFenceDelayedRestoration() = scenario {
        val beforeStop = coordinator.restorationGeneration()
        coordinator.stop()
        assertFalse(coordinator.restoreQueue(beforeStop, listOf(a), 0, 0,
            PlaybackCoordinator.Repeat.Off, false, listOf(0)))
        val beforeSelect = coordinator.restorationGeneration()
        coordinator.select(b)
        pending.receive().finish()
        engine.installs.receive()
        assertFalse(coordinator.restoreQueue(beforeSelect, listOf(a), 0, 0,
            PlaybackCoordinator.Repeat.Off, false, listOf(0)))
        val beforeAccount = coordinator.restorationGeneration()
        coordinator.setAccount("second")
        assertFalse(coordinator.restoreQueue(beforeAccount, listOf(a), 0, 0,
            PlaybackCoordinator.Repeat.Off, false, listOf(0)))
        assertEquals(PlaybackCoordinator.Snapshot(), coordinator.state.value)
    }

    @Test
    fun failedInputCloseStillStopsEngineReleasesLeaseAndFencesNewPreparation() = scenario {
        coordinator.selectQueue(listOf(a, b))
        val resource = pending.receive().finish()
        resource.input.failClose = true
        engine.installs.receive()
        coordinator.next()
        resource.released.await()
        assertEquals(1, resource.input.closes)
        assertEquals(1, engine.stops)
        assertTrue(coordinator.state.value.cleanupFailed)
        assertEquals(PlaybackCoordinator.Phase.Failed, coordinator.state.value.phase)
        assertFalse(checkNotNull(coordinator.state.value.intent).play)
        assertTrue(pending.tryReceive().isFailure)
        coordinator.select(a)
        assertTrue(pending.tryReceive().isFailure)
        coordinator.stop()
        assertTrue(coordinator.state.value.cleanupFailed)
        assertEquals(1, resource.input.closes)
    }

    @Test
    fun engineStopFailureDoesNotSkipInputCloseOrLeaseRelease() = scenario {
        coordinator.select(a)
        val resource = pending.receive().finish()
        engine.installs.receive()
        engine.failStop = true
        coordinator.stop()
        resource.released.await()
        assertEquals(1, resource.input.closes)
        assertEquals(1, engine.stops)
        assertTrue(coordinator.state.value.cleanupFailed)
        assertEquals(PlaybackCoordinator.Phase.Failed, coordinator.state.value.phase)
    }

    @Test
    fun lateUninstalledCloseFailureStopsCurrentPlaybackWithoutPublishingOldTrack() = scenario {
        coordinator.select(a)
        val old = pending.receive()
        coordinator.select(b)
        val active = pending.receive().finish()
        engine.installs.receive()
        val late = old.finish(failClose = true)
        late.released.await()
        active.released.await()
        assertEquals(b, coordinator.state.value.track)
        assertTrue(coordinator.state.value.cleanupFailed)
        assertEquals(1, late.input.closes)
        assertEquals(1, active.input.closes)
        assertEquals(1, engine.stops)
    }

    @Test
    fun indexedSystemSeekPreservesRequestedPositionAndPauseDuringPreparation() = scenario {
        coordinator.selectQueue(listOf(a, b))
        pending.receive().finish()
        engine.installs.receive()
        coordinator.jumpTo(1, play = false, atMillis = 2_500)
        pending.receive().finish()
        val intent = engine.installs.receive().second
        assertEquals(1, coordinator.state.value.index)
        assertFalse(intent.play)
        assertEquals(2_500L, intent.seekToMillis)
    }

    private fun scenario(block: suspend Harness.() -> Unit) = runBlocking {
        withTimeout(8_000) {
            val harness = Harness(this)
            try {
                harness.coordinator.setAccount("first")
                harness.block()
            } finally {
                harness.resolutions.filterNot { it.settled }.forEach { it.fail() }
                harness.coordinator.close()
            }
        }
    }

    private class Harness(val scope: CoroutineScope) {
        val pending = Channel<Pending>(Channel.UNLIMITED)
        val resolutions = mutableListOf<Pending>()
        val engine = TestEngine()
        val coordinator = PlaybackCoordinator(scope, engine, prepare = {
            suspendCoroutine { continuation ->
                val resolution = Pending(continuation)
                resolutions += resolution
                check(pending.trySend(resolution).isSuccess)
            }
        }, leaseReleaseTimeoutMillis = 2_000, onLeaseReleaseFailure = { throw AssertionError(it) })
    }

    private class Pending(private val continuation: Continuation<PlaybackCoordinator.Prepared>) {
        var settled = false
            private set

        fun fail() {
            check(!settled)
            settled = true
            continuation.resumeWithException(IOException("fixture failure"))
        }

        fun finish(gate: CompletableDeferred<Unit>? = null, failClose: Boolean = false): Resource {
            check(!settled)
            settled = true
            val resource = Resource().also { it.input.failClose = failClose }
            continuation.resume(PlaybackCoordinator.Prepared(resource.input) {
                resource.releasing.complete(Unit)
                gate?.await()
                resource.releases++
                resource.released.complete(Unit)
            })
            return resource
        }
    }

    private class Resource {
        val input = TestInput()
        val releasing = CompletableDeferred<Unit>()
        val released = CompletableDeferred<Unit>()
        var releases = 0
    }

    private class TestInput : PlaybackInput {
        var closes = 0
        var failClose = false
        override val length = 0L
        override fun seek(position: Long) = Unit
        override suspend fun read(destination: ByteArray, offset: Int, count: Int) = -1
        override fun close() {
            closes++
            if (failClose) throw IOException("fixture input close failure")
        }
    }

    private class TestEngine : PlaybackCoordinator.Engine {
        val installs = Channel<Pair<PlaybackInput, PlaybackCoordinator.Intent>>(Channel.UNLIMITED)
        val updates = mutableListOf<PlaybackCoordinator.Intent>()
        var stops = 0
        var failStop = false

        override fun install(input: PlaybackInput, intent: PlaybackCoordinator.Intent) {
            check(installs.trySend(input to intent).isSuccess)
        }

        override fun update(intent: PlaybackCoordinator.Intent, seek: Boolean) {
            assertTrue(seek)
            updates += intent
        }

        override fun stop() {
            stops++
            if (failStop) throw IOException("fixture engine stop failure")
        }
    }
}
