package com.example.muify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeState(
    val data: ServerHome? = null,
    val loading: Boolean = false,
    val needsSignIn: Boolean = false,
    val error: String? = null,
    val gate: MuifyUser? = null,
    val busy: Boolean = false,
    val recommended: List<HomeTrack> = emptyList(),
    val played: List<HomeTrack> = emptyList(),
)

class HomeViewModel : ViewModel() {
    val repository = MuifyBackend.repository
    // No stored session means the welcome screen is the first frame. Home waits for a cookie.
    // Without a server there is nothing to sign in to, so Home opens straight away.
    private val mutableState = MutableStateFlow(
        HomeState(needsSignIn = ServerConfig.current().connected && !repository.hasSession())
    )
    val state = mutableState.asStateFlow()
    private var requestInFlight = false
    private var epoch = 0
    private var recommendationEpoch = 0

    init {
        viewModelScope.launch {
            ServerConfig.state.map { it.mode to it.url }.distinctUntilChanged().drop(1).collect { resetForServer() }
        }
        viewModelScope.launch {
            if (!ServerConfig.current().connected) return@launch
            val cachedRecommendations = withContext(Dispatchers.IO) {
                runCatching { repository.cachedRecommendations() }.getOrDefault(emptyList())
            }
            if (cachedRecommendations.isNotEmpty()) {
                mutableState.update { current ->
                    if (current.needsSignIn || current.gate != null || current.recommended.isNotEmpty()) current
                    else current.copy(recommended = cachedRecommendations)
                }
            }
            repository.recommendationRefresh.collect {
                val home = mutableState.value.data ?: return@collect
                if (mutableState.value.needsSignIn || mutableState.value.gate != null) return@collect
                requestRecommendations(home)
            }
        }
        viewModelScope.launch {
            if (!ServerConfig.current().connected) return@launch
            val cached = withContext(Dispatchers.IO) {
                runCatching { repository.cachedHome() }.getOrNull()
            }
            if (cached == null) return@launch
            // A 401 may have already cleared the session. Do not put that home back.
            val applied = mutableState.value.data == null && !mutableState.value.needsSignIn &&
                mutableState.value.gate == null
            if (!applied) return@launch
            mutableState.update { current ->
                if ((current.data == null) && !current.needsSignIn && (current.gate == null)) {
                    current.copy(data = cached)
                } else {
                    current
                }
            }
            if (mutableState.value.data === cached) maybeRequestRecommendations(cached)
        }
        if (ServerConfig.current().connected && !mutableState.value.needsSignIn) {
            refresh()
            refreshPlayed()
        }
    }

    /** The server address or mode changed: drop everything from the old one and start over. */
    private fun resetForServer() {
        epoch++
        recommendationEpoch++
        requestInFlight = false
        if (!ServerConfig.current().connected) {
            mutableState.value = HomeState()
            return
        }
        val signedIn = repository.hasSession()
        mutableState.value = HomeState(needsSignIn = !signedIn)
        if (signedIn) {
            refresh()
            refreshPlayed()
        }
    }

