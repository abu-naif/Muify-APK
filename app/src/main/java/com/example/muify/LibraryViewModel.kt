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
    val openedLoading: Boolean = false,
    val playlistTrackKeys: Map<String, Set<String>> = emptyMap(),
    val playlistBusyIds: Set<String> = emptySet()
)

class LibraryViewModel : ViewModel() {
    val repository = MuifyBackend.repository
    private val mutableState = MutableStateFlow(LibraryState())
    val state = mutableState.asStateFlow()
    private var generation = 0
    private var playlistGeneration = 0
    private var playlistRevision = 0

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
        val revision = playlistRevision
        mutableState.update { current ->
            current.copy(loading = current.tracks.isEmpty() && current.playlists.isEmpty(), error = null)
        }
        viewModelScope.launch {
            try {
                val library = withContext(Dispatchers.IO) { repository.library() }
                if (token != generation) return@launch
                if (revision != playlistRevision) {
                    refresh()
                    return@launch
                }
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
                val keys = tracks.flatMap { t ->
                    listOfNotNull(t.id.takeIf(String::isNotBlank), t.videoId?.takeIf { it.length == 11 })
                }.toSet()
                mutableState.update { current ->
                    val nextMap = current.playlistTrackKeys + (playlist.id to keys)
                    if (current.openedTitle != playlist.name) current.copy(playlistTrackKeys = nextMap)
                    else current.copy(openedTracks = tracks, openedLoading = false, playlistTrackKeys = nextMap)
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

    fun loadPlaylistMemberships() {
        val current = mutableState.value
        if (current.playlists.isEmpty() && !current.loading) {
            refresh()
        }
        viewModelScope.launch {
            val playlists = mutableState.value.playlists.ifEmpty {
                runCatching { withContext(Dispatchers.IO) { repository.library().playlists } }.getOrDefault(emptyList())
            }
            playlists.forEach { playlist ->
                if (mutableState.value.playlistTrackKeys.containsKey(playlist.id)) return@forEach
                launch {
                    val tracks = runCatching {
                        withContext(Dispatchers.IO) { repository.playlistTracks(playlist.id) }
                    }.getOrNull() ?: return@launch
                    val keys = tracks.flatMap { t ->
                        listOfNotNull(t.id.takeIf(String::isNotBlank), t.videoId?.takeIf { it.length == 11 })
                    }.toSet()
                    mutableState.update { state ->
                        state.copy(playlistTrackKeys = state.playlistTrackKeys + (playlist.id to keys))
                    }
                }
            }
        }
    }

    fun setTrackInPlaylist(
        playlistId: String,
        track: HomeTrack,
        add: Boolean,
        onResult: (Result<Unit>) -> Unit = {}
    ) {
        val video = track.videoId.orEmpty()
        if (track.id.isBlank() && video.length != 11) {
            onResult(Result.failure(IllegalStateException("This song cannot be added to a playlist yet.")))
            return
        }
        val trackKeys = listOfNotNull(track.id.takeIf(String::isNotBlank), video.takeIf { it.length == 11 }).toSet()
        val previousPlaylist = mutableState.value.playlists.firstOrNull { it.id == playlistId }
        val prevKeys = mutableState.value.playlistTrackKeys[playlistId].orEmpty()
        val optimisticKeys = if (add) prevKeys + trackKeys else prevKeys - trackKeys
        val delta = if (add) 1 else -1
        mutableState.update { state ->
            state.copy(
                playlistBusyIds = state.playlistBusyIds + playlistId,
                playlistTrackKeys = state.playlistTrackKeys + (playlistId to optimisticKeys),
                playlists = state.playlists.map { p ->
                    if (p.id == playlistId) p.copy(count = (p.count + delta).coerceAtLeast(0)) else p
                }
            )
        }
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
                withContext(Dispatchers.IO) {
                    if (add) repository.addTrackToPlaylist(playlistId, libraryId)
                    else repository.removeTrackFromPlaylist(playlistId, libraryId)
                }
                val updatedTracks = try {
                    repository.playlistTracks(playlistId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                playlistRevision++
                val finalKeys = if (add) optimisticKeys + libraryId else optimisticKeys - libraryId
                mutableState.update { state ->
                    state.copy(
                        playlistBusyIds = state.playlistBusyIds - playlistId,
                        playlistTrackKeys = state.playlistTrackKeys + (playlistId to finalKeys),
                        playlists = state.playlists.map { playlist ->
                            when {
                                playlist.id != playlistId -> playlist
                                updatedTracks != null -> playlist.copy(
                                    count = updatedTracks.size,
                                    artworkUrl = updatedTracks.firstOrNull()?.artworkUrl
                                )
                                add && previousPlaylist?.count == 0 -> playlist.copy(artworkUrl = track.artworkUrl)
                                playlist.count == 0 -> playlist.copy(artworkUrl = null)
                                else -> playlist
                            }
                        }
                    )
                }
                onResult(Result.success(Unit))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { state ->
                    state.copy(
                        playlistBusyIds = state.playlistBusyIds - playlistId,
                        playlistTrackKeys = state.playlistTrackKeys + (playlistId to prevKeys),
                        playlists = state.playlists.map { p ->
                            if (p.id == playlistId) p.copy(count = (p.count - delta).coerceAtLeast(0)) else p
                        }
                    )
                }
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
