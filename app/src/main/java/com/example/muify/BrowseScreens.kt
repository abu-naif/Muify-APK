package com.example.muify

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import coil.compose.AsyncImage
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.withFrameNanos
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import com.example.muify.ui.theme.MuifyColors
import androidx.compose.ui.unit.sp

private val browseText = MuifyColors.Foreground
private val browseMuted = MuifyColors.Muted
private val browseAccent = MuifyColors.Accent
private val browseSurface = MuifyColors.Surface

@Composable
private fun CategoryButton(label: String, selected: Boolean, modifier: Modifier, icon: String? = null, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(22.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) browseAccent else browseSurface,
            contentColor = if (selected) Color.Black else browseMuted
        )
    ) {
        if (icon != null) {
            BrowseIcon(icon, if (selected) Color.Black else browseMuted)
            Spacer(Modifier.width(8.dp))
        }
        Text(label, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
private fun BrowseIcon(kind: String, color: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            val path = Path()
            when (kind) {
                "back" -> { path.moveTo(15f, 5f); path.lineTo(8f, 12f); path.lineTo(15f, 19f) }
                "All" -> {
                    for (y in listOf(5f, 12f, 19f)) {
                        drawCircle(color, 1f, Offset(3f, y))
                        path.moveTo(7f, y); path.lineTo(21f, y)
                    }
                }
                "Downloading" -> {
                    path.moveTo(12f, 2f); path.lineTo(12f, 15f)
                    path.moveTo(7f, 10f); path.lineTo(12f, 15f); path.lineTo(17f, 10f)
                    path.moveTo(3f, 15f); path.lineTo(3f, 21f); path.lineTo(21f, 21f); path.lineTo(21f, 15f)
                }
                "On device" -> {
                    path.moveTo(6f, 2f); path.lineTo(18f, 2f); path.lineTo(18f, 22f)
                    path.lineTo(6f, 22f); path.close()
                    drawCircle(color, 1f, Offset(12f, 18f))
                }
                else -> {
                    drawCircle(color, 10f, Offset(12f, 12f), style = Stroke(1.8f))
                    path.moveTo(12f, 6f); path.lineTo(12f, 13f)
                    if (kind == "Queued") path.lineTo(16f, 15f)
                    else drawCircle(color, 1f, Offset(12f, 17f))
                }
            }
            drawPath(path, color, style = Stroke(1.8f, cap = StrokeCap.Round))
        }
    }
}

