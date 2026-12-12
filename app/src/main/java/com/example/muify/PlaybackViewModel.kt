package com.example.muify

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class PlaybackProgress(
    val trackId: String? = null,
    val position: Long = 0,
    val duration: Long = 0,
    val buffered: Long = 0
)

data class PlaybackState(
    val queue: List<HomeTrack> = emptyList(),
    val index: Int = 0,
    val upNextIndices: List<Int> = emptyList(),
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val error: String? = null,
    val savingId: String? = null,
    val savedIds: Set<String> = emptySet(),
    val message: String? = null,
    val favouriteBusy: Boolean = false,
    val playlistName: String? = null
) {
    val track: HomeTrack? get() = queue.getOrNull(index)
}

@UnstableApi
class PlaybackViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow(PlaybackState())
    val state = mutableState.asStateFlow()
    private val mutableProgress = MutableStateFlow(PlaybackProgress())
    val progress = mutableProgress.asStateFlow()
    private val mutableLyrics = MutableStateFlow<LyricsState>(LyricsState.Idle)
    /** Lyrics for the current song, fetched on the phone (works with or without a server). */
    val lyrics = mutableLyrics.asStateFlow()
    private var lyricsKey: String? = null
    private var lyricsJob: Job? = null
    val imageLoader = MuifyBackend.repository.imageLoader(application)
    private var applyingJamRemote = false
    private val jamClient = JamClient(MuifyBackend.repository, viewModelScope, ::applyJamSync)
    val jam = jamClient.state
    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private val favourites = mutableMapOf<String, Boolean>()
    private val favouriteTrackIds = mutableMapOf<String, String>()
    private data class PendingQueue(val tracks: List<HomeTrack>, val index: Int, val playlistName: String?)
    private var pendingQueue: PendingQueue? = null
    private var pendingSelection: String? = null
    private var connection: ListenableFuture<MediaController>? = null
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            publish(rebuildQueue = events.contains(Player.EVENT_TIMELINE_CHANGED) ||
                events.contains(Player.EVENT_MEDIA_METADATA_CHANGED) ||
                events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION))
            publishProgress()
            updateProgress()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && !applyingJamRemote) {
                jam.value.room?.let { room ->
                    jamClient.send(buildJsonObject {
                        put("type", "track_ended")
                        put("index", room.index)
                    })
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && !applyingJamRemote) {
                jam.value.room?.let { room ->
                    jamClient.send(buildJsonObject {
                        put("type", "track_ended")
                        put("index", room.index)
                    })
                }
            }
        }
    }

    init {
        viewModelScope.launch {
            mutableProgress.subscriptionCount.collect { updateProgress() }
        }
        viewModelScope.launch {
            jam.collect { jamState ->
                if (jamState.room == null && mutableState.value.playlistName?.startsWith("Jam · ") == true) {
                    mutableState.value = mutableState.value.copy(playlistName = null)
                }
            }
        }
        if (PlaybackService.hasSession || PlaybackStore.exists(application)) connect()
    }

    private var pendingClear = false

    private fun connect() {
        if (connection != null) return
        val application = getApplication<Application>()
        val future = MediaController.Builder(application,
            SessionToken(application, ComponentName(application, PlaybackService::class.java))).buildAsync()
        connection = future
        future.addListener({
            if (connection !== future) return@addListener
            try {
                controller = future.get().also { it.addListener(listener) }
                if (pendingClear) {
                    pendingQueue = null
                    stopAndForget(controller)
                } else {
                    pendingQueue?.let { (tracks, index, playlistName) -> playFromPlaylist(tracks, index, playlistName) }
                    pendingQueue = null
                }
                publish(rebuildQueue = true)
                publishProgress()
                refreshSaved()
            } catch (_: Exception) {
                connection = null
                pendingQueue = null
                MediaController.releaseFuture(future)
                mutableState.value = mutableState.value.copy(error = "Could not connect to the audio player.")
            }
        }, ContextCompat.getMainExecutor(application))
    }

    fun clearPlayback() {
        jamClient.leaveJam()
        pendingClear = true
        pendingQueue = null
        PlaybackStore.clear(getApplication())
        val player = controller
        if (player == null) {
            if (PlaybackService.hasSession) connect()
            mutableState.value = PlaybackState()
            mutableProgress.value = PlaybackProgress()
            return
        }
        stopAndForget(player)
    }

    private fun stopAndForget(player: MediaController?) {
        pendingClear = false
        player?.pause()
        player?.clearMediaItems()
        mutableState.value = PlaybackState()
        mutableProgress.value = PlaybackProgress()
        loadLyricsFor(null)
    }

    fun jamShareLink(code: String): String = jamClient.shareLink(code)
    fun startJam() = jamClient.startJam(
        mutableState.value.queue,
        mutableState.value.index,
        mutableProgress.value.position,
        mutableState.value.playing
    )
    fun joinJam(code: String) = jamClient.joinJam(code)
    fun leaveJam() = jamClient.leaveJam()
    fun endJam() = jamClient.endJam()
    fun jamAddTrack(track: HomeTrack) = jamClient.addTrack(track)
    fun jamRemoveTrack(index: Int) = jamClient.removeTrack(index)
    fun jamSelectTrack(index: Int) = jamClient.selectTrack(index)
    fun jamToggleGuestControl() = jamClient.toggleGuestControl()

    private fun applyJamSync(room: JamRoomState, targetPositionMs: Long, versionChanged: Boolean) {
        if (!JamRuntime.active || jam.value.room?.code != room.code) return
        val tracks = room.queue.map { it.track }
        if (tracks.isEmpty()) return
        val targetIndex = room.index.coerceIn(0, tracks.lastIndex)
        val targetTrack = tracks[targetIndex]
        val currentTrack = mutableState.value.track
        fun trackKey(t: HomeTrack?): String =
            t?.id?.ifBlank { null } ?: t?.videoId?.ifBlank { null } ?: t?.title.orEmpty()
        val sameActiveTrack = currentTrack != null && trackKey(currentTrack) == trackKey(targetTrack)

        applyingJamRemote = true
        try {
            val player = controller
            if (!sameActiveTrack || player == null) {
                playFromPlaylistInternal(tracks, targetIndex, "Jam · ${room.code}", targetPositionMs, room.isPlaying)
            } else {
                val curIdx = player.currentMediaItemIndex
                val queueDiffers = player.mediaItemCount != tracks.size ||
                    curIdx != targetIndex ||
                    (0 until player.mediaItemCount).any { idx ->
                        val item = player.getMediaItemAt(idx)
                        val existingKey = item.libraryId()?.ifBlank { null }
                            ?: item.catalogVideoId().ifBlank { null }
                            ?: item.mediaMetadata.title?.toString().orEmpty()
                        existingKey != trackKey(tracks[idx])
                    }
                if (queueDiffers && curIdx in 0 until player.mediaItemCount) {
                    val label = "Jam · ${room.code}"
                    val items = tracks.map { it.toPlaybackItem(label) }
                    if (curIdx + 1 < player.mediaItemCount) {
                        player.removeMediaItems(curIdx + 1, player.mediaItemCount)
                    }
                    if (curIdx > 0) {
                        player.removeMediaItems(0, curIdx)
                    }
                    if (targetIndex > 0) {
                        player.addMediaItems(0, items.subList(0, targetIndex))
                    }
                    if (targetIndex + 1 < items.size) {
                        player.addMediaItems(targetIndex + 1, items.subList(targetIndex + 1, items.size))
                    }
                }
                val bufferingNow = player.playbackState == Player.STATE_BUFFERING
                val thresholdMs = when {
                    !room.isPlaying -> 500L
                    versionChanged -> 1_500L
                    else -> 3_500L
                }
                if (kotlin.math.abs(player.currentPosition - targetPositionMs) > thresholdMs &&
                    (versionChanged || !bufferingNow)
                ) {
                    player.seekTo(targetPositionMs.coerceAtLeast(0L))
                }
                if (room.isPlaying && (!player.playWhenReady || player.playbackState == Player.STATE_ENDED)) {
                    if (player.playerError != null || player.playbackState == Player.STATE_IDLE) player.prepare()
                    player.play()
                } else if (!room.isPlaying && player.playWhenReady) {
                    player.pause()
                }
            }
        } finally {
            applyingJamRemote = false
        }
    }

    fun play(tracks: List<HomeTrack>, index: Int = 0) = playFromPlaylist(tracks, index, null)

    fun playFromPlaylist(tracks: List<HomeTrack>, index: Int, playlistName: String?) {
        val room = jam.value.room
        if (room != null && !applyingJamRemote) {
            if (room.canControl) {
                jamClient.send(buildJsonObject {
                    put("type", "set_queue")
                    put("tracks", buildJsonArray { tracks.forEach { add(jamClient.trackToJson(it)) } })
                    put("index", index.coerceIn(0, (tracks.size - 1).coerceAtLeast(0)))
                    put("positionMs", 0)
                    put("isPlaying", true)
                })
            } else {
                mutableState.value = mutableState.value.copy(
                    message = "You're in a Jam. Leave the Jam to play your own music."
                )
            }
            return
        }
        playFromPlaylistInternal(tracks, index, playlistName, 0L, true)
    }

    private fun playFromPlaylistInternal(
        tracks: List<HomeTrack>, index: Int, playlistName: String?, startPositionMs: Long, playNow: Boolean
    ) {
        pendingClear = false
        if (tracks.isEmpty() || index !in tracks.indices) return
        val tappedAt = System.nanoTime()
        val items = tracks.mapIndexed { at, track ->
            track.toPlaybackItem(playlistName).let { if (at == index) it.forPlaybackRace(tappedAt) else it }
        }
        pendingSelection = items[index].mediaId
        // Show the chosen song on the bar before the session finishes swapping.
        mutableState.value = mutableState.value.copy(
            queue = tracks, index = index, playlistName = playlistName, playing = playNow, buffering = true,
            error = null, message = null, upNextIndices = emptyList()
        )
        loadLyricsFor(tracks[index])
        val player = controller
        if (player == null) {
            pendingQueue = PendingQueue(tracks, index, playlistName)
            connect()
            return
        }
        // Replacing an active item without stopping can leave the session idle and silent.
        player.stop()
        player.setMediaItems(items, index, startPositionMs.coerceAtLeast(0L))
        player.prepare()
        if (playNow) player.play() else player.pause()
        publishProgress()
        refreshSaved()
    }

    fun toggle() {
        val room = jam.value.room
        if (room != null && !applyingJamRemote) {
            if (!room.canControl) {
                mutableState.value = mutableState.value.copy(message = "Only the Jam host can control playback right now.")
                return
            }
            val pos = controller?.currentPosition?.coerceAtLeast(0L) ?: mutableProgress.value.position
            jamClient.send(buildJsonObject {
                put("type", if (mutableState.value.playing) "pause" else "play")
                put("positionMs", pos)
            })
            return
        }
        controller?.let {
            if (it.playerError == null && it.playWhenReady && it.playbackState != Player.STATE_ENDED) it.pause() else {
                if (it.playerError != null || it.playbackState == Player.STATE_IDLE) it.prepare()
                if (it.playbackState == Player.STATE_ENDED) it.seekToDefaultPosition()
                it.play()
            }
        }
    }

    fun seek(position: Long) {
        val clamped = position.coerceIn(0, mutableProgress.value.duration.coerceAtLeast(position))
        val room = jam.value.room
        if (room != null && !applyingJamRemote) {
            if (!room.canControl) {
                mutableState.value = mutableState.value.copy(message = "Only the Jam host can seek right now.")
                return
            }
            jamClient.send(buildJsonObject {
                put("type", "seek")
                put("positionMs", clamped)
            })
            return
        }
        controller?.seekTo(position.coerceIn(0, mutableProgress.value.duration))
    }

    fun previous() {
        val room = jam.value.room
        if (room != null && !applyingJamRemote) {
            if (room.canControl) jamClient.send(buildJsonObject { put("type", "previous") })
            else mutableState.value = mutableState.value.copy(message = "Only the Jam host can control playback right now.")
            return
        }
        controller?.seekToPrevious()
    }

    fun next() {
        val room = jam.value.room
        if (room != null && !applyingJamRemote) {
            if (room.canControl) jamClient.send(buildJsonObject { put("type", "next") })
            else mutableState.value = mutableState.value.copy(message = "Only the Jam host can control playback right now.")
            return
        }
        controller?.seekToNextMediaItem()
    }

    fun jumpTo(index: Int) {
        val room = jam.value.room
        if (room != null && !applyingJamRemote) {
            if (room.canControl) jamClient.selectTrack(index)
            else mutableState.value = mutableState.value.copy(message = "Only the Jam host can control playback right now.")
            return
        }
        controller?.let {
            if (index in 0 until it.mediaItemCount) {
                it.seekToDefaultPosition(index)
                it.prepare()
                it.play()
            }
        }
    }
    fun shuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
    fun repeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun syncFavourites(tracks: List<HomeTrack>) {
        tracks.forEach { favourites[it.id] = it.favourite }
        if (mutableState.value.queue.any { track ->
                favourites[track.id]?.let { it != track.favourite } == true
            }) {
            publish(rebuildQueue = true)
        }
    }

    fun favourite(onUpdated: () -> Unit) {
        val player = controller ?: return
        val index = player.currentMediaItemIndex
        if (index !in 0 until player.mediaItemCount) return
        val item = player.getMediaItemAt(index)
        val track = mutableState.value.track ?: return
        if (mutableState.value.favouriteBusy) return
        if (!ServerConfig.current().connected) {
            mutableState.value = mutableState.value.copy(message = "Connect a Muify server to save favourites.")
            return
        }
        val mediaKey = item.mediaId
        val previous = track.favourite
        rememberFavourite(mediaKey, track.id, !previous)
        showFavourite(track, !previous)
        mutableState.value = mutableState.value.copy(favouriteBusy = true, message = null)
        viewModelScope.launch {
            try {
                val desired = !previous
                val video = track.videoId.orEmpty().ifBlank { item.catalogVideoId() }
                val libraryId = track.id.takeIf(String::isNotBlank) ?: favouriteTrackIds[video] ?: run {
                    if (video.length != 11) error("This song cannot be saved to favourites yet.")
                    val created = withContext(Dispatchers.IO) {
                        MuifyBackend.repository.importSearchSong(
                            MusicSearchHit(
                                id = video,
                                kind = MusicSearchKind.SONG,
                                title = track.title.ifBlank { "Untitled" },
                                artist = track.artist,
                                thumbnail = track.artworkUrl,
                                duration = track.duration,
                                album = track.album
                            )
                        )
                    }
                    created.id.also { favouriteTrackIds[video] = it }
                }
                val loved = withContext(Dispatchers.IO) { MuifyBackend.repository.setFavourite(libraryId, desired) }
                rememberFavourite(mediaKey, libraryId, loved)
                showFavourite(track, loved, libraryId)
                onUpdated()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                rememberFavourite(mediaKey, track.id, previous)
                showFavourite(track, previous)
                mutableState.value = mutableState.value.copy(
                    message = e.message ?: "Could not update this favourite. Try again."
                )
            } finally {
                mutableState.value = mutableState.value.copy(favouriteBusy = false)
            }
        }
    }

    private fun rememberFavourite(mediaKey: String, libraryId: String, loved: Boolean) {
        if (mediaKey.isNotBlank()) favourites[mediaKey] = loved
        if (libraryId.isNotBlank()) favourites[libraryId] = loved
    }

    private fun showFavourite(track: HomeTrack, loved: Boolean, libraryId: String = track.id) {
        val state = mutableState.value
        mutableState.value = state.copy(queue = state.queue.map { row ->
            val sameSong = (libraryId.isNotBlank() && row.id == libraryId) ||
                (track.videoId.orEmpty().length == 11 && row.videoId == track.videoId)
            if (sameSong) row.copy(favourite = loved) else row
        })
    }

    fun saveOnDevice() {
        val track = mutableState.value.track ?: return
        if (mutableState.value.savingId != null) return
        if (!ServerConfig.current().connected || track.id.isBlank()) {
            mutableState.value = mutableState.value.copy(
                message = if (ServerConfig.current().connected) "This song is not in your library yet."
                else "Connect a Muify server to save songs on this device."
            )
            return
        }
        mutableState.value = mutableState.value.copy(savingId = track.id, message = null)
        viewModelScope.launch {
            try {
                OfflineTracks.save(getApplication(), track.id)
                mutableState.value = mutableState.value.copy(
                    savedIds = mutableState.value.savedIds + track.id,
                    message = "Saved on this device."
                )
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                mutableState.value = mutableState.value.copy(message = e.message ?: "Could not save this song.")
            } finally {
                mutableState.value = mutableState.value.copy(savingId = null)
            }
        }
    }

    private fun refreshSaved() {
        val ids = mutableState.value.queue.map { it.id }
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                ids.filter { OfflineTracks.file(getApplication(), it).exists() }.toSet()
            }
            mutableState.value = mutableState.value.copy(savedIds = mutableState.value.savedIds + saved)
        }
    }

    private fun publish(rebuildQueue: Boolean = false) {
        val player = controller ?: return
        val expected = pendingSelection
        if (expected != null && player.currentMediaItem?.mediaId != expected && !player.isPlaying) return
        pendingSelection = null
        val previous = mutableState.value
        val queue = if (!rebuildQueue) previous.queue else (0 until player.mediaItemCount).map { index ->
            val item = player.getMediaItemAt(index)
            val meta = item.mediaMetadata
            val pending = item.isPendingTrack()
            HomeTrack(
                id = item.libraryId().orEmpty(),
                title = meta.title?.toString().orEmpty(),
                artist = meta.artist?.toString().orEmpty(),
                artworkUrl = meta.artworkUri?.toString(),
                favourite = favourites[item.mediaId]
                    ?: item.libraryId()?.let { favourites[it] }
                    ?: meta.extras?.getBoolean("favourite")
                    ?: false,
                duration = item.storedDurationMs(),
                videoId = item.catalogVideoId().ifBlank { null },
                status = if (pending) "external" else "ready",
                album = item.albumName()
            )
        }
        val index = player.currentMediaItemIndex.coerceAtLeast(0)
        val queueOrderChanged = rebuildQueue || previous.index != index ||
            previous.repeat != player.repeatMode || previous.shuffle != player.shuffleModeEnabled
        val activeTrack = queue.getOrNull(index)
        val waitingForAudio = activeTrack.isWaitingForAudio() &&
            !player.isPlaying && player.playbackState != Player.STATE_READY
        mutableState.value = previous.copy(
            queue = queue, index = index, playlistName = player.currentMediaItem?.playlistName(),
            upNextIndices = if (!queueOrderChanged) previous.upNextIndices else buildList {
                var next = player.nextMediaItemIndex
                while (next != C.INDEX_UNSET && next != index && size < queue.size) {
                    add(next)
                    next = player.currentTimeline.getNextWindowIndex(next,
                        if (player.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else player.repeatMode,
                        player.shuffleModeEnabled)
                }
            },
            playing = player.playerError == null && player.playbackState != Player.STATE_ENDED &&
                (player.isPlaying || (!waitingForAudio && player.playWhenReady)),
            buffering = waitingForAudio || player.playbackState == Player.STATE_BUFFERING,
            shuffle = player.shuffleModeEnabled, repeat = player.repeatMode,
            error = if (!waitingForAudio && player.playerError != null && !deviceHasInternet()) {
                "Could not play this song. Check your connection and try Play again."
            } else null
        )
        loadLyricsFor(mutableState.value.track)
    }

    fun retryLyrics() = loadLyricsFor(mutableState.value.track, force = true)

    private fun loadLyricsFor(track: HomeTrack?, force: Boolean = false) {
        val key = track?.let(LyricsRepository::key)
        if (!force && key == lyricsKey) return
        lyricsKey = key
        lyricsJob?.cancel()
        if (track == null || key == null) {
            mutableLyrics.value = LyricsState.Idle
            return
        }
        mutableLyrics.value = LyricsState.Loading
        val app = getApplication<Application>()
        lyricsJob = viewModelScope.launch {
            mutableLyrics.value = try {
                LyricsRepository.lyrics(app, track)?.let { LyricsState.Found(key, it) } ?: LyricsState.Missing
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                LyricsState.Failed("Couldn't load lyrics. Check your connection and try again.")
            }
            // Warm the cache for the next song so its lyrics are ready when it starts.
            val state = mutableState.value
            val next = state.upNextIndices.firstOrNull()?.let(state.queue::getOrNull)
            if (next != null) runCatching { LyricsRepository.lyrics(app, next) }
        }
    }

    private fun publishProgress() {
        val player = controller ?: return
        val track = mutableState.value.track
        mutableProgress.value = PlaybackProgress(
            trackId = track?.id,
            position = player.currentPosition.coerceAtLeast(0),
            duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: track?.duration ?: 0L,
            buffered = player.bufferedPosition.coerceAtLeast(0)
        )
    }

    private fun updateProgress() {
        val player = controller ?: return
        val shouldPoll = mutableProgress.subscriptionCount.value > 0 && player.playerError == null &&
            player.playWhenReady && player.playbackState != Player.STATE_ENDED
        if (!shouldPoll) {
            progressJob?.cancel()
            progressJob = null
        } else if (progressJob?.isActive != true) {
            progressJob = viewModelScope.launch {
                while (isActive && mutableProgress.subscriptionCount.value > 0 &&
                    player.playerError == null && player.playWhenReady && player.playbackState != Player.STATE_ENDED) {
                    publishProgress()
                    delay(250)
                }
            }
        }
    }

    private fun deviceHasInternet(): Boolean {
        val manager = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onCleared() {
        jamClient.close()
        controller?.removeListener(listener)
        val future = connection
        connection = null
        if (future != null) MediaController.releaseFuture(future)
        imageLoader.shutdown()
        super.onCleared()
    }
}

private fun HomeTrack?.isWaitingForAudio(): Boolean = this != null && id.isBlank() && status != "ready"
