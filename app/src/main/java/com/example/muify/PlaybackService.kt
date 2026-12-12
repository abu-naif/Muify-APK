package com.example.muify

import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

object MuifyBackend {
    @Volatile private var instance: HomeRepository? = null
    fun initialize(context: android.content.Context) {
        ServerConfig.initialize(context)
        if (instance == null) synchronized(this) {
            if (instance == null) instance = HomeRepository(context.applicationContext)
        }
    }
    val repository: HomeRepository
        get() = checkNotNull(instance) { "MuifyBackend must be initialized by MainActivity first." }
}

@UnstableApi
internal object ExoAudioCache {
    private const val MAX_CACHE_BYTES = 150L * 1024 * 1024
    @Volatile private var instance: SimpleCache? = null

    fun get(context: android.content.Context): SimpleCache =
        instance ?: synchronized(this) {
            instance ?: SimpleCache(
                File(context.applicationContext.cacheDir, "exo_audio_cache"),
                LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
                StandaloneDatabaseProvider(context.applicationContext)
            ).also { instance = it }
        }
}

internal enum class CacheRetentionAction { KEEP, KEEP_AND_FINISH_SERVER, EVICT }

internal fun decideCacheRetention(
    isMetered: Boolean,
    reachedEnd: Boolean,
    playedMs: Long,
    durationMs: Long,
    playedFromServer: Boolean
): CacheRetentionAction {
    val fraction = if (durationMs > 0L) playedMs.toDouble() / durationMs.toDouble() else 0.0
    val fullyPlayed = reachedEnd || fraction >= 0.95
    return if (isMetered) {
        if (fullyPlayed) CacheRetentionAction.KEEP else CacheRetentionAction.EVICT
    } else {
        when {
            fullyPlayed || fraction >= 0.50 ->
                if (playedFromServer) CacheRetentionAction.KEEP_AND_FINISH_SERVER else CacheRetentionAction.KEEP
            else -> CacheRetentionAction.EVICT
        }
    }
}

@UnstableApi
class PlaybackService : MediaSessionService() {
    companion object {
        // Both the service and its UI controller run in the app process.
        internal var hasSession = false
            private set
    }

    private var session: MediaSession? = null
    private var streamCache: SimpleCache? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var historyJob: Job? = null
    private var historyTrackId: String? = null
    private var watchJob: Job? = null
    private var prefetchJob: Job? = null
    private var prefetchingId: String? = null
    private var preResolveJob: Job? = null
    private var preResolvingVideoId: String? = null
    private var wholeJob: Job? = null
    private var wholeId: String? = null
    private var raceFallbackJob: Job? = null
    private var activeCacheKey: String? = null
    private var activeTrackId: String? = null
    private var activePlayedFromServer = false
    private var activeWasAlreadyCached = false
    private var activeDurationMs = 0L
    private var activeMaxPositionMs = 0L
    private var activeReachedEnd = false
    private var activeRetentionHandled = true
    private var restoring = false
    private var recommendations: RecommendationController? = null
    private var hybridPlayback: HybridPlaybackCoordinator? = null
    private var listenGeneration = 0
    @Volatile private var listenedSeconds = 0.0
    private var notificationPosted = false