@Composable
fun DownloadsScreen(
    modifier: Modifier = Modifier,
    downloads: List<DownloadItem> = emptyList(),
    onRetry: (DownloadItem) -> Unit = {},
    onRemove: (DownloadItem) -> Unit = {},
    onSearch: () -> Unit = {},
    onProfile: () -> Unit = {},
    premium: Boolean = true,
    profileInitial: String = "M",
    onHome: () -> Unit = {}
) {
    var filter by rememberSaveable { mutableStateOf("All") }
    val filters = listOf("All", "Queued", "Downloading", "Failed", "On device")
    val status = mapOf("Queued" to DownloadStatus.QUEUED, "Downloading" to DownloadStatus.DOWNLOADING,
        "Failed" to DownloadStatus.FAILED, "On device" to DownloadStatus.ON_DEVICE)
    val visible = downloads.filter { filter == "All" || it.status == status[filter] }
    Column(modifier.padding(horizontal = 16.dp).padding(bottom = LocalShellClearance.current)) {
        Header(profileInitial, onSearch, onProfile, premium, onHome, showSearchIcon = false, linkLabel = "Search", onLink = onSearch)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Text("Downloads", color = browseText, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text("Songs already on the server stream from there. This list shows what the server is fetching.",
                    color = browseMuted, fontSize = 14.sp, lineHeight = 20.sp)
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    filters.forEach { label ->
                        val selected = filter == label
                        val shape = RoundedCornerShape(8.dp)
                        Box(
                            Modifier.then(if (selected) Modifier.clip(shape).background(Color.White) else Modifier.muifyGlass(shape))
                                .clickable { filter = label }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) { Text(label, color = if (selected) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                    }
                }
            }
            if (visible.isEmpty()) {
                item {
                    Text(
                        when (filter) {
                            "All" -> "Nothing is waiting. Press play and the song streams from the server."
                            "Queued" -> "No songs are queued."
                            "Downloading" -> "No songs are downloading."
                            "Failed" -> "No failed downloads."
                            else -> "No songs saved on this device."
                        }, color = browseMuted, fontSize = 14.sp, lineHeight = 22.sp
                    )
                }
            }
            items(visible, key = { it.song.id }) { item ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SongSummary(item.song) }
                        if (item.status == DownloadStatus.FAILED) {
                            Text("Retry", color = browseText, fontSize = 13.sp, modifier = Modifier.clickable { onRetry(item) }.padding(8.dp))
                        } else {
                            Text("Remove", color = browseMuted, fontSize = 13.sp, modifier = Modifier.clickable { onRemove(item) }.padding(8.dp))
                        }
                    }
                    val detail = when (item.status) {
                        DownloadStatus.DOWNLOADING -> "Downloading · ${(item.progress * 100).toInt()}%"
                        DownloadStatus.FAILED -> "Failed"
                        DownloadStatus.QUEUED -> "Queued"
                        DownloadStatus.ON_DEVICE -> "On device"
                    }
                    Text(detail, color = browseMuted, fontSize = 12.sp)
                    if (item.status == DownloadStatus.DOWNLOADING) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { item.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                            color = browseAccent,
                            trackColor = Color.White.copy(alpha = 0.12f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    model: SearchViewModel,
    loader: ImageLoader,
    onPlay: (List<HomeTrack>, Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onHome: () -> Unit = {},
    onProfile: () -> Unit = {},
    premium: Boolean = true,
    profileInitial: String = "M",
    openKeyboard: Boolean = false,
    onKeyboardOpened: () -> Unit = {},
    onHistory: () -> Unit = {},
    onOpenLibrary: (String) -> Unit = {},
    initialQuery: String = "",
    onInitialQueryConsumed: () -> Unit = {},
    onBindBack: ((() -> Boolean)?) -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    jamRoom: JamRoomState? = null,
    onAddToJam: ((HomeTrack) -> Unit)? = null,
    onOpenJam: (() -> Unit)? = null,
    onLeaveJam: (() -> Unit)? = null,
    playingTrack: HomeTrack? = null,
    isPlaying: Boolean = false,
    onTogglePlay: () -> Unit = {}
) {
    val state by model.state.collectAsStateWithLifecycle()
    val popular by model.popular.collectAsStateWithLifecycle()
    // Text edits must be reflected synchronously, independently of async search results.
    var query by rememberSaveable { mutableStateOf(state.query) }
    LaunchedEffect(initialQuery) {
        val term = initialQuery.trim()
        if (term.isEmpty()) return@LaunchedEffect
        query = term.take(200)
        onInitialQueryConsumed()
    }
    LaunchedEffect(model) {
        model.loadPopular()
        snapshotFlow { query }.collect { model.queryChanged(it) }
    }
    var category by rememberSaveable { mutableStateOf("All") }
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    var recent by remember { mutableStateOf(readRecentSearches(context)) }
    var rememberedSongs by remember {
        mutableStateOf(runCatching { MuifyBackend.repository.cachedSearchedSongs() }.getOrDefault(emptyList()))
    }
    val ready = state.readyTrack
    LaunchedEffect(ready) {
        ready?.let {
            onPlay(listOf(it), 0)
            model.playbackStarted()
        }
    }
    LaunchedEffect(state.query, state.localLoading, state.songsLoading) {
        val term = state.query.trim()
        if (term.isEmpty() || state.localLoading || state.songsLoading) return@LaunchedEffect
        val next = (listOf(term) + recent.filterNot { it.equals(term, ignoreCase = true) }).take(8)
        if (next != recent) {
            recent = next
            writeRecentSearches(context, next)
        }
    }
    val remoteSongs = remember(state.local, state.songs) {
        val known = state.local.mapNotNullTo(HashSet()) { it.videoId }
        state.songs.filterNot { it.id in known }
    }
    val searchPending = query.isNotBlank() && (query != state.query || state.localLoading ||
        state.songsLoading || state.artistsLoading || state.albumsLoading)
    // Keep the placeholder outside the result list so it does not scroll with the rows.
    val showPlaceholder = searchPending && !searchHasVisibleHits(category, state, remoteSongs)
    val songs = combineSongs(state)
    LaunchedEffect(songs, state.localLoading, state.songsLoading, query) {
        if (query.isBlank() || state.localLoading || state.songsLoading || songs.isEmpty()) return@LaunchedEffect
        val tracks = songs.map { song ->
            when (song) {
                is CombinedSong.Stored -> song.track
                is CombinedSong.Remote -> HomeTrack(
                    id = "",
                    title = song.hit.title.ifBlank { "Untitled" },
                    artist = song.hit.artist,
                    artworkUrl = song.hit.thumbnail,
                    favourite = false,
                    duration = song.hit.duration,
                    videoId = song.hit.id.takeIf { it.length == 11 },
                    status = "external",
                    album = song.hit.album
                )
            }
        }.take(20)
        if (tracks == rememberedSongs) return@LaunchedEffect
        rememberedSongs = tracks
        runCatching { MuifyBackend.repository.writeCachedSearchedSongs(tracks) }
    }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(openKeyboard) }
    LaunchedEffect(openKeyboard) {
        if (!openKeyboard) return@LaunchedEffect
        focused = true
        withFrameNanos { }
        focusRequester.requestFocus()
        keyboard?.show()
        onKeyboardOpened()
    }
    val atTop = focused || query.isNotBlank() || category != "All"
    val stepBack = rememberUpdatedState {
        when {
            category != "All" -> {
                category = "All"
                true
            }
            query.isNotBlank() -> {
                query = ""
                true
            }
            focused -> {
                focused = false
                focusManager.clearFocus()
                keyboard?.hide()
                true
            }
            else -> false
        }
    }
    DisposableEffect(onBindBack) {
        onBindBack { stepBack.value() }
        onDispose { onBindBack(null) }
    }
    Box(modifier) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = LocalShellClearance.current)) {
        AnimatedVisibility(
            visible = !atTop,
            enter = expandVertically(
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                expandFrom = Alignment.Top
            ) + fadeIn(animationSpec = tween(220, easing = FastOutSlowInEasing)),
            exit = shrinkVertically(
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                shrinkTowards = Alignment.Top
            ) + fadeOut(animationSpec = tween(180, easing = FastOutSlowInEasing))
        ) {
            Column {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text(
                        "Search",
                        color = browseText,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        SearchField(
            query, { query = it }, keyboard, Modifier.fillMaxWidth(),
            onFocused = { isNowFocused ->
                if (isNowFocused) focused = true
            },
            focusRequester = focusRequester
        )
        if (jamRoom != null) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(browseAccent.copy(alpha = 0.14f))
                    .border(1.dp, browseAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .clickable(enabled = onOpenJam != null) { onOpenJam?.invoke() }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(browseAccent))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Jam · ${jamRoom.code} (${jamRoom.participantCount}) · Tap + to queue",
                    color = browseText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onLeaveJam != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Leave",
                        color = browseAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { onLeaveJam() }.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        AnimatedContent(
            targetState = atTop,
            transitionSpec = {
                (fadeIn(animationSpec = tween(240, easing = FastOutSlowInEasing)) +
                    slideInVertically(
                        animationSpec = tween(260, easing = FastOutSlowInEasing),
                        initialOffsetY = { if (targetState) it / 16 else -it / 16 }
                    ))
                    .togetherWith(fadeOut(animationSpec = tween(160, easing = FastOutSlowInEasing)))
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "searchBodyTransition"
        ) { searching ->
        if (!searching) {
            SearchDiscover(
                onQuery = { query = it },
                onOpenCategory = { category = it },
                recent = recent,
                onClearRecent = {
                    recent = emptyList()
                    writeRecentSearches(context, emptyList())
                },
                popular = popular,
                loader = loader,
                listState = listState,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(Modifier.fillMaxSize()) {
            SearchResultHeader(category) { category = it }
            if (query.isBlank()) {
                if (rememberedSongs.isEmpty()) {
                    Spacer(Modifier.weight(1f))
                } else {
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        state = listState,
                        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(rememberedSongs, key = { track ->
                            "remembered:${track.videoId ?: track.id}:${track.title}"
                        }) { track ->
                            SearchResultRow(track.title, track.artist, track.artworkUrl, loader, showPlay = true) {
                                keyboard?.hide()
                                model.play(track)
                            }
                        }
                    }
                }
            } else {
            Spacer(Modifier.height(16.dp))
            if (showPlaceholder) {
                Text("Searching…", color = browseMuted, fontSize = 14.sp)
                Spacer(Modifier.height(16.dp))
                SearchPlaceholder()
            } else LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                val showSongs = category == "All" || category == "Songs"
                val showArtists = !state.artistsLoading && when (category) {
                    "Artists" -> true
                    "All" -> state.artists.isNotEmpty() || state.artistsError != null
                    else -> false
                }
                val showAlbums = !state.albumsLoading && when (category) {
                    "Albums" -> true
                    "All" -> state.albums.isNotEmpty() || state.albumsError != null
                    else -> false
                }
                if (showSongs) {
                    state.localError?.let { error ->
                        item(key = "local-error", contentType = "message") { Text(error, color = browseMuted) }
                    }
                    state.songsError?.let { error ->
                        item(key = "songs-error", contentType = "message") { Text(error, color = browseMuted) }
                    }
                    if (songs.isNotEmpty()) {
                        item(key = "songs-title", contentType = "heading") {
                            SearchSectionTitle("Songs", if (category == "All") "See all \u203a" else null) {
                                category = "Songs"
                            }
                        }
                    }
                    items(songs, key = { it.key }, contentType = { "song" }) { song ->
                        val preparing = state.preparingId == song.preparingId ||
                            (song is CombinedSong.Stored && state.preparingId == song.track.id)
                        val jamAddHandler: (() -> Unit)? = if (jamRoom != null && onAddToJam != null) {
                            {
                                keyboard?.hide()
                                val track = when (song) {
                                    is CombinedSong.Stored -> song.track
                                    is CombinedSong.Remote -> HomeTrack(
                                        id = "",
                                        title = song.hit.title.ifBlank { "Untitled" },
                                        artist = song.hit.artist,
                                        artworkUrl = song.hit.thumbnail,
                                        favourite = false,
                                        duration = song.hit.duration,
                                        videoId = song.hit.id.takeIf { it.length == 11 },
                                        status = "external",
                                        album = song.hit.album
                                    )
                                }
                                onAddToJam(track)
                            }
                        } else null
                        val songPlaying = isPlaying && when (song) {
                            is CombinedSong.Stored -> isSameTrack(song.track, playingTrack)
                            is CombinedSong.Remote -> playingTrack != null && (
                                (!playingTrack.videoId.isNullOrBlank() && playingTrack.videoId == song.hit.id) ||
                                    (playingTrack.title.equals(song.hit.title, ignoreCase = true) &&
                                        playingTrack.artist.equals(song.hit.artist, ignoreCase = true))
                            )
                        }
                        SearchResultRow(song.title, song.artist, song.artwork, loader,
                            preparing = preparing, showPlay = true, isPlaying = songPlaying, onAddToJam = jamAddHandler) {
                            keyboard?.hide()
                            if (songPlaying) {
                                onTogglePlay()
                            } else when (song) {
                                is CombinedSong.Stored -> model.play(song.track)
                                is CombinedSong.Remote -> model.play(song.hit)
                            }
                        }
                    }
                    if (!state.localLoading && !state.songsLoading && songs.isEmpty() &&
                        state.localError == null && state.songsError == null) {
                        item(key = "no-songs", contentType = "message") { Text("No songs found.", color = browseMuted) }
                    }
                }
                if (showArtists && !state.artistsLoading) {
                    item(key = "artists-title", contentType = "heading") {
                        SearchSectionTitle("Artists", if (category == "All") "See all \u203a" else null) { category = "Artists" }
                    }
                    state.artistsError?.let { error ->
                        item(key = "artists-error", contentType = "message") { Text(error, color = browseMuted) }
                    }
                    items(state.artists, key = { "artist:${it.id}" }, contentType = { "artist" }) { hit ->
                        SearchResultRow(hit.title, "Artist", hit.thumbnail, loader, artShape = CircleShape) {
                            category = "Songs"; query = hit.title.take(200)
                        }
                    }
                    if (state.artists.isEmpty() && state.artistsError == null)
                        item(key = "no-artists", contentType = "message") { Text("No artists found.", color = browseMuted) }
                }
                if (showAlbums && !state.albumsLoading) {
                    item(key = "albums-title", contentType = "heading") {
                        SearchSectionTitle("Albums", if (category == "All") "See all \u203a" else null) { category = "Albums" }
                    }
                    state.albumsError?.let { error ->
                        item(key = "albums-error", contentType = "message") { Text(error, color = browseMuted) }
                    }
                    items(state.albums, key = { "album:${it.id}" }, contentType = { "album" }) { hit ->
                        SearchResultRow(hit.title, if (hit.artist.isBlank()) "Album" else "Album \u00b7 ${hit.artist}", hit.thumbnail, loader) {
                            category = "Songs"; query = "${hit.title} ${hit.artist}".trim().take(200)
                        }
                    }
                    if (state.albums.isEmpty() && state.albumsError == null)
                        item(key = "no-albums", contentType = "message") { Text("No albums found.", color = browseMuted) }
                }
                if (category == "Playlists") {
                    item(key = "no-playlists", contentType = "message") {
                        Text("No playlists found.", color = browseMuted)
                    }
                }
                state.playbackMessage?.let { message ->
                    item(key = "playback-message", contentType = "message") { Text(message, color = browseMuted) }
                }
                if (listOf(state.localError, state.songsError, state.artistsError, state.albumsError).any { it != null }) {
                    item(key = "retry-search", contentType = "action") {
                        TextButton(onClick = model::retry) { Text("Retry search", color = browseAccent) }
                    }
                }
            }
            }
            }
        }
        }
        }
    }
}

@Composable
private fun SearchSectionTitle(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = browseText, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null) {
            Text(action, color = browseMuted, fontSize = 13.sp, modifier = Modifier.clickable(onClick = onAction))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchDiscover(
    onQuery: (String) -> Unit,
    onOpenCategory: (String) -> Unit,
    recent: List<String>,
    onClearRecent: () -> Unit,
    popular: List<HomeTrack>,
    loader: ImageLoader,
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    val browseCards = remember {
        listOf(
            BrowseAllCard("Live Events", "live concert performance music", Color(0xFF47122D), isNew = true),
            BrowseAllCard("Desi", "desi bollywood hits", Color(0xFF3A1230)),
            BrowseAllCard("Love", "romantic love songs", Color(0xFF4A102A)),
            BrowseAllCard("Instrumental", "instrumental music", Color(0xFF1F1634)),
            BrowseAllCard("Acoustic", "acoustic unplugged songs", Color(0xFF28172E)),
            BrowseAllCard("Chill", "chill lofi beats", Color(0xFF181D33)),
            BrowseAllCard("Hip Hop", "hip hop rap hits", Color(0xFF331526)),
            BrowseAllCard("Workout", "workout gym music", Color(0xFF3B1221))
        )
    }
    var browseThumbs by remember { mutableStateOf(BrowseAllThumbnailCache.snapshot()) }
    LaunchedEffect(Unit) {
        browseCards.forEach { card ->
            if (BrowseAllThumbnailCache.get(card.title) == null) {
                val url = withContext(Dispatchers.IO) {
                    runCatching {
                        YouTubeMusicClient.shared.search(card.query, MusicSearchKind.SONG)
                            .firstNotNullOfOrNull { it.thumbnail?.takeIf(String::isNotBlank) }
                    }.getOrNull()
                }
                if (!url.isNullOrBlank()) {
                    BrowseAllThumbnailCache.put(card.title, url)
                    browseThumbs = BrowseAllThumbnailCache.snapshot()
                }
            }
        }
    }
    LazyColumn(
        modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item(key = "browse-all") {
            Text(
                "Browse all",
                color = browseText,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                browseCards.chunked(2).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        row.forEach { card ->
                            BrowseAllTile(
                                card = card,
                                thumbnailUrl = browseThumbs[card.title],
                                loader = loader,
                                modifier = Modifier.weight(1f),
                                onClick = { onQuery(card.title) }
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        if (recent.isNotEmpty()) {
            item(key = "recent") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Recent Searches", color = browseText, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text("Clear", color = browseMuted, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onClearRecent))
                }
                Spacer(Modifier.height(6.dp))
                recent.forEach { term ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onQuery(term) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.History, contentDescription = null, tint = browseMuted, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            term, color = browseText, fontSize = 15.sp, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = browseMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
                }
            }
        }
    }
}

private object BrowseAllThumbnailCache {
    private val map = ConcurrentHashMap<String, String>()
    fun get(title: String): String? = map[title]
    fun put(title: String, url: String) { map[title] = url }
    fun snapshot(): Map<String, String> = map.toMap()
}

private data class BrowseAllCard(
    val title: String,
    val query: String,
    val fallbackTint: Color,
    val isNew: Boolean = false
)

@Composable
private fun BrowseAllTile(
    card: BrowseAllCard,
    thumbnailUrl: String?,
    loader: ImageLoader,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .height(118.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(card.fallbackTint, MuifyColors.Surface)
                )
            )
            .clickable(onClick = onClick)
    ) {
        if (!thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = thumbnailUrl,
                contentDescription = card.title,
                imageLoader = loader,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = 0.08f),
                    0.50f to Color.Black.copy(alpha = 0.22f),
                    1.0f to Color.Black.copy(alpha = 0.78f)
                )
            )
        )
        if (card.isNew) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    "New",
                    color = Color.Black,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Text(
            card.title,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun SearchResultHeader(
    category: String,
    onCategory: (String) -> Unit
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("All", "Songs", "Albums", "Artists", "Playlists").forEach { label ->
            val selected = category == label
            Box(
                Modifier.then(if (selected) Modifier.clip(CircleShape).background(browseAccent) else Modifier.muifyGlass(CircleShape))
                    .clickable { onCategory(label) }
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(label, color = if (selected) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    keyboard: androidx.compose.ui.platform.SoftwareKeyboardController?,
    modifier: Modifier = Modifier,
    onFocused: (Boolean) -> Unit = {},
    focusRequester: FocusRequester? = null
) {
    OutlinedTextField(
        value = query,
        onValueChange = { onQuery(it.take(200)) },
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { onFocused(it.hasFocus) },
        singleLine = true,
        placeholder = { Text("What do you want to listen to?", fontSize = 15.sp) },
        leadingIcon = {
            Icon(
                Icons.Outlined.Search,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.90f),
                modifier = Modifier.padding(start = 6.dp).size(22.dp)
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = browseMuted)
                }
            }
        },
        shape = CircleShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.White.copy(alpha = 0.14f),
            unfocusedBorderColor = Color.Transparent,
            focusedContainerColor = Color.White.copy(alpha = 0.12f),
            unfocusedContainerColor = Color.White.copy(alpha = 0.10f),
            focusedTextColor = browseText,
            unfocusedTextColor = browseText,
            focusedPlaceholderColor = Color.White.copy(alpha = 0.85f),
            unfocusedPlaceholderColor = Color.White.copy(alpha = 0.85f),
            cursorColor = browseAccent
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() })
    )
}

@Composable
private fun SearchCategoryRow(onOpen: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Triple("Songs", Icons.Outlined.MusicNote, "Songs"),
            Triple("Albums", Icons.Outlined.Album, "Albums"),
            Triple("Artists", Icons.Outlined.Person, "Artists"),
            Triple("Playlists", Icons.AutoMirrored.Outlined.QueueMusic, "Playlists")
        ).forEach { (label, icon, key) ->
            Box(
                Modifier.weight(1f).height(36.dp)
                    .muifyGlass(RoundedCornerShape(18.dp))
                    .clickable { onOpen(key) },
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = browseText, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PopularSearchCard(
    track: HomeTrack,
    loader: ImageLoader,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier.height(112.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(MuifyColors.TopWashTop, MuifyColors.HeroCard)))
            .clickable(onClick = onClick)
    ) {
        if (!track.artworkUrl.isNullOrBlank()) {
            AsyncImage(
                model = track.artworkUrl,
                contentDescription = null,
                imageLoader = loader,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(listOf(MuifyColors.Background.copy(alpha = 0.80f), MuifyColors.Background.copy(alpha = 0.40f)))
            )
        )
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 28.dp, bottom = 12.dp)
        ) {
            Text(
                track.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text("Song", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
        }
        Icon(
            Icons.AutoMirrored.Outlined.ArrowForward,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).size(16.dp)
        )
    }
}

@Composable
private fun SearchTopResult(
    song: CombinedSong,
    loader: ImageLoader,
    preparingId: String?,
    onPlay: () -> Unit
) {
    val preparing = preparingId == song.preparingId ||
        (song is CombinedSong.Stored && preparingId == song.track.id)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Top result", color = browseText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                .clickable(onClick = onPlay)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(MuifyColors.Placeholder)) {
                AsyncImage(song.artwork, contentDescription = song.title, imageLoader = loader,
                    modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, color = browseText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Song \u00b7 ${song.artist}", color = browseMuted, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (preparing) {
                CircularProgressIndicator(Modifier.size(22.dp), color = browseAccent, strokeWidth = 2.dp)
            } else {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(browseAccent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White,
                        modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

private fun readRecentSearches(context: Context): List<String> =
    context.getSharedPreferences("muify_search", Context.MODE_PRIVATE)
        .getString("recent", "").orEmpty()
        .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8).toList()

private fun writeRecentSearches(context: Context, values: List<String>) {
    context.getSharedPreferences("muify_search", Context.MODE_PRIVATE)
        .edit().putString("recent", values.take(8).joinToString("\n")).apply()
}

@Composable
private fun SearchPlaceholder() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(4) { index ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MuifyColors.Placeholder)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.fillMaxWidth(if (index % 2 == 0) 0.72f else 0.56f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MuifyColors.Placeholder)
                    )
                    Box(
                        Modifier.fillMaxWidth(0.34f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MuifyColors.HeroCard)
                    )
                }
            }
        }
    }
}

