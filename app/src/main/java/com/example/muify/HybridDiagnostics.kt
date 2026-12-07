package com.example.muify

import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicLong

internal class HybridDiagnostics(private val enabled: Boolean, val videoId: String, private val attemptId: Long? = null) {
    private val start = if (enabled) SystemClock.elapsedRealtime() else 0
    @Volatile var mode = "HYBRID_PREPARING"
    @Volatile var trackId: String? = null
    @Volatile var sessionId: String? = null
    @Volatile var representation: HybridRepresentation? = null
    @Volatile var positionMs = 0L
    @Volatile var bufferedMs = 0L
    @Volatile var originalReadyMs = -1L
    @Volatile var permanentReadyMs = -1L
    @Volatile var handoffMs = -1L
    @Volatile var previewBytes = 0L
    var firstAudioMs = -1L
    var initialMode: String? = null
    var fallbackReason: String? = null
    var decoders = 0
    var underruns = 0
    val upstreamRequests = AtomicLong()
    val upstreamReceived = AtomicLong()
    val upstreamSupplied = AtomicLong()
    val originalRequests = AtomicLong()
    val originalReceived = AtomicLong()
    val originalSupplied = AtomicLong()
    val upstreamAfterHandoff = AtomicLong()
    val permanentReceived = AtomicLong()

    fun terminal(message: String) { attemptId?.let { PlaybackTerminal.add(it, message) } }

    fun elapsed() = if (enabled) SystemClock.elapsedRealtime() - start else -1L

    fun event(name: String, detail: String = "") {
        if (!enabled) return
        Log.i("MuifyHybrid", "$name elapsedMs=${elapsed()} videoId=$videoId trackId=$trackId " +
            "sessionId=$sessionId representationId=${representation?.id} mime=${representation?.mimeType} " +
            "mode=$mode positionMs=$positionMs bufferedMs=$bufferedMs $detail")
    }

    @Volatile var nativeExtraction = false
    val nativeMetadataRequests = java.util.concurrent.atomic.AtomicInteger()

    fun summary() = event("HYBRID_SESSION_SUMMARY",
        "nativeExtraction=$nativeExtraction nativeMetadataRequests=${nativeMetadataRequests.get()} initialPlaybackMode=$initialMode finalPlaybackMode=$mode firstAudioMs=$firstAudioMs " +
            "originalReadyMs=$originalReadyMs permanentReadyMs=$permanentReadyMs handoffMs=$handoffMs " +
            "upstreamRequestCount=${upstreamRequests.get()} upstreamBytesReceived=${upstreamReceived.get()} " +
            "upstreamBytesSuppliedToPlayer=${upstreamSupplied.get()} serverOriginalRequestCount=${originalRequests.get()} " +
            "serverOriginalBytesReceived=${originalReceived.get()} serverOriginalBytesSuppliedToPlayer=${originalSupplied.get()} " +
            "upstreamRequestsAfterHandoff=${upstreamAfterHandoff.get()} permanentServerBytesReceived=${permanentReceived.get()} " +
            "decoderInitializationCount=$decoders bufferUnderrunCount=$underruns previewBytes=$previewBytes " +
            "handoffSucceeded=${handoffMs >= 0} fallbackReason=$fallbackReason")
}
