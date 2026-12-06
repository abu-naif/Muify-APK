package com.example.muify

import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.IOException
import java.nio.ByteBuffer

/** Measures compressed audio sample coverage. This opens a demuxer only, with no decoder or player. */
internal object ServerAudioCoverage {
    data class Result(val playableUs: Long, val reachedEnd: Boolean)

    fun probe(source: MediaDataSource, anchorUs: Long, targetUs: Long): Result {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(source)
            if (extractor.trackCount != 1 || extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME) != "audio/mp4a-latm") {
                throw IOException("continuation_requires_one_aac_track")
            }
            val format = extractor.getTrackFormat(0)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else -1L
            extractor.selectTrack(0)
            extractor.seekTo(anchorUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buffer = ByteBuffer.allocate(HYBRID_BLOCK_SIZE)
            var firstUs = -1L
            var lastUs = -1L
            val timeline = AudioSampleCoverage(anchorUs, targetUs)
            while (extractor.sampleTime >= 0) {
                if (Thread.currentThread().isInterrupted) throw IOException("continuation_cancelled")
                val time = extractor.sampleTime
                if (lastUs >= 0 && !timeline.adjacent(lastUs, time)) {
                    throw IOException("continuation_sample_time_gap")
                }
                buffer.clear()
                if (extractor.readSampleData(buffer, 0) <= 0) throw IOException("continuation_sample_unreadable")
                if (firstUs < 0) firstUs = time
                lastUs = time
                if (timeline.targetReached(firstUs, lastUs)) return Result(lastUs - anchorUs, false)
                if (!extractor.advance()) break
            }
            if (firstUs < 0 || !timeline.canReachEnd(firstUs, lastUs) ||
                durationUs <= 0 || !timeline.adjacent(lastUs, durationUs)
            ) {
                throw IOException("continuation_anchor_unavailable")
            }
            return Result((lastUs - anchorUs).coerceAtLeast(0), true)
        } catch (error: RuntimeException) {
            throw IOException("continuation_demux_failed", error)
        } finally {
            extractor.release()
        }
    }
}

internal class AudioSampleCoverage(private val anchorUs: Long, private val targetUs: Long) {
    fun targetReached(firstUs: Long, lastUs: Long): Boolean =
        canReachEnd(firstUs, lastUs) && lastUs - anchorUs >= targetUs

    fun canReachEnd(firstUs: Long, lastUs: Long): Boolean =
        firstUs in 0..anchorUs && lastUs >= firstUs && lastUs >= anchorUs - MAX_SAMPLE_GAP_US

    fun adjacent(previousUs: Long, nextUs: Long): Boolean = nextUs - previousUs in 0..MAX_SAMPLE_GAP_US

    private companion object {
        const val MAX_SAMPLE_GAP_US = 250_000L
    }
}
