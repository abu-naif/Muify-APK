package com.example.muify

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.math.round

/**
 * Keeps ten songs ahead of the playhead and asks the server for more when three remain.
 * Ranking stays on the server. Manual queue entries are never replaced by suggestions.
 */
@UnstableApi
internal class RecommendationController(
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    private val onQueueChanged: () -> Unit,
    private val onPlayable: (String) -> Unit,
    private val prepareHybrid: suspend (MediaItem) -> Boolean
) {
    var restoring: Boolean = false
    var applying: Boolean = false
        private set

    private var fillToken = 0
    private var fillJob: Job? = null
    private var prepareJob: Job? = null
    private var continueJob: Job? = null
    private var preparingVideoId: String? = null
    private var preparingCurrent = false
    private var prepareRetryAt = 0L
    private var emptySeed = ""
    private var backoffSeed = ""
    private var backoffUntil = 0L
    private var backoffDelay = INITIAL_BACKOFF_MS
    private var cursor: ListenMark? = null
    private var scheduledNext = C.INDEX_UNSET
    private var lastIndex = -1
    private var endedNaturally = false
    private var heardSinceUpdate = 0
    private var replaceUpcoming = false

    fun close() {
        fillToken++
        fillJob?.cancel()
        prepareJob?.cancel()
        continueJob?.cancel()
    }

    fun captureCurrent() {
        val item = player.currentMediaItem?.takeIf { it.isMuifyTrack() }
        cursor = item?.let { markOf(it, "queue") }
        lastIndex = player.currentMediaItemIndex
        noteSchedule()
    }

    private fun isJamMode(): Boolean =
        JamRuntime.active || player.currentMediaItem?.playlistName()?.startsWith("Jam · ") == true

    fun tick(durationMs: Long) {
        if (applying || restoring) return
        if (isJamMode()) {
            if (fillJob?.isActive == true) abandonInFlight()
            return
        }
        noteSchedule()
        val mark = cursor
        if (mark != null && mark.durationSec <= 0 && durationMs > 0) {
            cursor = mark.copy(durationSec = durationMs / 1000.0)
        }
        if (player.playWhenReady) maybePrepare()
        maybeFill()
    }

    fun onPlaying() {
        if (applying || restoring) return
        if (isJamMode()) {
            if (fillJob?.isActive == true) abandonInFlight()
            return
        }
        noteSchedule()
        maybePrepare()
        maybeFill()
    }

    fun onPlaylistChanged() {
        if (applying || restoring) return
        if (isJamMode()) {
            if (fillJob?.isActive == true) abandonInFlight()
            return
        }
        noteSchedule()
        maybePrepare()
        maybeFill()
    }

    fun cancelPrepare() {
        prepareJob?.cancel()
        prepareJob = null
        preparingVideoId = null
        preparingCurrent = false
        prepareRetryAt = 0L
    }

    /** Drop work that belonged to the previous queue before a manual replacement starts. */
    fun abandonInFlight() {
        fillToken++
        fillJob?.cancel()
        fillJob = null
        prepareJob?.cancel()
        prepareJob = null
        continueJob?.cancel()
        continueJob = null
        preparingVideoId = null
        prepareRetryAt = 0L
        emptySeed = ""
        heardSinceUpdate = 0
        replaceUpcoming = false
    }

    fun onTransition(reason: Int, heardSeconds: Double) {
        if (applying) return
        if (restoring) {
            captureCurrent()
            return
        }
        val item = player.currentMediaItem
        if (preparingCurrent && preparingVideoId != item?.catalogVideoId()) {
            prepareJob?.cancel()
            prepareJob = null
            preparingVideoId = null
            prepareRetryAt = 0L
        }
        if (item == null || !item.isMuifyTrack()) {
            reportLeave(cursor, heardSeconds, reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, null, "queue")
            cursor = null
            lastIndex = player.currentMediaItemIndex
            noteSchedule()
            return
        }
        val from = lastIndex
        val to = player.currentMediaItemIndex
        val natural = endedNaturally || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        endedNaturally = false
        val jumped = reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK &&
            from >= 0 && to != from && to != scheduledNext
        val source = when {
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED || jumped -> "manual"
            item.isSuggestedTrack() -> "recommendation"
            else -> "queue"
        }
        reportLeave(cursor, heardSeconds, natural, item, source)
        if (jumped) dropSuggestions(to)
        if (cursor != null && reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
            heardSinceUpdate++
            runCatching { MuifyBackend.repository.noteRecommendationPlay() }
            if (heardSinceUpdate >= SONGS_BEFORE_UPDATE) {
                heardSinceUpdate = 0
                replaceUpcoming = true
            }
        }
        val current = player.currentMediaItem
        cursor = current?.takeIf { it.isMuifyTrack() }?.let { markOf(it, source) }
        lastIndex = player.currentMediaItemIndex
        noteSchedule()
        if (player.playWhenReady) {
            if (current?.isPendingTrack() == true) prepareIndex(player.currentMediaItemIndex)
            else maybePrepare()
        }
        maybeFill()
    }

    fun onQueueEnded(heardSeconds: Double) {
        if (applying || restoring || continueJob?.isActive == true || isJamMode()) return
        val current = player.currentMediaItem ?: return
        if (!current.isMuifyTrack() || current.isPendingTrack() || player.repeatMode == Player.REPEAT_MODE_ONE) return
        val heard = heardSeconds
        val token = fillToken
        val job = beginFill()
        continueJob = scope.launch {
            job?.join()
            if (token != fillToken || player.currentMediaItem != current || player.playbackState != Player.STATE_ENDED || !player.playWhenReady) return@launch
            val next = player.nextMediaItemIndex
            if (next == C.INDEX_UNSET || next == player.currentMediaItemIndex) {
                reportLeave(cursor, heard, true, null, "queue")
                cursor = null
                return@launch
            }
            endedNaturally = true
            player.seekToDefaultPosition(next)
            player.play()
        }
    }

    fun onPlayerError() {
        val item = player.currentMediaItem ?: return
        if (item.isPendingTrack()) prepareIndex(player.currentMediaItemIndex)
    }

    private fun maybeFill() {
        if (!player.playWhenReady && player.playbackState != Player.STATE_ENDED) return
        beginFill()
    }

    private fun beginFill(): Job? {
        if (applying || restoring || isJamMode()) return null
        // Up-next suggestions are ranked by the server; without one the queue plays what was chosen.
        if (!ServerConfig.current().connected) return null
        if (player.repeatMode == Player.REPEAT_MODE_ONE) return null
        if (!player.playWhenReady && player.playbackState != Player.STATE_ENDED) return null
        val seed = player.currentMediaItem?.takeIf { it.isMuifyTrack() } ?: return null
        val seedKey = seedKey(seed)
        if (seedKey.isBlank()) return null
        val ahead = suggestedAhead()
        if (!replaceUpcoming && ahead >= QUEUE_TARGET) return null
        if (emptySeed == seedKey) return null
        if (backoffSeed == seedKey && android.os.SystemClock.elapsedRealtime() < backoffUntil) return null
        fillJob?.takeIf { it.isActive }?.let { return it }
        val trackId = seed.libraryId().orEmpty()
        val videoId = seed.catalogVideoId()
        if (trackId.isBlank() && videoId.length != 11) return null
        val exclude = excludeIds()
        val needed = if (replaceUpcoming) QUEUE_TARGET else (QUEUE_TARGET - ahead).coerceIn(1, QUEUE_TARGET)
        val token = fillToken
        val job = scope.launch {
            val songs = try {
                MuifyBackend.repository.recommendations(trackId, videoId, exclude, needed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HomeApiException) {
                if (e.status == 401 || e.status == 400 || e.status == 404) emptySeed = seedKey
                else noteFailure(seedKey)
                return@launch
            } catch (_: IOException) {
                noteFailure(seedKey)
                return@launch
            }
            if (token != fillToken || applying) return@launch
            val current = player.currentMediaItem
            if (current == null || seedKey(current) != seedKey) return@launch
            if (player.repeatMode == Player.REPEAT_MODE_ONE) return@launch
            if (!replaceUpcoming && suggestedAhead() >= QUEUE_TARGET) return@launch
            val seen = queueVideoIds()
            val fresh = songs.filter { song -> song.videoId.length == 11 && seen.add(song.videoId) }
            if (fresh.isEmpty()) {
                emptySeed = seedKey
                return@launch
            }
            val keep = fresh.map { it.videoId }.toSet()
            val replacing = replaceUpcoming
            append(fresh)
            if (replacing) {
                replaceUpcoming = false
                dropSuggestedAheadExcept(keep)
            }
            backoffSeed = ""
            backoffDelay = INITIAL_BACKOFF_MS
            emptySeed = ""
            prepareFirstAhead()
        }
        fillJob = job
        return job
    }

    private fun append(songs: List<RecommendedSong>) {
        if (songs.isEmpty()) return
        val items = songs.map { song ->
            val trackId = song.trackId
            val playable = !trackId.isNullOrBlank() && song.status == "ready"
            playbackMediaItem(
                id = if (playable) trackId else "",
                title = song.title.ifBlank { "Untitled" },
                artist = song.artist,
                album = song.album,
                artwork = song.artworkUrl,
                durationMs = song.durationMs,
                favourite = false,
                videoId = song.videoId,
                suggested = true,
                pending = !playable,
                streamUrl = if (playable) song.streamUrl else null,
                status = song.status
            )
        }
        val shuffled = player.shuffleModeEnabled
        val existing = if (shuffled) currentPlaybackOrder() else emptyList()
        val before = player.mediaItemCount
        applying = true
        try {
            player.addMediaItems(items)
            if (shuffled) {
                val combined = existing + (before until player.mediaItemCount).toList()
                if (combined.size == player.mediaItemCount && combined.toSet().size == combined.size) {
                    player.setShuffleOrder(TailShuffleOrder(combined.toIntArray()))
                }
            }
        } finally {
            applying = false
        }
        noteSchedule()
        onQueueChanged()
    }

    private fun dropSuggestions(keepIndex: Int) {
        if (keepIndex !in 0 until player.mediaItemCount) return
        val remove = ArrayList<Int>()
        for (index in 0 until player.mediaItemCount) {
            if (index != keepIndex && player.getMediaItemAt(index).isSuggestedTrack()) remove.add(index)
        }
        val keepSuggested = player.getMediaItemAt(keepIndex).isSuggestedTrack()
        if (remove.isEmpty() && !keepSuggested) return
        applying = true
        try {
            if (keepSuggested) {
                player.replaceMediaItem(keepIndex, player.getMediaItemAt(keepIndex).asManual())
            }
            for (index in remove.asReversed()) player.removeMediaItem(index)
        } finally {
            applying = false
        }
        noteSchedule()
        onQueueChanged()
    }

    private fun maybePrepare() {
        val next = if (player.repeatMode == Player.REPEAT_MODE_ONE) null else nextIndex()
        val target = when {
            player.currentMediaItem?.isPendingTrack() == true -> player.currentMediaItemIndex
            next != null && player.getMediaItemAt(next).isPendingTrack() -> next
            else -> return
        }
        prepareIndex(target)
    }

    /** Starts the next song that still needs a file, including one sitting behind a short manual queue. */
    private fun prepareFirstAhead() {
        if (player.repeatMode == Player.REPEAT_MODE_ONE) return
        if (player.currentMediaItem?.isPendingTrack() == true) {
            prepareIndex(player.currentMediaItemIndex)
            return
        }
        var index = player.currentMediaItemIndex
        var guard = 0
        while (guard < player.mediaItemCount) {
            val next = player.currentTimeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            if (next == C.INDEX_UNSET) return
            if (player.getMediaItemAt(next).isPendingTrack()) {
                prepareIndex(next)
                return
            }
            index = next
            guard++
        }
    }

    private fun prepareIndex(index: Int) {
        if (index !in 0 until player.mediaItemCount) return
        val item = player.getMediaItemAt(index)
        if (!item.isPendingTrack()) return
        val videoId = item.catalogVideoId()
        if (videoId.length != 11) return
        val isCurrent = index == player.currentMediaItemIndex
        val sameAttempt = videoId == preparingVideoId && isCurrent == preparingCurrent
        if (sameAttempt && (prepareJob?.isActive == true ||
                android.os.SystemClock.elapsedRealtime() < prepareRetryAt)) return
        prepareJob?.cancel()
        preparingVideoId = videoId
        preparingCurrent = isCurrent
        prepareRetryAt = 0L
        val suggested = item.isSuggestedTrack()
        val hit = MusicSearchHit(
            id = videoId,
            kind = MusicSearchKind.SONG,
            title = item.mediaMetadata.title?.toString().orEmpty().ifBlank { "Untitled" },
            artist = item.mediaMetadata.artist?.toString().orEmpty(),
            thumbnail = item.mediaMetadata.artworkUri?.toString(),
            duration = item.storedDurationMs(),
            album = item.albumName()
        )
        prepareJob = scope.launch {
            val ready = try {
                if (isCurrent && player.currentMediaItem == item && prepareHybrid(item)) {
                    val awaitingRetry = player.currentMediaItem == item
                    preparingVideoId = videoId.takeIf { awaitingRetry }
                    prepareRetryAt = if (awaitingRetry) Long.MAX_VALUE else 0L
                    onQueueChanged()
                    return@launch
                }
                resolve(hit)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                preparingVideoId = videoId
                prepareRetryAt = android.os.SystemClock.elapsedRealtime() + PREPARE_BACKOFF_MS
                return@launch
            }
            val at = findPending(videoId) ?: return@launch
            val wasCurrent = at == player.currentMediaItemIndex
            applying = true
            try {
                player.replaceMediaItem(at, ready.toPlaybackItem(item.playlistName()).suggestedCopy(suggested))
            } finally {
                applying = false
            }
            preparingVideoId = null
            prepareRetryAt = 0L
            onQueueChanged()
            if (wasCurrent) {
                onPlayable(ready.id)
                if (player.playerError != null || player.playbackState == Player.STATE_IDLE) {
                    player.prepare()
                    if (player.playWhenReady) player.play()
                }
            }
        }
    }

    private suspend fun resolve(hit: MusicSearchHit): HomeTrack {
        val repository = MuifyBackend.repository
        var track = repository.importSearchSong(hit)
        val started = android.os.SystemClock.elapsedRealtime()
        while (track.status != "ready") {
            if (track.status == "failed" || track.status == "cancelled") {
                throw IOException("Audio preparation failed.")
            }
            if (android.os.SystemClock.elapsedRealtime() - started > PREPARE_TIMEOUT_MS) {
                throw IOException("Audio preparation timed out.")
            }
            delay(PREPARE_POLL_MS)
            track = repository.track(track.id)
        }
        return track
    }

    private fun reportLeave(
        previous: ListenMark?, heard: Double, natural: Boolean, next: MediaItem?, nextSource: String
    ) {
        if (previous == null || previous.videoId.length != 11) return
        val nextVideo = next?.catalogVideoId().orEmpty()
        if (nextVideo.isNotBlank() && nextVideo == previous.videoId) return
        val duration = previous.durationSec.coerceIn(0.0, MAX_EVENT_SECONDS)
        val position = roundSeconds(heard).coerceIn(0.0, MAX_EVENT_SECONDS)
        val skipped = !natural && (if (duration > 5) position < duration * 0.7 else position < 30)
        send(if (skipped) "skip" else "complete", previous.videoId, previous.trackId, "", "", previous.source, position, duration)
        if (next != null && (nextVideo.length == 11 || !next.libraryId().isNullOrBlank())) {
            send(
                "transition", nextVideo, next.libraryId().orEmpty(), previous.videoId, previous.trackId,
                nextSource, position, duration
            )
        }
    }

    private fun send(
        type: String, videoId: String, trackId: String, fromVideoId: String, fromTrackId: String,
        source: String, position: Double, duration: Double
    ) {
        scope.launch {
            try {
                MuifyBackend.repository.postListeningEvent(
                    type, videoId, trackId, fromVideoId, fromTrackId, source, position, duration
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A missed listening report must not stop the song.
            }
        }
    }

    private fun noteFailure(seedKey: String) {
        backoffSeed = seedKey
        backoffUntil = android.os.SystemClock.elapsedRealtime() + backoffDelay
        backoffDelay = (backoffDelay * 2).coerceAtMost(MAX_BACKOFF_MS)
    }

    private fun noteSchedule() {
        scheduledNext = if (player.mediaItemCount == 0) C.INDEX_UNSET else player.nextMediaItemIndex
    }

    private fun currentPlaybackOrder(): List<Int> {
        val timeline = player.currentTimeline
        val values = ArrayList<Int>(player.mediaItemCount)
        var index = timeline.getFirstWindowIndex(player.shuffleModeEnabled)
        var guard = 0
        while (index != C.INDEX_UNSET && guard < player.mediaItemCount) {
            values.add(index)
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            guard++
        }
        return values
    }

    private fun suggestedAhead(): Int {
        if (player.mediaItemCount == 0) return 0
        var index = player.currentMediaItemIndex
        var count = 0
        var guard = 0
        while (guard < player.mediaItemCount) {
            val next = player.currentTimeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            if (next == C.INDEX_UNSET || next == player.currentMediaItemIndex) break
            if (player.getMediaItemAt(next).isSuggestedTrack()) count++
            index = next
            guard++
        }
        return count
    }

    private fun dropSuggestedAheadExcept(keep: Set<String>) {
        if (player.mediaItemCount == 0) return
        val current = player.currentMediaItemIndex
        val remove = ArrayList<Int>()
        var index = current
        var guard = 0
        while (guard < player.mediaItemCount) {
            val next = player.currentTimeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            if (next == C.INDEX_UNSET || next == current) break
            val item = player.getMediaItemAt(next)
            if (item.isSuggestedTrack() && item.catalogVideoId() !in keep) remove.add(next)
            index = next
            guard++
        }
        if (remove.isEmpty()) return
        applying = true
        try {
            for (position in remove.distinct().sortedDescending()) player.removeMediaItem(position)
        } finally {
            applying = false
        }
        noteSchedule()
        onQueueChanged()
    }

    private fun dropUpcomingSuggestions() {
        if (player.mediaItemCount == 0) return
        val current = player.currentMediaItemIndex
        val remove = ArrayList<Int>()
        var index = current
        var guard = 0
        while (guard < player.mediaItemCount) {
            val next = player.currentTimeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            if (next == C.INDEX_UNSET || next == current) break
            if (player.getMediaItemAt(next).isSuggestedTrack()) remove.add(next)
            index = next
            guard++
        }
        if (remove.isEmpty()) return
        applying = true
        try {
            for (position in remove.distinct().sortedDescending()) player.removeMediaItem(position)
        } finally {
            applying = false
        }
        noteSchedule()
        onQueueChanged()
    }

    private fun upcomingCount(): Int {
        if (player.mediaItemCount == 0 || player.repeatMode == Player.REPEAT_MODE_ONE) return QUEUE_TARGET
        var index = player.currentMediaItemIndex
        var count = 0
        while (count < QUEUE_TARGET) {
            val next = player.currentTimeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            if (next == C.INDEX_UNSET) break
            count++
            index = next
        }
        return count
    }

    private fun nextIndex(): Int? {
        if (player.mediaItemCount == 0) return null
        val next = player.currentTimeline.getNextWindowIndex(
            player.currentMediaItemIndex, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled
        )
        return next.takeIf { it != C.INDEX_UNSET }
    }

    private fun excludeIds(): List<String> {
        val ids = ArrayList<String>(40)
        fun push(item: MediaItem) {
            val videoId = item.catalogVideoId()
            if (videoId.length == 11 && videoId !in ids && ids.size < 40) ids.add(videoId)
        }
        val index = player.currentMediaItemIndex
        if (index in 0 until player.mediaItemCount) push(player.getMediaItemAt(index))
        for (position in index + 1 until player.mediaItemCount) push(player.getMediaItemAt(position))
        for (position in index - 1 downTo 0) push(player.getMediaItemAt(position))
        return ids
    }

    private fun queueVideoIds(): MutableSet<String> {
        val ids = LinkedHashSet<String>()
        for (index in 0 until player.mediaItemCount) {
            val videoId = player.getMediaItemAt(index).catalogVideoId()
            if (videoId.length == 11) ids.add(videoId)
        }
        return ids
    }

    private fun findPending(videoId: String): Int? {
        for (index in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(index)
            if (item.isPendingTrack() && item.catalogVideoId() == videoId) return index
        }
        return null
    }

    private fun seedKey(item: MediaItem): String {
        val videoId = item.catalogVideoId()
        if (videoId.length == 11) return videoId
        return item.libraryId().orEmpty()
    }

    private fun markOf(item: MediaItem, source: String) = ListenMark(
        trackId = item.libraryId().orEmpty(),
        videoId = item.catalogVideoId(),
        durationSec = item.storedDurationMs() / 1000.0,
        source = source
    )

    private data class ListenMark(
        val trackId: String, val videoId: String, val durationSec: Double, val source: String
    )

    private companion object {
        const val QUEUE_TARGET = 10
        const val SONGS_BEFORE_UPDATE = 3
        const val INITIAL_BACKOFF_MS = 30_000L
        const val MAX_BACKOFF_MS = 300_000L
        const val PREPARE_POLL_MS = 2_000L
        const val PREPARE_TIMEOUT_MS = 120_000L
        const val PREPARE_BACKOFF_MS = 20_000L
        const val MAX_EVENT_SECONDS = 3.0 * 60 * 60
    }
}

private fun roundSeconds(value: Double): Double {
    if (!value.isFinite() || value < 0) return 0.0
    return round(value * 10.0) / 10.0
}

private fun MediaItem.asManual(): MediaItem = playbackMediaItem(
    id = libraryId().orEmpty(),
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    album = albumName(),
    artwork = mediaMetadata.artworkUri?.toString(),
    durationMs = storedDurationMs(),
    favourite = mediaMetadata.extras?.getBoolean("favourite") ?: false,
    videoId = catalogVideoId(),
    suggested = false,
    pending = isPendingTrack(),
    playlistName = playlistName()
)

private fun MediaItem.suggestedCopy(suggested: Boolean): MediaItem = playbackMediaItem(
    id = libraryId().orEmpty(),
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    album = albumName(),
    artwork = mediaMetadata.artworkUri?.toString(),
    durationMs = storedDurationMs(),
    favourite = mediaMetadata.extras?.getBoolean("favourite") ?: false,
    videoId = catalogVideoId(),
    suggested = suggested,
    pending = isPendingTrack(),
    playlistName = playlistName()
)

/** Plays existing songs in their current order, then anything appended after them. */
@UnstableApi
private class TailShuffleOrder(private val order: IntArray) : ShuffleOrder {
    override fun getNextIndex(index: Int): Int {
        val place = order.indexOf(index)
        if (place < 0 || place + 1 >= order.size) return C.INDEX_UNSET
        return order[place + 1]
    }

    override fun getPreviousIndex(index: Int): Int {
        val place = order.indexOf(index)
        if (place <= 0) return C.INDEX_UNSET
        return order[place - 1]
    }

    override fun getLastIndex(): Int = order.lastOrNull() ?: C.INDEX_UNSET

    override fun getFirstIndex(): Int = order.firstOrNull() ?: C.INDEX_UNSET

    override fun getLength(): Int = order.size

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        if (insertionCount <= 0) return this
        val shifted = order.map { if (it >= insertionIndex) it + insertionCount else it }
        val added = (0 until insertionCount).map { insertionIndex + it }
        return TailShuffleOrder((shifted + added).toIntArray())
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val removed = (indexToExclusive - indexFrom).coerceAtLeast(0)
        val next = ArrayList<Int>(order.size)
        for (index in order) {
            when {
                index in indexFrom until indexToExclusive -> Unit
                index >= indexToExclusive -> next.add(index - removed)
                else -> next.add(index)
            }
        }
        return TailShuffleOrder(next.toIntArray())
    }

    override fun cloneAndClear(): ShuffleOrder = TailShuffleOrder(IntArray(0))
}
