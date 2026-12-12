package com.example.muify

import android.media.MediaCodecList
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.preload.PreloadMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import kotlinx.coroutines.selects.select
import kotlinx.serialization.json.JsonObject

internal const val SERVER_FIRST_BYTE_HEAD_START_MS = 1_500L

@UnstableApi
internal class HybridPlaybackCoordinator(
    private val context: android.content.Context,
    private val repository: HomeRepository,
    private val scope: CoroutineScope,
    private val directory: File,
    allocator: Allocator,
    private val cacheSource: (String) -> DataSource.Factory?,
    private val serverSource: (String, String?, (() -> Unit)?) -> DataSource.Factory,
    private val cacheWrap: (String, DataSource.Factory) -> DataSource.Factory,
    private val diagnosticsEnabled: Boolean,
    private val started: (String?, String?, Boolean, Boolean) -> Unit
) {
    private enum class State { BUFFERING, VERIFYING, PREBUFFERING, SERVER_ONLY, FALLBACK, RELEASED }
    private class Session(
        val id: String, val trackId: String, val bytes: HybridBytes, val uri: Uri,
        val diagnostics: HybridDiagnostics
    ) {
        var state = State.BUFFERING
        var monitor: Job? = null
        var heartbeat: Job? = null
    }

    private val api = HybridPlaybackApi(repository)
    private val cleanup = CoroutineScope(Dispatchers.IO)
    @Volatile private var active: Session? = null
    private var trace: HybridDiagnostics? = null
    private var traceItem: MediaItem? = null
    var installing = false
        private set

    fun preloadedSource(uri: Uri): MediaSource? =
        currentWinner?.takeIf { it.uri == uri }?.preloaded

    private data class Candidate(
        val name: String, val track: String?, val uri: Uri,
        val factory: DataSource.Factory, val session: Session? = null,
        val directAudio: HybridRepresentation? = null,
        val preloaded: PreloadMediaSource? = null,
        val cacheKey: String? = null
    )

    private val probe = PlaybackRace(context, allocator)
    private var currentWinner: Candidate? = null
    private var restoreItem: MediaItem? = null
    private var failedItem: MediaItem? = null
    private var winnerStopped = false

    fun allowRetry(item: MediaItem?): Boolean {
        if (item == null || item != failedItem) return false
        failedItem = null
        beginTrace(item, System.nanoTime())
        return true
    }

    suspend fun prepare(player: ExoPlayer, item: MediaItem): Boolean = supervisorScope {
        val video = item.catalogVideoId()
        val libraryTrackId = item.libraryId()
        if (player.currentMediaItem != item || (video.length != 11 && libraryTrackId == null)) {
            return@supervisorScope false
        }
        if (failedItem == item) return@supervisorScope true
        val d = trace?.takeIf { traceItem == item } ?: beginTrace(item) ?: return@supervisorScope false
        val position = player.currentPosition.coerceAtLeast(0)
        val created = mutableListOf<Session>()
        val preparedSources = mutableListOf<PreloadMediaSource>()
        var committed: Candidate? = null
        var lease: String? = null
        var legacyServer = false
        fun uri() = Uri.parse("muify://race/${UUID.randomUUID()}")
        suspend fun verify(candidate: Candidate): Candidate? {
            val builder = item.buildUpon().setUri(candidate.uri)
                .setMediaId(candidate.track ?: directMediaId(video))
                .setTag(NativeStartupGate(RACE_BUFFER_MS) { d.terminal("Playback player reached its startup buffer.") })
            if (!candidate.cacheKey.isNullOrBlank()) {
                builder.setCustomCacheKey(candidate.cacheKey)
            }
            val sourceItem = builder.build()
            val source = probe.preload(player, sourceItem, candidate.factory, position, candidate.name, d::terminal)
            if (source == null) {
                d.terminal("${candidate.name}: timed out before buffering playable audio.")
                return null
            }
            preparedSources += source
            return candidate.copy(preloaded = source)
        }

        val directStreamUrl = item.storedStreamUrl()
        val statusLabel = item.storedStatus()
        val cacheKey = libraryTrackId ?: video.takeIf { it.length == 11 }
        val metered = context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true
        d.terminal("Network: ${if (metered) "CELLULAR/metered (10-15s buffer, keep cache only if full)" else "WI-FI/unmetered (15-50s buffer, keep cache >=50%)"}")
        d.terminal("Track: id=${libraryTrackId ?: "none"} | videoId=${video.ifBlank { "none" }} | status=$statusLabel | streamUrl=${if (directStreamUrl != null) "yes" else "no"}")

        // Step 0: Local phone check (offline storage or complete ExoPlayer SimpleCache) — no race.
        if (cacheKey != null) {
            val localFactory = withContext(Dispatchers.IO) { cacheSource(cacheKey) }
            if (localFactory != null) {
                d.terminal("Step 0 (Local): HIT — playing from phone storage/cache (no race).")
                val localWinner = try {
                    verify(Candidate("Phone cache", libraryTrackId, uri(), localFactory, cacheKey = cacheKey))
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                if (localWinner != null && player.currentMediaItem == item) {
                    committed = localWinner
                    currentWinner = localWinner
                    winnerStopped = false
                    restoreItem = item
                    active = null
                    d.mode = "LOCAL_CACHE"
                    d.terminal("WINNER: Phone cache | mode=LOCAL_CACHE | cache=ExoAudioCache($cacheKey)")
                    install(
                        player,
                        checkNotNull(localWinner.preloaded).mediaItem,
                        localWinner.track,
                        cacheKey = cacheKey,
                        playedFromServer = false,
                        wasAlreadyCached = true,
                        position = position
                    )
                    return@supervisorScope true
                }
            } else {
                d.terminal("Step 0 (Local): MISS — not cached on phone.")
            }
        } else {
            d.terminal("Step 0 (Local): skipped (no cache key).")
        }

        val formats = withContext(Dispatchers.Default) { supportedAudioFormats }
        val requestId = UUID.randomUUID()
        // Without a server the race has a single runner: NewPipe direct extraction.
        val serverEnabled = ServerConfig.current().connected
        val isCaseA = serverEnabled && libraryTrackId != null && statusLabel == "ready" && !directStreamUrl.isNullOrBlank()
        if (!serverEnabled) {
            d.terminal("Route: no server connected → NewPipe direct only.")
        } else if (isCaseA) {
            d.terminal("Route: Case A (ready + streamUrl) → Muify direct first (1.5s head start before NewPipe).")
        } else {
            d.terminal("Route: Case B (status=$statusLabel, streamUrl=${if (directStreamUrl != null) "yes" else "no"}) → racing /api/playback/prepare vs NewPipe.")
        }
        val finished = kotlinx.coroutines.channels.Channel<Candidate?>(2)

        fun launchCandidate(name: String, run: suspend () -> Candidate?) = launch {
            var result: Candidate? = null
            try {
                result = run()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val detail = if (error is HomeApiException) "HTTP ${error.status}" else error.javaClass.simpleName
                d.terminal("$name failed ($detail).")
            } finally {
                finished.trySend(result)
            }
        }

        fun hybridCandidate(name: String, track: String, id: String, representation: HybridRepresentation): Candidate {
            val address = uri()
            val bytes = HybridBytes(api, id, representation, directory, d)
            val session = Session(id, track, bytes, address, d)
            created += session
            return Candidate(name, track, address, DataSource.Factory { HybridDataSource(bytes) }, session)
        }

        suspend fun runServerPrepare(): Candidate? {
            if (video.length != 11) return null
            d.terminal("Muify server: requesting playback preparation.")
            var status = try {
                api.prepare(video, formats.toList(), requestId).also {
                    if (it.hybridText("videoId") != video) throw IOException("Playback response video mismatch")
                    lease = it.hybridText("sessionId")
                    d.sessionId = lease
                }
            } catch (error: HomeApiException) {
                legacyServer = error.status in setOf(405, 501)
                throw error
            }
            var temporaryTried = false
            var originalTried = false
            var interval = 500L
            while (currentCoroutineContext().isActive) {
                val track = status.hybridText("trackId") ?: throw IOException("Missing track ID")
                if (status.obj("permanent")?.hybridText("status") == "ready") {
                    d.terminal("Muify server: opening permanent audio.")
                    return verify(Candidate("Muify server", track, uri(), serverSource(track, null, null), cacheKey = track))
                }
                val id = lease
                val original = status.obj("original")
                val originalReady = original?.hybridText("status") == "ready"
                if (id != null && status.hybridText("state") == "hybrid" &&
                    (!temporaryTried || originalReady && !originalTried)) {
                    temporaryTried = true
                    originalTried = originalReady
                    try {
                        val json = status.obj("representation") ?: throw IOException("Missing temporary representation")
                        val representation = HybridRepresentation.parse(json, formats, System.currentTimeMillis())
                        if (representation.source != null || originalReady) {
                            d.terminal("Muify server: opening ${if (originalReady) "the verified original" else "a temporary stream"}.")
                            val candidate = hybridCandidate("Muify server", track, id, representation)
                            if (!originalReady || switch(checkNotNull(candidate.session), checkNotNull(original), 1)) {
                                verify(candidate)?.let { return it }
                            }
                        }
                    } catch (_: IOException) {
                        d.terminal("Muify server: temporary source failed. Waiting for another server source.")
                    }
                }
                if (id == null || status.hybridText("state") == "failed" ||
                    status.obj("permanent")?.hybridText("status") == "failed" && temporaryTried) {
                    d.terminal("Muify server failed: ${reason(status)}.")
                    return null
                }
                delay(interval)
                interval = (interval + 250).coerceAtMost(2_500)
                status = api.status(id)
                if (status.hybridText("videoId") != video) throw IOException("Playback response video mismatch")
            }
            return null
        }

        suspend fun runNewPipe(): Candidate? {
            if (video.length != 11) return null
            if (formats.isEmpty()) {
                d.terminal("NewPipe skipped: no compatible AAC or Opus decoder.")
                return null
            }
            fun wrapNewPipe(audio: NativeAudioResolver.ResolvedAudio): DataSource.Factory {
                val raw = NewPipeAudioResolver.source(audio, d::terminal)
                return if (cacheKey != null) cacheWrap(cacheKey, raw) else raw
            }
            val cached = NewPipeAudioResolver.cached(video, formats)
            if (cached != null) {
                d.terminal("NewPipe: reusing pre-resolved audio (itag ${cached.formatId}).")
                val ready = try {
                    verify(Candidate("NewPipe", item.libraryId(), uri(),
                        wrapNewPipe(cached), directAudio = cached.resource, cacheKey = cacheKey))
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                if (ready != null) return ready
                NewPipeAudioResolver.invalidate(video)
                d.terminal("NewPipe: pre-resolved source failed. Falling back to a fresh lookup.")
            }
            d.terminal("NewPipe: looking up direct audio in parallel.")
            repeat(2) { index ->
                val attemptNumber = index + 1
                val candidate = try {
                    val audio = withTimeoutOrNull(20_000) {
                        val candidates = NewPipeAudioResolver.lookup(video, formats)
                        d.terminal("NewPipe attempt $attemptNumber: found ${candidates.size} compatible URLs. Probing in parallel.")
                        NewPipeAudioResolver.verify(candidates, d::terminal)
                    }
                    if (audio == null) {
                        d.terminal("NewPipe attempt $attemptNumber: no direct audio source passed the range check in time.")
                        null
                    } else {
                        d.terminal("NewPipe attempt $attemptNumber: verified itag ${audio.formatId} (${audio.container}/${audio.codec}).")
                        verify(Candidate("NewPipe", item.libraryId(), uri(),
                            wrapNewPipe(audio), directAudio = audio.resource, cacheKey = cacheKey))
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: LinkageError) {
                    val type = error.javaClass.simpleName
                    val missingClass = error.message?.let { missingClassPattern.find(it)?.groupValues?.get(1) }
                    val detail = missingClass?.let { "$type: $it" } ?: type
                    d.terminal("NewPipe could not load a runtime component ($detail). Other sources can continue.")
                    android.util.Log.e("MuifyPlayback", "NewPipe runtime failure: $detail")
                    return null
                } catch (error: Exception) {
                    d.terminal("NewPipe attempt $attemptNumber failed. ${NewPipeAudioResolver.failureDetail(error)}")
                    null
                }
                if (candidate != null) return candidate
                currentCoroutineContext().ensureActive()
                if (index == 0) d.terminal("NewPipe: retrying once. The other sources are still in the race.")
            }
            return null
        }

        val serverFirstByte = CompletableDeferred<Unit>()
        val serverFailedEarly = CompletableDeferred<Unit>()
        val newPipeJobRef = AtomicReference<Job?>(null)
        val onServerFirstByte: () -> Unit = {
            if (serverFirstByte.complete(Unit)) {
                val elapsedMs = d.elapsed()
                val runningNewPipe = newPipeJobRef.get()
                if (runningNewPipe != null && runningNewPipe.isActive) {
                    d.terminal("Muify direct: first audio byte in ${elapsedMs}ms — cancelling NewPipe.")
                    runningNewPipe.cancel()
                } else {
                    d.terminal("Muify direct: first audio byte in ${elapsedMs}ms (within 1.5s) — NewPipe skipped.")
                }
            }
        }

        val server = launchCandidate(if (isCaseA) "Muify direct" else "Muify server") {
            if (!serverEnabled) return@launchCandidate null
            if (isCaseA && libraryTrackId != null) {
                d.terminal("Muify direct: waiting for first audio byte (1.5s head start before NewPipe)…")
                try {
                    verify(
                        Candidate(
                            name = "Muify direct",
                            track = libraryTrackId,
                            uri = uri(),
                            factory = serverSource(libraryTrackId, directStreamUrl, onServerFirstByte),
                            cacheKey = libraryTrackId
                        )
                    )?.let { return@launchCandidate it }
                    serverFailedEarly.complete(Unit)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    serverFailedEarly.complete(Unit)
                    if (isHttp404(error)) {
                        d.terminal("Muify direct returned HTTP 404 after ${d.elapsed()}ms. Falling back to /api/playback/prepare while NewPipe starts.")
                        return@launchCandidate runServerPrepare()
                    }
                    throw error
                }
                return@launchCandidate null
            }
            runServerPrepare()
        }

        val staggerJob = if (video.length == 11) {
            if (isCaseA) {
                launch {
                    withTimeoutOrNull(SERVER_FIRST_BYTE_HEAD_START_MS) {
                        select<Unit> {
                            serverFirstByte.onAwait {}
                            serverFailedEarly.onAwait {}
                        }
                    }
                    if (serverFirstByte.isCompleted) {
                        finished.trySend(null)
                        return@launch
                    }
                    d.terminal("Muify direct: no audio byte after ${d.elapsed()}ms — starting NewPipe in parallel.")
                    newPipeJobRef.set(launchCandidate("NewPipe") { runNewPipe() })
                }
            } else {
                newPipeJobRef.set(launchCandidate("NewPipe") { runNewPipe() })
                null
            }
        } else null

        val expectedResults = if (video.length == 11) 2 else 1
        try {
            val winner = withTimeoutOrNull(90_000) {
                repeat(expectedResults) {
                    val candidate = finished.receive()
                    if (candidate != null) return@withTimeoutOrNull candidate
                }
                null
            }
            if (winner == null || player.currentMediaItem != item) {
                if (player.currentMediaItem == item) {
                    failedItem = item
                    d.terminal("No candidate reached the playback threshold. Retry to start a new attempt.")
                }
                return@supervisorScope !legacyServer
            }
            committed = winner
            currentWinner = winner
            winnerStopped = false
            restoreItem = item
            active = winner.session
            winner.session?.let {
                d.representation = it.bytes.representation
                monitorWinner(player, it)
            }
            winner.directAudio?.let {
                d.representation = it
                d.nativeExtraction = true
                d.mode = "NEWPIPE_DIRECT"
            }
            if (winner.name == "Muify direct") {
                d.mode = "DIRECT_PERMANENT"
            }
            val playedFromServer = winner.name == "Muify direct" || winner.name == "Muify server"
            val cacheNote = winner.cacheKey?.let { "ExoAudioCache($it)" } ?: "none (temporary)"
            d.terminal("WINNER: ${winner.name} in ${d.elapsed()}ms | mode=${d.mode} | cache=$cacheNote")
            install(
                player,
                checkNotNull(winner.preloaded).mediaItem,
                winner.track,
                cacheKey = winner.cacheKey,
                playedFromServer = playedFromServer,
                wasAlreadyCached = false,
                position = position
            )
            true
        } finally {
            staggerJob?.cancel()
            server.cancel()
            newPipeJobRef.get()?.cancel()
            for (source in preparedSources) {
                if (source !== committed?.preloaded) source.releasePreloadMediaSource()
            }
            val discardedSessions = created.filter { it !== committed?.session }
            val discardedLease = lease?.takeIf { it != committed?.session?.id }
            if (discardedSessions.isNotEmpty() || discardedLease != null) cleanup.launch {
                discardedSessions.forEach { it.bytes.close() }
                discardedLease?.let { runCatching { api.release(it) } }
            }
        }
    }

    private fun monitorWinner(player: ExoPlayer, session: Session) {
        session.heartbeat = scope.launch {
            while (isActive && active === session) {
                delay(30_000)
                try {
                    api.heartbeat(session.id)
                } catch (error: HomeApiException) {
                    if (error.status in setOf(401, 403, 404, 410)) {
                        stopWinner(player, session, "Muify ended authorization (HTTP ${error.status}).")
                        return@launch
                    }
                } catch (_: IOException) {
                    // A temporary connection failure can recover on the next renewal.
                }
            }
        }
        if (session.state == State.SERVER_ONLY) return
        session.monitor = scope.launch {
            val deadline = SystemClock.elapsedRealtime() + 180_000
            while (isActive && active === session && SystemClock.elapsedRealtime() < deadline) {
                try {
                    val status = api.status(session.id)
                    if (status.hybridText("videoId") != session.diagnostics.videoId) throw IOException("Session video mismatch")
                    val original = status.obj("original")
                    if (original?.hybridText("status") == "ready") {
                        if (switch(session, original, 4)) {
                            session.diagnostics.terminal("Verified the same original bytes and switched the delivery host as required by Muify’s playback contract.")
                            return@launch
                        }
                    } else if (status.hybridText("state") in setOf("failed", "fallback") ||
                        original?.hybridText("status") == "failed") {
                        stopWinner(player, session, "Muify could not verify a continuation of the original stream.")
                        return@launch
                    }
                } catch (error: IOException) {
                    if (error is HomeApiException && error.status !in setOf(401, 403, 404, 410)) {
                        delay(1_000)
                        continue
                    }
                    stopWinner(player, session, "Verification or stream authorization failed.")
                    return@launch
                }
                delay(1_000)
            }
            if (active === session) stopWinner(player, session, "Verification of the original stream timed out.")
        }
    }

    private fun stopWinner(player: ExoPlayer, session: Session, reason: String) {
        if (active !== session) return
        winnerStopped = true
        if (player.currentMediaItem?.localConfiguration?.uri == session.uri) {
            player.pause()
            player.stop()
        }
        session.diagnostics.terminal("$reason Retry to start a new attempt.")
        session.bytes.close()
        session.heartbeat?.cancel()
        cleanup.launch { runCatching { api.release(session.id) } }
    }

    private suspend fun switch(session: Session, original: JsonObject, blocks: Int): Boolean {
        session.state = State.VERIFYING
        session.diagnostics.event("SERVER_ORIGINAL_READY")
        val manifest = api.manifest(session.id, original.hybridText("manifestUrl") ?: throw IOException("Missing manifest"))
        session.diagnostics.event("MANIFEST_RECEIVED")
        val path = original.hybridText("streamUrl") ?: throw IOException("Missing original stream")
        session.state = State.PREBUFFERING
        val committed = runInterruptible(Dispatchers.IO) {
            session.bytes.handoff(path, HybridManifest.parse(manifest, session.bytes.representation,
                original.hybridText("etag")), blocks)
        }
        session.state = if (committed) State.SERVER_ONLY else State.BUFFERING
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
                d.terminal("Playback started in ${d.firstAudioMs}ms (${d.initialMode}). Playhead advancing.")
                if (d.initialMode == "NEWPIPE_DIRECT") d.event("NATIVE_FIRST_PLAYBACK")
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

    fun onError(player: ExoPlayer, code: String) {
        val winner = currentWinner ?: return
        if (player.currentMediaItem?.localConfiguration?.uri != winner.uri) return
        if (winner.directAudio != null) trace?.videoId?.let(NewPipeAudioResolver::invalidate)
        trace?.terminal("${winner.name} playback failed ($code). Press Play to retry.")
        winner.session?.let {
            it.monitor?.cancel()
            it.heartbeat?.cancel()
        }
    }

    fun retryWinner(player: ExoPlayer): Boolean {
        val winner = currentWinner ?: return false
        val original = restoreItem ?: return false
        if ((!winnerStopped && player.playerError == null) ||
            player.currentMediaItem?.localConfiguration?.uri != winner.uri) return false
        val index = player.currentMediaItemIndex
        val pending = original.forPlaybackRace(System.nanoTime())
        releaseActive()
        installing = true
        try {
            player.replaceMediaItem(index, pending)
            player.seekToDefaultPosition(index)
        } finally {
            installing = false
        }
        trackChanged(pending)
        return true
    }

    private fun install(
        player: ExoPlayer, replacement: MediaItem, track: String?,
        cacheKey: String?, playedFromServer: Boolean, wasAlreadyCached: Boolean,
        position: Long = player.currentPosition, play: Boolean = player.playWhenReady
    ) {
        val index = player.currentMediaItemIndex
        installing = true
        try {
            player.replaceMediaItem(index, replacement)
            player.seekTo(index, position.coerceAtLeast(0))
            player.prepare()
            player.playWhenReady = play
            started(track, cacheKey, playedFromServer, wasAlreadyCached)
        } finally {
            installing = false
        }
    }

    fun retain(player: ExoPlayer, uri: Uri?) {
        val winner = currentWinner ?: return
        if (winner.uri == uri) return
        val original = restoreItem
        releaseActive()
        if (original == null) return
        scope.launch {
            installing = true
            try {
                for (index in 0 until player.mediaItemCount) {
                    if (player.getMediaItemAt(index).localConfiguration?.uri == winner.uri) {
                        player.replaceMediaItem(index, original.forPlaybackRace(0))
                    }
                }
            } finally {
                installing = false
            }
        }
    }

    fun releaseActive() {
        currentWinner?.preloaded?.releasePreloadMediaSource()
        currentWinner = null
        restoreItem = null
        val session = active ?: return
        active = null
        session.state = State.RELEASED
        session.monitor?.cancel()
        session.heartbeat?.cancel()
        cleanup.launch {
            session.bytes.close()
            runCatching { api.release(session.id) }
        }
    }

    fun trackChanged(item: MediaItem?) {
        if (installing) return
        if (item == traceItem) return
        failedItem = null
        beginTrace(item)
    }

    private fun beginTrace(item: MediaItem?, retryAt: Long? = null): HybridDiagnostics? {
        trace?.summary()
        traceItem = item
        val tappedAt = item?.mediaMetadata?.extras?.getLong(PLAYBACK_TAP_TIME) ?: 0
        val attempt = PlaybackTerminal.begin(retryAt ?: tappedAt.takeIf { it > 0 } ?: System.nanoTime())
        trace = item?.takeIf { it.isMuifyTrack() }?.let {
            HybridDiagnostics(diagnosticsEnabled, it.catalogVideoId(), attempt).apply {
                terminal("Playback attempt started.")
                trackId = it.libraryId()
                if (!it.isPendingTrack()) {
                    mode = "PERMANENT_SERVER"
                    val hasUrl = if (it.storedStreamUrl() != null) "yes" else "no"
                    terminal("Track: id=${it.libraryId() ?: "none"} | videoId=${it.catalogVideoId().ifBlank { "none" }} | status=${it.storedStatus()} | streamUrl=$hasUrl")
                    terminal("Step 0 (Local): playing directly from phone cache/storage.")
                }
                event("PLAY_REQUEST")
                if (!it.isPendingTrack()) event("PERMANENT_FILE_ALREADY_READY", "evidence=ready_queue_metadata")
            }
        }
        return trace
    }

    fun seek(positionMs: Long) {
        active?.bytes?.limitUpstream(false)
        active?.bytes?.invalidateContinuation()
        trace?.event("SEEK_REQUEST", "targetMs=$positionMs")
    }

    fun permanentBytes(count: Int) { trace?.permanentReceived?.addAndGet(count.toLong()) }
    fun decoder() { trace?.let { it.decoders++ } }
    fun underrun() { trace?.let { it.underruns++ } }

    private fun reason(payload: JsonObject): String =
        payload.obj("error")?.hybridText("code")?.takeIf { it.matches(Regex("[a-z0-9_]{1,64}")) }
            ?: "backend_returned_${payload.hybridText("state")?.takeIf { it in listOf("ready", "preparing", "hybrid", "fallback", "failed") } ?: "unknown"}"

    private fun JsonObject.obj(name: String): JsonObject? = get(name) as? JsonObject

    private fun isHttp404(error: Throwable): Boolean =
        generateSequence<Throwable>(error) { it.cause }.any {
            it is HttpDataSource.InvalidResponseCodeException && it.responseCode == 404
        }

    internal companion object {
        val missingClassPattern = Regex("""\bL?([a-zA-Z0-9_$]+(?:[./][a-zA-Z0-9_$]+)+);?""")
        val supportedAudioFormats: Set<String> by lazy {
            val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filterNot { it.isEncoder }
            mapOf("m4a/aac" to "audio/mp4a-latm", "webm/opus" to "audio/opus")
                .filterValues { mime -> decoders.any { codec -> codec.supportedTypes.any { it.equals(mime, true) } } }.keys
        }
    }
}