    override fun onCreate() {
        super.onCreate()
        MuifyBackend.initialize(applicationContext)
        scope.launch(Dispatchers.IO) { runCatching { NewPipeAudioResolver.warmUp() } }
        val repository = MuifyBackend.repository
        val saved = PlaybackStore.read(this)
        val cache = ExoAudioCache.get(this)
        streamCache = cache
        val upstream = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(repository.client))
            .setTransferListener(object : androidx.media3.datasource.TransferListener {
                override fun onTransferInitializing(source: androidx.media3.datasource.DataSource, spec: DataSpec, network: Boolean) {}
                override fun onTransferStart(source: androidx.media3.datasource.DataSource, spec: DataSpec, network: Boolean) {}
                override fun onTransferEnd(source: androidx.media3.datasource.DataSource, spec: DataSpec, network: Boolean) {}
                override fun onBytesTransferred(source: androidx.media3.datasource.DataSource, spec: DataSpec,
                    network: Boolean, bytes: Int) {
                    if (network) hybridPlayback?.permanentBytes(bytes)
                }
            })
        val resolving = ResolvingDataSource.Factory(upstream) { spec ->
            if (spec.uri.scheme != "muify") spec else if (spec.uri.host == "pending") {
                throw java.io.IOException("This song is still being prepared.")
            } else {
                val id = Uri.decode(spec.uri.lastPathSegment.orEmpty())
                val savedFile = OfflineTracks.file(this, id)
                val uri = if (savedFile.exists()) Uri.fromFile(savedFile) else {
                    // The shared HTTP client authenticates the stream with the account session.
                    Uri.parse(repository.streamUrl(id))
                }
                spec.withUri(uri)
            }
        }
        fun isLocallyCached(id: String): Boolean {
            val offline = OfflineTracks.file(this, id)
            if (offline.isFile && offline.length() > 0) return true
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(id))
            return length > 0 && cache.isCached(id, 0, length)
        }
        fun cacheCandidate(id: String): androidx.media3.datasource.DataSource.Factory? {
            val offline = OfflineTracks.file(this, id)
            if (offline.isFile && offline.length() > 0) {
                return ResolvingDataSource.Factory(upstream) { it.withUri(Uri.fromFile(offline)) }
            }
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(id))
            if (length <= 0 || !cache.isCached(id, 0, length)) {
                // Evict any partial/stale cache from a different source or container before starting
                // a fresh stream so CacheDataSource never mixes bytes across formats on seek.
                runCatching { cache.removeResource(id) }
                return null
            }
            return androidx.media3.datasource.DataSource.Factory {
                val source = CacheDataSource.Factory().setCache(cache).setCacheWriteDataSinkFactory(null).createDataSource()
                object : androidx.media3.datasource.DataSource by source {
                    override fun open(dataSpec: DataSpec): Long =
                        source.open(dataSpec.buildUpon().setKey(id).build())
                }
            }
        }
        fun clearPartialCache(key: String) {
            if (!isLocallyCached(key)) {
                runCatching { cache.removeResource(key) }
            }
        }
        fun serverCandidate(id: String, streamUrl: String?, onFirstPayloadByte: (() -> Unit)?): androidx.media3.datasource.DataSource.Factory {
            val targetUrl = streamUrl?.takeIf { it.isNotBlank() } ?: repository.streamUrl(id)
            val directUpstream = androidx.media3.datasource.DataSource.Factory {
                val inner = upstream.createDataSource()
                var notified = false
                object : androidx.media3.datasource.DataSource by inner {
                    override fun open(dataSpec: DataSpec): Long =
                        inner.open(dataSpec.buildUpon().setUri(Uri.parse(targetUrl)).setKey(id).build())

                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        val count = inner.read(buffer, offset, length)
                        if (count > 0 && !notified) {
                            notified = true
                            onFirstPayloadByte?.invoke()
                        }
                        return count
                    }
                }
            }
            return CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(directUpstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }
        fun cacheWrap(key: String, rawUpstream: androidx.media3.datasource.DataSource.Factory): androidx.media3.datasource.DataSource.Factory {
            val keyedUpstream = androidx.media3.datasource.DataSource.Factory {
                val inner = rawUpstream.createDataSource()
                object : androidx.media3.datasource.DataSource by inner {
                    override fun open(dataSpec: DataSpec): Long =
                        inner.open(dataSpec.buildUpon().setKey(key).build())
                }
            }
            return CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(keyedUpstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
        val cached = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(resolving)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val normal = DefaultMediaSourceFactory(cached, extractorsFactory)
        val factory = object : androidx.media3.exoplayer.source.MediaSource.Factory by normal {
            override fun createMediaSource(mediaItem: MediaItem): androidx.media3.exoplayer.source.MediaSource {
                val uri = mediaItem.localConfiguration?.uri
                return uri?.let { hybridPlayback?.preloadedSource(it) } ?: normal.createMediaSource(mediaItem)
            }
        }
        val loadControl = NativeStartupLoadControl(isMeteredNetwork = ::isMeteredNetwork)
        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(factory)
            .setLoadControl(loadControl)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val hybrid = HybridPlaybackCoordinator(this, repository, scope, File(cacheDir, "hybrid"), loadControl.allocator,
            ::cacheCandidate, ::serverCandidate, ::cacheWrap,
            packageName.endsWith(".benchmark") || packageName.endsWith(".phoneonly") ||
                applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) { id, key, fromServer, alreadyCached ->
            if (activeCacheKey != key) {
                finalizeActiveCache()
            }
            activeTrackId = id
            activeCacheKey = key
            activePlayedFromServer = fromServer
            activeWasAlreadyCached = alreadyCached
            activeDurationMs = player.duration.takeIf { it > 0L } ?: 0L
            activeMaxPositionMs = player.currentPosition.coerceAtLeast(0L)
            activeReachedEnd = false
            activeRetentionHandled = false
            if (historyTrackId != id) startHistory(player, id)
        }
        hybridPlayback = hybrid
        recommendations = RecommendationController(
            player,
            scope,
            onQueueChanged = {
                if (!restoring) PlaybackStore.write(this, player)
                pinAround(player)
            },
            onPlayable = { id ->
                startHistory(player, id)
                pinAround(player)
            },
            prepareHybrid = { hybrid.prepare(player, it) }
        )
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onAudioDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) = hybrid.decoder()

            override fun onAudioUnderrun(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) = hybrid.underrun()
        })
        player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK && !hybrid.installing) hybrid.seek(newPosition.positionMs)
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (hybrid.installing) return
                recommendations?.cancelPrepare()
                hybrid.retain(player, mediaItem?.localConfiguration?.uri)
                if (recommendations?.applying == true) return
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        activeReachedEnd = true
                    }
                    finalizeActiveCache()
                    hybrid.trackChanged(mediaItem)
                }
                val heard = listenedSeconds
                recommendations?.onTransition(reason, heard)
                prefetchingId = null
                preResolvingVideoId = null
                if (!restoring) PlaybackStore.write(this@PlaybackService, player)
                val current = player.currentMediaItem
                raceFallbackJob?.cancel()
                raceFallbackJob = null
                if (current?.isMuifyTrack() != true) return
                if (!restoring && !current.isPendingTrack() && current.localConfiguration?.uri?.host != "race") {
                    val currentId = current.libraryId()
                    val currentCacheKey = currentId ?: current.catalogVideoId().takeIf { it.length == 11 }
                    val currentIndex = player.currentMediaItemIndex
                    if (currentCacheKey != null && (currentId != null || current.catalogVideoId().length == 11) &&
                        currentIndex in 0 until player.mediaItemCount) {
                        raceFallbackJob = scope.launch {
                            val localReady = withContext(Dispatchers.IO) { isLocallyCached(currentCacheKey) }
                            if (player.currentMediaItem != current || player.currentMediaItemIndex != currentIndex) return@launch
                            activeTrackId = currentId
                            activeCacheKey = currentCacheKey
                            activePlayedFromServer = !localReady
                            activeWasAlreadyCached = localReady
                            activeDurationMs = player.duration.takeIf { it > 0L } ?: 0L
                            activeMaxPositionMs = player.currentPosition.coerceAtLeast(0L)
                            activeReachedEnd = false
                            activeRetentionHandled = false
                            if (localReady) {
                                PlaybackTerminal.note("Seamless local cache: $currentCacheKey")
                                return@launch
                            }
                            if (player.playbackState == Player.STATE_READY || player.isPlaying || player.currentPosition > 0L) {
                                PlaybackTerminal.note("Seamless server stream: $currentCacheKey (already ready)")
                                return@launch
                            }
                            val startedAt = SystemClock.elapsedRealtime()
                            while (isActive) {
                                if (player.currentMediaItem != current || player.currentMediaItemIndex != currentIndex || !player.playWhenReady) {
                                    return@launch
                                }
                                if (player.playbackState == Player.STATE_READY || player.isPlaying || player.currentPosition > 0L) {
                                    val elapsed = SystemClock.elapsedRealtime() - startedAt
                                    PlaybackTerminal.note("Seamless server stream ready in ${elapsed}ms ($currentCacheKey)")
                                    return@launch
                                }
                                if (player.playerError != null ||
                                    SystemClock.elapsedRealtime() - startedAt >= SERVER_FIRST_BYTE_HEAD_START_MS) {
                                    break
                                }
                                delay(50)
                            }
                            if (player.currentMediaItem == current &&
                                player.currentMediaItemIndex == currentIndex &&
                                player.playWhenReady &&
                                player.playbackState != Player.STATE_READY &&
                                !player.isPlaying &&
                                player.currentPosition == 0L) {
                                PlaybackTerminal.note("Server stream slow/errored on transition — falling back to race ($currentCacheKey)")
                                val racing = current.forPlaybackRace(System.nanoTime())
                                player.replaceMediaItem(currentIndex, racing)
                                player.prepare()
                            }
                        }
                    }
                }
                pinAround(player)
                val id = current.libraryId()
                if (id != null) startHistory(player, id)
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (recommendations?.applying == true || restoring || hybrid.installing) return
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                    recommendations?.abandonInFlight()
                    recommendations?.onPlaylistChanged()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    activeReachedEnd = true
                    finalizeActiveCache()
                    recommendations?.onQueueEnded(listenedSeconds)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) {
                    recommendations?.onPlaying()
                } else {
                    recommendations?.cancelPrepare()
                    raceFallbackJob?.cancel()
                    raceFallbackJob = null
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) return
                val item = player.currentMediaItem
                val initial = player.currentPosition
                scope.launch {
                    while (player.isPlaying && player.currentMediaItem == item) {
                        if (player.currentPosition > initial) {
                            hybrid.updateBuffer(player)
                            break
                        }
                        delay(20)
                    }
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                hybrid.onError(player, error.errorCodeName)
                recommendations?.onPlayerError()
            }
        })
        if (saved != null) {
            restoring = true
            recommendations?.restoring = true
            player.setMediaItems(saved.items, saved.index, saved.positionMs)
            player.shuffleModeEnabled = saved.shuffle
            player.repeatMode = saved.repeat
            player.prepare()
            player.playWhenReady = false
            if (player.currentPosition < 500 && saved.positionMs > 1_000) {
                player.seekTo(saved.index, saved.positionMs)
            }
            restoring = false
            recommendations?.restoring = false
            recommendations?.captureCurrent()
            pinAround(player)
        }
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // /api/artwork requires the session cookie. The default loader does not send it, so the
        // notification thumbnail stays blank.
        val artworkLoader = androidx.media3.session.CacheBitmapLoader(
            androidx.media3.datasource.DataSourceBitmapLoader(
                androidx.media3.datasource.DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get(),
                OkHttpDataSource.Factory(repository.client),
                null,
                512
            )
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(activity)
            .setBitmapLoader(artworkLoader)
            .setCallback(object : MediaSession.Callback {
                override fun onPlayerCommandRequest(
                    session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int
                ): Int {
                    if (playerCommand == Player.COMMAND_PREPARE) {
                        if (hybrid.retryWinner(player) || hybrid.allowRetry(player.currentMediaItem)) {
                            recommendations?.abandonInFlight()
                            recommendations?.onPlaylistChanged()
                        }
                    }
                    return androidx.media3.session.SessionResult.RESULT_SUCCESS
                }

                override fun onSetMediaItems(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                    startIndex: Int,
                    startPositionMs: Long
                ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                    // A whole-file download of the current song holds the cache. Cancel it
                    // before the player opens the song that was just chosen.
                    cancelCaching()
                    recommendations?.abandonInFlight()
                    // Media3 can pass an immutable list through this Java callback.
                    val queue = if (startIndex in mediaItems.indices) {
                        mediaItems.toMutableList().apply { this[startIndex] = this[startIndex].forPlaybackRace() }
                    } else mediaItems
                    return Futures.immediateFuture(
                        MediaSession.MediaItemsWithStartPosition(queue, startIndex, startPositionMs)
                    )
                }
            })
            .build()
        hasSession = true
        cacheReaders = cached
        watchJob = scope.launch {
            var savedPosition = Long.MIN_VALUE
            var savedIndex = -2
            while (isActive) {
                hybrid.updateBuffer(player)
                val currentDuration = player.duration
                if (currentDuration > 0L) activeDurationMs = currentDuration
                val currentPos = player.currentPosition
                if (currentPos > activeMaxPositionMs) activeMaxPositionMs = currentPos
                recommendations?.tick(currentDuration)
                maybePrefetch(player)
                val index = player.currentMediaItemIndex
                val position = player.currentPosition
                val positionReady = position > 0 ||
                    player.playbackState == Player.STATE_READY ||
                    player.playbackState == Player.STATE_ENDED
                if (player.mediaItemCount > 0 && positionReady &&
                    (index != savedIndex || abs(position - savedPosition) >= 5_000)) {
                    PlaybackStore.write(this@PlaybackService, player)
                    savedIndex = index
                    savedPosition = position
                }
                delay(1_000)
            }
        }
    }

    private var cacheReaders: CacheDataSource.Factory? = null

    private fun pinAround(player: Player) = Unit

    private fun cancelCaching() {
        wholeJob?.cancel()
        wholeJob = null
        wholeId = null
        prefetchJob?.cancel()
        prefetchJob = null
        prefetchingId = null
        preResolveJob?.cancel()
        preResolveJob = null
        preResolvingVideoId = null
        raceFallbackJob?.cancel()
        raceFallbackJob = null
    }

    private fun isMeteredNetwork(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.isActiveNetworkMetered
    }

    private fun finalizeActiveCache() {
        if (activeRetentionHandled) return
        activeRetentionHandled = true
        val key = activeCacheKey ?: return
        if (activeWasAlreadyCached) return
        val metered = isMeteredNetwork()
        val action = decideCacheRetention(
            isMetered = metered,
            reachedEnd = activeReachedEnd,
            playedMs = activeMaxPositionMs,
            durationMs = activeDurationMs,
            playedFromServer = activePlayedFromServer
        )
        val pct = if (activeDurationMs > 0L) ((activeMaxPositionMs * 100L) / activeDurationMs).coerceIn(0L, 100L) else 0L
        val netLabel = if (metered) "cellular" else "wifi"
        when (action) {
            CacheRetentionAction.KEEP -> {
                PlaybackTerminal.note("Cache: KEPT ($key, $netLabel, played=$pct%).")
            }
            CacheRetentionAction.KEEP_AND_FINISH_SERVER -> {
                PlaybackTerminal.note("Cache: KEPT + finishing server ($key, $netLabel, played=$pct%).")
                val trackId = activeTrackId
                if (!trackId.isNullOrBlank()) cacheWhole(trackId)
            }
            CacheRetentionAction.EVICT -> {
                PlaybackTerminal.note("Cache: EVICTED partial ($key, $netLabel, played=$pct%).")
                val cache = streamCache ?: return
                scope.launch(Dispatchers.IO) {
                    runCatching { cache.removeResource(key) }
                }
            }
        }
    }

    private fun maybePrefetch(player: Player) {
        pinAround(player)
        if (isMeteredNetwork()) return
        val duration = player.duration
        val remaining = if (duration == C.TIME_UNSET || duration <= 0) Long.MAX_VALUE
            else duration - player.currentPosition
        if (remaining > 20_000L) return
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex == player.currentMediaItemIndex) return
        val nextItem = player.getMediaItemAt(nextIndex)
        if (!nextItem.isMuifyTrack()) return
        val nextVideo = nextItem.catalogVideoId()
        if (nextVideo.length == 11 && nextVideo != preResolvingVideoId) {
            preResolvingVideoId = nextVideo
            preResolveJob?.cancel()
            preResolveJob = scope.launch(Dispatchers.IO) {
                try {
                    NewPipeAudioResolver.preResolve(nextVideo, HybridPlaybackCoordinator.supportedAudioFormats)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (preResolvingVideoId == nextVideo) preResolvingVideoId = null
                }
            }
        }
        val id = nextItem.libraryId() ?: return
        if (id == prefetchingId || id == wholeId) return
        prefetchingId = id
        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.IO) {
            try {
                writeWholeSong(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (prefetchingId == id) prefetchingId = null
            }
        }
    }

    /** Saves the entire file under filesDir so a later play does not download it again. */
    private fun cacheWhole(id: String) {
        if (id.isBlank() || id.startsWith("pending:") || id == wholeId || cacheReaders == null) return
        wholeId = id
        wholeJob?.cancel()
        wholeJob = scope.launch(Dispatchers.IO) {
            try {
                writeWholeSong(id)
            } catch (e: CancellationException) {
                if (wholeId == id) wholeId = null
                throw e
            } catch (_: Exception) {
                if (wholeId == id) wholeId = null
            }
        }
    }

    private suspend fun writeWholeSong(id: String) {
        val readers = cacheReaders ?: return
        val dataSource = readers.createDataSource()
        val spec = DataSpec.Builder().setUri(Uri.parse(trackCacheKey(id))).setKey(id).build()
        val writer = CacheWriter(dataSource, spec, null, null)
        try {
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { writer.cancel() }
                try {
                    writer.cache()
                    if (continuation.isActive) continuation.resume(Unit)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        } finally {
            runCatching { dataSource.close() }
        }
    }

    private fun startHistory(player: Player, id: String?) {
        historyTrackId = id
        historyJob?.cancel()
        listenGeneration++
        listenedSeconds = 0.0
        if (id.isNullOrBlank() || id.startsWith("pending:")) return
        if (!ServerConfig.current().connected) return
        val generation = listenGeneration
        historyJob = scope.launch { reportPlayback(player, id, generation) }
    }

    private suspend fun reportPlayback(player: Player, id: String, generation: Int) {
        var historyId: String? = null
        var listened = 0.0
        try {
            while (!player.isPlaying) {
                if (generation != listenGeneration) return
                delay(200)
            }
            if (generation != listenGeneration) return
            historyId = MuifyBackend.repository.beginPlay(id)
            var last = SystemClock.elapsedRealtime()
            var lastReport = last
            var wasPlaying = player.isPlaying
            while (currentCoroutineContext().isActive && generation == listenGeneration) {
                delay(1000)
                if (generation != listenGeneration) return
                val now = SystemClock.elapsedRealtime()
                if (wasPlaying && player.isPlaying) listened += (now - last).coerceAtMost(2000) / 1000.0
                wasPlaying = player.isPlaying
                last = now
                listenedSeconds = listened
                if (now - lastReport >= 15000) {
                    MuifyBackend.repository.reportListening(historyId, listened)
                    lastReport = now
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: java.io.IOException) {
            // Listening reports can fail independently of the audio stream.
        } finally {
            val history = historyId
            if (history != null && listened > 0) withContext(NonCancellable) {
                runCatching { MuifyBackend.repository.reportListening(history, listened) }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val player = session.player
        if (player.mediaItemCount == 0) {
            notificationPosted = false
            super.onUpdateNotification(session, startInForegroundRequired)
            return
        }
        // Keep the media notification alive across transient IDLE/loading/error states
        // (e.g. track switching, pending stream preparation, or race handoff) so it only
        // disappears when the user swipes it away or clears the queue.
        if (notificationPosted && (player.playbackState == Player.STATE_IDLE || player.playerError != null)) {
            return
        }
        notificationPosted = true
        super.onUpdateNotification(session, startInForegroundRequired)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        session?.player?.let { player ->
            PlaybackStore.write(this, player)
            player.playWhenReady = false
            player.pause()
            player.stop()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        hybridPlayback?.releaseActive()
        hybridPlayback?.trackChanged(null)
        hybridPlayback = null
        recommendations?.close()
        recommendations = null
        watchJob?.cancel()
        wholeJob?.cancel()
        prefetchJob?.cancel()
        preResolveJob?.cancel()
        raceFallbackJob?.cancel()
        historyJob?.cancel()
        session?.player?.let { PlaybackStore.write(this, it) }
        session?.run { player.release(); release() }
        session = null
        hasSession = false
        streamCache = null
        scope.cancel()
        super.onDestroy()
    }
}
