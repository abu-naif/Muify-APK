package com.example.muify

import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.animation.core.spring
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import kotlin.math.sin
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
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
import androidx.compose.ui.draw.clipToBounds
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
import com.example.muify.ui.theme.MuifyColors
import coil.size.Scale

private val playerBackground = MuifyColors.Background
private val playerText = MuifyColors.Foreground
private val playerMuted = MuifyColors.Muted
private val playerAccent = MuifyColors.Accent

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
    contentSlideOffsetPx: () -> Float = { 0f },
    jamActive: Boolean = false,
    onJam: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val track = state.track ?: return
    val context = LocalContext.current
    var dynamicBarColor by remember { mutableStateOf(MuifyColors.FlatHeavyFill) }
    LaunchedEffect(track.artworkUrl) {
        val extracted = extractDominantBackdropColor(context, loader, track.artworkUrl)
        dynamicBarColor = extracted ?: MuifyColors.FlatHeavyFill
    }
    val animatedBarColor by animateColorAsState(
        targetValue = dynamicBarColor,
        animationSpec = tween(durationMillis = 420),
        label = "miniPlayerDynamicBg"
    )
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
    val cardShape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
    ) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .border(
                width = 1.dp,
                color = if (transparentBackground()) Color.Transparent else Color.White.copy(alpha = 0.10f),
                shape = cardShape
            )
            .clickable(onClick = onOpen)
            .drawBehind {
                if (!transparentBackground()) {
                    drawRect(animatedBarColor)
                }
            }
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f).clipToBounds()) {
            Row(
                Modifier.fillMaxWidth()
                    .graphicsLayer {
                        val x = contentSlideOffsetPx()
                        translationX = x
                        alpha = (1f - (abs(x) / 320f)).coerceIn(0.15f, 1f)
                    }
                    .clickable(onClick = onOpen)
                    .semantics { contentDescription = "Open now playing" },
                verticalAlignment = Alignment.CenterVertically
            ) {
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
            }
            if (onJam != null) {
                IconButton(
                    onClick = onJam,
                    modifier = Modifier.size(42.dp)
                ) {
                    JamConnectIcon(
                        active = jamActive,
                        tint = if (jamActive) playerAccent else Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            IconButton(
                onClick = onFavourite,
                enabled = (track.id.isNotBlank() || track.videoId.orEmpty().length == 11) && !state.favouriteBusy,
                modifier = Modifier.size(42.dp)
            ) {
                Icon(
                    if (track.favourite) Icons.Filled.CheckCircle else Icons.Outlined.AddCircleOutline,
                    contentDescription = if (track.favourite) "Remove from liked songs" else "Add to liked songs",
                    tint = if (track.favourite) playerAccent else Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
            IconButton(
                onClick = onToggle,
                modifier = Modifier.size(42.dp)
            ) {
                Icon(
                    if (state.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = if (state.playing) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(31.dp)
                )
            }
        }
        Box(Modifier.graphicsLayer { alpha = if (hideProgressBar()) 0f else 1f }) {
            PlaybackSeekBar(progress, onSeek, hairline = true)
        }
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
    hideCoverArtwork: () -> Boolean = { false },
    lyrics: StateFlow<LyricsState>? = null,
    onRetryLyrics: () -> Unit = {},
    onOpenJam: (() -> Unit)? = null,
    jamActive: Boolean = false,
    jamLabel: String = "Start / Join Jam"
) {
    val track = state.track ?: return
    var panel by remember { mutableStateOf("up") }
    val pageScroll = rememberScrollState()
    val queueListState = rememberLazyListState()
    val lyricsListState = rememberLazyListState()
    val lyricsTrackKey = track.videoId ?: track.id.ifBlank { track.title }
    LaunchedEffect(lyricsTrackKey) { lyricsListState.scrollToItem(0) }
    val scope = rememberCoroutineScope()
    val expandState = remember { mutableFloatStateOf(0f) }
    val expand = expandState.floatValue
    var viewportHeight by remember { mutableIntStateOf(0) }
    val travelState = remember { mutableFloatStateOf(1f) }
    val snapJob = remember { mutableStateOf<Job?>(null) }
    val density = LocalDensity.current
    val decay = remember(density) { splineBasedDecay<Float>(density) }
    val animateUpNext: (Boolean, Float) -> Unit = { open, velocityY ->
        snapJob.value?.cancel()
        val start = expandState.floatValue
        val target = if (open) 1f else 0f
        val travel = travelState.floatValue.coerceAtLeast(1f)
        val initialVelocity = (-velocityY / travel).coerceIn(-12f, 12f)
        snapJob.value = scope.launch {
            animate(
                initialValue = start,
                targetValue = target,
                initialVelocity = initialVelocity,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 650f
                )
            ) { v, _ -> expandState.floatValue = v }
        }
    }
    val launchFling: (Float) -> Unit = { velocityY ->
        val open = velocityY < -280f || (velocityY <= 280f && expandState.floatValue > 0.28f)
        animateUpNext(open, velocityY)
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
    val peekPx = 0f
    var headerPx by remember { mutableIntStateOf(with(density) { 156.dp.roundToPx() }) }
    val bottomGapPx = with(density) { 8.dp.toPx() }
    val maxSheetPx = (viewportHeight - headerPx - bottomGapPx).coerceAtLeast(1f)
    val travelPx = (maxSheetPx - peekPx).coerceAtLeast(1f)
    travelState.floatValue = travelPx
    val shownPx = peekPx + travelPx * expand
    val sheetShiftPx = (maxSheetPx - shownPx).coerceAtLeast(0f)
    val maxSheetDp = with(density) { maxSheetPx.toDp() }
    val headerAlpha = ((expand - 0.4f) / 0.6f).coerceIn(0f, 1f)
    val playerAlpha = (1f - ((expand - 0.15f) / 0.85f)).coerceIn(0f, 1f)
    val listConnection = remember(queueListState, lyricsListState) {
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
                val listHeld = (if (panelState.value == "lyrics") lyricsListState else queueListState)
                    .let { it.firstVisibleItemIndex > 0 || it.firstVisibleItemScrollOffset > 0 }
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
                val listHeld = (if (panelState.value == "lyrics") lyricsListState else queueListState)
                    .let { it.firstVisibleItemIndex > 0 || it.firstVisibleItemScrollOffset > 0 }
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
        val backdropContext = LocalContext.current
        var dynamicTopColor by remember { mutableStateOf(MuifyColors.ExpandedPlayerTop) }
        var dynamicAccentColor by remember { mutableStateOf(playerAccent) }
        LaunchedEffect(track.artworkUrl) {
            val extracted = extractArtworkPalette(backdropContext, loader, track.artworkUrl)
            dynamicTopColor = extracted?.backdrop ?: MuifyColors.ExpandedPlayerTop
            dynamicAccentColor = extracted?.accent ?: playerAccent
        }
        val animatedTopColor by animateColorAsState(
            targetValue = dynamicTopColor,
            animationSpec = tween(durationMillis = 420),
            label = "playerDynamicTopBg"
        )
        val animatedAccentColor by animateColorAsState(
            targetValue = dynamicAccentColor,
            animationSpec = tween(durationMillis = 420),
            label = "playerDynamicAccent"
        )
        val fadeSeamColor = lerpColor(animatedTopColor, playerBackground, 0.45f)
        val iconCircleColor = lerpColor(animatedTopColor, Color.Black, 0.18f).copy(alpha = 0.80f)
        val playerBackdrop = rememberLayerBackdrop()
        CompositionLocalProvider(LocalMuifyBackdrop provides playerBackdrop) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val p = expandProgress().coerceIn(0f, 1f)
                    if (p <= 0.001f) {
                        translationY = 10000f
                        alpha = 0f
                    } else {
                        translationY = 0f
                        alpha = 1f
                    }
                }
                .then(sheetDrag)
                .layerBackdrop(playerBackdrop)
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
                    val topBg = animatedTopColor
                    val midBg = lerpColor(animatedTopColor, fadeSeamColor, p)
                    val bottomBg = lerpColor(animatedTopColor, playerBackground, p)
                    drawRect(
                        Brush.verticalGradient(
                            0.00f to topBg,
                            0.60f to midBg,
                            1.00f to bottomBg
                        )
                    )
                }
                .onSizeChanged { viewportHeight = it.height }
                .nestedScroll(swipeToDismiss)
        ) {
            var menuOpen by remember { mutableStateOf(false) }
            val sourceName = state.playlistName ?: track.album.ifBlank { "Your queue" }
            val saveLabel = when {
                state.savingId == track.id -> "Saving"
                track.id in state.savedIds -> "Saved on this device"
                else -> "Save on this device"
            }
            val config = LocalConfiguration.current
            val screenWidth = config.screenWidthDp.dp
            val screenHeight = config.screenHeightDp.dp
            val heroHeight = (screenHeight * 0.65f).coerceIn(400.dp, 620.dp)
            val beforeTransport = 24.dp
            val sourceLabel = when {
                state.playlistName != null -> "PLAYING FROM PLAYLIST"
                track.album.isNotBlank() -> "PLAYING FROM ALBUM"
                else -> "PLAYING FROM"
            }
            Column(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        val p = expandProgress().coerceIn(0f, 1f)
                        val contentAlpha = ((p - 0.22f) / 0.58f).coerceIn(0f, 1f)
                        alpha = playerAlpha * contentAlpha
                    }
                    .nestedScroll(pageConnection)
                    .verticalScroll(pageScroll)
                    .navigationBarsPadding()
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(heroHeight)
                ) {
                    if (BuildConfig.PLAYER_TERMINAL_MODE) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .padding(top = 66.dp, start = 18.dp, end = 18.dp, bottom = 84.dp)
                        ) {
                            PlaybackTerminalView(
                                Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(18.dp))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                            )
                        }
                    } else {
                        val artworkContext = LocalContext.current
                        val artworkWidthPx = with(LocalDensity.current) { screenWidth.roundToPx().coerceAtLeast(1) }
                        val artworkHeightPx = with(LocalDensity.current) { heroHeight.roundToPx().coerceAtLeast(1) }
                        val cover = remember(artworkContext, track.artworkUrl, artworkWidthPx, artworkHeightPx) {
                            ImageRequest.Builder(artworkContext)
                                .data(track.artworkUrl)
                                .size(artworkWidthPx, artworkHeightPx)
                                .scale(Scale.FILL)
                                .precision(Precision.INEXACT)
                                .decoderDispatcher(artworkDecodeDispatcher)
                                .build()
                        }
                        AsyncImage(
                            cover,
                            contentDescription = track.title,
                            imageLoader = loader,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = if (hideCoverArtwork()) 0f else 1f }
                                .background(Color.Black),
                            contentScale = ContentScale.Crop
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            AsyncImage(
                                cover,
                                contentDescription = null,
                                imageLoader = loader,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        alpha = if (hideCoverArtwork()) 0f else 1f
                                        compositingStrategy = CompositingStrategy.Offscreen
                                    }
                                    .blur(22.dp, BlurredEdgeTreatment.Unbounded)
                                    .drawWithContent {
                                        drawContent()
                                        drawRect(
                                            brush = Brush.verticalGradient(
                                                0.00f to Color.Transparent,
                                                0.52f to Color.Transparent,
                                                0.78f to Color.Black,
                                                1.00f to Color.Black
                                            ),
                                            blendMode = BlendMode.DstIn
                                        )
                                    },
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                    // Top legibility scrim behind status bar & header controls
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.22f)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    0.00f to Color.Black.copy(alpha = 0.55f),
                                    1.00f to Color.Transparent
                                )
                            )
                    )
                    // Bottom multi-stop scrim fading seamlessly into player background
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.54f to Color.Transparent,
                                    0.74f to fadeSeamColor.copy(alpha = 0.52f),
                                    0.90f to fadeSeamColor.copy(alpha = 0.90f),
                                    1.00f to fadeSeamColor
                                )
                            )
                    )
                    // Floating header over artwork
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 8.dp)
                            .height(48.dp)
                    ) {
                        Box(
                            Modifier
                                .align(Alignment.CenterStart)
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(iconCircleColor)
                                .clickable(onClick = dismissSmoothly),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.KeyboardArrowDown,
                                contentDescription = "Close player",
                                tint = playerText,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(
                            Modifier.align(Alignment.Center).padding(horizontal = 56.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                sourceLabel,
                                color = playerMuted,
                                fontSize = 11.sp,
                                letterSpacing = 1.2.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(Modifier.height(2.dp))
                            MarqueeText(sourceName, color = playerText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            Modifier.align(Alignment.CenterEnd),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (onOpenJam != null) {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(if (jamActive) playerAccent.copy(alpha = 0.24f) else iconCircleColor)
                                        .clickable { onOpenJam() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    JamConnectIcon(
                                        active = jamActive,
                                        tint = if (jamActive) playerAccent else playerText,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                            Box {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(iconCircleColor)
                                        .clickable { menuOpen = true },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Outlined.MoreVert,
                                        contentDescription = "More",
                                        tint = playerText,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuOpen,
                                    onDismissRequest = { menuOpen = false },
                                    containerColor = lerpColor(animatedTopColor, playerBackground, 0.35f)
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(saveLabel, color = playerText) },
                                        onClick = { menuOpen = false; onSave() },
                                        enabled = state.savingId != track.id
                                    )
                                    if (onOpenJam != null) {
                                        DropdownMenuItem(
                                            text = { Text(jamLabel, color = playerText) },
                                            onClick = { menuOpen = false; onOpenJam() }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // Track info sitting directly inside the blurred/faded lower zone
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 18.dp)
                            .padding(bottom = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            MarqueeText(track.title, color = playerText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            MarqueeText(track.artist, color = playerMuted, fontSize = 14.sp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(iconCircleColor)
                                .clickable(enabled = !state.favouriteBusy, onClick = onFavourite),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (track.favourite) Icons.Filled.CheckCircle else Icons.Outlined.AddCircleOutline,
                                contentDescription = if (track.favourite) "Remove from liked songs" else "Add to liked songs",
                                tint = if (track.favourite) animatedAccentColor else playerText,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .padding(top = 12.dp, bottom = 14.dp)
                ) {
                    WaveformSeekBar(
                        trackKey = track.id.ifBlank { track.title },
                        progress = progress,
                        onSeek = onSeek,
                        accentColor = animatedAccentColor
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = beforeTransport),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayerIconButton(
                            Icons.Outlined.Shuffle,
                            if (state.shuffle) "Shuffle on" else "Shuffle off",
                            onShuffle,
                            active = state.shuffle,
                            activeTint = animatedAccentColor
                        )
                        PlayerCircleTransportButton(Icons.Filled.SkipPrevious, "Previous song", onPrevious, containerColor = iconCircleColor)
                        PlayPauseButton(state, 68, onToggle, glow = false, accentColor = animatedAccentColor)
                        PlayerCircleTransportButton(Icons.Filled.SkipNext, "Next song", onNext, containerColor = iconCircleColor)
                        PlayerIconButton(
                            if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat,
                            when (state.repeat) {
                                Player.REPEAT_MODE_ONE -> "Repeat one"
                                Player.REPEAT_MODE_ALL -> "Repeat all"
                                else -> "Repeat off"
                            },
                            onRepeat,
                            active = state.repeat != Player.REPEAT_MODE_OFF,
                            activeTint = animatedAccentColor
                        )
                    }
                    val status = state.error ?: state.message
                    if (status != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(status, color = animatedAccentColor, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(18.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { animateUpNext(true, 0f) }
                            .padding(top = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier
                                .width(40.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.36f))
                        )
                        Spacer(Modifier.height(4.dp))
                        // Shortcuts into the pull-up sheet: open it straight on Up Next or Lyrics.
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("up" to "UP NEXT", "lyrics" to "LYRICS").forEach { (key, label) ->
                                Text(
                                    label,
                                    color = playerMuted,
                                    fontSize = 12.sp,
                                    letterSpacing = 1.2.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            panel = key
                                            animateUpNext(true, 0f)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(0f)
                    .fillMaxWidth()
                    .height(maxSheetDp)
                    .graphicsLayer {
                        val p = expandProgress().coerceIn(0f, 1f)
                        val contentAlpha = ((p - 0.22f) / 0.58f).coerceIn(0f, 1f)
                        if (expand <= 0.001f) {
                            translationY = maxSheetPx + 100f
                            alpha = 0f
                        } else {
                            translationY = sheetShiftPx
                            alpha = (expand / 0.12f).coerceIn(0f, 1f) * contentAlpha
                        }
                    }
            ) {
                // Slide the sheet with a translation. Changing its height while the
                // finger is down makes the list jump back and forth.
                PlayerBottomCard(
                    panel, { panel = it }, state, track, loader, queueListState, onQueueItem,
                    lyrics = lyrics,
                    progress = progress,
                    onSeek = onSeek,
                    lyricsListState = lyricsListState,
                    onRetryLyrics = onRetryLyrics,
                    accentColor = animatedAccentColor,
                    backdropColor = animatedTopColor,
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
                        if (measured.height > 0 && expand <= 0.001f) headerPx = measured.height
                    }
                    .statusBarsPadding()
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
    lyrics: StateFlow<LyricsState>?,
    progress: StateFlow<PlaybackProgress>,
    onSeek: (Long) -> Unit,
    lyricsListState: LazyListState,
    onRetryLyrics: () -> Unit,
    accentColor: Color,
    backdropColor: Color = MuifyColors.UpNextSurface,
    grabModifier: Modifier = Modifier,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0.00f to lerpColor(backdropColor, playerBackground, 0.22f),
                    0.55f to lerpColor(backdropColor, playerBackground, 0.72f),
                    1.00f to playerBackground
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Column(grabModifier.fillMaxWidth()) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).width(40.dp).height(4.dp)
                    .clip(CircleShape).background(Color.White.copy(alpha = 0.36f))
            )
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    listOf("up" to "Up Next", "lyrics" to "Lyrics").forEach { (key, label) ->
                        Text(
                            label,
                            color = if (panel == key) playerText else playerMuted.copy(alpha = 0.7f),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onPanel(key) }
                        )
                    }
                }
                Icon(
                    if (panel == "lyrics") Icons.Outlined.Lyrics else Icons.AutoMirrored.Outlined.PlaylistAdd,
                    contentDescription = null,
                    tint = playerText,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (panel == "lyrics") {
                LyricsPanel(lyrics, progress, onSeek, lyricsListState, onRetryLyrics, accentColor)
            } else if (state.upNextIndices.isEmpty()) {
                Text("Nothing is queued next.", color = playerMuted, fontSize = 14.sp)
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = queueListState,
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(state.upNextIndices, key = { it }) { index ->
                        val queued = state.queue.getOrNull(index) ?: return@items
                        Row(
                            Modifier.fillMaxWidth().clickable { onQueueItem(index) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                queued.artworkUrl, contentDescription = null, imageLoader = loader,
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    queued.title, color = playerText, fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    queued.artist + if (queued.duration > 0L) " • " + formatPlaybackTime(queued.duration) else "",
                                    color = playerMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Icon(
                                Icons.Outlined.DragHandle,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.70f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsPanel(
    lyricsFlow: StateFlow<LyricsState>?,
    progress: StateFlow<PlaybackProgress>,
    onSeek: (Long) -> Unit,
    listState: LazyListState,
    onRetry: () -> Unit,
    accentColor: Color
) {
    val state = lyricsFlow?.collectAsStateWithLifecycle()?.value ?: LyricsState.Idle
    when (state) {
        LyricsState.Loading -> Text("Finding lyrics…", color = playerMuted, fontSize = 15.sp)
        LyricsState.Idle, LyricsState.Missing ->
            Text("Lyrics are currently unavailable.", color = playerMuted, fontSize = 15.sp)
        is LyricsState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(state.message, color = playerMuted, fontSize = 15.sp)
            Text(
                "Try again",
                color = accentColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onRetry).padding(vertical = 6.dp)
            )
        }
        is LyricsState.Found -> {
            val found = state.lyrics
            when {
                found.instrumental -> Text("♪ Instrumental ♪", color = playerMuted, fontSize = 17.sp)
                found.isSynced -> SyncedLyrics(found, progress, onSeek, listState, accentColor)
                else -> PlainLyrics(found, listState)
            }
        }
    }
}

@Composable
private fun SyncedLyrics(
    lyrics: Lyrics,
    progress: StateFlow<PlaybackProgress>,
    onSeek: (Long) -> Unit,
    listState: LazyListState,
    accentColor: Color
) {
    val lines = remember(lyrics.synced) { compactLyricLines(lyrics.synced) }
    val sample = progress.collectAsStateWithLifecycle()
    // Recompose rows only when the sung line changes, not on every 250 ms progress tick.
    // A small lead keeps the highlight in step with the voice rather than trailing it.
    val active by remember(lines) { derivedStateOf { activeLyricIndex(lines, sample.value.position + 250) } }
    var userScrolledAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) userScrolledAt = android.os.SystemClock.uptimeMillis()
        }
    }
    LaunchedEffect(active) {
        // Follow the song, but leave the list alone for a few seconds after the user scrolls it.
        if (active < 0 || android.os.SystemClock.uptimeMillis() - userScrolledAt < 4_000) return@LaunchedEffect
        listState.animateScrollToItem((active - 2).coerceAtLeast(0))
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = 120.dp)
    ) {
        itemsIndexed(lines, key = { index, line -> "$index:${line.timeMs}" }) { index, line ->
            val color = when {
                index == active -> playerText
                index < active -> playerMuted.copy(alpha = 0.45f)
                else -> playerMuted.copy(alpha = 0.75f)
            }
            Text(
                line.text.ifBlank { "♪" },
                color = color,
                fontSize = 22.sp,
                lineHeight = 29.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSeek(line.timeMs) }
                    .padding(vertical = 8.dp)
            )
        }
        item(key = "source") { LyricsSource(lyrics.source, accentColor) }
    }
}

@Composable
private fun PlainLyrics(lyrics: Lyrics, listState: LazyListState) {
    val lines = remember(lyrics.plain) { lyrics.plain.lines() }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = 120.dp)
    ) {
        itemsIndexed(lines, key = { index, _ -> index }) { _, line ->
            Text(
                line,
                color = playerText.copy(alpha = 0.92f),
                fontSize = 18.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
            )
        }
        item(key = "source") { LyricsSource(lyrics.source, playerMuted) }
    }
}

@Composable
private fun LyricsSource(source: String, tint: Color) {
    if (source.isBlank()) return
    Text(
        "Lyrics from $source",
        color = tint.copy(alpha = 0.8f),
        fontSize = 12.sp,
        modifier = Modifier.padding(top = 20.dp)
    )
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
    light: Boolean = false,
    accentColor: Color = playerAccent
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
    if (size >= 68) {
        val press = remember { MutableInteractionSource() }
        val pressed by press.collectIsPressedAsState()
        val scale = if (pressed) 0.95f else 1f
        Box(
            Modifier.size(size.dp).graphicsLayer {
                scaleX = scale
                scaleY = scale
            }.clip(CircleShape)
                .background(accentColor)
                .clickable(interactionSource = press, indication = null, onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (state.playing) "Pause" else "Play",
                tint = Color.Black,
                modifier = Modifier.size(32.dp)
            )
        }
        return
    }
    Box(contentAlignment = Alignment.Center) {
        if (glow && !flat) {
            Box(Modifier.size((size + 16).dp).clip(CircleShape).background(accentColor.copy(alpha = 0.28f)))
        }
        FilledIconButton(
            onClick = onToggle,
            modifier = Modifier.size(size.dp).then(
                if (flat) Modifier else Modifier.border(1.5.dp, Color.White.copy(alpha = 0.28f), CircleShape)
            ),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = accentColor, contentColor = Color.Black)) {
            Icon(if (state.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                contentDescription = if (state.playing) "Pause" else "Play", modifier = Modifier.size((size * 0.48f).dp))
        }
    }
}

@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    active: Boolean = false,
    activeTint: Color = playerAccent,
    modifier: Modifier = Modifier
) {
    IconButton(onClick, modifier.size(44.dp)) {
        Icon(icon, label, tint = if (active) activeTint else playerText, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun PlayerCircleTransportButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    containerColor: Color = MuifyColors.TransportCircle
) {
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = playerText, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun WaveformSeekBar(
    trackKey: String,
    progress: StateFlow<PlaybackProgress>,
    onSeek: (Long) -> Unit,
    accentColor: Color = playerAccent
) {
    val sample = progress.collectAsStateWithLifecycle()
    val dragFraction = remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val bars = remember(trackKey) {
        val count = 44
        val seed = trackKey.hashCode()
        FloatArray(count) { i ->
            val t = i.toFloat() / (count - 1).coerceAtLeast(1)
            val envelope = 0.42f + 0.58f * sin(t * Math.PI).toFloat()
            val wave1 = abs(sin(i * 0.62 + (seed and 0xFF) * 0.07)).toFloat()
            val wave2 = abs(sin(i * 1.45 + ((seed ushr 8) and 0xFF) * 0.11)).toFloat()
            val mix = (0.18f + 0.52f * wave1 + 0.30f * wave2) * envelope
            mix.coerceIn(0.16f, 1f)
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics {
                    contentDescription = "Seek song"
                    setProgress { value ->
                        seek(value.toLong().coerceAtLeast(0L))
                        true
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val fraction = (offset.x / width).coerceIn(0f, 1f)
                        val duration = sample.value.duration
                        if (duration > 0L) seek((fraction * duration).toLong())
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
                val duration = current.duration.coerceAtLeast(1L).toFloat()
                val buffered = if (current.duration <= 0L) played
                else (current.buffered / duration).coerceIn(played, 1f)
                val count = bars.size
                val stroke = 3.2.dp.toPx()
                val inset = stroke / 2f
                val step = ((size.width - inset * 2f) / (count - 1).coerceAtLeast(1)).coerceAtLeast(1f)
                val centerY = size.height / 2f
                val maxHalf = (size.height - stroke) / 2f
                for (i in 0 until count) {
                    val x = inset + i * step
                    val barFrac = i.toFloat() / (count - 1).coerceAtLeast(1)
                    val half = (bars[i] * maxHalf).coerceAtLeast(stroke * 0.7f)
                    val color = when {
                        barFrac <= played -> accentColor
                        barFrac <= buffered -> Color.White.copy(alpha = 0.22f)
                        else -> Color.White.copy(alpha = 0.13f)
                    }
                    drawLine(
                        color = color,
                        start = Offset(x, centerY - half),
                        end = Offset(x, centerY + half),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val clock = sample.value
        val dragged = dragFraction.value
        val shown = if (dragged != null && clock.duration > 0L) (dragged * clock.duration).toLong() else clock.position
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatPlaybackTime(shown), color = playerMuted, fontSize = 12.sp)
            Text(formatPlaybackTime(clock.duration), color = playerMuted, fontSize = 12.sp)
        }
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
            Modifier.fillMaxWidth().height(if (hairline && !besideTimes) 3.5.dp else 24.dp)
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
                val stroke = if (hairline) 3.dp.toPx() else 4.5.dp.toPx()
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
    val config = LocalConfiguration.current
    val screenWidth = config.screenWidthDp.dp
    val screenHeight = config.screenHeightDp.dp
    val heroHeight = (screenHeight * 0.65f).coerceIn(400.dp, 620.dp)
    val targetWidthPx = with(density) { screenWidth.toPx().coerceAtLeast(1f) }
    val targetHeightPx = with(density) { heroHeight.toPx().coerceAtLeast(1f) }
    val miniSizePx = with(density) { 42.dp.toPx() }
    val startXPx = with(density) { 12.dp.toPx() }
    val miniOffsetYPx = with(density) { 7.dp.toPx() }
    val context = LocalContext.current
    val request = remember(context, track.artworkUrl, targetWidthPx.roundToInt(), targetHeightPx.roundToInt()) {
        ImageRequest.Builder(context)
            .data(track.artworkUrl)
            .size(targetWidthPx.roundToInt().coerceAtLeast(1), targetHeightPx.roundToInt().coerceAtLeast(1))
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .decoderDispatcher(artworkDecodeDispatcher)
            .build()
    }
    Box(
        Modifier
            .width(screenWidth)
            .height(heroHeight)
            .graphicsLayer {
                val p = progress().coerceIn(0f, 1f)
                val active = p > 0.001f && p < 0.999f
                if (!active) {
                    alpha = 0f
                    translationY = 10000f
                } else {
                    alpha = 1f
                    val startScaleX = (miniSizePx / targetWidthPx).coerceIn(0.05f, 1f)
                    val startScaleY = (miniSizePx / targetHeightPx).coerceIn(0.05f, 1f)
                    val startY = collapsedTopPx() + miniOffsetYPx
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = startScaleX + (1f - startScaleX) * p
                    scaleY = startScaleY + (1f - startScaleY) * p
                    translationX = startXPx * (1f - p)
                    translationY = startY * (1f - p)
                    shape = RoundedCornerShape(lerpDp(4.dp, 0.dp, p))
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

private data class ArtworkPalette(val backdrop: Color, val accent: Color)

private val artworkPaletteCache = ConcurrentHashMap<String, ArtworkPalette>()

private suspend fun extractDominantBackdropColor(
    context: android.content.Context,
    loader: ImageLoader,
    artworkUrl: String?
): Color? = extractArtworkPalette(context, loader, artworkUrl)?.backdrop

private suspend fun extractArtworkPalette(
    context: android.content.Context,
    loader: ImageLoader,
    artworkUrl: String?
): ArtworkPalette? {
    val url = artworkUrl?.takeIf { it.isNotBlank() } ?: return null
    artworkPaletteCache[url]?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(32)
                .scale(Scale.FILL)
                .precision(Precision.INEXACT)
                .allowHardware(false)
                .build()
            val drawable = loader.execute(request).drawable as? BitmapDrawable ?: return@runCatching null
            val bitmap = drawable.bitmap ?: return@runCatching null
            val w = bitmap.width
            val h = bitmap.height
            if (w <= 0 || h <= 0) return@runCatching null
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            val hsv = FloatArray(3)
            val hueBuckets = FloatArray(36)
            val satSums = FloatArray(36)
            val valSums = FloatArray(36)
            val weightSums = FloatArray(36)
            var fallbackR = 0L
            var fallbackG = 0L
            var fallbackB = 0L
            var fallbackCount = 0
            for (px in pixels) {
                val a = (px ushr 24) and 0xFF
                if (a < 180) continue
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                android.graphics.Color.RGBToHSV(r, g, b, hsv)
                val sat = hsv[1]
                val v = hsv[2]
                if (v in 0.10f..0.95f) {
                    fallbackR += r
                    fallbackG += g
                    fallbackB += b
                    fallbackCount++
                }
                if (sat >= 0.16f && v in 0.15f..0.92f) {
                    val bucket = ((hsv[0] / 10f).toInt()).coerceIn(0, 35)
                    val weight = sat * sat * (0.4f + 0.6f * v)
                    hueBuckets[bucket] += weight
                    satSums[bucket] += sat * weight
                    valSums[bucket] += v * weight
                    weightSums[bucket] += weight
                }
            }
            var bestBucket = -1
            var bestWeight = 0f
            for (i in 0 until 36) {
                if (hueBuckets[i] > bestWeight) {
                    bestWeight = hueBuckets[i]
                    bestBucket = i
                }
            }
            val palette = if (bestBucket >= 0 && weightSums[bestBucket] > 0f) {
                val hue = bestBucket * 10f + 5f
                val rawSat = satSums[bestBucket] / weightSums[bestBucket]
                val rawVal = valSums[bestBucket] / weightSums[bestBucket]
                val backdrop = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, rawSat.coerceIn(0.28f, 0.72f), rawVal.coerceIn(0.22f, 0.34f))))
                val accent = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, rawSat.coerceIn(0.45f, 0.85f), 0.94f)))
                ArtworkPalette(backdrop, accent)
            } else if (fallbackCount > 0) {
                android.graphics.Color.RGBToHSV(
                    (fallbackR / fallbackCount).toInt(),
                    (fallbackG / fallbackCount).toInt(),
                    (fallbackB / fallbackCount).toInt(),
                    hsv
                )
                val backdrop = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], hsv[1].coerceAtMost(0.22f), hsv[2].coerceIn(0.18f, 0.28f))))
                val accent = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], hsv[1].coerceAtMost(0.14f), 0.92f)))
                ArtworkPalette(backdrop, accent)
            } else {
                null
            }
            if (palette != null) {
                if (artworkPaletteCache.size > 120) artworkPaletteCache.clear()
                artworkPaletteCache[url] = palette
            }
            palette
        }.getOrNull()
    }
}

private fun formatPlaybackTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/** Spotify-style Connect / Jam speaker + device icon drawn cleanly at any size. */
@Composable
fun JamConnectIcon(
    active: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = (w * 0.085f).coerceAtLeast(1.6f)
        // Left desktop/screen outline (open on right side behind speaker)
        val screenPath = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.56f, h * 0.24f)
            lineTo(w * 0.14f, h * 0.24f)
            lineTo(w * 0.14f, h * 0.70f)
            lineTo(w * 0.44f, h * 0.70f)
        }
        drawPath(
            screenPath,
            color = tint,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round
            )
        )
        // Base stand line
        drawLine(
            color = tint,
            start = androidx.compose.ui.geometry.Offset(w * 0.08f, h * 0.82f),
            end = androidx.compose.ui.geometry.Offset(w * 0.44f, h * 0.82f),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        // Right rounded speaker housing
        drawRoundRect(
            color = tint,
            topLeft = androidx.compose.ui.geometry.Offset(w * 0.52f, h * 0.18f),
            size = androidx.compose.ui.geometry.Size(w * 0.38f, h * 0.68f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.08f, w * 0.08f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
        )
        // Tweeter dot
        drawCircle(
            color = tint,
            radius = w * 0.04f,
            center = androidx.compose.ui.geometry.Offset(w * 0.71f, h * 0.36f)
        )
        // Woofer ring
        drawCircle(
            color = tint,
            radius = w * 0.095f,
            center = androidx.compose.ui.geometry.Offset(w * 0.71f, h * 0.62f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke * 0.9f)
        )
        // Live pulsing indicator dot when Jam is active
        if (active) {
            drawCircle(
                color = MuifyColors.Accent,
                radius = w * 0.085f,
                center = androidx.compose.ui.geometry.Offset(w * 0.88f, h * 0.14f)
            )
        }
    }
}
