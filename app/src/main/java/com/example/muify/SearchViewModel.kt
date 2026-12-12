package com.example.muify

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

interface MusicSearchSource {
    suspend fun stored(query: String): List<HomeTrack>
    suspend fun catalogue(query: String, kind: MusicSearchKind): List<MusicSearchHit>
    suspend fun prepare(hit: MusicSearchHit): HomeTrack
    suspend fun track(id: String): HomeTrack
}

class NativeMusicSearchSource : MusicSearchSource {
    private val backend get() = MuifyBackend.repository
    // Saved songs live on the server. Without one, search is YouTube Music only and shows no error.
    override suspend fun stored(query: String) =
        if (ServerConfig.current().connected) backend.searchStored(query) else emptyList()
    override suspend fun catalogue(query: String, kind: MusicSearchKind) =
        YouTubeMusicClient.shared.search(query, kind)
    override suspend fun prepare(hit: MusicSearchHit) = backend.importSearchSong(hit)
    override suspend fun track(id: String) = backend.track(id)
}

data class MusicSearchState(
    val query: String = "",
    val local: List<HomeTrack> = emptyList(),
    val songs: List<MusicSearchHit> = emptyList(),
    val artists: List<MusicSearchHit> = emptyList(),
    val albums: List<MusicSearchHit> = emptyList(),
    val localLoading: Boolean = false,
    val songsLoading: Boolean = false,
    val artistsLoading: Boolean = false,
    val albumsLoading: Boolean = false,
    val localError: String? = null,
    val songsError: String? = null,
    val artistsError: String? = null,
    val albumsError: String? = null,
    val preparingId: String? = null,
    val playbackMessage: String? = null,
    val readyTrack: HomeTrack? = null
)

class SearchViewModel(private val source: MusicSearchSource = NativeMusicSearchSource()) : ViewModel() {
    private val mutableState = MutableStateFlow(MusicSearchState())
    val state = mutableState.asStateFlow()
    private val popularState = MutableStateFlow<List<HomeTrack>>(emptyList())
    val popular = popularState.asStateFlow()
    private var searchJob: Job? = null
    private var playbackJob: Job? = null
    private var generation = 0
    private var seed: List<HomeTrack> = emptyList()
    private var popularStarted = false

    fun setLocalSeed(tracks: List<HomeTrack>) { seed = tracks }

    /** One request, and only after the search page is open. A missing backend is a no-op. */
    fun loadPopular() {
        if (popularStarted || !ServerConfig.current().connected) return
        popularStarted = true
        val repository = runCatching { MuifyBackend.repository }.getOrNull() ?: return
        val cached = runCatching { repository.cachedPopular() }.getOrDefault(emptyList())
        if (cached.isNotEmpty()) {
            popularState.value = cached
            return
        }
        viewModelScope.launch {
            val tracks = try {
                repository.exploreTrending()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            popularState.value = tracks
            if (tracks.isNotEmpty()) runCatching { repository.writeCachedPopular(tracks) }
        }
    }

    fun queryChanged(value: String, force: Boolean = false) {
        val input = value.take(200)
        if (!force && mutableState.value.query == input) return
        val token = ++generation
        searchJob?.cancel()
        playbackJob?.cancel()
        val query = input.trim().replace(Regex("\\s+"), " ")
        mutableState.value = MusicSearchState(query = input,
            local = if (query.isBlank()) emptyList() else seed.filter {
                it.title.contains(query, true) || it.artist.contains(query, true)
            },
            localLoading = query.isNotEmpty(), songsLoading = query.isNotEmpty(),
            artistsLoading = query.isNotEmpty(), albumsLoading = query.isNotEmpty())
        if (query.isEmpty()) return
        searchJob = viewModelScope.launch {
            // Cancellation happens on each keystroke, before the next debounce interval.
            delay(250)
            supervisorScope {
                launch {
                    try {
                        val results = withTimeout(10_000) { source.stored(query) }
                        update(token) { copy(local = results, localLoading = false) }
                    } catch (e: Exception) {
                        if (e is CancellationException && e !is TimeoutCancellationException) throw e
                        update(token) { copy(localLoading = false,
                            localError = if (e is HomeApiException && e.status == 401)
                                "Sign in on Home to search your saved songs."
                            else "Saved-song search is unavailable. YouTube Music results can still appear.") }
                    }
                }
                // Publish songs before starting the lower-priority artist/album requests.
                try {
                    val hits = source.catalogue(query, MusicSearchKind.SONG)
                    update(token) { copy(songs = hits, songsLoading = false) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    update(token) { copy(songsLoading = false, songsError = "Could not load YouTube Music songs. Try again.") }
                }
                update(token) { copy(artistsLoading = true, albumsLoading = true) }
                listOf(MusicSearchKind.ARTIST, MusicSearchKind.ALBUM).forEach { kind ->
                    launch {
                        try {
                            val hits = source.catalogue(query, kind)
                            update(token) {
                                if (kind == MusicSearchKind.ARTIST) copy(artists = hits, artistsLoading = false)
                                else copy(albums = hits, albumsLoading = false)
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            update(token) {
                                if (kind == MusicSearchKind.ARTIST) copy(artistsLoading = false, artistsError = "Could not load artists.")
                                else copy(albumsLoading = false, albumsError = "Could not load albums.")
                            }
                        }
                    }
                }
            }
        }
    }

    fun retry() = queryChanged(mutableState.value.query, force = true)

    fun play(hit: MusicSearchHit) {
        val videoId = hit.id.takeIf { it.length == 11 }
        mutableState.value = mutableState.value.copy(
            preparingId = null,
            playbackMessage = null,
            readyTrack = HomeTrack(
                id = "",
                title = hit.title.ifBlank { "Untitled" },
                artist = hit.artist,
                artworkUrl = hit.thumbnail,
                favourite = false,
                duration = hit.duration,
                videoId = videoId,
                status = "external",
                album = hit.album
            )
        )
    }

    fun play(track: HomeTrack) {
        val queued = if (track.status == "ready" && track.id.isNotBlank()) track
            else if (track.videoId.orEmpty().length == 11) track.copy(id = "", status = "external")
            else track
        mutableState.value = mutableState.value.copy(
            preparingId = null,
            playbackMessage = null,
            readyTrack = queued
        )
    }

    fun playbackStarted() { mutableState.value = mutableState.value.copy(readyTrack = null) }

    private inline fun update(token: Int, change: MusicSearchState.() -> MusicSearchState) {
        if (token == generation) mutableState.value = mutableState.value.change()
    }
}
