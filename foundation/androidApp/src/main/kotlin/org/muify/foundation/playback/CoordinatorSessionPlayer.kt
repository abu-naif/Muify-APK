package org.muify.foundation.playback

import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ForwardingTimeline
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.launch
import org.muify.foundation.shared.playback.PlaybackCoordinator

/** Session projection only. The coordinator is the sole command and queue authority. */
@OptIn(UnstableApi::class)
internal class CoordinatorSessionPlayer(private val owner: LocalPlaybackSession) : SimpleBasePlayer(Looper.getMainLooper()) {
    private val handler = Handler(Looper.getMainLooper())
    private var observedQueue: List<PlaybackCoordinator.Track>? = null
    private var queueEpoch = 0L
    private var items = emptyList<MediaItemData>()
    private var baseTimeline: Timeline = Timeline.EMPTY
    private var lastDurationIndex = -1
    private var lastDuration = C.TIME_UNSET
    private var lastAttempt: Long? = null
    private var position: LivePositionSupplier? = null
    private val refresh = Runnable { invalidateState() }
    private val observer = owner.scope.launch { owner.state.collect { invalidateState() } }

    init {
        owner.onEngineChanged = { handler.removeCallbacks(refresh); handler.post(refresh) }
    }

    override fun getState(): State {
        val snapshot = owner.state.value
        if (observedQueue !== snapshot.queue) {
            observedQueue = snapshot.queue
            queueEpoch++
            items = snapshot.queue.indices.map { index ->
                val uid = "$queueEpoch:$index"
                MediaItemData.Builder(uid).setMediaItem(
                    MediaItem.Builder().setMediaId(uid).setMediaMetadata(
                        MediaMetadata.Builder().setTitle("Track ${index + 1}").setIsPlayable(true).build()
                    ).build()
                ).setIsSeekable(true).build()
            }
            baseTimeline = State.Builder().setPlaylist(items).build().timeline
            lastDurationIndex = -1
            lastDuration = C.TIME_UNSET
        }
        val active = snapshot.phase == PlaybackCoordinator.Phase.Ready || snapshot.phase == PlaybackCoordinator.Phase.Buffering
        val duration = if (active) owner.engine.durationMillis else C.TIME_UNSET
        if (snapshot.index in items.indices && duration >= 0 &&
            (lastDurationIndex != snapshot.index || lastDuration != duration)
        ) {
            items = items.toMutableList().apply {
                set(snapshot.index, get(snapshot.index).buildUpon().setDurationUs(duration * 1000).build())
            }
            baseTimeline = State.Builder().setPlaylist(items).build().timeline
            lastDurationIndex = snapshot.index
            lastDuration = duration
        }
        val attempt = snapshot.intent?.ticket?.attempt
        if (attempt != lastAttempt) {
            position?.disconnect(owner.engine.positionMillis)
            position = LivePositionSupplier { owner.engine.positionMillis }
            lastAttempt = attempt
        }
        val commands = Player.Commands.Builder().addAll(
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE,
            Player.COMMAND_GET_METADATA, Player.COMMAND_GET_AUDIO_ATTRIBUTES,
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP,
            Player.COMMAND_SET_REPEAT_MODE, Player.COMMAND_SET_SHUFFLE_MODE, Player.COMMAND_RELEASE,
        )
        if (snapshot.index >= 0 && !snapshot.cleanupFailed) commands.addAll(
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
            Player.COMMAND_SEEK_TO_MEDIA_ITEM, Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
        )
        val phase = when (snapshot.phase) {
            PlaybackCoordinator.Phase.Idle, PlaybackCoordinator.Phase.Failed -> Player.STATE_IDLE
            PlaybackCoordinator.Phase.Preparing, PlaybackCoordinator.Phase.Buffering -> Player.STATE_BUFFERING
            PlaybackCoordinator.Phase.Ready -> Player.STATE_READY
            PlaybackCoordinator.Phase.Ended -> Player.STATE_ENDED
        }
        val timeline = QueueTimeline(baseTimeline, snapshot.shuffleOrder)
        return State.Builder().setAvailableCommands(commands.build())
            .setPlaylist(timeline, Tracks.EMPTY, null)
            .setCurrentMediaItemIndex(snapshot.index)
            .setPlaybackState(phase)
            .setPlayerError(if (snapshot.phase == PlaybackCoordinator.Phase.Failed) PlaybackException(
                if (snapshot.cleanupFailed) "Playback couldn’t close safely. Restart Muify." else "Couldn’t play this audio file.",
                null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            ) else null)
            .setPlayWhenReady(snapshot.intent?.play == true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackSuppressionReason(if (active) owner.engine.suppressed else Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            .setRepeatMode(when (snapshot.repeat) {
                PlaybackCoordinator.Repeat.Off -> Player.REPEAT_MODE_OFF
                PlaybackCoordinator.Repeat.All -> Player.REPEAT_MODE_ALL
                PlaybackCoordinator.Repeat.One -> Player.REPEAT_MODE_ONE
            }).setShuffleModeEnabled(snapshot.shuffled)
            .setAudioAttributes(AudioAttributes.DEFAULT)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
            .setContentPositionMs(position ?: PositionSupplier.ZERO)
            .setContentBufferedPositionMs(PositionSupplier { if (active) owner.engine.bufferedPositionMillis else owner.engine.positionMillis })
            .setTotalBufferedDurationMs(PositionSupplier { if (active) owner.engine.totalBufferedDurationMillis else 0 })
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = owner.command { owner.setPlaying(playWhenReady) }
    override fun handlePrepare(): ListenableFuture<*> = owner.command {
        val state = owner.state.value
        if (state.phase == PlaybackCoordinator.Phase.Failed && state.index >= 0 && !state.cleanupFailed) {
            owner.coordinator.jumpTo(state.index, play = state.intent?.play == true)
        }
    }
    override fun handleStop(): ListenableFuture<*> = owner.command { owner.stop() }
    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> = owner.command {
        owner.coordinator.setRepeat(when (repeatMode) {
            Player.REPEAT_MODE_ALL -> PlaybackCoordinator.Repeat.All
            Player.REPEAT_MODE_ONE -> PlaybackCoordinator.Repeat.One
            else -> PlaybackCoordinator.Repeat.Off
        })
    }
    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> = owner.command {
        owner.coordinator.setShuffled(shuffleModeEnabled)
    }
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> = owner.command {
        val state = owner.state.value
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> owner.coordinator.next()
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> owner.coordinator.previousEntry()
            Player.COMMAND_SEEK_TO_PREVIOUS -> if (owner.engine.positionMillis > maxSeekToPreviousPosition) {
                owner.coordinator.seek(0)
            } else owner.coordinator.previousEntry()
            else -> if (mediaItemIndex in state.queue.indices) {
                val target = if (positionMs == C.TIME_UNSET) 0 else positionMs.coerceAtLeast(0)
                if (mediaItemIndex != state.index) owner.coordinator.jumpTo(mediaItemIndex, state.intent?.play == true, target)
                else owner.coordinator.seek(target)
            }
        }
    }
    override fun handleRelease(): ListenableFuture<*> {
        observer.cancel()
        owner.onEngineChanged = null
        handler.removeCallbacks(refresh)
        position?.disconnect(owner.engine.positionMillis)
        return Futures.immediateVoidFuture()
    }

    /** Supply the verified shared traversal to Media3's timeline-based controller navigation. */
    internal class QueueTimeline(timeline: Timeline, private val order: List<Int>) : ForwardingTimeline(timeline) {
        override fun getFirstWindowIndex(shuffleModeEnabled: Boolean): Int =
            if (shuffleModeEnabled) order.firstOrNull() ?: C.INDEX_UNSET else super.getFirstWindowIndex(false)
        override fun getLastWindowIndex(shuffleModeEnabled: Boolean): Int =
            if (shuffleModeEnabled) order.lastOrNull() ?: C.INDEX_UNSET else super.getLastWindowIndex(false)
        override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int =
            if (shuffleModeEnabled) neighbour(windowIndex, 1, repeatMode) else super.getNextWindowIndex(windowIndex, repeatMode, false)
        override fun getPreviousWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int =
            if (shuffleModeEnabled) neighbour(windowIndex, -1, repeatMode) else super.getPreviousWindowIndex(windowIndex, repeatMode, false)
        private fun neighbour(index: Int, direction: Int, repeat: Int): Int {
            if (repeat == Player.REPEAT_MODE_ONE) return index
            val at = order.indexOf(index)
            if (at < 0) return C.INDEX_UNSET
            val next = at + direction
            return if (next in order.indices) order[next] else if (repeat == Player.REPEAT_MODE_ALL) {
                if (direction > 0) order.first() else order.last()
            } else C.INDEX_UNSET
        }
    }
}
