package com.example.muify

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.example.muify.ui.theme.MuifyColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class PlaylistSortMode(val label: String) {
    RECENT("Sort"),
    NAME("A–Z"),
    COUNT("Songs")
}

private enum class SavedInDetent { HALF, FULL }

@Composable
fun SavedInSheet(
    track: HomeTrack,
    liked: Boolean,
    likedBusy: Boolean,
    playlists: List<LibraryPlaylist>,
    playlistTrackKeys: Map<String, Set<String>>,
    playlistBusyIds: Set<String>,
    loader: ImageLoader,
    onToggleLiked: () -> Unit,
    onTogglePlaylist: (LibraryPlaylist, Boolean) -> Unit,
    onNewPlaylist: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val artworkContext = LocalContext.current
    val thumbPx = remember(density) { with(density) { 48.dp.roundToPx() } }
    val rowIndication = LocalIndication.current
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()

    val screenHeightPx = with(density) { configuration.screenHeightDp.dp.toPx() }
    val statusTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val halfHeightPx = (screenHeightPx * 0.46f).coerceIn(
        with(density) { 300.dp.toPx() },
        with(density) { 440.dp.toPx() }
    )
    val fullHeightPx = (screenHeightPx - statusTopPx - with(density) { 8.dp.toPx() })
        .coerceAtLeast(halfHeightPx + with(density) { 120.dp.toPx() })
    val fullHeightDp = with(density) { fullHeightPx.toDp() }
    val halfOffsetPx = (fullHeightPx - halfHeightPx).coerceAtLeast(1f)
    val halfOffsetDp = with(density) { halfOffsetPx.toDp() }

    // Synchronous GPU translationY offset:
    // 0f = FULL expanded, halfOffsetPx = HALF expanded, fullHeightPx = DISMISSED.
    // Read ONLY inside graphicsLayer / drawBehind so dragging causes ZERO recompositions!
    val sheetOffsetY = remember { mutableFloatStateOf(fullHeightPx) }
    var animJob by remember { mutableStateOf<Job?>(null) }
    var detent by remember { mutableStateOf(SavedInDetent.HALF) }
    var dismissed by remember { mutableStateOf(false) }

    // Track initial membership snapshot so "Cancel" can revert changes made while open.
    val initialLiked = remember(track.id, track.videoId) { liked }
    val toggledPlaylists = remember(track.id, track.videoId) { mutableStateMapOf<String, Boolean>() }

    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(PlaylistSortMode.RECENT) }
    val listState = rememberLazyListState()

    val trackKeys = remember(track.id, track.videoId) {
        listOfNotNull(
            track.id.takeIf(String::isNotBlank),
            track.videoId?.takeIf { it.length == 11 }
        ).toSet()
    }

    fun isInPlaylist(playlist: LibraryPlaylist): Boolean {
        val keys = playlistTrackKeys[playlist.id].orEmpty()
        return trackKeys.any { it in keys }
    }

    fun animateOffsetTo(target: Float, velocityPxPerSec: Float = 0f, onFinished: (() -> Unit)? = null) {
        animJob?.cancel()
        animJob = scope.launch {
            animate(
                initialValue = sheetOffsetY.floatValue,
                targetValue = target,
                initialVelocity = velocityPxPerSec.coerceIn(-4500f, 4500f),
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 650f
                )
            ) { v, _ -> sheetOffsetY.floatValue = v }
            onFinished?.invoke()
        }
    }

    LaunchedEffect(Unit) {
        animateOffsetTo(halfOffsetPx)
    }

    fun dismissSheet(velocityPxPerSec: Float = 0f) {
        if (dismissed) return
        dismissed = true
        animateOffsetTo(fullHeightPx, velocityPxPerSec) { onDismiss() }
    }

    fun cancelAndDismiss() {
        if (liked != initialLiked && !likedBusy) {
            onToggleLiked()
        }
        toggledPlaylists.forEach { (playlistId, initialPresent) ->
            val playlist = playlists.find { it.id == playlistId } ?: return@forEach
            val currentlyPresent = isInPlaylist(playlist)
            if (currentlyPresent != initialPresent) {
                onTogglePlaylist(playlist, initialPresent)
            }
        }
        dismissSheet()
    }

    fun settleSheet(velocityY: Float) {
        if (dismissed) return
        val y = sheetOffsetY.floatValue
        val midHalfFull = halfOffsetPx * 0.5f
        val dismissThreshold = halfOffsetPx + halfHeightPx * 0.36f
        when {
            velocityY < -750f -> {
                detent = SavedInDetent.FULL
                animateOffsetTo(0f, velocityY)
            }
            velocityY > 1200f -> {
                if (y < halfOffsetPx * 0.85f) {
                    detent = SavedInDetent.HALF
                    animateOffsetTo(halfOffsetPx, velocityY)
                } else {
                    dismissSheet(velocityY)
                }
            }
            velocityY > 450f -> {
                if (y < halfOffsetPx - with(density) { 24.dp.toPx() }) {
                    detent = SavedInDetent.HALF
                    animateOffsetTo(halfOffsetPx, velocityY)
                } else {
                    dismissSheet(velocityY)
                }
            }
            y <= midHalfFull -> {
                detent = SavedInDetent.FULL
                animateOffsetTo(0f, velocityY)
            }
            y >= dismissThreshold -> dismissSheet(velocityY)
            else -> {
                detent = SavedInDetent.HALF
                animateOffsetTo(halfOffsetPx, velocityY)
            }
        }
    }

    // Pure list scrolling inside LazyColumn; only intercept downward drag at top of list to collapse sheet.
    var draggingFromList by remember { mutableStateOf(false) }
    val nestedScrollConnection = remember(halfOffsetPx, fullHeightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val dy = available.y
                val atListTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                if (draggingFromList) {
                    animJob?.cancel()
                    val prev = sheetOffsetY.floatValue
                    val next = (prev + dy).coerceIn(0f, fullHeightPx)
                    sheetOffsetY.floatValue = next
                    if (next <= 0f && dy < 0f) {
                        draggingFromList = false
                    }
                    return Offset(0f, next - prev)
                }
                if (dy > 0f && atListTop) {
                    draggingFromList = true
                    animJob?.cancel()
                    val prev = sheetOffsetY.floatValue
                    val next = (prev + dy).coerceIn(0f, fullHeightPx)
                    sheetOffsetY.floatValue = next
                    return Offset(0f, next - prev)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (draggingFromList) {
                    draggingFromList = false
                    settleSheet(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val isExpanded = detent == SavedInDetent.FULL
    val filteredPlaylists = remember(playlists, searchQuery, sortMode) {
        val term = searchQuery.trim()
        val matched = if (term.isEmpty()) playlists else {
            playlists.filter { it.name.contains(term, ignoreCase = true) }
        }
        when (sortMode) {
            PlaylistSortMode.RECENT -> matched
            PlaylistSortMode.NAME -> matched.sortedBy { it.name.lowercase() }
            PlaylistSortMode.COUNT -> matched.sortedByDescending { it.count }
        }
    }

    val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val sheetBg = Color(0xFF14111A)
    val fieldBg = Color(0xFF231D2D)

    Box(modifier.fillMaxSize()) {
        // Dim scrim driven purely in drawBehind (zero recompositions)
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val visibleFraction = ((fullHeightPx - sheetOffsetY.floatValue) / fullHeightPx).coerceIn(0f, 1f)
                    val alpha = (visibleFraction * 0.72f).coerceIn(0f, 0.72f)
                    drawRect(Color.Black.copy(alpha = alpha))
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { dismissSheet() }
                )
        )

        // Fixed-height sheet translated purely via GPU graphicsLayer (zero layout thrashing!)
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(fullHeightDp)
                .graphicsLayer { translationY = sheetOffsetY.floatValue }
                .clip(sheetShape)
                .background(sheetBg)
                .border(1.dp, Color.White.copy(alpha = 0.08f), sheetShape)
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Draggable top header zone (handle + Cancel/Done + Saved in + Find playlist/Sort)
            Column(
                Modifier
                    .fillMaxWidth()
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { dy ->
                            animJob?.cancel()
                            sheetOffsetY.floatValue = (sheetOffsetY.floatValue + dy).coerceIn(0f, fullHeightPx)
                        },
                        onDragStopped = { velocity -> settleSheet(velocity) }
                    )
                    .padding(horizontal = 18.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.34f))
                    )
                }

                AnimatedVisibility(
                    visible = isExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Cancel",
                            color = MuifyColors.Foreground,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = ::cancelAndDismiss)
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                        Text(
                            "Done",
                            color = MuifyColors.Foreground,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { dismissSheet() }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Saved in",
                        color = MuifyColors.Foreground,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Search + Sort bar placed cleanly in header (never shifts LazyColumn item indices)
                AnimatedVisibility(
                    visible = isExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(fieldBg)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = null,
                                tint = MuifyColors.Muted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        "Find playlist",
                                        color = MuifyColors.Muted.copy(alpha = 0.85f),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { if (it.length <= 80) searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = MuifyColors.Foreground,
                                        fontSize = 14.sp
                                    ),
                                    cursorBrush = SolidColor(MuifyColors.Accent),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "Clear",
                                    tint = MuifyColors.Muted,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { searchQuery = "" }
                                )
                            }
                        }
                        Box(
                            Modifier
                                .height(40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(fieldBg)
                                .clickable {
                                    val values = PlaylistSortMode.entries
                                    sortMode = values[(sortMode.ordinal + 1) % values.size]
                                }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                sortMode.label,
                                color = MuifyColors.Foreground,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Pure smooth LazyColumn (exact same artwork pipeline as Home)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .nestedScroll(nestedScrollConnection),
                contentPadding = PaddingValues(
                    start = 18.dp,
                    end = 18.dp,
                    top = 2.dp,
                    bottom = if (isExpanded) 18.dp else halfOffsetDp + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "liked-songs", contentType = "liked") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(
                                interactionSource = null,
                                indication = rowIndication,
                                enabled = !likedBusy,
                                onClick = onToggleLiked
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(MuifyColors.TopColor, MuifyColors.Accent)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(
                            "Liked Songs",
                            color = MuifyColors.Foreground,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        SavedToggleBadge(checked = liked)
                    }
                }

                items(filteredPlaylists, key = { "saved-in:${it.id}" }, contentType = { "playlist" }) { playlist ->
                    val inPlaylist = isInPlaylist(playlist)
                    val busy = playlist.id in playlistBusyIds
                    val artwork = remember(artworkContext, playlist.artworkUrl, thumbPx) {
                        ImageRequest.Builder(artworkContext)
                            .data(playlist.artworkUrl)
                            .size(thumbPx)
                            .scale(Scale.FILL)
                            .precision(Precision.INEXACT)
                            .decoderDispatcher(artworkDecodeDispatcher)
                            .crossfade(false)
                            .build()
                    }
                    val countText = remember(playlist.count) {
                        if (playlist.count == 1) "1 song" else "${playlist.count} songs"
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(
                                interactionSource = null,
                                indication = rowIndication,
                                enabled = !busy
                            ) {
                                if (!toggledPlaylists.containsKey(playlist.id)) {
                                    toggledPlaylists[playlist.id] = inPlaylist
                                }
                                onTogglePlaylist(playlist, !inPlaylist)
                            }
                            .padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!playlist.artworkUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = artwork,
                                contentDescription = playlist.name,
                                imageLoader = loader,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MuifyColors.Placeholder),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MuifyColors.Placeholder),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.QueueMusic,
                                    contentDescription = null,
                                    tint = MuifyColors.Muted,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                playlist.name,
                                color = MuifyColors.Foreground,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                countText,
                                color = MuifyColors.Muted,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        SavedToggleBadge(checked = inPlaylist)
                    }
                }

                if (filteredPlaylists.isEmpty() && searchQuery.isNotBlank()) {
                    item(key = "no-match", contentType = "message") {
                        Text(
                            "No playlists match \"$searchQuery\".",
                            color = MuifyColors.Muted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }

                item(key = "new-playlist-row", contentType = "action") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(
                                interactionSource = null,
                                indication = rowIndication,
                                onClick = onNewPlaylist
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(fieldBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = null,
                                tint = MuifyColors.Muted,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(
                            "New playlist",
                            color = MuifyColors.Foreground,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Bottom centered "Done" pill CTA in expanded state
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .height(46.dp)
                            .clip(CircleShape)
                            .background(MuifyColors.Accent)
                            .clickable { dismissSheet() }
                            .padding(horizontal = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Done",
                            color = MuifyColors.OnAccent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedToggleBadge(checked: Boolean) {
    Icon(
        imageVector = if (checked) Icons.Filled.CheckCircle else Icons.Outlined.AddCircleOutline,
        contentDescription = if (checked) "Saved" else "Add",
        tint = if (checked) MuifyColors.Accent else Color.White.copy(alpha = 0.72f),
        modifier = Modifier.size(26.dp)
    )
}
