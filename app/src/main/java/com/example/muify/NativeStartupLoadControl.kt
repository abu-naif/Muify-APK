package com.example.muify

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator

internal const val SERVER_CONTINUATION_BUFFER_MS = 5_000L
internal const val CELLULAR_MIN_BUFFER_MS = 10_000
internal const val CELLULAR_MAX_BUFFER_MS = 15_000
internal const val WIFI_MIN_BUFFER_MS = 15_000
internal const val WIFI_MAX_BUFFER_MS = 50_000

internal class NativeStartupGate(
    val targetMs: Long = NATIVE_STARTUP_BUFFER_MS,
    private val onReady: (String) -> Unit
) {
    var opened = false
        private set

    fun open(bufferUs: Long) {
        if (opened) return
        opened = true
        onReady("playableBufferMs=${bufferUs / 1_000}")
    }
}

@UnstableApi
internal class NativeStartupLoadControl(
    minBufferMs: Int = WIFI_MIN_BUFFER_MS,
    maxBufferMs: Int = WIFI_MAX_BUFFER_MS,
    bufferForPlaybackMs: Int = 500,
    bufferForPlaybackAfterRebufferMs: Int = 1_500,
    private val isMeteredNetwork: () -> Boolean = { false }
) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    minBufferMs, maxBufferMs, bufferForPlaybackMs, bufferForPlaybackAfterRebufferMs,
    DEFAULT_TARGET_BUFFER_BYTES, minBufferMs < 30_000 || DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS,
    DEFAULT_BACK_BUFFER_DURATION_MS, DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME
) {
    private val period = Timeline.Period()
    private val window = Timeline.Window()
    private var cellularLoading = true

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val gate = gate(parameters)
        if (gate == null || gate.opened) return super.shouldStartPlayback(parameters)
        if (!nativeStartupReady(parameters.bufferedDurationUs, period.durationUs, parameters.playbackPositionUs, gate.targetMs)) {
            return false
        }
        gate.open(parameters.bufferedDurationUs)
        return true
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val gate = gate(parameters)
        if (gate != null && !gate.opened && parameters.bufferedDurationUs < gate.targetMs * 1_000) {
            return true
        }
        if (isMeteredNetwork()) {
            val bufferedUs = parameters.bufferedDurationUs
            val minUs = CELLULAR_MIN_BUFFER_MS * 1_000L
            val maxUs = CELLULAR_MAX_BUFFER_MS * 1_000L
            if (bufferedUs >= maxUs) {
                cellularLoading = false
                return false
            }
            if (bufferedUs < minUs) {
                cellularLoading = true
            }
            return cellularLoading && super.shouldContinueLoading(parameters)
        }
        cellularLoading = true
        return super.shouldContinueLoading(parameters)
    }

    private fun gate(parameters: LoadControl.Parameters): NativeStartupGate? {
        val index = parameters.timeline.getIndexOfPeriod(parameters.mediaPeriodId.periodUid)
        if (index == C.INDEX_UNSET) return null
        parameters.timeline.getPeriod(index, period)
        return parameters.timeline.getWindow(period.windowIndex, window).mediaItem.localConfiguration?.tag
            as? NativeStartupGate
    }
}

internal fun nativeStartupReady(bufferUs: Long, durationUs: Long, positionUs: Long, targetMs: Long = NATIVE_STARTUP_BUFFER_MS): Boolean {
    val threshold = targetMs * 1_000
    val remaining = if (durationUs > 0) durationUs - positionUs.coerceAtLeast(0) else C.TIME_UNSET
    return bufferUs >= threshold || (remaining in 1 until threshold && bufferUs >= remaining)
}
