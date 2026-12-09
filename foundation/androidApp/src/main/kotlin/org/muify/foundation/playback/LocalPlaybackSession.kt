package org.muify.foundation.playback

import android.app.Application
import android.net.Uri
import android.content.Intent
import androidx.media3.common.util.UnstableApi
import androidx.annotation.OptIn
import androidx.core.net.toUri
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.CancellationException
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.withContext
import org.muify.foundation.shared.playback.PlaybackCoordinator
import org.muify.foundation.shared.playback.PlaybackQueueFile

@OptIn(UnstableApi::class)
internal class LocalPlaybackSession(
    private val application: Application,
    resolve: (suspend (PlaybackCoordinator.Track) -> PlaybackCoordinator.Prepared)? = null,
) {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var onEngineChanged: (() -> Unit)? = null
    internal val engine = Media3PlaybackEngine(application, ::onPhase, ::onPause) { onEngineChanged?.invoke() }
    internal val coordinator = PlaybackCoordinator(
        scope, engine, resolve ?: ::prepare,
        leaseReleaseTimeoutMillis = 1_000,
        onLeaseReleaseFailure = {},
    )
    val state = coordinator.state
    private val mutablePersistenceMessage = MutableStateFlow<String?>(null)
    val persistenceMessage = mutablePersistenceMessage.asStateFlow()
    private var explicitQueueCommand = false
    private var restoreReadSucceeded = false
    private val checkpoints = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val persistenceJob: Job
    private val queueFile = PlaybackQueueFile(application.noBackupFilesDir.toPath().resolve("local-queue.json"), LOCAL)

    init {
        persistenceJob = scope.launch {
            coordinator.setAccount(LOCAL)
            val generation = coordinator.restorationGeneration()
            var committed: PlaybackQueueFile.Saved? = null
            try {
                val saved = withContext(Dispatchers.IO) { queueFile.read() }
                committed = saved
                restoreReadSucceeded = true
                if (saved != null) {
                    coordinator.restoreQueue(generation, saved.tracks(), saved.index, saved.positionMillis,
                        saved.repeat, saved.shuffled, saved.order)
                }
            } catch (failure: IOException) {
                mutablePersistenceMessage.value = "Saved queue unavailable. Open audio files to continue."
            }
            merge(state, checkpoints.map { state.value }).collectLatest { snapshot ->
                // Preserve a rejected/corrupt file until an explicit open or clear replaces it.
                if (!restoreReadSucceeded && !explicitQueueCommand) return@collectLatest
                delay(250)
                val saved = savedQueue(snapshot)
                if (restoreReadSucceeded && saved == committed) return@collectLatest
                try {
                    withContext(Dispatchers.IO) { queueFile.write(saved) }
                    committed = saved
                    restoreReadSucceeded = true
                    mutablePersistenceMessage.value = null
                } catch (failure: IOException) {
                    mutablePersistenceMessage.value = "Playback history couldn’t be saved."
                }
            }
        }
    }

    private fun savedQueue(snapshot: PlaybackCoordinator.Snapshot): PlaybackQueueFile.Saved? =
        if (snapshot.index < 0) null else PlaybackQueueFile.Saved(
            account = LOCAL,
            trackIds = snapshot.queue.map { it.id },
            index = snapshot.index,
            positionMillis = if (snapshot.phase == PlaybackCoordinator.Phase.Ready ||
                snapshot.phase == PlaybackCoordinator.Phase.Buffering
            ) engine.positionMillis.coerceAtLeast(0) else snapshot.intent?.seekToMillis ?: 0,
            repeat = snapshot.repeat,
            shuffled = snapshot.shuffled,
            order = snapshot.shuffleOrder,
        )

    suspend fun open(uris: List<Uri>) {
        if (uris.isEmpty()) return
        explicitQueueCommand = true
        coordinator.setAccount(LOCAL)
        coordinator.selectQueue(uris.map { PlaybackCoordinator.Track(LOCAL, it.toString()) })
        scope.launch(Dispatchers.IO) {
                uris.forEach { uri ->
                    try {
                        application.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: SecurityException) {
                        // Some document providers grant only session access; later opens fail visibly.
                    }
                }
        }
    }

    fun checkpoint() { checkpoints.tryEmit(Unit) }

    suspend fun setPlaying(play: Boolean) {
        val snapshot = state.value
        if (play && (snapshot.phase == PlaybackCoordinator.Phase.Ended || snapshot.phase == PlaybackCoordinator.Phase.Failed) && snapshot.index >= 0) {
            coordinator.jumpTo(snapshot.index)
        } else coordinator.setPlaying(play)
    }

    suspend fun stop() {
        explicitQueueCommand = true
        coordinator.stop()
    }

    fun <T> command(block: suspend () -> T): ListenableFuture<T> {
        val result = SettableFuture.create<T>()
        val job = scope.launch {
            try { result.set(block()) } catch (cancelled: CancellationException) {
                result.cancel(false)
            } catch (failure: Exception) {
                result.setException(failure)
            }
        }
        job.invokeOnCompletion { if (!result.isDone) result.cancel(false) }
        result.addListener({ if (result.isCancelled) job.cancel() }, MoreExecutors.directExecutor())
        return result
    }

    fun close() = scope.launch {
            val saved = savedQueue(state.value)
            persistenceJob.cancel()
            try {
                coordinator.close()
            } finally {
                try {
                    engine.close()
                } finally {
                    try {
                        persistenceJob.join()
                        if (restoreReadSucceeded || explicitQueueCommand) {
                            try {
                                withContext(Dispatchers.IO) { queueFile.write(saved) }
                            } catch (_: IOException) {
                                // Keep the last atomic snapshot on write failure.
                            }
                        }
                    } finally {
                        scope.cancel()
                    }
                }
            }
    }

    private fun onPhase(ticket: PlaybackCoordinator.Ticket, phase: PlaybackCoordinator.Phase) {
        scope.launch { coordinator.report(ticket, phase) }
    }

    private fun onPause(ticket: PlaybackCoordinator.Ticket) {
        scope.launch { coordinator.reportPaused(ticket) }
    }

    private suspend fun prepare(track: PlaybackCoordinator.Track): PlaybackCoordinator.Prepared {
        var input: LocalAudioInput? = null
        try {
            return withContext(Dispatchers.IO) {
                val resolver = application.contentResolver
                val opened = LocalAudioInput.open(resolver, track.id.toUri())
                input = opened
                PlaybackCoordinator.Prepared(opened, releaseLease = {})
            }
        } catch (failure: Throwable) {
            try {
                input?.close()
            } catch (closeError: IOException) {
                failure.addSuppressed(closeError)
            }
            if (failure is SecurityException) throw IOException("Audio document access was revoked", failure)
            throw failure
        }
    }

    private companion object {
        const val LOCAL = "local-document"
    }
}