private fun combineSongs(state: MusicSearchState): List<CombinedSong> {
    val rows = ArrayList<CombinedSong>()
    val claimed = HashSet<String>()
    if (!state.songsLoading) {
        val storedByVideo = HashMap<String, HomeTrack>()
        for (track in state.local) {
            val video = track.videoId ?: continue
            storedByVideo.putIfAbsent(video, track)
        }
        for (hit in state.songs) {
            val stored = storedByVideo[hit.id]
            if (stored != null) {
                claimed += hit.id
                rows += CombinedSong.Stored(stored)
            } else {
                rows += CombinedSong.Remote(hit)
            }
        }
    }
    if (!state.localLoading) {
        for (track in state.local) {
            val video = track.videoId
            if (video != null && video in claimed) continue
            rows += CombinedSong.Stored(track)
        }
    }
    return rows
}

private sealed class CombinedSong {
    abstract val key: String
    abstract val title: String
    abstract val artist: String
    abstract val artwork: String?
    abstract val preparingId: String

    data class Stored(val track: HomeTrack) : CombinedSong() {
        override val key = "song:${track.id}"
        override val title = track.title
        override val artist = track.artist
        override val artwork = track.artworkUrl
        override val preparingId = track.videoId ?: track.id
    }

    data class Remote(val hit: MusicSearchHit) : CombinedSong() {
        override val key = "song:${hit.id}"
        override val title = hit.title
        override val artist = hit.artist
        override val artwork = hit.thumbnail
        override val preparingId = hit.id
    }
}

