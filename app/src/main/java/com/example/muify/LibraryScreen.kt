package com.example.muify

import android.content.Context
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import com.example.muify.ui.theme.MuifyColors
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale

private val paper = MuifyColors.Foreground
private val mist = MuifyColors.Muted
private val pink = MuifyColors.Accent
private val card = MuifyColors.Surface
private val raised = MuifyColors.Placeholder

@Composable
fun LibraryScreen(
    model: LibraryViewModel,
    loader: ImageLoader,
    onPlay: (List<HomeTrack>, Int) -> Unit,
    onPlayFromPlaylist: (List<HomeTrack>, Int, String) -> Unit = { tracks, index, _ -> onPlay(tracks, index) },
    onLibraryChanged: () -> Unit,
    onTracks: (List<HomeTrack>) -> Unit,
    onSearch: () -> Unit = {},
    onProfile: () -> Unit = {},
    premium: Boolean = true,
    profileInitial: String = "M",
    onDownloads: () -> Unit = {},
    onHistory: () -> Unit = {},
    category: String = "menu",
    onCategory: (String) -> Unit = {},
    onHome: () -> Unit = {},
    onBindBack: ((() -> Boolean)?) -> Unit = {},
    modifier: Modifier = Modifier,
    openedFromOutside: Boolean = false,
    onLeave: () -> Unit = {},
    onOpenAlbum: ((String, List<HomeTrack>) -> Unit)? = null,
    onCreatePlaylist: () -> Unit = {}
) {
    val state by model.state.collectAsStateWithLifecycle()
    val openedNow = rememberUpdatedState(state.openedTitle)
    val categoryNow = rememberUpdatedState(category)
    val categoryChange = rememberUpdatedState(onCategory)
    val fromOutsideNow = rememberUpdatedState(openedFromOutside)
    DisposableEffect(onBindBack) {
        onBindBack {
            when {
                openedNow.value != null -> {
                    model.closeOpened()
                    true
                }
                categoryNow.value != "menu" && !fromOutsideNow.value -> {
                    categoryChange.value("menu")
                    true
                }
                else -> false
            }
        }
        onDispose { onBindBack(null) }
    }
    LaunchedEffect(model) { model.refresh() }
    LaunchedEffect(state.tracks) { onTracks(state.tracks) }
    val listState = rememberLazyListState()
    val artists = remember(state.tracks) {
        groupLibrary(state.tracks) { it.artist.ifBlank { "Unknown artist" } }
    }
    val albums = remember(state.tracks) {
        groupLibrary(state.tracks.filter { it.album.isNotBlank() }) { it.album }
    }
    val validFilters = remember { listOf("Playlists", "Albums", "Artists") }
    val activeFilter = category.takeIf { it in validFilters }

    Column(modifier.padding(horizontal = 16.dp).padding(bottom = LocalShellClearance.current)) {
        // Spotify-style "Your Library" header: Avatar + Title + Search + Create (+)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(pink)
                    .clickable(onClick = onProfile),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    profileInitial.ifBlank { "M" },
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                "Your Library",
                color = paper,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onSearch, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Outlined.Search, contentDescription = "Search", tint = paper, modifier = Modifier.size(24.dp))
            }
            IconButton(onClick = onCreatePlaylist, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Outlined.Add, contentDescription = "Create playlist", tint = paper, modifier = Modifier.size(26.dp))
            }
        }

        // Spotify-style filter chips row: [Playlists] [Albums] [Artists], or [×] [ActiveFilter]
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                state.openedTitle != null -> {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(raised)
                            .clickable { model.closeOpened() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = paper, modifier = Modifier.size(18.dp))
                    }
                    Box(
                        Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(pink)
                            .clickable { model.closeOpened() }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            state.openedTitle.orEmpty(),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                activeFilter != null -> {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(raised)
                            .clickable {
                                if (openedFromOutside) onLeave() else onCategory("menu")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear filter", tint = paper, modifier = Modifier.size(18.dp))
                    }
                    Box(
                        Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(pink)
                            .clickable {
                                if (openedFromOutside) onLeave() else onCategory("menu")
                            }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            activeFilter,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                else -> {
                    validFilters.forEach { label ->
                        Box(
                            Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(raised)
                                .clickable { onCategory(label) }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                color = paper,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        val artworkContext = LocalContext.current
        val density = LocalDensity.current
        val trackThumbPx = remember(density) { with(density) { 48.dp.roundToPx() } }
        val rowThumbPx = remember(density) { with(density) { 56.dp.roundToPx() } }
        val rowIndication = LocalIndication.current
        val currentOnPlay by rememberUpdatedState(onPlay)
        val currentOnPlayFromPlaylist by rememberUpdatedState(onPlayFromPlaylist)
        val currentOnLibraryChanged by rememberUpdatedState(onLibraryChanged)
        val currentOpenedTracks by rememberUpdatedState(state.openedTracks.orEmpty())
        val currentOpenedTitle by rememberUpdatedState(state.openedTitle)

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.needsSignIn) {
                item(key = "sign-in", contentType = "message") { Text("Sign in to see your library.", color = pink) }
            }
            state.error?.let { message ->
                item(key = "error", contentType = "message") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(message, color = pink)
                        TextButton(onClick = model::refresh) { Text("Retry", color = pink) }
                    }
                }
            }
            if (state.openedTitle != null) {
                if (state.openedLoading && state.openedTracks.isNullOrEmpty()) {
                    item(key = "opened-placeholder", contentType = "placeholder") { LibraryPlaceholder() }
                }
                val opened = state.openedTracks.orEmpty()
                if (!state.openedLoading && opened.isEmpty()) {
                    item(key = "opened-empty", contentType = "message") { Text("No songs in this list yet.", color = mist) }
                }
                itemsIndexed(
                    opened,
                    key = { index, track -> "opened:${track.id.ifBlank { track.videoId ?: index.toString() }}:$index" },
                    contentType = { _, _ -> "track" }
                ) { index, track ->
                    val playTrack = remember(index) {
                        {
                            val list = currentOpenedTracks
                            currentOpenedTitle?.let { currentOnPlayFromPlaylist(list, index, it) }
                                ?: currentOnPlay(list, index)
                        }
                    }
                    val favTrack = remember(track.id) {
                        { model.toggleFavourite(track.id, currentOnLibraryChanged) }
                    }
                    LibraryTrackRow(track, loader, artworkContext, trackThumbPx, rowIndication, playTrack, favTrack)
                }
            } else if (state.loading && state.tracks.isEmpty() && state.playlists.isEmpty()) {
                item(key = "placeholder", contentType = "placeholder") { LibraryPlaceholder() }
            } else if (!state.needsSignIn && activeFilter == null) {
                item(key = "liked-playlist", contentType = "liked") {
                    SpotifyLikedRow(count = state.favourites.size) {
                        model.openCollection("Liked Songs", state.favourites)
                    }
                }
                items(state.playlists, key = { "all-playlist:${it.id}" }, contentType = { "playlist" }) { playlist ->
                    PlaylistRow(playlist, loader, artworkContext, rowThumbPx, rowIndication) { model.openPlaylist(playlist) }
                }
                items(albums, key = { "all-album:${it.first}" }, contentType = { "album" }) { (name, tracks) ->
                    SpotifyAlbumRow(name, tracks, loader, artworkContext, rowThumbPx, rowIndication) {
                        if (onOpenAlbum != null) onOpenAlbum(name, tracks)
                        else model.openCollection(name, tracks)
                    }
                }
                items(artists, key = { "all-artist:${it.first}" }, contentType = { "artist" }) { (name, tracks) ->
                    SpotifyArtistRow(name, tracks, loader, artworkContext, rowThumbPx, rowIndication) {
                        model.openCollection(name, tracks)
                    }
                }
            } else if (!state.needsSignIn && activeFilter == "Playlists") {
                item(key = "liked-playlist-only", contentType = "liked") {
                    SpotifyLikedRow(count = state.favourites.size) {
                        model.openCollection("Liked Songs", state.favourites)
                    }
                }
                if (state.playlists.isEmpty()) {
                    item(key = "empty-playlists-page", contentType = "message") { Text("No playlists yet. Tap + to create one.", color = mist) }
                }
                items(state.playlists, key = { "playlist-page:${it.id}" }, contentType = { "playlist" }) { playlist ->
                    PlaylistRow(playlist, loader, artworkContext, rowThumbPx, rowIndication) { model.openPlaylist(playlist) }
                }
            } else if (!state.needsSignIn && activeFilter == "Artists") {
                if (artists.isEmpty()) item(key = "empty-artists", contentType = "message") { Text("No artists yet.", color = mist) }
                items(artists, key = { "artist:${it.first}" }, contentType = { "artist" }) { (name, tracks) ->
                    SpotifyArtistRow(name, tracks, loader, artworkContext, rowThumbPx, rowIndication) {
                        model.openCollection(name, tracks)
                    }
                }
            } else if (!state.needsSignIn) {
                if (albums.isEmpty()) {
                    item(key = "empty-albums", contentType = "message") {
                        Text("Album names appear when songs include album metadata.", color = mist)
                    }
                }
                items(albums, key = { "album:${it.first}" }, contentType = { "album" }) { (name, tracks) ->
                    SpotifyAlbumRow(name, tracks, loader, artworkContext, rowThumbPx, rowIndication) {
                        if (onOpenAlbum != null) onOpenAlbum(name, tracks)
                        else model.openCollection(name, tracks)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotifyLikedRow(count: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.linearGradient(listOf(MuifyColors.TopColor, pink))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Liked Songs", color = paper, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Playlist · $count ${if (count == 1) "song" else "songs"}", color = mist, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@Composable
private fun SpotifyAlbumRow(
    name: String,
    tracks: List<HomeTrack>,
    loader: ImageLoader,
    context: Context,
    thumbPx: Int,
    indication: Indication,
    onClick: () -> Unit
) {
    val coverUrl = remember(tracks) { tracks.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) } }
    val artwork = remember(context, coverUrl, thumbPx) { libraryArtworkRequest(context, coverUrl, thumbPx) }
    val artist = tracks.firstOrNull()?.artist.orEmpty()
    val subtitle = if (artist.isNotBlank()) "Album · $artist" else "Album · ${tracks.size} songs"
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = indication, onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = artwork,
            contentDescription = name,
            imageLoader = loader,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(raised),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = paper, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = mist, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SpotifyArtistRow(
    name: String,
    tracks: List<HomeTrack>,
    loader: ImageLoader,
    context: Context,
    thumbPx: Int,
    indication: Indication,
    onClick: () -> Unit
) {
    val coverUrl = remember(tracks) { tracks.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) } }
    val artwork = remember(context, coverUrl, thumbPx) { libraryArtworkRequest(context, coverUrl, thumbPx) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = indication, onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(raised),
            contentAlignment = Alignment.Center
        ) {
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = artwork,
                    contentDescription = name,
                    imageLoader = loader,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(Icons.Outlined.Person, contentDescription = null, tint = mist, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = paper, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Artist", color = mist, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@Composable
private fun LibraryCategoryPill(
    label: String,
    highlighted: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(if (highlighted) pink else card)
            .then(
                if (highlighted) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (highlighted) MuifyColors.OnAccent else paper,
            fontSize = 13.sp,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun LibraryCardRow(
    icon: ImageVector,
    iconTint: Color,
    badgeColor: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(card)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(badgeColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = paper, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = mist, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LibraryMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    showDivider: Boolean = true,
    onClick: () -> Unit
) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = paper, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, color = mist, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(Icons.AutoMirrored.Outlined.ArrowForwardIos, contentDescription = null, tint = mist, modifier = Modifier.size(14.dp))
        }
        if (showDivider) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: LibraryPlaylist,
    loader: ImageLoader,
    context: Context,
    thumbPx: Int,
    indication: Indication,
    onClick: () -> Unit
) {
    val artwork = remember(context, playlist.artworkUrl, thumbPx) {
        libraryArtworkRequest(context, playlist.artworkUrl, thumbPx)
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clickable(interactionSource = null, indication = indication, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = artwork,
            contentDescription = null,
            imageLoader = loader,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(raised),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(playlist.name, color = paper, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text("${playlist.count} songs", color = mist, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun LibraryTrackRow(
    track: HomeTrack,
    loader: ImageLoader,
    context: Context,
    thumbPx: Int,
    indication: Indication,
    onPlay: () -> Unit,
    onFavourite: (() -> Unit)? = null,
    trailingText: String? = null
) {
    val artwork = remember(context, track.artworkUrl, thumbPx) {
        libraryArtworkRequest(context, track.artworkUrl, thumbPx)
    }
    val subtitle = remember(track.artist, track.duration) {
        listOf(track.artist, trackLength(track.duration)).filter { it.isNotBlank() }.joinToString(" · ")
    }
    Row(
        Modifier.fillMaxWidth().height(60.dp)
            .clickable(interactionSource = null, indication = indication, onClick = onPlay),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = artwork,
            contentDescription = null,
            imageLoader = loader,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(raised),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = paper, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = mist, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onFavourite != null) {
            Text(
                if (track.favourite) "♥" else "♡",
                color = if (track.favourite) pink else mist,
                fontSize = 18.sp,
                modifier = Modifier.padding(8.dp).clickable(interactionSource = null, indication = null, onClick = onFavourite)
            )
        } else if (trailingText != null) {
            Text(trailingText, color = mist, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

private fun libraryArtworkRequest(context: Context, url: String?, sizePx: Int): ImageRequest =
    ImageRequest.Builder(context)
        .data(url)
        .size(sizePx)
        .scale(Scale.FILL)
        .precision(Precision.INEXACT)
        .decoderDispatcher(artworkDecodeDispatcher)
        .crossfade(false)
        .build()

@Composable
private fun LibraryPlaceholder() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(5) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(card))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(0.55f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(card))
                    Box(Modifier.fillMaxWidth(0.32f).height(10.dp).clip(RoundedCornerShape(6.dp)).background(raised))
                }
            }
        }
    }
}

private fun groupLibrary(
    tracks: List<HomeTrack>,
    key: (HomeTrack) -> String
): List<Pair<String, List<HomeTrack>>> {
    val grouped = linkedMapOf<String, MutableList<HomeTrack>>()
    tracks.forEach { track -> grouped.getOrPut(key(track)) { mutableListOf() }.add(track) }
    return grouped.entries
        .sortedWith(compareByDescending<Map.Entry<String, MutableList<HomeTrack>>> { it.value.size }.thenBy { it.key.lowercase() })
        .map { it.key to it.value.toList() }
}

private fun trackLength(milliseconds: Long): String {
    if (milliseconds <= 0L) return ""
    val seconds = milliseconds / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
