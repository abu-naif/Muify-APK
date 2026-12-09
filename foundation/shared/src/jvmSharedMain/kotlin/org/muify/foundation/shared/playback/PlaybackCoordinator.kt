package org.muify.foundation.shared.playback

import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

interface PlaybackInput : AutoCloseable {
    val length: Long
    fun seek(position: Long)
    suspend fun read(destination: ByteArray, offset: Int, count: Int): Int
}

/** Serializes control intent and keeps prepared data and leases tied to their attempt. */
class PlaybackCoordinator(
    parent: CoroutineScope,
    private val engine: Engine,
    private val prepare: suspend (Track) -> Prepared,
    private val leaseReleaseTimeoutMillis: Long,
    private val onLeaseReleaseFailure: (IOException) -> Unit,
) {
    data class Track(val account: String, val id: String)
    data class Ticket(val attempt: Long, val revision: Long)
    data class Intent(val ticket: Ticket, val seekToMillis: Long, val play: Boolean)
    enum class Repeat { Off, All, One }
    enum class Phase { Idle, Preparing, Buffering, Ready, Ended, Failed }

    data class Snapshot(
        val track: Track? = null,
        val intent: Intent? = null,
        val phase: Phase = Phase.Idle,
        val queue: List<Track> = emptyList(),
        val index: Int = -1,
        val repeat: Repeat = Repeat.Off,
        val shuffled: Boolean = false,
        val shuffleOrder: List<Int> = emptyList(),
        val cleanupFailed: Boolean = false,
    )

    data class Prepared(
        val input: PlaybackInput,
        val maintainLease: suspend () -> Unit = { awaitCancellation() },
        val releaseLease: suspend () -> Unit,
    )

    /**
     * Adapters apply control commands in order and fence asynchronous work by ticket.
     * They report events outside these calls. Stop returns after detaching the input.
     */
    interface Engine {
        fun install(input: PlaybackInput, intent: Intent)
        fun update(intent: Intent, seek: Boolean)
        fun stop()
    }

    private val lifetime = SupervisorJob(parent.coroutineContext[Job])
    private val scope = CoroutineScope(parent.coroutineContext + lifetime)
    private val control = Mutex()
    private val liveAttempts = Semaphore(3)
    private val mutableState = MutableStateFlow(Snapshot())
    val state = mutableState.asStateFlow()
    private var account: String? = null
    private var generation = 0L
    private var traversal: List<Int> = emptyList()
    private var attempt: Job? = null
    private var input: PlaybackInput? = null
    private var closed = false
    private var localCleanupFailure: IOException? = null

    init {
        require(leaseReleaseTimeoutMillis > 0)
    }

    suspend fun setAccount(account: String?) = control.withLock {
        check(!closed && lifetime.isActive)
        if (this.account != account) {
            generation++
            this.account = account
            invalidate(Snapshot())
        }
    }

    suspend fun select(track: Track, play: Boolean = true, atMillis: Long = 0) =
        selectQueue(listOf(track), 0, play, atMillis)

    suspend fun selectQueue(tracks: List<Track>, index: Int = 0, play: Boolean = true, atMillis: Long = 0) = control.withLock {
        check(!closed && lifetime.isActive)
        require(tracks.isNotEmpty() && index in tracks.indices && atMillis >= 0)
        require(tracks.all { it.account == account })
        setQueue(tracks, index, play, atMillis, mutableState.value)
    }

    private fun setQueue(tracks: List<Track>, index: Int, play: Boolean, atMillis: Long, current: Snapshot, order: List<Int>? = null) {
        // Snapshot the caller's list once; later position/control changes reuse it.
        val queue = tracks.toList()
        traversal = order?.toList() ?: if (current.shuffled) {
            listOf(index) + queue.indices.filter { it != index }.shuffled()
        } else queue.indices.toList()
        startSelection(current.copy(queue = queue, index = index, shuffleOrder = traversal), index, play, atMillis)
    }

    /** Capture before asynchronous storage reads. Any later selection, account change or stop wins. */
    suspend fun restorationGeneration(): Long = control.withLock { generation }

    suspend fun restoreQueue(
        expectedGeneration: Long,
        tracks: List<Track>,
        index: Int,
        atMillis: Long,
        repeat: Repeat,
        shuffled: Boolean,
        order: List<Int>,
    ): Boolean = control.withLock {
        check(!closed && lifetime.isActive)
        if (generation != expectedGeneration || mutableState.value.phase != Phase.Idle) return@withLock false
        require(tracks.isNotEmpty() && index in tracks.indices && atMillis >= 0)
        require(tracks.all { it.account == account })
        require(order.size == tracks.size && order.toSet() == tracks.indices.toSet())
        require(shuffled || order == tracks.indices.toList())
        setQueue(tracks, index, play = false, atMillis,
            mutableState.value.copy(repeat = repeat, shuffled = shuffled), order)
        true
    }

    suspend fun jumpTo(index: Int, play: Boolean = true, atMillis: Long = 0) = control.withLock {
        check(!closed && lifetime.isActive)
        val current = mutableState.value
        require(index in current.queue.indices && atMillis >= 0)
        startSelection(current, index, play, atMillis)
    }

    /** Explicit navigation ignores repeat-one, as in the original Media3 controller. */
    suspend fun next() = control.withLock {
        check(!closed && lifetime.isActive)
        generation++
        val current = mutableState.value
        neighbour(current, 1)?.let { startSelection(current, it, current.intent?.play == true) }
        Unit
    }

    /** Moves to the previous entry; platform restart-at-position policy is separate. */
    suspend fun previousEntry() = control.withLock {
        check(!closed && lifetime.isActive)
        generation++
        val current = mutableState.value
        neighbour(current, -1)?.let { startSelection(current, it, current.intent?.play == true) }
        Unit
    }

    suspend fun setRepeat(repeat: Repeat) = control.withLock {
        check(!closed && lifetime.isActive)
        generation++
        mutableState.value = mutableState.value.copy(repeat = repeat)
    }

    suspend fun setShuffled(enabled: Boolean, random: Random = Random.Default) = control.withLock {
        check(!closed && lifetime.isActive)
        generation++
        val current = mutableState.value
        if (current.shuffled == enabled) return@withLock
        // Anchor the current entry first when enabling shuffle, then visit every other occurrence.
        traversal = if (enabled && current.index >= 0) {
            listOf(current.index) + current.queue.indices.filter { it != current.index }.shuffled(random)
        } else current.queue.indices.toList()
        mutableState.value = current.copy(shuffled = enabled, shuffleOrder = traversal)
    }

    private fun neighbour(current: Snapshot, direction: Int): Int? {
        if (current.index < 0) return null
        val at = traversal.indexOf(current.index)
        val next = at + direction
        return when {
            next in traversal.indices -> traversal[next]
            current.repeat == Repeat.All && traversal.isNotEmpty() ->
                traversal[if (direction > 0) 0 else traversal.lastIndex]
            else -> null
        }
    }

    // Called under control, including EOF transitions so stale events cannot advance the queue.
    private fun startSelection(current: Snapshot, index: Int, play: Boolean, atMillis: Long = 0) {
        val track = current.queue[index]
        val id = ++generation
        invalidate(current.copy(track = track, index = index,
            intent = Intent(Ticket(id, 0), atMillis, play), phase = Phase.Preparing))
        if (localCleanupFailure != null) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            liveAttempts.withPermit { prepareAttempt(track, id) }
        }
        attempt = job
        job.start()
    }

    suspend fun seek(positionMillis: Long) {
        require(positionMillis >= 0)
        revise(seek = true) { it.copy(seekToMillis = positionMillis) }
    }

    suspend fun setPlaying(play: Boolean) = revise(seek = false) { it.copy(play = play) }

    suspend fun stop() = control.withLock {
        if (!closed) {
            generation++
            invalidate(Snapshot())
        }
    }

    suspend fun reportPaused(ticket: Ticket) = control.withLock {
        val current = mutableState.value
        val intent = current.intent ?: return@withLock
        if (input != null && intent.ticket == ticket && intent.play) {
            mutableState.value = current.copy(intent = intent.copy(play = false))
        }
    }

    suspend fun report(ticket: Ticket, phase: Phase) = control.withLock {
        val current = mutableState.value
        val intent = current.intent ?: return@withLock
        if (input == null || intent.ticket != ticket) return@withLock
        when (phase) {
            Phase.Buffering, Phase.Ready -> mutableState.value = current.copy(phase = phase)
            Phase.Ended -> {
                val next = if (current.repeat == Repeat.One) current.index else neighbour(current, 1)
                if (next != null) startSelection(current, next, intent.play)
                else invalidate(current.copy(intent = intent.copy(play = false), phase = phase))
            }
            Phase.Failed -> invalidate(current.copy(intent = intent.copy(play = false), phase = phase))
            else -> throw IllegalArgumentException("Invalid engine phase: $phase")
        }
    }

    suspend fun close() = withContext(NonCancellable) {
        try {
            control.withLock {
                if (!closed) {
                    closed = true
                    invalidate(Snapshot())
                }
            }
        } finally {
            lifetime.cancel()
            lifetime.join()
        }
    }

    private suspend fun revise(seek: Boolean, change: (Intent) -> Intent) = control.withLock {
        generation++
        val current = mutableState.value
        val old = current.intent ?: return@withLock
        if (attempt == null) return@withLock
        val next = change(old)
        if (!seek && next == old) return@withLock
        val revised = next.copy(ticket = old.ticket.copy(revision = old.ticket.revision + 1))
        mutableState.value = current.copy(intent = revised, phase = if (seek && input != null) Phase.Buffering else current.phase)
        if (input != null) {
            try {
                engine.update(revised, seek)
            } catch (failure: IOException) {
                invalidate(current.copy(intent = revised.copy(play = false), phase = Phase.Failed))
            }
        }
    }

    private suspend fun prepareAttempt(track: Track, id: Long) {
        var prepared: Prepared? = null
        var installed = false
        try {
            prepared = prepare(track)
            control.withLock {
                currentCoroutineContext().ensureActive()
                val current = mutableState.value
                val intent = current.intent ?: return
                if (intent.ticket.attempt != id) return
                input = prepared.input
                installed = true
                engine.install(prepared.input, intent)
                mutableState.value = current.copy(phase = Phase.Buffering)
            }
            prepared.maintainLease()
            throw IOException("Playback lease maintenance ended")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            control.withLock {
                val current = mutableState.value
                val intent = current.intent ?: return@withLock
                if (intent.ticket.attempt == id) {
                    invalidate(current.copy(intent = intent.copy(play = false), phase = Phase.Failed))
                }
            }
        } finally {
            withContext(NonCancellable) {
                try {
                    control.withLock {
                        if (attempt != null && mutableState.value.intent?.ticket?.attempt == id) {
                            invalidate(Snapshot())
                        }
                    }
                    if (!installed) {
                        try {
                            prepared?.input?.close()
                        } catch (failure: IOException) {
                            control.withLock {
                                recordLocalCleanupFailure(failure)
                                invalidate(mutableState.value)
                            }
                        }
                    }
                } finally {
                    if (prepared != null) {
                        try {
                            withTimeout(leaseReleaseTimeoutMillis) { prepared.releaseLease() }
                        } catch (timeout: TimeoutCancellationException) {
                            onLeaseReleaseFailure(IOException("Playback lease release timed out", timeout))
                        } catch (failure: IOException) {
                            onLeaseReleaseFailure(failure)
                        }
                    }
                }
            }
        }
    }

    // Called under control. Closing input first wakes reads that may be delaying engine stop.
    private fun invalidate(next: Snapshot) {
        val previous = input
        input = null
        val previousAttempt = attempt
        attempt = null
        try {
            if (previous != null) {
                try {
                    previous.close()
                } catch (failure: IOException) {
                    recordLocalCleanupFailure(failure)
                } finally {
                    try {
                        engine.stop()
                    } catch (failure: IOException) {
                        recordLocalCleanupFailure(failure)
                    }
                }
            }
        } finally {
            previousAttempt?.cancel()
            mutableState.value = if (localCleanupFailure == null) next else next.copy(
                phase = Phase.Failed, intent = next.intent?.copy(play = false), cleanupFailed = true,
            )
        }
    }

    private fun recordLocalCleanupFailure(failure: IOException) {
        val prior = localCleanupFailure
        if (prior == null) localCleanupFailure = failure else if (prior !== failure) prior.addSuppressed(failure)
    }
}
