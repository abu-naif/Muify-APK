package org.muify.foundation.playback

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.session.SessionResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.muify.foundation.shared.playback.PlaybackCoordinator

/** UI connection only. Releasing it never stops service-owned audio. */
@OptIn(UnstableApi::class)
internal class LocalPlaybackModel(application: Application) : AndroidViewModel(application) {
    data class UiState(
        val phase: PlaybackCoordinator.Phase = PlaybackCoordinator.Phase.Idle,
        val playing: Boolean = false,
        val index: Int = -1,
        val queueSize: Int = 0,
        val shuffled: Boolean = false,
        val repeat: String = "off",
    )
    private val mutableState = MutableStateFlow(UiState())
    val state = mutableState.asStateFlow()
    private val message = MutableStateFlow<String?>(null)
    val persistenceMessage = message.asStateFlow()
    private val executor = ContextCompat.getMainExecutor(application)
    private var controller: MediaController? = null
    private var pendingSelection: List<Uri>? = null
    private var pendingStop = false
    private var cleared = false
    private var commandGeneration = 0L
    private val connection = MediaController.Builder(application,
        SessionToken(application, ComponentName(application, LocalPlaybackService::class.java)))
        .setListener(object : MediaController.Listener {
            override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                message.value = controller.playerError?.message ?: extras.getString(LocalPlaybackService.PERSISTENCE_MESSAGE)
            }
            override fun onDisconnected(controller: MediaController) {
                if (cleared) return
                this@LocalPlaybackModel.controller = null
                mutableState.value = UiState(phase = PlaybackCoordinator.Phase.Failed)
                message.value = "Playback service disconnected. Reopen Muify to reconnect."
            }
        }).buildAsync()

    init {
        connection.addListener({
            if (!cleared) {
                try {
                    val connected = connection.get()
                    controller = connected
                    connected.addListener(object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) = publish()
                    })
                    message.value = connected.sessionExtras.getString(LocalPlaybackService.PERSISTENCE_MESSAGE)
                    if (pendingStop) connected.stop()
                    pendingSelection?.let(::open)
                    pendingSelection = null
                    publish()
                } catch (_: Exception) {
                    mutableState.value = UiState(phase = PlaybackCoordinator.Phase.Failed)
                    message.value = "Couldn’t connect to playback. Reopen Muify to retry."
                }
            }
        }, executor)
    }

    fun open(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val generation = ++commandGeneration
        pendingStop = false
        val player = controller
        if (player == null) { pendingSelection = uris.toList(); return }
        val result = player.sendCustomCommand(LocalPlaybackService.OPEN, Bundle().apply {
            putStringArrayList(LocalPlaybackService.DOCUMENTS, ArrayList(uris.map(Uri::toString)))
        })
        result.addListener({
            if (!cleared && commandGeneration == generation) {
                try {
                    if (result.get().resultCode != SessionResult.RESULT_SUCCESS) {
                        message.value = "Couldn’t open these audio documents."
                    }
                } catch (_: Exception) { message.value = "Couldn’t open these audio documents." }
            }
        }, executor)
    }

    fun toggle() { controller?.let { if (it.playWhenReady) it.pause() else it.play() } }
    fun seekBy(milliseconds: Long) { controller?.let { it.seekTo((it.currentPosition + milliseconds).coerceAtLeast(0)) } }
    fun next() { controller?.seekToNextMediaItem() }
    fun previousEntry() { controller?.seekToPreviousMediaItem() }
    fun shuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
    fun repeat() { controller?.let {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    } }
    fun stop() {
        commandGeneration++
        pendingSelection = null
        pendingStop = true
        controller?.stop()
    }

    private fun publish() {
        val player = controller ?: return
        val count = player.mediaItemCount
        mutableState.value = UiState(
            phase = when {
                player.playerError != null -> PlaybackCoordinator.Phase.Failed
                count == 0 -> PlaybackCoordinator.Phase.Idle
                player.playbackState == Player.STATE_BUFFERING -> PlaybackCoordinator.Phase.Buffering
                player.playbackState == Player.STATE_READY -> PlaybackCoordinator.Phase.Ready
                player.playbackState == Player.STATE_ENDED -> PlaybackCoordinator.Phase.Ended
                else -> PlaybackCoordinator.Phase.Preparing
            },
            playing = player.playWhenReady,
            index = if (count == 0) -1 else player.currentMediaItemIndex,
            queueSize = count,
            shuffled = player.shuffleModeEnabled,
            repeat = when (player.repeatMode) {
                Player.REPEAT_MODE_ALL -> "all"
                Player.REPEAT_MODE_ONE -> "one"
                else -> "off"
            },
        )
        message.value = player.playerError?.message ?: player.sessionExtras.getString(LocalPlaybackService.PERSISTENCE_MESSAGE)
    }

    override fun onCleared() {
        cleared = true
        controller = null
        MediaController.releaseFuture(connection)
    }
}
