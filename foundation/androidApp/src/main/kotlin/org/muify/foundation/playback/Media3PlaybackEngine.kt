package org.muify.foundation.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.io.EOFException
import java.io.InterruptedIOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.muify.foundation.shared.playback.PlaybackCoordinator
import org.muify.foundation.shared.playback.PlaybackInput

@OptIn(UnstableApi::class)
internal class Media3PlaybackEngine(
    context: Context,
    private val onPhase: (PlaybackCoordinator.Ticket, PlaybackCoordinator.Phase) -> Unit,
    private val onPause: (PlaybackCoordinator.Ticket) -> Unit,
    private val onChanged: () -> Unit,
) : PlaybackCoordinator.Engine, AutoCloseable {
    private val player = ExoPlayer.Builder(context).setWakeMode(C.WAKE_MODE_LOCAL).build().apply {
        setAudioAttributes(AudioAttributes.DEFAULT, true)
        setHandleAudioBecomingNoisy(true)
    }
    private var current: PlaybackCoordinator.Ticket? = null
    private var stoppedPosition = 0L
    val positionMillis: Long get() = if (current == null) stoppedPosition else player.currentPosition
    val durationMillis: Long get() = player.duration
    val suppressed: Int get() = player.playbackSuppressionReason
    val bufferedPositionMillis: Long get() = player.bufferedPosition
    val totalBufferedDurationMillis: Long get() = player.totalBufferedDuration

    init {
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                onChanged()
                val ticket = current ?: return
                if (player.currentMediaItem?.mediaId != ticket.attempt.toString()) return
                if (!events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                    !events.contains(Player.EVENT_PLAYER_ERROR)
                ) return
                val phase = when {
                    player.playerError != null -> PlaybackCoordinator.Phase.Failed
                    player.playbackState == Player.STATE_BUFFERING -> PlaybackCoordinator.Phase.Buffering
                    player.playbackState == Player.STATE_READY -> PlaybackCoordinator.Phase.Ready
                    player.playbackState == Player.STATE_ENDED -> PlaybackCoordinator.Phase.Ended
                    else -> return
                }
                onPhase(ticket, phase)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                val ticket = current ?: return
                if (!playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                ) onPause(ticket)
            }
        })
    }

    override fun install(input: PlaybackInput, intent: PlaybackCoordinator.Intent) {
        current = intent.ticket
        val item = MediaItem.Builder().setMediaId(intent.ticket.attempt.toString())
            .setUri("muify-input:///audio").build()
        val source = ProgressiveMediaSource.Factory { InputDataSource(input) }.createMediaSource(item)
        player.setMediaSource(source, intent.seekToMillis)
        player.playWhenReady = intent.play
        player.prepare()
    }

    override fun update(intent: PlaybackCoordinator.Intent, seek: Boolean) {
        current = intent.ticket
        if (seek) player.seekTo(intent.seekToMillis)
        player.playWhenReady = intent.play
    }

    override fun stop() {
        stoppedPosition = player.currentPosition
        current = null
        player.stop()
        player.clearMediaItems()
    }

    override fun close() = player.release()

    /** Media3 invokes read on its loader thread. The coordinator owns the underlying input. */
    private class InputDataSource(private val input: PlaybackInput) : BaseDataSource(false) {
        private var uri: Uri? = null
        private var remaining = 0L

        override fun open(dataSpec: DataSpec): Long {
            transferInitializing(dataSpec)
            if (dataSpec.position > input.length) throw EOFException("Audio position is out of bounds")
            input.seek(dataSpec.position)
            val available = input.length - dataSpec.position
            remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) available else minOf(available, dataSpec.length)
            uri = dataSpec.uri
            transferStarted(dataSpec)
            return remaining
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            val read = try {
                runBlocking { input.read(buffer, offset, minOf(remaining, length.toLong()).toInt()) }
            } catch (cancelled: CancellationException) {
                throw InterruptedIOException("Audio read was cancelled").apply { initCause(cancelled) }
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Audio loader was interrupted").apply { initCause(interrupted) }
            }
            if (read < 0) throw EOFException("Audio source ended before its declared length")
            if (read > 0) {
                remaining -= read
                bytesTransferred(read)
            }
            return read
        }

        override fun getUri(): Uri? = uri

        override fun close() {
            if (uri != null) {
                uri = null
                transferEnded()
            }
        }
    }
}
