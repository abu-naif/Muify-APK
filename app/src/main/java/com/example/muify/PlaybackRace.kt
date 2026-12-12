package com.example.muify

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.preload.PreloadException
import androidx.media3.exoplayer.source.preload.PreloadMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal const val RACE_BUFFER_MS = 500L

@UnstableApi
internal class PlaybackRace(context: Context, private val allocator: Allocator) {
    private val bandwidthMeter = DefaultBandwidthMeter.getSingletonInstance(context)

    suspend fun preload(
        player: ExoPlayer, item: MediaItem, factory: DataSource.Factory, position: Long,
        label: String, log: (String) -> Unit
    ): PreloadMediaSource? {
        val first = AtomicBoolean(true)
        val measured = DataSource.Factory {
            val upstream = factory.createDataSource()
            object : DataSource by upstream {
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    val count = upstream.read(buffer, offset, length)
                    if (count > 0 && first.compareAndSet(true, false)) log("$label: first audio bytes arrived.")
                    return count
                }
            }
        }
        val ready = CompletableDeferred<Unit>()
        val control = object : PreloadMediaSource.PreloadControl {
            override fun onSourcePrepared(mediaSource: PreloadMediaSource) = true
            override fun onTracksSelected(mediaSource: PreloadMediaSource) = true
            override fun onUsedByPlayer(mediaSource: PreloadMediaSource) = Unit

            override fun onContinueLoadingRequested(mediaSource: PreloadMediaSource, bufferedDurationUs: Long): Boolean {
                if (bufferedDurationUs < RACE_BUFFER_MS * 1_000) return true
                log("$label: reached the playback threshold (${bufferedDurationUs / 1_000} ms buffered).")
                ready.complete(Unit)
                return false
            }

            override fun onLoadedToTheEndOfSource(mediaSource: PreloadMediaSource) {
                if (first.get()) {
                    ready.completeExceptionally(IOException("No audio bytes arrived"))
                } else {
                    log("$label: buffered to the end of the source.")
                    ready.complete(Unit)
                }
            }

            override fun onPreloadError(error: PreloadException, mediaSource: PreloadMediaSource) {
                ready.completeExceptionally(IOException("Unable to preload audio", error))
            }
        }
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
        val source = PreloadMediaSource.Factory(
            ProgressiveMediaSource.Factory(measured, extractorsFactory).setContinueLoadingCheckIntervalBytes(32 * 1024),
            control, checkNotNull(player.trackSelector), bandwidthMeter,
            Array(player.rendererCount) { player.getRenderer(it).capabilities },
            allocator, player.playbackLooper
        ).createMediaSource(item)
        var retained = false
        try {
            source.preload(position * 1_000)
            withTimeoutOrNull(20_000) { ready.await() } ?: return null
            retained = true
            return source
        } finally {
            if (!retained) source.releasePreloadMediaSource()
        }
    }
}
