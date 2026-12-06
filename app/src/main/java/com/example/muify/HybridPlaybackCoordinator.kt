package com.example.muify

import android.media.MediaCodecList
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject

@UnstableApi
internal class HybridPlaybackCoordinator(
    private val repository: HomeRepository,
    private val scope: CoroutineScope,
    private val directory: File,
    private val audioResolvers: PlaybackAudioResolvers,
    private val diagnosticsEnabled: Boolean,
    private val started: (String) -> Unit
) {
    private enum class State { BUFFERING, VERIFYING, PREBUFFERING, SERVER_ONLY, FALLBACK, RELEASED }
    private class Session(
        val id: String, val trackId: String, val bytes: HybridBytes, val uri: Uri,
        val diagnostics: HybridDiagnostics, val native: NativeAudioResolver.ResolvedAudio?
    ) {
        var state = State.BUFFERING
        var monitor: Job? = null
        var heartbeat: Job? = null
        var fallback: Job? = null
    }

    private val api = HybridPlaybackApi(repository)
    private val cleanup = CoroutineScope(Dispatchers.IO)
    @Volatile private var active: Session? = null
    private var unsupportedUntil = 0L
    private var trace: HybridDiagnostics? = null
    var installing = false
        private set

    fun sourceFactory(uri: Uri): DataSource.Factory? =
        active?.takeIf { it.uri == uri }?.let { session -> DataSource.Factory { HybridDataSource(session.bytes) } }

    suspend fun prepare(player: ExoPlayer, item: MediaItem): Boolean {
        val video = item.catalogVideoId()
        val d = trace?.takeIf { it.videoId == video && it.mode == "HYBRID_PREPARING" }
            ?: beginTrace(item)!!
        if (SystemClock.elapsedRealtime() < unsupportedUntil) return unavailable(d, "backend_unsupported_cached")
        val formats = withContext(Dispatchers.Default) {
            val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filterNot { it.isEncoder }
            mapOf("m4a/aac" to "audio/mp4a-latm", "webm/opus" to "audio/opus")
                .filterValues { mime -> decoders.any { codec -> codec.supportedTypes.any { it.equals(mime, true) } } }
                .keys
        }
        if (formats.isEmpty()) return unavailable(d, "unsupported_codec")
        val requestId = UUID.randomUUID()
        var lease: String? = null
        try {
            var resolver = if ("m4a/aac" in formats) audioResolvers.resolver(api.upstreamClient,
                { d.nativeMetadataRequests.incrementAndGet() }, d::event) else null
            val mode = if (resolver == null) PlaybackAudioResolvers.Mode.SERVER_RESOLVED else audioResolvers.selected
            d.event("AUDIO_RESOLVER_SELECTED", "requested=${audioResolvers.requested} selected=$mode " +
                "directConfigured=${audioResolvers.selected == PlaybackAudioResolvers.Mode.NATIVE_DIRECT}")
            val fallbackReason = audioResolvers.fallbackReason ?: if (resolver == null &&
                audioResolvers.selected != PlaybackAudioResolvers.Mode.SERVER_RESOLVED) "aac_decoder_unavailable" else null
            fallbackReason?.let { d.event("NATIVE_RESOLVER_FALLBACK", "reason=$it") }
            d.event("HYBRID_PREPARE_REQUEST", "protocol=${if (resolver == null) 1 else 2}")
            var status = try {
                api.prepare(video, formats.toList(), requestId, resolver != null)
            } catch (error: IOException) {
                if (error is HomeApiException) {
                    if (resolver == null || error.status !in listOf(400, 422)) throw error
                    d.event("NATIVE_RESOLVER_FALLBACK", "reason=protocol_v2_http_${error.status}")
                    resolver = null
                    api.prepare(video, formats.toList(), UUID.randomUUID())
                } else {
                    api.prepare(video, formats.toList(), requestId, resolver != null)
                }
            }
            if (resolver != null && status.obj("error")?.hybridText("code") == "unsupported_protocol" &&
                status.hybridText("sessionId") == null) {
                d.event("NATIVE_RESOLVER_FALLBACK", "reason=unsupported_protocol")
                resolver = null
                status = api.prepare(video, formats.toList(), UUID.randomUUID())
            }
            lease = status.hybridText("sessionId")
            d.sessionId = lease
            d.trackId = status.hybridText("trackId")
            response(d, status)
            var interval = 1_000L
            val deadline = SystemClock.elapsedRealtime() + 90_000
            suspend fun awaitBackend(): JsonObject {
                var latest = status
                while (latest.hybridText("state") == "preparing" ||
                    (latest.hybridText("state") == "fallback" && latest.obj("permanent")?.hybridText("status") == "pending")) {
                    val id = lease ?: break
                    if (SystemClock.elapsedRealtime() >= deadline || player.currentMediaItem != item) break
                    delay(interval)
                    interval = (interval + 250).coerceAtMost(3_000)
                    latest = api.status(id)
                    response(d, latest)
                }
                return latest
            }
            val native = if (resolver == null) {
                status = awaitBackend()
                null
            } else {
                when (val result = resolver.race(video, status, System::currentTimeMillis, ::awaitBackend)) {
                    is NativeAudioResolver.Selection.Native -> result.audio.also {
                        d.nativeExtraction = true
                        d.event("NATIVE_RESOLVER_WON", "resolver=$mode formatId=${it.formatId}")
                    }
                    is NativeAudioResolver.Selection.Server -> {
                        status = result.value
                        d.event("SERVER_RESOLVER_WON", "requestedResolver=$mode")
                        null
                    }
                }
            }
            if (player.currentMediaItem != item || status.hybridText("videoId") != video) return false
            val track = status.hybridText("trackId")?.takeIf { it.isNotBlank() } ?: return false
            if (status.hybridText("state") in listOf("ready", "fallback") &&
                status.obj("permanent")?.hybridText("status") == "ready") {
                if (status.hybridText("state") == "ready") {
                    d.mode = "PERMANENT_SERVER"
                    d.event("PERMANENT_FILE_ALREADY_READY")
                }
                install(player, item, track, Uri.parse(trackCacheKey(track)))
                return true
            }
            if (native == null && status.hybridText("state") != "hybrid") return unavailable(d, reason(status))
            val id = lease ?: return false
            val representation = native?.resource ?: HybridRepresentation.parse(status.obj("representation") ?: return false,
                formats, System.currentTimeMillis())
            d.representation = representation
            d.event("HYBRID_AVAILABLE")
            val original = status.obj("original")
            if (native == null && original == null) return unavailable(d, "missing_original_status")
            if (representation.source == null && original?.hybridText("status") != "ready") {
                unavailable(d, "upstream_url_unavailable")
                awaitPermanent(player, item, track)
                return true
            }
            val uri = Uri.Builder().scheme("muify").authority("hybrid")
                .appendPath(id).appendPath(representation.id).build()
            val current = Session(id, track, HybridBytes(api, id, representation, directory, d), uri, d, native)
            if (original?.hybridText("status") == "ready") {
                switch(current, original, 1)
            }
            if (player.currentMediaItem != item) {
                cleanup.launch { current.bytes.close() }
                return false
            }
            releaseActive()
            active = current
            lease = null
            install(player, item, track, uri, nativeStartup = native != null)
            current.heartbeat = scope.launch {
                while (isActive) {
                    delay(30_000)
                    try {
                        api.heartbeat(id)
                    } catch (error: HomeApiException) {
                        if (error.status in listOf(401, 403, 404, 410)) {
                            fallback(player, current)
                            return@launch
                        }
                    } catch (_: IOException) {
                        // The next heartbeat can renew a lease after a transient connection loss.
                    }
                }
            }
            if (current.state != State.SERVER_ONLY) {
                current.monitor = scope.launch {
                    var intervalMs = 1_000L
                    val deadlineMs = SystemClock.elapsedRealtime() + 180_000
                    while (isActive && active === current) {
                        if (SystemClock.elapsedRealtime() >= deadlineMs) {
                            fallback(player, current)
                            return@launch
                        }
                        try {
                            val latest = api.status(id)
                            response(d, latest, false)
                            val originalStatus = latest.obj("original")
                            when {
                                originalStatus?.hybridText("status") == "ready" -> {
                                    val canonical = nativeCanonical(current, latest, formats)
                                    val anchorUs = if (current.native == null) null else
                                        player.bufferedPosition.coerceAtLeast(player.currentPosition).coerceAtLeast(0) * 1_000
                                    if (switch(current, originalStatus, 4, canonical, anchorUs)) return@launch
                                }
                                (current.native != null && latest.obj("permanent")?.hybridText("status") == "ready" &&
                                    originalStatus == null) || latest.hybridText("state") in listOf("failed", "fallback") ||
                                    originalStatus?.hybridText("status") == "failed" -> {
                                    fallback(player, current)
                                    return@launch
                                }
                            }
                        } catch (error: HomeApiException) {
                            if (error.status in listOf(401, 403, 404, 410)) {
                                fallback(player, current)
                                return@launch
                            }
                        } catch (error: IOException) {
                            if (error.message == "native_representation_mismatch") {
                                d.fallbackReason = "native_representation_mismatch"
                                d.event("NATIVE_REPRESENTATION_MISMATCH")
                                fallback(player, current)
                                return@launch
                            }
                            if (current.state == State.VERIFYING || current.state == State.PREBUFFERING) {
                                fallback(player, current)
                                return@launch
                            }
                        }
                        delay(intervalMs)
                        intervalMs = (intervalMs + 250).coerceAtMost(3_000)
                    }
                }
            }
            return true
        } catch (error: HomeApiException) {
            if (error.status in listOf(404, 405, 501) && lease == null) {
                unsupportedUntil = SystemClock.elapsedRealtime() + 60 * 60_000
                android.util.Log.i("MuifyPlayback", "Hybrid prepare unavailable (HTTP ${error.status}); using permanent playback")
            }
            return unavailable(d, "http_${error.status}")
        } catch (error: IOException) {
            return unavailable(d, failureCode(error))
        } finally {
            lease?.let { id -> cleanup.launch { runCatching { api.release(id) } } }
        }
    }

    private fun nativeCanonical(session: Session, payload: JsonObject, formats: Set<String>): HybridRepresentation {
        val native = session.native ?: return session.bytes.representation
        val json = payload.obj("representation") ?: throw IOException("native_representation_mismatch")
        return try {
            native.canonicalResource(NativeAudioResolver.ResolvedAudio(
                payload.hybridText("videoId").orEmpty(), json.hybridText("formatId").orEmpty(),
                json.hybridText("container").orEmpty(), json.hybridText("codec").orEmpty(),
                HybridRepresentation.parse(json, formats, System.currentTimeMillis()), 0,
                characteristics = json.obj("audioCharacteristics")?.let(::nativeAudioCharacteristics)))
        } catch (_: IOException) {
            throw IOException("native_representation_mismatch")
        }
    }

    private suspend fun switch(
        session: Session, original: JsonObject, blocks: Int,
        canonical: HybridRepresentation = session.bytes.representation,
        continuationAnchorUs: Long? = null
    ): Boolean {
        session.state = State.VERIFYING
        session.diagnostics.event("SERVER_ORIGINAL_READY")
        val manifest = api.manifest(session.id, original.hybridText("manifestUrl") ?: throw IOException("Missing manifest"))
        session.diagnostics.event("MANIFEST_RECEIVED")
        val path = original.hybridText("streamUrl") ?: throw IOException("Missing original stream")
        session.state = State.PREBUFFERING
        val committed = runInterruptible(Dispatchers.IO) {
            session.bytes.handoff(path, HybridManifest.parse(manifest, canonical,
                original.hybridText("etag")), blocks, canonical, continuationAnchorUs)
        }
        session.state = if (committed) State.SERVER_ONLY else State.BUFFERING
        if (committed && session.native != null) session.diagnostics.event("NATIVE_REPRESENTATION_MATCH")
        return committed
    }

    fun updateBuffer(player: ExoPlayer) {
        val d = trace
        if (d != null) {
            val position = player.currentPosition
            if (player.isPlaying && position > d.positionMs && d.firstAudioMs < 0) {
                d.firstAudioMs = d.elapsed()
                d.initialMode = when {
                    d.upstreamSupplied.get() > 0 && d.originalSupplied.get() > 0 -> "HYBRID_MIXED_ORIGIN_UNCONFIRMED"
                    d.upstreamSupplied.get() > 0 -> "HYBRID_UPSTREAM"
                    d.originalSupplied.get() > 0 -> "HYBRID_SERVER_ONLY"
                    else -> d.mode
                }
                d.event("FIRST_AUDIO", "evidence=advancing_playhead initialProvider=${d.initialMode}")
                if (d.nativeExtraction && d.initialMode == "HYBRID_UPSTREAM") d.event("NATIVE_FIRST_PLAYBACK")
            }
            d.positionMs = position
            d.bufferedMs = (player.bufferedPosition - position).coerceAtLeast(0)
        }
        val session = active ?: return
        if (session.state == State.SERVER_ONLY || session.state == State.FALLBACK) return
        val position = player.currentPosition
        val buffered = player.bufferedPosition
        val limit = when {
            position < 25_000 -> UPSTREAM_PREVIEW_TARGET_MS
            position < 40_000 -> 45_000L
            else -> MAX_UPSTREAM_EXTENSION_MS
        }
        session.bytes.limitUpstream(player.duration > 0 && buffered >= limit)
    }

    fun onError(player: ExoPlayer) {
        val session = active ?: return
        if (player.currentMediaItem?.localConfiguration?.uri != session.uri) return
        if (session.state != State.SERVER_ONLY) fallback(player, session)
    }

    private fun fallback(player: ExoPlayer, session: Session) {
        if (active !== session || session.fallback?.isActive == true) return
        val item = player.currentMediaItem?.takeIf { it.localConfiguration?.uri == session.uri } ?: return
        session.state = State.FALLBACK
        session.diagnostics.let { unavailable(it, it.fallbackReason ?: "hybrid_source_failed") }
        session.bytes.stopUpstream()
        session.monitor?.cancel()
        session.heartbeat?.cancel()
        session.fallback = scope.launch {
            try {
                awaitPermanent(player, item, session.trackId)
            } catch (_: IOException) {
                // Retain the existing player error when permanent preparation also fails.
            } finally {
                if (active === session) releaseActive()
            }
        }
    }

    private suspend fun awaitPermanent(
        player: ExoPlayer, item: MediaItem, trackId: String
    ) {
        val deadline = SystemClock.elapsedRealtime() + 180_000
        while (player.currentMediaItem == item && SystemClock.elapsedRealtime() < deadline) {
            when (repository.track(trackId).status) {
                "ready" -> {
                    trace?.let { if (it.permanentReadyMs < 0) it.permanentReadyMs = it.elapsed() }
                    if (player.currentMediaItem == item) install(player, item, trackId,
                        Uri.parse(trackCacheKey(trackId)))
                    return
                }
                "failed", "cancelled" -> throw IOException("Permanent audio preparation failed")
            }
            delay(2_000)
        }
    }

    private fun install(
        player: ExoPlayer, item: MediaItem, track: String, uri: Uri,
        position: Long = player.currentPosition, play: Boolean = player.playWhenReady,
        nativeStartup: Boolean = false
    ) {
        val index = player.currentMediaItemIndex
        installing = true
        try {
            val diagnostics = active?.diagnostics
            val replacement = item.buildUpon().setMediaId(track).setUri(uri)
                .setTag(if (nativeStartup) NativeStartupGate { diagnostics?.event("STARTUP_BUFFER_10S_READY", it) } else null)
                .build()
            player.replaceMediaItem(index, replacement)
            if (position > 0) player.seekTo(index, position)
            player.prepare()
            player.playWhenReady = play
            started(track)
        } finally {
            installing = false
        }
    }

    fun retain(player: ExoPlayer, uri: Uri?) {
        val session = active ?: return
        if (session.uri == uri) return
        releaseActive()
        scope.launch {
            installing = true
            try {
                for (index in 0 until player.mediaItemCount) {
                    val item = player.getMediaItemAt(index)
                    if (item.localConfiguration?.uri != session.uri) continue
                    val video = item.catalogVideoId()
                    player.replaceMediaItem(index, item.buildUpon().setMediaId("pending:$video")
                        .setUri(Uri.Builder().scheme("muify").authority("pending").appendPath(video).build()).build())
                }
            } finally {
                installing = false
            }
        }
    }

    fun releaseActive() {
        val session = active ?: return
        active = null
        session.state = State.RELEASED
        session.monitor?.cancel()
        session.heartbeat?.cancel()
        session.fallback?.cancel()
        cleanup.launch {
            session.bytes.close()
            val released = runCatching { api.release(session.id) }.isSuccess
            session.diagnostics.event("SESSION_RELEASED", "acknowledged=$released")
        }
    }

    fun trackChanged(item: MediaItem?) {
        if (installing) return
        if (item?.isPendingTrack() == true && trace?.videoId == item.catalogVideoId() &&
            trace?.mode == "HYBRID_PREPARING") return
        beginTrace(item)
    }

    private fun beginTrace(item: MediaItem?): HybridDiagnostics? {
        trace?.summary()
        trace = item?.takeIf { it.isMuifyTrack() }?.let {
            HybridDiagnostics(diagnosticsEnabled, it.catalogVideoId()).apply {
                trackId = it.libraryId()
                if (!it.isPendingTrack()) mode = "PERMANENT_SERVER"
                event("PLAY_REQUEST")
                if (!it.isPendingTrack()) event("PERMANENT_FILE_ALREADY_READY", "evidence=ready_queue_metadata")
            }
        }
        return trace
    }

    fun seek(positionMs: Long) {
        active?.bytes?.invalidateContinuation()
        trace?.event("SEEK_REQUEST", "targetMs=$positionMs")
    }

    fun permanentBytes(count: Int) { trace?.permanentReceived?.addAndGet(count.toLong()) }
    fun decoder() { trace?.let { it.decoders++ } }
    fun underrun() { trace?.let { it.underruns++ } }

    private fun response(d: HybridDiagnostics, payload: JsonObject, log: Boolean = true) {
        val original = payload.obj("original")?.hybridText("status")
        val permanent = payload.obj("permanent")?.hybridText("status")
        if (original == "ready" && d.originalReadyMs < 0) d.originalReadyMs = d.elapsed()
        if (permanent == "ready" && d.permanentReadyMs < 0) d.permanentReadyMs = d.elapsed()
        if (log) d.event("HYBRID_PREPARE_RESPONSE",
            "http=200 state=${payload.hybridText("state")} original=$original permanent=$permanent reason=${reason(payload)}")
        if (payload.hybridText("state") == "fallback") unavailable(d, reason(payload))
    }

    private fun reason(payload: JsonObject): String =
        payload.obj("error")?.hybridText("code")?.takeIf { it.matches(Regex("[a-z0-9_]{1,64}")) }
            ?: "backend_returned_${payload.hybridText("state")?.takeIf { it in listOf("ready", "preparing", "hybrid", "fallback", "failed") } ?: "unknown"}"

    private fun unavailable(d: HybridDiagnostics, reason: String): Boolean {
        if (d.mode != "PERMANENT_FALLBACK") {
            d.fallbackReason = reason
            d.event("HYBRID_UNAVAILABLE", "reason=$reason")
            d.mode = "PERMANENT_FALLBACK"
            d.event("FALLBACK_ACTIVATED", "reason=$reason")
        }
        return false
    }

    private fun failureCode(error: IOException): String = when (error.message) {
        "Invalid original audio representation", "Unsupported original audio format" -> "unsupported_representation"
        "Invalid original audio manifest" -> "invalid_manifest"
        else -> "hybrid_io_failure"
    }

    private fun JsonObject.obj(name: String): JsonObject? = get(name) as? JsonObject
}
