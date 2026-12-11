package com.example.muify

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
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import com.example.muify.ui.theme.MuifyColors
import coil.compose.AsyncImage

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
    onOpenAlbum: ((String, List<HomeTrack>) -> Unit)? = null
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
    val showMenu = state.openedTitle == null && category == "menu"
    Column(modifier.padding(horizontal = 16.dp).padding(bottom = LocalShellClearance.current)) {
        Header(profileInitial, onSearch, onProfile, premium, onHome, showSearchIcon = false, linkLabel = "Search", onLink = onSearch)
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "title") {
                if (!showMenu) {
                    TextButton(onClick = {
                        when {
                            state.openedTitle != null -> model.closeOpened()
                            openedFromOutside -> onLeave()
                            else -> onCategory("menu")
                        }
                    }, contentPadding = PaddingValues(0.dp)) {
                        Text("←  Back", color = pink)
                    }
                }
                Text(
                    when {
                        state.openedTitle != null -> state.openedTitle.orEmpty()
                        showMenu -> "Library"
                        category == "Liked" -> "Liked Songs"
                        else -> category
                    },
                    color = paper,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (state.needsSignIn) {
                item(key = "sign-in") { Text("Sign in to see your library.", color = pink) }
            }
            state.error?.let { message ->
                item(key = "error") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(message, color = pink)
                        TextButton(onClick = model::refresh) { Text("Retry", color = pink) }
                    }
                }
            }
            if (state.openedTitle != null) {
                if (state.openedLoading && state.openedTracks.isNullOrEmpty()) {
                    item(key = "opened-placeholder") { LibraryPlaceholder() }
                }
                val opened = state.openedTracks.orEmpty()
                if (!state.openedLoading && opened.isEmpty()) {
                    item(key = "opened-empty") { Text("No songs in this list yet.", color = mist) }
                }
                itemsIndexed(opened, key = { _, track -> "opened:${track.id}" }) { index, track ->
                    LibraryTrackRow(track, loader, onPlay = {
                        state.openedTitle?.let { onPlayFromPlaylist(opened, index, it) } ?: onPlay(opened, index)
                    }) {
                        model.toggleFavourite(track.id, onLibraryChanged)
                    }
                }
            } else if (state.loading && state.tracks.isEmpty() && state.playlists.isEmpty()) {
                item(key = "placeholder") { LibraryPlaceholder() }
            } else if (showMenu && !state.needsSignIn) {
                item(key = "chips") {
                    Spacer(Modifier.height(2.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Playlists", "Albums", "Artists", "Songs").forEachIndexed { index, label ->
                            LibraryCategoryPill(
                                label = label,
                                highlighted = index == 0,
                                modifier = Modifier.weight(1f),
                                onClick = { onCategory(label) }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                item(key = "liked-row") {
                    LibraryCardRow(
                        icon = Icons.Filled.Favorite,
                        iconTint = pink,
                        badgeColor = pink.copy(alpha = 0.14f),
                        title = "Liked Songs",
                        subtitle = "${state.favourites.size} songs",
                        onClick = { onCategory("Liked") }
                    )
                }
                item(key = "downloads-row") {
                    LibraryCardRow(
                        icon = Icons.Outlined.Download,
                        iconTint = paper,
                        badgeColor = raised,
                        title = "Downloads",
                        subtitle = "Saved on this phone",
                        onClick = onDownloads
                    )
                }
                item(key = "history-row") {
                    LibraryCardRow(
                        icon = Icons.Outlined.Schedule,
                        iconTint = paper,
                        badgeColor = raised,
                        title = "Recently Played",
                        subtitle = "History",
                        onClick = onHistory
                    )
                }
                item(key = "playlist-heading") {
                    Spacer(Modifier.height(8.dp))
                    Text("Your Playlists", color = paper, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                if (state.playlists.isEmpty()) {
                    item(key = "empty-playlists") { Text("No playlists yet.", color = mist) }
                }
                items(state.playlists, key = { "playlist:${it.id}" }) { playlist ->
                    PlaylistRow(playlist, loader) { model.openPlaylist(playlist) }
                }
            } else if (!state.needsSignIn && category == "Liked") {
                if (state.favourites.isEmpty()) {
                    item(key = "empty-liked") { Text("No liked songs yet.", color = mist) }
                }
                itemsIndexed(state.favourites, key = { _, track -> "liked:${track.id}" }) { index, track ->
                    LibraryTrackRow(track, loader, onPlay = { onPlay(state.favourites, index) }) {
                        model.toggleFavourite(track.id, onLibraryChanged)
                    }
                }
            } else if (!state.needsSignIn && category == "Songs") {
                if (state.tracks.isEmpty()) {
                    item(key = "empty-songs") {
                        Text("No songs yet. Search for something and it will be kept here.", color = mist)
                    }
                }
                itemsIndexed(state.tracks, key = { _, track -> "song:${track.id}" }) { index, track ->
                    LibraryTrackRow(track, loader, onPlay = { onPlay(state.tracks, index) }) {
                        model.toggleFavourite(track.id, onLibraryChanged)
                    }
                }
            } else if (!state.needsSignIn && category == "Playlists") {
                item(key = "favourites") {
                    LibraryMenuRow(Icons.Outlined.FavoriteBorder, "Favourites", "${state.favourites.size} songs") {
                        model.openCollection("Favourites", state.favourites)
                    }
                }
                if (state.playlists.isEmpty()) {
                    item(key = "empty-playlists-page") { Text("No playlists yet.", color = mist) }
                }
                items(state.playlists, key = { "playlist-page:${it.id}" }) { playlist ->
                    PlaylistRow(playlist, loader) { model.openPlaylist(playlist) }
                }
            } else if (!state.needsSignIn && category == "Artists") {
                if (artists.isEmpty()) item(key = "empty-artists") { Text("No artists yet.", color = mist) }
                items(artists, key = { "artist:${it.first}" }) { (name, tracks) ->
                    LibraryMenuRow(Icons.Outlined.Person, name, "${tracks.size} songs", showDivider = false) {
                        model.openCollection(name, tracks)
                    }
                }
            } else if (!state.needsSignIn) {
                if (albums.isEmpty()) {
                    item(key = "empty-albums") {
                        Text("Album names appear when a download includes them.", color = mist)
                    }
                }
                items(albums, key = { "album:${it.first}" }) { (name, tracks) ->
                    val coverUrl = tracks.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) }
                    val artist = tracks.firstOrNull()?.artist.orEmpty()
                    val countText = if (tracks.size == 1) "1 song" else "${tracks.size} songs"
                    val subtitle = if (artist.isNotBlank()) "$artist · $countText" else countText
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .clickable {
                                if (onOpenAlbum != null) onOpenAlbum(name, tracks)
                                else model.openCollection(name, tracks)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = coverUrl,
                            contentDescription = name,
                            imageLoader = loader,
                            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(raised),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                name,
                                color = paper,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                subtitle,
                                color = mist,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowForwardIos,
                            contentDescription = null,
                            tint = mist,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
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
private fun PlaylistRow(playlist: LibraryPlaylist, loader: ImageLoader, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = playlist.artworkUrl,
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
private fun LibraryTrackRow(
    track: HomeTrack,
    loader: ImageLoader,
    onPlay: () -> Unit,
    onFavourite: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().height(60.dp).clickable(onClick = onPlay),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = track.artworkUrl,
            contentDescription = null,
            imageLoader = loader,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(raised),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = paper, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(track.artist, trackLength(track.duration)).filter { it.isNotBlank() }.joinToString(" · "),
                color = mist, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            if (track.favourite) "♥" else "♡",
            color = if (track.favourite) pink else mist,
            fontSize = 18.sp,
            modifier = Modifier.padding(8.dp).clickable(onClick = onFavourite)
        )
    }
}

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