    /** Newest unique plays from GET /api/history. Silent if the call fails. */
    fun refreshPlayed() {
        viewModelScope.launch {
            val entries = try {
                withContext(Dispatchers.IO) { repository.listeningHistory() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            val tracks = entries.map { it.track }
                .distinctBy { it.id.ifBlank { it.videoId ?: it.title } }
            mutableState.update { current ->
                if (current.needsSignIn || current.gate != null) current else current.copy(played = tracks)
            }
        }
    }

    fun refresh() = load { repository.home() }

    fun signedOut() {
        epoch++
        recommendationEpoch++
        requestInFlight = false
        repository.clearCachedRecommendations()
        mutableState.value = HomeState(needsSignIn = true)
    }

    fun clearError() {
        mutableState.update { it.copy(error = null) }
    }

    fun signIn(username: String, password: String, otp: String) = authenticate { ticket ->
        enter(repository.signIn(username, password, otp), ticket)
    }

    fun signUp(
        displayName: String, email: String, username: String, invitation: String, password: String
    ) = authenticate { ticket ->
        enter(repository.signUp(displayName, email, username, invitation, password), ticket)
    }

    fun refreshMembership() = authenticate { ticket -> enter(repository.subscriptionStatus(), ticket) }

    fun watchMembership() = authenticate(showBusy = false) { ticket ->
        enter(repository.subscriptionStatus(), ticket)
    }

    fun requestMembership() = authenticate { ticket -> enter(repository.requestSubscription(), ticket) }

    fun toggleFavourite(id: String) {
        if (id.isBlank()) return
        val existing = mutableState.value.recommended.firstOrNull { it.id == id }
            ?: mutableState.value.played.firstOrNull { it.id == id }
            ?: mutableState.value.data?.tracks?.firstOrNull { it.id == id }
        if (existing != null) {
            toggleFavouriteTrack(existing)
            return
        }
        load {
            repository.toggleFavourite(id)
            repository.home()
        }
    }

    fun toggleFavouriteTrack(track: HomeTrack) {
        val video = track.videoId.orEmpty()
        if (track.id.isBlank() && video.length != 11) return
        val previous = track.favourite
        val desired = !previous
        fun updateList(list: List<HomeTrack>, loved: Boolean, resolvedId: String): List<HomeTrack> =
            list.map { row ->
                val same = (resolvedId.isNotBlank() && row.id == resolvedId) ||
                    (track.id.isNotBlank() && row.id == track.id) ||
                    (video.length == 11 && row.videoId == video)
                if (same) row.copy(
                    id = row.id.ifBlank { resolvedId },
                    favourite = loved
                ) else row
            }
        fun applyFavourite(loved: Boolean, resolvedId: String) {
            mutableState.update { current ->
                val updatedRecommended = updateList(current.recommended, loved, resolvedId)
                val updatedPlayed = updateList(current.played, loved, resolvedId)
                val updatedData = current.data?.let { d ->
                    d.copy(
                        tracks = updateList(d.tracks, loved, resolvedId),
                        recent = updateList(d.recent, loved, resolvedId),
                        hero = d.hero?.let { h -> h.copy(tracks = updateList(h.tracks, loved, resolvedId)) }
                    )
                }
                current.copy(data = updatedData, recommended = updatedRecommended, played = updatedPlayed)
            }
        }
        applyFavourite(desired, track.id)
        viewModelScope.launch {
            try {
                val libraryId = track.id.takeIf(String::isNotBlank) ?: withContext(Dispatchers.IO) {
                    repository.importSearchSong(
                        MusicSearchHit(
                            id = video,
                            kind = MusicSearchKind.SONG,
                            title = track.title.ifBlank { "Untitled" },
                            artist = track.artist,
                            thumbnail = track.artworkUrl,
                            duration = track.duration,
                            album = track.album
                        )
                    ).id
                }
                val loved = withContext(Dispatchers.IO) { repository.setFavourite(libraryId, desired) }
                applyFavourite(loved, libraryId)
                val cachedRecs = mutableState.value.recommended
                if (cachedRecs.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        runCatching { repository.writeCachedRecommendations(cachedRecs) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                applyFavourite(previous, track.id)
            }
        }
    }

    private suspend fun enter(user: MuifyUser, ticket: Int) {
        if (ticket != epoch) return
        if (!user.isPremium()) {
            mutableState.value = HomeState(gate = user)
            return
        }
        val data = repository.home()
        if (ticket != epoch) return
        mutableState.value = HomeState(data = data, played = mutableState.value.played)
        maybeRequestRecommendations(data)
        refreshPlayed()
    }

    private fun authenticate(showBusy: Boolean = true, action: suspend (Int) -> Unit) {
        if (requestInFlight) return
        requestInFlight = true
        val ticket = epoch
        mutableState.update { it.copy(busy = showBusy || it.busy, error = null) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { action(ticket) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ticket != epoch) return@launch
                if (e is HomeApiException && e.status == 403) {
                    val user = runCatching {
                        withContext(Dispatchers.IO) { repository.subscriptionStatus() }
                    }.getOrNull()
                    if (ticket != epoch) return@launch
                    if (user != null && !user.isPremium()) {
                        mutableState.value = HomeState(gate = user)
                        return@launch
                    }
                }
                val signedOut = e is HomeApiException && e.status == 401
                if (signedOut) recommendationEpoch++
                mutableState.update { previous ->
                    val keepGate = previous.gate != null && !signedOut
                    previous.copy(
                        busy = false,
                        needsSignIn = !keepGate,
                        gate = if (signedOut) null else previous.gate,
                        data = if (signedOut) null else previous.data,
                        error = if (e is HomeApiException) e.message else null
                    )
                }
            } finally {
                if (ticket == epoch) requestInFlight = false
            }
        }
    }

    private fun load(action: suspend () -> ServerHome) {
        if (requestInFlight) return
        requestInFlight = true
        val ticket = epoch
        // Keep a cached home on screen. Only mark loading when there is nothing to show.
        mutableState.update { current ->
            current.copy(loading = current.data == null && current.gate == null, error = null, busy = false)
        }

        viewModelScope.launch {
            try {
                val data = withContext(Dispatchers.IO) { action() }
                if (ticket != epoch) return@launch
                mutableState.update { previous ->
                    val lovedIds = (data.tracks + data.recent)
                        .mapNotNull { t -> t.id.takeIf { t.favourite && it.isNotBlank() } }
                        .toSet()
                    val lovedVideos = (data.tracks + data.recent)
                        .mapNotNull { t -> t.videoId?.takeIf { t.favourite && it.length == 11 } }
                        .toSet()
                    val syncedRecommended = previous.recommended.map { row ->
                        val isLoved = (row.id.isNotBlank() && row.id in lovedIds) ||
                            (row.videoId != null && row.videoId in lovedVideos)
                        if (row.favourite != isLoved) row.copy(favourite = isLoved) else row
                    }
                    HomeState(data = data, recommended = syncedRecommended, played = previous.played)
                }
                maybeRequestRecommendations(data)
                refreshPlayed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ticket != epoch) return@launch
                val unauthenticated = e is HomeApiException && e.status == 401
                if (unauthenticated) recommendationEpoch++
                val denied = e is HomeApiException && e.status == 403
                if (denied) {
                    val user = runCatching {
                        withContext(Dispatchers.IO) { repository.subscriptionStatus() }
                    }.getOrNull()
                    if (ticket != epoch) return@launch
                    if (user != null && !user.isPremium()) {
                        mutableState.value = HomeState(gate = user)
                        return@launch
                    }
                }
                mutableState.update { previous ->
                    previous.copy(
                        loading = false,
                        busy = false,
                        data = if (unauthenticated) null else previous.data,
                        gate = if (unauthenticated) null else previous.gate,
                        needsSignIn = unauthenticated || previous.needsSignIn,
                        error = when {
                            e !is HomeApiException -> null
                            unauthenticated && previous.data == null && !previous.needsSignIn -> null
                            else -> e.message
                        }
                    )
                }
            } finally {
                if (ticket == epoch) requestInFlight = false
            }
        }
    }

    private fun maybeRequestRecommendations(home: ServerHome) {
        val cached = runCatching { repository.cachedRecommendations() }.getOrDefault(emptyList())
        if (cached.isNotEmpty()) {
            mutableState.update { current ->
                if (current.recommended.isNotEmpty() || current.needsSignIn || current.gate != null) current
                else current.copy(recommended = cached)
            }
        }
        if (cached.isNotEmpty() && repository.recommendationPlays() < 3) return
        requestRecommendations(home)
    }

    private fun requestRecommendations(home: ServerHome) {
        val generation = ++recommendationEpoch
        val seed = home.recent.firstOrNull() ?: home.hero?.tracks?.firstOrNull()
        val trackId = seed?.id.orEmpty()
        val videoId = seed?.videoId.orEmpty()
        if (seed == null || (trackId.isBlank() && videoId.length != 11)) return
        val loved = (home.tracks + home.recent).mapNotNull { track ->
            track.id.takeIf { track.favourite && it.isNotBlank() }
        }.toSet()
        viewModelScope.launch {
            val songs = try {
                withContext(Dispatchers.IO) {
                    repository.recommendations(trackId, videoId, home.recent.mapNotNull { it.videoId }, 20)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (generation != recommendationEpoch || songs == null) return@launch
            val rows = songs.map { it.asHomeTrack(loved) }
                .distinctBy { track -> track.videoId?.takeIf { it.length == 11 } ?: track.id }
                .take(20)
            if (rows.isNotEmpty()) repository.writeCachedRecommendations(rows)
            mutableState.update { current ->
                if (generation != recommendationEpoch || current.needsSignIn || current.gate != null || current.data == null) {
                    current
                } else {
                    current.copy(recommended = rows)
                }
            }
        }
    }
}

private fun RecommendedSong.asHomeTrack(loved: Set<String>): HomeTrack {
    val libraryId = trackId?.takeIf { it.isNotBlank() && status == "ready" }.orEmpty()
    return HomeTrack(
        id = libraryId,
        title = title.ifBlank { "Untitled" },
        artist = artist,
        artworkUrl = artworkUrl,
        favourite = libraryId.isNotBlank() && libraryId in loved,
        duration = durationMs,
        streamUrl = if (libraryId.isNotBlank()) streamUrl else null,
        videoId = videoId,
        status = if (libraryId.isNotBlank()) "ready" else status.ifBlank { "external" },
        album = album
    )
}
