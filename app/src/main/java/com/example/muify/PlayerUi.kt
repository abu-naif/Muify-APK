package com.example.muify

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.animation.core.spring
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.zIndex
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Player
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import coil.size.Precision
import coil.size.Scale

private val playerBackground = Color(0xFF000000)
private val playerText = Color(0xFFFFFFFF)
private val playerMuted = Color(0xFFCECECE)
private val playerAccent = Color(0xFF1ED760)

@Composable
fun MiniPlayer(
    state: PlaybackState,
    progress: StateFlow<PlaybackProgress>,
    loader: ImageLoader,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onFavourite: () -> Unit,
    onDragStart: () -> Unit = {},
    onDragDelta: (Float) -> Unit = {},
    onDragEnd: (Float) -> Unit = {},
    hideArtwork: () -> Boolean = { false },
    hideProgressBar: () -> Boolean = { false },
    transparentBackground: () -> Boolean = { false },
    modifier: Modifier = Modifier
) {
    val track = state.track ?: return
    val context = LocalContext.current
    val artworkPx = with(LocalDensity.current) { 42.dp.roundToPx().coerceAtLeast(1) }
    val artwork = remember(context, track.artworkUrl, artworkPx) {
        ImageRequest.Builder(context)
            .data(track.artworkUrl)
            .size(artworkPx)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .decoderDispatcher(artworkDecodeDispatcher)
            .crossfade(false)
            .build()
    }
    val dragStartNow by rememberUpdatedState(onDragStart)
    val dragDeltaNow by rememberUpdatedState(onDragDelta)
    val dragEndNow by rememberUpdatedState(onDragEnd)
    Column(
        modifier.fillMaxWidth()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                    } ?: return@awaitEachGesture
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    tracker.addPosition(drag.uptimeMillis, drag.position)
                    dragStartNow()
                    dragDeltaNow(drag.positionChange().y)
                    val finished = verticalDrag(drag.id) { change ->
                        val dy = change.positionChange().y
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        dragDeltaNow(dy)
                    }
                    val velocityY = if (finished) tracker.calculateVelocity().y else 0f
                    dragEndNow(velocityY)
                }
            }
            .clickable(onClick = onOpen)
            .drawBehind {
                if (!transparentBackground()) {
                    drawRect(Color(0xFF111914))
                    drawRect(Color.White.copy(alpha = 0.08f), size = size.copy(height = 1.dp.toPx()))
                }
            }
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(Modifier.weight(1f).clickable(onClick = onOpen)
                .semantics { contentDescription = "Open now playing" }, verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(artwork, null, imageLoader = loader,
                    modifier = Modifier.size(42.dp)
                        .graphicsLayer { alpha = if (hideArtwork()) 0f else 1f }
                        .clip(RoundedCornerShape(4.dp)).background(Color.Black),
                    contentScale = ContentScale.Crop)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    MarqueeText(track.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    val status = state.error
                    if (status == null) {
                        MarqueeText(track.artist, color = Color(0xFFCECECE), fontSize = 12.sp)
                    } else {
                        Text(status, color = Color(0xFFCECECE), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            IconButton(
                onClick = onFavourite,
                enabled = track.id.isNotBlank() && !state.favouriteBusy,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    if (track.favourite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = if (track.favourite) "Remove from favourites" else "Add to favourites",
                    tint = if (track.favourite) playerAccent else Color.White,
                    modifier = Modifier.size(21.dp)
                )
            }
            IconButton(
                onClick = onToggle,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    if (state.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = if (state.playing) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Box(Modifier.graphicsLayer { alpha = if (hideProgressBar()) 0f else 1f }) {
            PlaybackSeekBar(progress, onSeek, hairline = true)
        }
    }
}

@Composable
fun ExpandedPlayer(
    state: PlaybackState, progress: StateFlow<PlaybackProgress>, loader: ImageLoader, onDismiss: () -> Unit,
    onToggle: () -> Unit, onSeek: (Long) -> Unit, onPrevious: () -> Unit, onNext: () -> Unit,
    onShuffle: () -> Unit, onRepeat: () -> Unit, onFavourite: () -> Unit, onSave: () -> Unit,
    onQueueItem: (Int) -> Unit,
    expandProgress: () -> Float = { 1f },
    collapsedTopPx: () -> Float = { 0f },
    onDragProgressDelta: (Float) -> Unit = {},
    onDragProgressEnd: (Float) -> Unit = {},
    hideCoverArtwork: () -> Boolean = { false }
) {
    val track = state.track ?: return
    var panel by remember { mutableStateOf("up") }
    val pageScroll = rememberScrollState()
    val queueListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val expandState = remember { mutableFloatStateOf(0f) }
    val expand = expandState.floatValue
    var viewportHeight by remember { mutableIntStateOf(0) }
    val travelState = remember { mutableFloatStateOf(1f) }
    val snapJob = remember { mutableStateOf<Job?>(null) }
    val density = LocalDensity.current
    val decay = remember(density) { splineBasedDecay<Float>(density) }
    // Coast with the finger's speed. Do not spring to fully open or closed.
    val launchFling: (Float) -> Unit = { velocityY ->
        snapJob.value?.cancel()
        if (abs(velocityY) >= 80f) {
            val travel = travelState.floatValue.coerceAtLeast(1f)
            snapJob.value = scope.launch {
                AnimationState(
                    initialValue = expandState.floatValue * travel,
                    initialVelocity = -velocityY
                ).animateDecay(decay) {
                    val limit = travelState.floatValue.coerceAtLeast(1f)
                    val clamped = value.coerceIn(0f, limit)
                    expandState.floatValue = when {
                        clamped <= 1f -> 0f
                        clamped >= limit - 1f -> 1f
                        else -> clamped / limit
                    }
                    if (clamped != value) cancelAnimation()
                }
            }
        }
    }
    val flingBy = rememberUpdatedState(launchFling)
    val panelState = rememberUpdatedState(panel)
    val dragDeltaNow by rememberUpdatedState(onDragProgressDelta)
    val dragEndNow by rememberUpdatedState(onDragProgressEnd)
    val dismissSmoothly by rememberUpdatedState(onDismiss)
    val swipeToDismiss = remember(pageScroll, queueListState) {
        var draggingDismiss = false
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || expandProgress() >= 0.999f || available.y >= 0f) return Offset.Zero
                draggingDismiss = true
                dragDeltaNow(available.y)
                return Offset(0f, available.y)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val sheetOpen = expandState.floatValue > 0.001f
                val pageScrolled = pageScroll.value > 0 || sheetOpen
                if (source != NestedScrollSource.UserInput || available.y <= 0f || pageScrolled) return Offset.Zero
                draggingDismiss = true
                dragDeltaNow(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!draggingDismiss && expandProgress() >= 0.999f) return Velocity.Zero
                draggingDismiss = false
                dragEndNow(available.y)
                return available
            }
        }
    }
    val peekPx = with(density) { 112.dp.toPx() }
    var headerPx by remember { mutableIntStateOf(with(density) { 114.dp.roundToPx() }) }
    val bottomGapPx = with(density) { 12.dp.toPx() }
    val maxSheetPx = (viewportHeight - headerPx - bottomGapPx).coerceAtLeast(peekPx)
    val travelPx = (maxSheetPx - peekPx).coerceAtLeast(1f)
    travelState.floatValue = travelPx
    val shownPx = peekPx + travelPx * expand
    val sheetShiftPx = (maxSheetPx - shownPx).coerceAtLeast(0f)
    val maxSheetDp = with(density) { maxSheetPx.toDp() }
    val headerAlpha = ((expand - 0.4f) / 0.6f).coerceIn(0f, 1f)
    val playerAlpha = (1f - ((expand - 0.15f) / 0.85f)).coerceIn(0f, 1f)
    val listConnection = remember(queueListState) {
        var downSlack = 0f
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) snapJob.value?.cancel()
                if ((available.y >= 0f) || (expandState.floatValue >= 1f)) return Offset.Zero
                downSlack = 0f
                val travel = travelState.floatValue.coerceAtLeast(1f)
                val room = (1f - expandState.floatValue) * travel
                val take = minOf(-available.y, room)
                expandState.floatValue += take / travel
                return Offset(0f, -take)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val listHeld = panelState.value == "up" &&
                    (queueListState.firstVisibleItemIndex > 0 || queueListState.firstVisibleItemScrollOffset > 0)
                if ((available.y <= 0f) || listHeld || (expandState.floatValue <= 0f)) return Offset.Zero
                // Ignore a tiny downward twitch while a slow upward drag is in progress.
                downSlack += available.y
                if (downSlack < 24f && expandState.floatValue < 0.98f) return Offset(0f, available.y)
                val travel = travelState.floatValue.coerceAtLeast(1f)
                val room = expandState.floatValue * travel
                val take = minOf(downSlack, room)
                downSlack = 0f
                expandState.floatValue -= take / travel
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val position = expandState.floatValue
                val listHeld = panelState.value == "up" &&
                    (queueListState.firstVisibleItemIndex > 0 || queueListState.firstVisibleItemScrollOffset > 0)
                if (position >= 0.98f) {
                    if ((available.y > 80f) && !listHeld) {
                        flingBy.value(available.y)
                        return available
                    }
                    return Velocity.Zero
                }
                if (position <= 0.001f) return Velocity.Zero
                flingBy.value(available.y)
                return available
            }
        }
    }
    val pageConnection = remember(pageScroll) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) snapJob.value?.cancel()
                if ((available.y <= 0f) || (expandState.floatValue <= 0f)) return Offset.Zero
                val travel = travelState.floatValue.coerceAtLeast(1f)
                val room = expandState.floatValue * travel
                val take = minOf(available.y, room)
                expandState.floatValue -= take / travel
                return Offset(0f, take)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if ((available.y >= 0f) || (expandState.floatValue >= 1f)) return Offset.Zero
                val travel = travelState.floatValue.coerceAtLeast(1f)
                val room = (1f - expandState.floatValue) * travel
                val take = minOf(-available.y, room)
                expandState.floatValue += take / travel
                return Offset(0f, -take)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val position = expandState.floatValue
                val expanding = available.y < 0f && position < 0.999f
                val collapsing = available.y > 0f && position > 0.001f
                if (expanding || collapsing) {
                    flingBy.value(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }
    val grabberPx = with(density) { 148.dp.toPx() }
    val sheetBottomPadPx = with(density) { 8.dp.toPx() }
    val sheetPxNow = shownPx
    val gestureSheetPx = rememberUpdatedState(sheetPxNow)
    // Drag lives on the fixed player box. A detector on the moving sheet
    // is cancelled as the sheet grows, which is what made the drag jump.
    val sheetDrag = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val sheetTop = size.height - gestureSheetPx.value - sheetBottomPadPx
            val onHandle = down.position.y >= sheetTop && down.position.y <= sheetTop + grabberPx
            if (!onHandle) return@awaitEachGesture
            val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                change.consume()
            } ?: return@awaitEachGesture
            snapJob.value?.cancel()
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            tracker.addPosition(drag.uptimeMillis, drag.position)
            val startedOpen = expandState.floatValue > 0.001f
            var draggingDismiss = false
            fun apply(dragAmount: Float) {
                val travel = travelState.floatValue.coerceAtLeast(1f)
                if (dragAmount < 0f) {
                    if (draggingDismiss || expandProgress() < 0.999f) {
                        dragDeltaNow(dragAmount)
                    } else {
                        val room = (1f - expandState.floatValue) * travel
                        val take = minOf(-dragAmount, room)
                        expandState.floatValue += take / travel
                    }
                } else if (!startedOpen && expandState.floatValue <= 0.001f) {
                    draggingDismiss = true
                    dragDeltaNow(dragAmount)
                } else {
                    val room = expandState.floatValue * travel
                    val take = minOf(dragAmount, room)
                    expandState.floatValue -= take / travel
                }
            }
            val finished = verticalDrag(drag.id) { change ->
                val amount = change.positionChange().y
                change.consume()
                tracker.addPosition(change.uptimeMillis, change.position)
                apply(amount)
            }
            val velocityY = if (finished) tracker.calculateVelocity().y else 0f
            if (draggingDismiss || expandProgress() < 0.999f) {
                dragEndNow(velocityY)
            } else if (finished) {
                flingBy.value(velocityY)
            }
        }
    }
        val playerBackdrop = rememberLayerBackdrop()
        CompositionLocalProvider(LocalMuifyBackdrop provides playerBackdrop) {
        Box(
            Modifier.fillMaxSize().layerBackdrop(playerBackdrop)
        ) {
        CompositionLocalProvider(LocalBackdropCapture provides true) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val p = expandProgress().coerceIn(0f, 1f)
                    translationY = collapsedTopPx() * (1f - p)
                }
                .drawBehind {
                    val p = expandProgress().coerceIn(0f, 1f)
                    val topBg = lerpColor(Color(0xFF111914), Color(0xFF0B351D), p)
                    val bottomBg = lerpColor(Color(0xFF111914), playerBackground, p)
                    drawRect(Brush.verticalGradient(listOf(topBg, bottomBg)))
                }
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .onSizeChanged { viewportHeight = it.height }
                .nestedScroll(swipeToDismiss)
                .then(sheetDrag)
        ) {
            var menuOpen by remember { mutableStateOf(false) }
            val sourceName = state.playlistName ?: track.album.ifBlank { "Your queue" }
            val saveLabel = when {
                state.savingId == track.id -> "Saving"
                track.id in state.savedIds -> "Saved on this device"
                else -> "Save on this device"
            }
            // Design: the square cover is 86% of the column width and is centered.
            // The title and the seek line share the column's left edge. The gap
            // under the cover matches the design (28px on a 261px cover). 8.dp of
            // that is the font's own space above the glyphs.
            val screenWidth = LocalConfiguration.current.screenWidthDp.dp
            val artSize = (screenWidth - 36.dp) * 0.86f
            val topPad = 8.dp
            val headerGap = 14.dp
            val titleGap = (artSize * (28f / 261f) - 8.dp).coerceAtLeast(16.dp)
            val beforeTransport = 18.dp
            Column(
                Modifier.fillMaxSize()
                    .padding(bottom = 120.dp)
                    .graphicsLayer {
                        val p = expandProgress().coerceIn(0f, 1f)
                        val contentAlpha = ((p - 0.22f) / 0.58f).coerceIn(0f, 1f)
                        alpha = playerAlpha * contentAlpha
                    }
                    .nestedScroll(pageConnection)
                    .verticalScroll(pageScroll)
                    .padding(horizontal = 18.dp)
            ) {
                    Spacer(Modifier.height(topPad))
                    Box(Modifier.fillMaxWidth().height(52.dp)) {
                        IconButton(onClick = dismissSmoothly, modifier = Modifier.align(Alignment.CenterStart)) {
                            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Close player", tint = playerText)
                        }
                        Column(
                            Modifier.align(Alignment.Center).padding(horizontal = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("PLAYING FROM", color = playerMuted, fontSize = 11.sp,
                                letterSpacing = 1.4.sp, fontWeight = FontWeight.Medium)
                            MarqueeText(sourceName, color = playerText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Box(Modifier.align(Alignment.CenterEnd)) {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = playerText)
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false },
                                containerColor = Color(0xFF121C16)) {
                                DropdownMenuItem(
                                    text = { Text(saveLabel, color = playerText) },
                                    onClick = { menuOpen = false; onSave() },
                                    enabled = state.savingId != track.id
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(headerGap))
                    if (BuildConfig.PLAYER_TERMINAL_MODE) {
                        PlaybackTerminalView(
                            Modifier
                                .size(artSize)
                                .align(Alignment.CenterHorizontally)
                                .clip(RoundedCornerShape(18.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                        )
                    } else {
                        val artworkContext = LocalContext.current
                        val artworkPx = with(LocalDensity.current) { artSize.roundToPx().coerceAtLeast(1) }
                        val cover = remember(artworkContext, track.artworkUrl, artworkPx) {
                            ImageRequest.Builder(artworkContext)
                                .data(track.artworkUrl)
                                .size(artworkPx)
                                .scale(Scale.FILL)
                                .precision(Precision.EXACT)
                                .decoderDispatcher(artworkDecodeDispatcher)
                                .build()
                        }
                        AsyncImage(cover, contentDescription = track.title, imageLoader = loader,
                            modifier = Modifier.size(artSize)
                                .align(Alignment.CenterHorizontally)
                                .graphicsLayer { alpha = if (hideCoverArtwork()) 0f else 1f }
                                .clip(RoundedCornerShape(18.dp)).background(Color.Black),
                            contentScale = ContentScale.Crop)
                    }
                    Spacer(Modifier.height(titleGap))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            MarqueeText(track.title, color = playerText, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            MarqueeText(track.artist, color = playerMuted, fontSize = 15.sp)
                        }
                        IconButton(onClick = onFavourite, enabled = !state.favouriteBusy) {
                            Icon(
                                if (track.favourite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = if (track.favourite) "Remove from favourites" else "Add to favourites",
                                tint = if (track.favourite) playerAccent else playerText,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    PlaybackSeekBar(progress, onSeek, showTimes = true, lightThumb = true)
                    Row(Modifier.fillMaxWidth().padding(top = beforeTransport), horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically) {
                        PlayerIconButton(Icons.Outlined.Shuffle, if (state.shuffle) "Shuffle on" else "Shuffle off",
                            onShuffle, active = state.shuffle)
                        PlayerIconButton(Icons.Outlined.SkipPrevious, "Previous song", onPrevious)
                        PlayPauseButton(state, 72, onToggle, glow = true)
                        PlayerIconButton(Icons.Outlined.SkipNext, "Next song", onNext)
                        PlayerIconButton(if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat,
                            when (state.repeat) { Player.REPEAT_MODE_ONE -> "Repeat one"; Player.REPEAT_MODE_ALL -> "Repeat all"; else -> "Repeat off" },
                            onRepeat, active = state.repeat != Player.REPEAT_MODE_OFF)
                    }
                    val status = state.error ?: state.message
                    if (status != null) {
                        Text(status, color = playerAccent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                Spacer(Modifier.height(12.dp))
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(0f)
                    .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
                    .height(maxSheetDp)
                    .graphicsLayer {
                        val p = expandProgress().coerceIn(0f, 1f)
                        val contentAlpha = ((p - 0.22f) / 0.58f).coerceIn(0f, 1f)
                        translationY = sheetShiftPx
                        alpha = contentAlpha
                    }
                    .clip(RoundedCornerShape(21.dp))
            ) {
                // Slide the sheet with a translation. Changing its height while the
                // finger is down makes the list jump back and forth.
                PlayerBottomCard(
                    panel, { panel = it }, state, track, loader, queueListState, onQueueItem,
                    grabModifier = Modifier,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(listConnection)
                )
            }
            SwipedPlayerBar(
                track, state, progress, loader, onToggle, onSeek,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(if (headerAlpha > 0f) 1f else -1f)
                    .onSizeChanged { measured ->
                        if (expand <= 0.001f) headerPx = measured.height
                    }
                    .graphicsLayer { alpha = headerAlpha }
            )
        }
        }
        }
        }
}

@Composable
private fun SwipedPlayerBar(
    track: HomeTrack,
    state: PlaybackState,
    progress: StateFlow<PlaybackProgress>,
    loader: ImageLoader,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 8.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                track.artworkUrl, contentDescription = track.title, imageLoader = loader,
                modifier = Modifier.size(68.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title, color = playerText, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    state.error ?: track.artist,
                    color = playerMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            PlayPauseButton(state, 40, onToggle, light = true)
        }
        Spacer(Modifier.height(10.dp))
        PlaybackSeekBar(progress, onSeek, besideTimes = true, hairline = true)
    }
}

@Composable
private fun PlayerBottomCard(
    panel: String,
    onPanel: (String) -> Unit,
    state: PlaybackState,
    track: HomeTrack,
    loader: ImageLoader,
    queueListState: LazyListState,
    onQueueItem: (Int) -> Unit,
    grabModifier: Modifier = Modifier,
    modifier: Modifier = Modifier
) {
    val sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    Column(
        modifier.fillMaxWidth()
            .clip(sheetShape)
            .background(Color(0xFF0F1612))
            .border(1.dp, Color.White.copy(alpha = 0.10f), sheetShape)
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Column(grabModifier.fillMaxWidth()) {
        Box(
            Modifier.align(Alignment.CenterHorizontally).width(32.dp).height(3.dp)
                .clip(CircleShape).background(Color(0xFF4F6658))
        )
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF16221B)).padding(4.dp)
        ) {
            listOf("up" to "Up Next", "lyrics" to "Lyrics", "details" to "Details").forEach { (key, label) ->
                val selected = panel == key
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                        .background(if (selected) playerAccent else Color.Transparent)
                        .clickable { onPanel(key) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (selected) Color.Black else playerMuted, fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
        if (panel == "up") {
            Spacer(Modifier.height(14.dp))
            Text("Next in queue", color = playerText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (panel) {
                "lyrics" -> Text(
                    "Lyrics are currently unavailable.",
                    color = playerMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
                "details" -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    PlayerDetail("Title", track.title)
                    PlayerDetail("Artist", track.artist)
                    if (track.album.isNotBlank()) PlayerDetail("Album", track.album)
                    if (track.duration > 0L) PlayerDetail("Duration", formatPlaybackTime(track.duration))
                }
                else -> {
                    if (state.upNextIndices.isEmpty()) {
                        Text("Nothing is queued next.", color = playerMuted, fontSize = 14.sp)
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = queueListState,
                            contentPadding = PaddingValues(bottom = 12.dp)
                        ) {
                            items(state.upNextIndices, key = { it }) { index ->
                                val queued = state.queue.getOrNull(index) ?: return@items
                                Row(
                                    Modifier.fillMaxWidth().clickable { onQueueItem(index) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        queued.artworkUrl, contentDescription = null, imageLoader = loader,
                                        modifier = Modifier.size(43.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black),
                                        contentScale = ContentScale.Crop
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            queued.title, color = playerText, fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            queued.artist + if (queued.duration > 0L) " · " + formatPlaybackTime(queued.duration) else "",
                                            color = playerMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text("⋯", color = Color(0xFFCECECE), fontSize = 18.sp)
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
private fun PlayerDetail(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, color = playerMuted, fontSize = 12.sp)
        Text(value, color = playerText, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlayPauseButton(
    state: PlaybackState,
    size: Int,
    onToggle: () -> Unit,
    glow: Boolean = false,
    flat: Boolean = false,
    light: Boolean = false
) {
    if (light) {
        Box(
            Modifier.size(size.dp).clip(CircleShape).background(Color.White).clickable(onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (state.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                contentDescription = if (state.playing) "Pause" else "Play",
                tint = Color.Black,
                modifier = Modifier.size((size * 0.5f).dp)
            )
        }
        return
    }
    if (size >= 72) {
        val press = remember { MutableInteractionSource() }
        val pressed by press.collectIsPressedAsState()
        val scale = if (pressed) 0.95f else 1f
        Box(
            Modifier.size(72.dp).graphicsLayer {
                scaleX = scale
                scaleY = scale
            }.clip(CircleShape)
                .background(playerAccent)
                .clickable(interactionSource = press, indication = null, onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (state.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                contentDescription = if (state.playing) "Pause" else "Play",
                tint = Color.Black,
                modifier = Modifier.size(33.dp)
            )
        }
        return
    }
    Box(contentAlignment = Alignment.Center) {
        if (glow && !flat) {
            Box(Modifier.size((size + 16).dp).clip(CircleShape).background(playerAccent.copy(alpha = 0.28f)))
        }
        FilledIconButton(
            onClick = onToggle,
            modifier = Modifier.size(size.dp).then(
                if (flat) Modifier else Modifier.border(1.5.dp, Color.White.copy(alpha = 0.28f), CircleShape)
            ),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = playerAccent, contentColor = Color.Black)) {
            Icon(if (state.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                contentDescription = if (state.playing) "Pause" else "Play", modifier = Modifier.size((size * 0.48f).dp))
        }
    }
}

@Composable
private fun PlayerIconButton(icon: ImageVector, label: String, onClick: () -> Unit, active: Boolean = false, modifier: Modifier = Modifier) {
    IconButton(onClick, modifier.size(48.dp)) {
        Icon(icon, label, tint = if (active) playerAccent else playerText, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun PlaybackSeekBar(
    progress: StateFlow<PlaybackProgress>,
    onSeek: (Long) -> Unit,
    showTimes: Boolean = false,
    besideTimes: Boolean = false,
    lightThumb: Boolean = false,
    hairline: Boolean = false
) {
    val sample = progress.collectAsStateWithLifecycle()
    val dragFraction = remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val bar: @Composable () -> Unit = {
        Box(
            Modifier.fillMaxWidth().height(if (hairline && !besideTimes) 2.dp else 24.dp)
                .semantics {
                    contentDescription = "Seek song"
                    setProgress { value ->
                        seek(value.toLong().coerceAtLeast(0L))
                        true
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            dragFraction.value = (offset.x / width).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            dragFraction.value = (change.position.x / width).coerceIn(0f, 1f)
                        },
                        onDragCancel = { dragFraction.value = null },
                        onDragEnd = {
                            val fraction = dragFraction.value
                            val duration = sample.value.duration
                            dragFraction.value = null
                            if (fraction != null && duration > 0L) seek((fraction * duration).toLong())
                        }
                    )
                }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val current = sample.value
                val played = playedFraction(current, dragFraction.value)
                val y = size.height / 2f
                // Inset the rounded caps by half a stroke so they stay within the bar bounds.
                val stroke = if (hairline) 1.2.dp.toPx() else 3.dp.toPx()
                val inset = if (hairline) 0f else if (besideTimes) 4.dp.toPx() else stroke / 2f
                val travel = (size.width - inset * 2).coerceAtLeast(0f)
                val end = inset + travel
                drawLine(Color.White.copy(alpha = 0.16f), Offset(inset, y), Offset(end, y), stroke, StrokeCap.Round)
                val duration = current.duration.coerceAtLeast(1L).toFloat()
                val buffered = if (current.duration <= 0L) played
                else (current.buffered / duration).coerceIn(played, 1f)
                drawLine(
                    if (hairline && !besideTimes) Color.White.copy(alpha = 0.30f) else playerAccent.copy(alpha = 0.35f),
                    Offset(inset, y), Offset(inset + travel * buffered, y), stroke, StrokeCap.Round
                )
                val playedX = inset + travel * played
                drawLine(
                    playerAccent,
                    Offset(inset, y), Offset(playedX, y), stroke, StrokeCap.Round
                )
                if (!hairline) {
                    val knob = if (lightThumb) Color.White else playerAccent
                    if (!lightThumb) drawCircle(playerAccent.copy(alpha = 0.22f), radius = 10.dp.toPx(), center = Offset(playedX, y))
                    drawCircle(knob, radius = if (lightThumb) 4.dp.toPx() else 6.dp.toPx(), center = Offset(playedX, y))
                }
            }
            Layout(
                content = {
                    Box(Modifier.size(24.dp).semantics { contentDescription = "Playback position" })
                },
                modifier = Modifier.fillMaxSize()
            ) { measurables, constraints ->
                val thumb = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val travel = (width - thumb.width).coerceAtLeast(0)
                layout(width, height) {
                    // Read progress during placement, not measurement.
                    val fraction = playedFraction(sample.value, dragFraction.value)
                    thumb.place((travel * fraction).roundToInt(), ((height - thumb.height) / 2).coerceAtLeast(0))
                }
            }
        }
    }
    if (besideTimes) {
        val clock = sample.value
        val dragged = dragFraction.value
        val shown = if (dragged != null && clock.duration > 0L) (dragged * clock.duration).toLong() else clock.position
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(formatPlaybackTime(shown), color = playerMuted, fontSize = 12.sp)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) { bar() }
            Spacer(Modifier.width(10.dp))
            Text(formatPlaybackTime(clock.duration), color = playerMuted, fontSize = 12.sp)
        }
    } else {
        Column {
            bar()
            if (showTimes) PlaybackTimes(progress)
        }
    }
}

@Composable
private fun PlaybackTimes(progress: StateFlow<PlaybackProgress>) {
    val state by progress.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatPlaybackTime(state.position), color = playerMuted, fontSize = 12.sp)
        Text(formatPlaybackTime(state.duration), color = playerMuted, fontSize = 12.sp)
    }
}

private fun playedFraction(sample: PlaybackProgress, drag: Float?): Float {
    drag?.let { return it }
    if (sample.duration <= 0L) return 0f
    return (sample.position.toFloat() / sample.duration.toFloat()).coerceIn(0f, 1f)
}

@Composable
internal fun MorphingPlayerArtwork(
    track: HomeTrack,
    loader: ImageLoader,
    progress: () -> Float,
    collapsedTopPx: () -> Float
) {
    if (BuildConfig.PLAYER_TERMINAL_MODE) return
    val density = LocalDensity.current
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val artSize = (screenWidth - 36.dp) * 0.86f
    val artSizePx = with(density) { artSize.toPx().coerceAtLeast(1f) }
    val miniSizePx = with(density) { 42.dp.toPx() }
    val startXPx = with(density) { 12.dp.toPx() }
    val endXPx = with(density) { ((screenWidth - artSize) / 2).toPx() }
    val miniOffsetYPx = with(density) { 7.dp.toPx() }
    val endYPx = with(density) {
        WindowInsets.safeDrawing.getTop(density).toFloat() + (8.dp + 52.dp + 14.dp).toPx()
    }
    val context = LocalContext.current
    val targetPx = artSizePx.roundToInt().coerceAtLeast(1)
    val request = remember(context, track.artworkUrl, targetPx) {
        ImageRequest.Builder(context)
            .data(track.artworkUrl)
            .size(targetPx)
            .scale(Scale.FILL)
            .precision(Precision.EXACT)
            .decoderDispatcher(artworkDecodeDispatcher)
            .build()
    }
    Box(
        Modifier
            .size(artSize)
            .graphicsLayer {
                val p = progress().coerceIn(0f, 1f)
                val active = p > 0.001f && p < 0.999f
                alpha = if (active) 1f else 0f
                if (active) {
                    val startScale = (miniSizePx / artSizePx).coerceIn(0.05f, 1f)
                    val s = startScale + (1f - startScale) * p
                    val startY = collapsedTopPx() + miniOffsetYPx
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = s
                    scaleY = s
                    translationX = startXPx + (endXPx - startXPx) * p
                    translationY = startY + (endYPx - startY) * p
                    shape = RoundedCornerShape(lerpDp(4.dp, 18.dp, p))
                    clip = true
                }
            }
            .background(Color.Black)
    ) {
        AsyncImage(
            model = request,
            contentDescription = track.title,
            imageLoader = loader,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
    }
}

private fun formatPlaybackTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
