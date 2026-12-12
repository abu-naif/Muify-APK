package com.example.muify

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LibraryState(
    val tracks: List<HomeTrack> = emptyList(),
    val playlists: List<LibraryPlaylist> = emptyList(),
    val favourites: List<HomeTrack> = emptyList(),
    val stored: Int = 0,
    val limit: Int = 0,
    val loading: Boolean = false,
    val needsSignIn: Boolean = false,
    val error: String? = null,
    val openedTitle: String? = null,
    val openedTracks: List<HomeTrack>? = null,
    val openedLoading: Boolean = false
)

class LibraryViewModel : ViewModel() {
    val repository = MuifyBackend.repository
    private val mutableState = MutableStateFlow(LibraryState())
    val state = mutableState.asStateFlow()
    private var generation = 0
    private var playlistGeneration = 0

    init {
        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) {
                runCatching { repository.cachedLibrary() }.getOrNull()
            }
            if (cached == null) return@launch
            mutableState.update { current ->
                if (current.tracks.isEmpty() && current.playlists.isEmpty() && !current.needsSignIn) {
                    current.withLibrary(cached)
                } else current
            }
        }
    }

    fun refresh() {
        val token = ++generation
        mutableState.update { current ->
            current.copy(loading = current.tracks.isEmpty() && current.playlists.isEmpty(), error = null)
        }
        viewModelScope.launch {
            try {
                val library = withContext(Dispatchers.IO) { repository.library() }
                if (token != generation) return@launch
                mutableState.update { current ->
                    current.withLibrary(library).copy(loading = false, needsSignIn = false, error = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != generation) return@launch
                val unauthenticated = e is HomeApiException && e.status == 401
                mutableState.update { previous ->
                    if (unauthenticated) LibraryState(needsSignIn = true)
                    else previous.copy(
                        loading = false,
                        error = if (e is HomeApiException) e.message else null
                    )
                }
            }
        }
    }

    fun openPlaylist(playlist: LibraryPlaylist) {
        val token = ++playlistGeneration
        mutableState.update {
            it.copy(openedTitle = playlist.name, openedTracks = emptyList(), openedLoading = true)
        }
        viewModelScope.launch {
            try {
                val tracks = withContext(Dispatchers.IO) { repository.playlistTracks(playlist.id) }
                if (token != playlistGeneration) return@launch
                mutableState.update { current ->
                    if (current.openedTitle != playlist.name) current
                    else current.copy(openedTracks = tracks, openedLoading = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != playlistGeneration) return@launch
                mutableState.update {
                    it.copy(
                        openedLoading = false,
                        error = if (e is HomeApiException) e.message else "Could not open this playlist."
                    )
                }
            }
        }
    }

    fun openCollection(title: String, tracks: List<HomeTrack>) {
        playlistGeneration++
        mutableState.update {
            it.copy(openedTitle = title, openedTracks = tracks, openedLoading = false)
        }
    }

    fun closeOpened() {
        playlistGeneration++
        mutableState.update { it.copy(openedTitle = null, openedTracks = null, openedLoading = false) }
    }

    fun createPlaylist(
        name: String,
        description: String = "",
        onResult: (Result<LibraryPlaylist>) -> Unit = {}
    ) {
        val clean = name.trim()
        if (clean.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("Give the playlist a name.")))
            return
        }
        viewModelScope.launch {
            try {
                val created = withContext(Dispatchers.IO) { repository.createPlaylist(clean, description) }
                mutableState.update { current ->
                    current.copy(
                        playlists = listOf(created) + current.playlists.filterNot { it.id == created.id },
                        error = null
                    )
                }
                refresh()
                onResult(Result.success(created))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onResult(Result.failure(e))
            }
        }
    }

    fun toggleFavourite(id: String, onChanged: () -> Unit = {}) {
        viewModelScope.launch {
            try {
                val loved = withContext(Dispatchers.IO) { repository.toggleFavourite(id) }
                mutableState.update { current ->
                    fun List<HomeTrack>.flip() = map { track ->
                        if (track.id == id) track.copy(favourite = loved) else track
                    }
                    val tracks = current.tracks.flip()
                    val track = tracks.find { it.id == id }
                    current.copy(
                        tracks = tracks,
                        favourites = if (loved) {
                            current.favourites.filterNot { it.id == id } + listOfNotNull(track)
                        } else current.favourites.filterNot { it.id == id },
                        openedTracks = current.openedTracks?.flip()
                    )
                }
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.update { it.copy(error = "Could not update this favourite. Try again.") }
            }
        }
    }

    private fun LibraryState.withLibrary(library: ServerLibrary) = copy(
        tracks = library.tracks,
        playlists = library.playlists,
        favourites = library.favourites,
        stored = library.stored,
        limit = library.limit
    )
}