private fun searchHasVisibleHits(
    category: String,
    state: MusicSearchState,
    remoteSongs: List<MusicSearchHit>
): Boolean {
    val songs = (category == "All" || category == "Songs") &&
        ((state.local.isNotEmpty() && !state.localLoading) ||
            (remoteSongs.isNotEmpty() && !state.songsLoading) ||
            state.localError != null || state.songsError != null)
    val artists = (category == "All" || category == "Artists") &&
        ((state.artists.isNotEmpty() && !state.artistsLoading) || state.artistsError != null)
    val albums = (category == "All" || category == "Albums") &&
        ((state.albums.isNotEmpty() && !state.albumsLoading) || state.albumsError != null)
    return songs || artists || albums || state.playbackMessage != null
}

@Composable
private fun SearchResultRow(
    title: String, subtitle: String, artwork: String?, loader: ImageLoader,
    preparing: Boolean = false,
    artShape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(10.dp),
    showPlay: Boolean = false,
    isPlaying: Boolean = false,
    onAddToJam: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp).clip(artShape).background(MuifyColors.Placeholder)) {
            AsyncImage(artwork, null, imageLoader = loader, modifier = Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (isPlaying) browseAccent else browseText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(subtitle, color = browseMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onAddToJam != null && !preparing) {
            Box(
                Modifier
                    .padding(end = 8.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(browseAccent.copy(alpha = 0.16f))
                    .border(1.dp, browseAccent.copy(alpha = 0.45f), CircleShape)
                    .clickable(onClick = onAddToJam),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Add to Jam queue", tint = browseAccent, modifier = Modifier.size(18.dp))
            }
        }
        when {
            preparing -> CircularProgressIndicator(Modifier.size(22.dp), color = browseAccent, strokeWidth = 2.dp)
            showPlay -> Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (isPlaying) browseAccent else Color.Transparent)
                    .border(1.dp, if (isPlaying) browseAccent else Color.White.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = if (isPlaying) Color.White else browseText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SongSummary(song: Song) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).background(MuifyColors.Placeholder, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            Text("♪", color = browseAccent, fontSize = 26.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = browseText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = browseMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
