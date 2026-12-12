package com.example.muify

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.ArrowCircleDown
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import kotlinx.coroutines.withContext
import com.example.muify.ui.theme.MuifyColors
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.ImageLoader
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi

// Shared across requests; do not allocate a dispatcher per image.
// Limit CPU-heavy decoding, not network fetching or memory-cache hits.
@OptIn(ExperimentalCoroutinesApi::class)
internal val artworkDecodeDispatcher = Dispatchers.IO.limitedParallelism(2)

private val paper = MuifyColors.Foreground
private val mist = MuifyColors.Muted
private val pink = MuifyColors.Accent
private val card = MuifyColors.Surface
private val raised = MuifyColors.Placeholder

private val homeGenres = listOf(
    "Pop" to R.drawable.genre_pop,
    "Hip-Hop" to R.drawable.genre_hiphop,
    "Rock" to R.drawable.genre_rock,
    "R&B" to R.drawable.genre_rnb,
    "EDM" to R.drawable.genre_edm,
    "Indie" to R.drawable.genre_indie
)

private val extraGenres = listOf(
    "Jazz" to R.drawable.genre_jazz,
    "Lo-fi" to R.drawable.genre_lofi,
    "Soul" to R.drawable.genre_soul,
    "Classical" to R.drawable.genre_classical,
    "Country" to R.drawable.genre_country,
    "Metal" to R.drawable.genre_metal,
    "Folk" to R.drawable.genre_folk,
    "Latin" to R.drawable.genre_latin,
    "K-Pop" to R.drawable.genre_kpop,
    "Afrobeats" to R.drawable.genre_afrobeats,
    "Ambient" to R.drawable.genre_ambient,
    "Blues" to R.drawable.genre_blues,
    "Reggae" to R.drawable.genre_reggae,
    "Punk" to R.drawable.genre_punk,
    "Disco" to R.drawable.genre_disco,
    "Gospel" to R.drawable.genre_gospel,
    "Piano" to R.drawable.genre_piano,
    "Focus" to R.drawable.genre_focus
)

private val allGenres = homeGenres + extraGenres

@Composable
fun rememberHomeListState(): LazyListState =
    rememberLazyListState()

@Composable
fun ConnectedHomeScreen(
    modifier: Modifier = Modifier,
    model: HomeViewModel = viewModel(),
    loader: ImageLoader,
    onPlay: (List<HomeTrack>, Int) -> Unit,
    listState: LazyListState = rememberHomeListState(),
    onSearch: () -> Unit = {},
    onProfile: () -> Unit = {},
    premium: Boolean = true,
    profileInitial: String? = null,
    onOpenLibrary: (String) -> Unit = {},
    onHome: () -> Unit = {},
    onHistory: () -> Unit = {},
    onBrowse: (String) -> Unit = {},
    onOpenRecent: () -> Unit = {},
    onOpenGenres: () -> Unit = {},
    onOpenAlbum: (String, List<HomeTrack>) -> Unit = { _, tracks -> onPlay(tracks, 0) },
    standalone: Boolean = false,
    onConnectServer: () -> Unit = {},
    playingTrack: HomeTrack? = null,
    isPlaying: Boolean = false,
    onTogglePlay: () -> Unit = {}
) {
    val state by model.state.collectAsStateWithLifecycle()
    HomeContent(
        state, loader, onPlay, model::signIn, model::refresh, model::toggleFavourite,
        modifier, listState, onSearch, onProfile, premium, profileInitial, onOpenLibrary, onHome,
        onHistory, onBrowse, onOpenRecent, onOpenGenres, onOpenAlbum, standalone, onConnectServer,
        model::toggleFavouriteTrack, playingTrack, isPlaying, onTogglePlay
    )
}

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun HomeContent(
    state: HomeState,
    loader: ImageLoader,
    onPlay: (List<HomeTrack>, Int) -> Unit,
    onSignIn: (String, String, String) -> Unit,
    onRefresh: () -> Unit,
    onFavourite: (String) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberHomeListState(),
    onSearch: () -> Unit = {},
    onProfile: () -> Unit = {},
    premium: Boolean = true,
    profileInitial: String? = null,
    onOpenLibrary: (String) -> Unit = {},
    onHome: () -> Unit = {},
    onHistory: () -> Unit = {},
    onBrowse: (String) -> Unit = {},
    onOpenRecent: () -> Unit = {},
    onOpenGenres: () -> Unit = {},
    onOpenAlbum: (String, List<HomeTrack>) -> Unit = { _, tracks -> onPlay(tracks, 0) },
    standalone: Boolean = false,
    onConnectServer: () -> Unit = {},
    onFavouriteTrack: ((HomeTrack) -> Unit)? = null,
    playingTrack: HomeTrack? = null,
    isPlaying: Boolean = false,
    onTogglePlay: () -> Unit = {}
) {
    val data = state.data
    val currentOnPlay by rememberUpdatedState(onPlay)
    val currentOnFavourite by rememberUpdatedState(onFavourite)
    val currentOnFavouriteTrack by rememberUpdatedState(onFavouriteTrack)
    val recent = state.played.take(24)
    val recommended = state.recommended
    val currentRecent by rememberUpdatedState(recent)
    val currentRecommended by rememberUpdatedState(recommended)
    val rowIndication = LocalIndication.current
    val artworkContext = LocalContext.current
    val thumbPx = with(LocalDensity.current) { 48.dp.roundToPx() }
    val heroPx = with(LocalDensity.current) { 420.dp.roundToPx() }
    val recentPx = with(LocalDensity.current) { 56.dp.roundToPx() }
    val albumPx = with(LocalDensity.current) { 140.dp.roundToPx() }
    val heroTracks = data?.hero?.tracks.orEmpty().take(8)
    val albums = remember(data?.tracks, recent) {
        val libraryTracks = data?.tracks.orEmpty()
        val heardTracks = recent.filter { it.album.isNotBlank() }
        val seedTracks = heardTracks.ifEmpty { libraryTracks.filter { it.album.isNotBlank() } }
        val orderedAlbumNames = seedTracks
            .map { it.album.trim() }
            .distinctBy { it.lowercase() }
        val poolByAlbum = (recent + libraryTracks)
            .filter { it.album.isNotBlank() }
            .distinctBy { it.id.ifBlank { it.videoId ?: "${it.title}:${it.artist}" } }
            .groupBy { it.album.trim().lowercase() }
        orderedAlbumNames.mapNotNull { displayName ->
            val tracks = poolByAlbum[displayName.lowercase()].orEmpty()
            if (tracks.isEmpty()) return@mapNotNull null
            if (tracks.size == 1 && tracks.first().title.trim().equals(displayName, ignoreCase = true)) {
                return@mapNotNull null
            }
            displayName to tracks
        }.take(12)
    }
    LazyColumn(
        modifier,
        state = listState,
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp + LocalShellClearance.current),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "header", contentType = "header") {
            val initial = profileInitial?.takeIf { it.isNotBlank() }
                ?: data?.name?.trim()?.take(1)?.uppercase().orEmpty().ifEmpty { "M" }
            Box(Modifier.padding(horizontal = 16.dp)) {
                Header(initial, onSearch, onProfile, premium, onHome, showSearchIcon = false)
            }
        }
        if (state.error != null && !state.needsSignIn) {
            item(key = "connection", contentType = "connection") {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    HomePanel("Connection") {
                        Text(state.error.orEmpty(), color = pink)
                        TextButton(onClick = onRefresh, enabled = !state.loading) { Text("Retry", color = pink) }
                    }
                }
            }
        }
        val spotlight = recommended.take(8)
        if (spotlight.isNotEmpty()) {
            item(key = "hero", contentType = "hero") {
                HomeHeroCarousel(
                    tracks = spotlight,
                    loader = loader,
                    context = artworkContext,
                    sizePx = heroPx,
                    favouriteEnabled = !state.loading,
                    playingTrack = playingTrack,
                    isPlaying = isPlaying,
                    onTogglePlay = onTogglePlay,
                    onPlay = { index ->
                        val track = spotlight[index]
                        val playIndex = currentRecommended.indexOfFirst {
                            it.id == track.id && it.videoId == track.videoId
                        }.coerceAtLeast(0)
                        currentOnPlay(currentRecommended, playIndex)
                    },
                    onFavourite = { track ->
                        val handler = currentOnFavouriteTrack
                        if (handler != null) handler(track)
                        else if (track.id.isNotBlank()) currentOnFavourite(track.id)
                    }
                )
            }
        }
        if (standalone) {
            item(key = "standalone", contentType = "standalone") {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    StandaloneHomePanel(onSearch = onSearch, onConnect = onConnectServer)
                }
            }
        }
        if (albums.isNotEmpty()) {
            item(key = "albums", contentType = "albums") {
                HomeAlbums(
                    albums = albums,
                    loader = loader,
                    context = artworkContext,
                    sizePx = albumPx,
                    onSeeAll = { onOpenLibrary("Albums") },
                    onOpenAlbum = onOpenAlbum
                )
            }
        }
        if (recent.isNotEmpty()) {
            item(key = "recent-played", contentType = "recent") {
                HomeRecentlyPlayedGrid(
                    tracks = recent,
                    loader = loader,
                    context = artworkContext,
                    sizePx = recentPx,
                    onSeeAll = onOpenRecent,
                    onPlayTrack = { track ->
                        val index = currentRecent.indexOfFirst {
                            it.id == track.id && it.videoId == track.videoId
                        }.coerceAtLeast(0)
                        currentOnPlay(currentRecent, index)
                    }
                )
            }
        }
        if (data != null && heroTracks.isEmpty() && data.tracks.isEmpty() && data.shelf.isEmpty() && recent.isEmpty()) {
            item(key = "empty-shelf", contentType = "empty-shelf") {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    HomePanel("Your shelf is empty") {
                        Text("Add songs to your library to see them here.", color = mist)
                    }
                }
            }
        }
        if (recommended.isNotEmpty()) {
            item(key = "recommended-title", contentType = "section-title") {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    SectionTitle("Recommended")
                }
            }
            itemsIndexed(
                recommended,
                key = { _, track -> "track:${track.id.ifBlank { track.videoId.orEmpty() }}" },
                contentType = { _, _ -> "track" }
            ) { index, track ->
                val playTrack = remember(index) { { currentOnPlay(currentRecommended, index) } }
                val favouriteTrack = remember(track.id, track.videoId, track.favourite) {
                    {
                        val handler = currentOnFavouriteTrack
                        if (handler != null) handler(track)
                        else if (track.id.isNotBlank()) currentOnFavourite(track.id)
                    }
                }
                val canFavourite = !state.loading && (track.id.isNotBlank() || track.videoId.orEmpty().length == 11)
                val rowPlaying = isPlaying && isSameTrack(track, playingTrack)
                Box(Modifier.padding(horizontal = 16.dp)) {
                    HomeTrackRow(
                        track, loader, artworkContext, thumbPx, canFavourite, rowIndication,
                        isPlaying = rowPlaying,
                        onPlay = if (rowPlaying) onTogglePlay else playTrack,
                        onFavourite = favouriteTrack
                    )
                }
            }
        }
    }
}

@Composable
fun RecentlyPlayedPage(
    tracks: List<HomeTrack>,
    loader: ImageLoader,
    onBack: () -> Unit,
    onPlay: (List<HomeTrack>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val thumbPx = with(LocalDensity.current) { 48.dp.roundToPx() }
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) {
            Text("←  Back", color = pink)
        }
        Text("Recently Played", color = paper, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        if (tracks.isEmpty()) {
            Text("Songs you play show up here.", color = mist)
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(
                    tracks,
                    key = { _, track -> "recent-page:${track.id.ifBlank { track.videoId ?: track.title }}" }
                ) { index, track ->
                    val artwork = remember(context, track.artworkUrl, thumbPx) {
                        trackArtworkRequest(context, track.artworkUrl, thumbPx)
                    }
                    Row(
                        Modifier.fillMaxWidth().height(60.dp).clickable { onPlay(tracks, index) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = artwork,
                            contentDescription = track.title,
                            imageLoader = loader,
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(raised),
                            contentScale = ContentScale.Crop
                        )
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(track.title, color = paper, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(track.artist, trackLength(track.duration)).filter { it.isNotBlank() }.joinToString(" · "),
                                color = mist, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, onSeeAll: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = paper, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onSeeAll != null) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onSeeAll),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = "See all $title",
                    tint = paper,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

private object AlbumTracksCache {
    private val cache = ConcurrentHashMap<String, List<HomeTrack>>()

    private fun key(albumName: String, artistName: String): String =
        "${albumName.trim().lowercase()}|${artistName.trim().lowercase()}"

    fun get(albumName: String, artistName: String): List<HomeTrack>? = cache[key(albumName, artistName)]

    suspend fun load(albumName: String, artistName: String, seedTracks: List<HomeTrack>): List<HomeTrack> {
        val k = key(albumName, artistName)
        cache[k]?.let { return it }
        val remoteHits = withContext(Dispatchers.IO) {
            runCatching { YouTubeMusicClient.shared.albumTracks(albumName, artistName) }.getOrDefault(emptyList())
        }
        if (remoteHits.isEmpty()) return seedTracks
        val localByVideo = seedTracks.mapNotNull { t -> t.videoId?.takeIf { it.length == 11 }?.let { it to t } }.toMap()
        val localByTitle = seedTracks.associateBy { it.title.trim().lowercase() }
        val fallbackCover = seedTracks.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) }
        val merged = remoteHits.map { hit ->
            localByVideo[hit.id]
                ?: localByTitle[hit.title.trim().lowercase()]
                ?: HomeTrack(
                    id = "",
                    title = hit.title.ifBlank { "Untitled" },
                    artist = hit.artist.ifBlank { artistName },
                    artworkUrl = hit.thumbnail ?: fallbackCover,
                    favourite = false,
                    duration = hit.duration,
                    videoId = hit.id.takeIf { it.length == 11 },
                    status = "external",
                    album = hit.album.ifBlank { albumName }
                )
        }
        cache[k] = merged
        return merged
    }
}

@Composable
private fun HomeAlbums(
    albums: List<Pair<String, List<HomeTrack>>>,
    loader: ImageLoader,
    context: Context,
    sizePx: Int,
    onSeeAll: () -> Unit,
    onOpenAlbum: (String, List<HomeTrack>) -> Unit
) {
    LaunchedEffect(albums) {
        albums.take(6).forEach { (albumName, tracks) ->
            val artist = tracks.firstOrNull()?.artist?.ifBlank { "Unknown artist" } ?: return@forEach
            if (AlbumTracksCache.get(albumName, artist) == null) {
                AlbumTracksCache.load(albumName, artist, tracks)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            SectionTitle("Albums", onSeeAll)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(albums, key = { (name, _) -> "home-album:$name" }) { (name, tracks) ->
                val lead = tracks.first()
                val request = remember(context, lead.artworkUrl, sizePx) {
                    trackArtworkRequest(context, lead.artworkUrl, sizePx)
                }
                Column(Modifier.width(164.dp).clickable { onOpenAlbum(name, tracks) }) {
                    Box(Modifier.width(164.dp).height(140.dp)) {
                        Canvas(
                            Modifier
                                .align(Alignment.CenterEnd)
                                .size(126.dp)
                        ) {
                            val r = size.minDimension / 2f
                            val c = center
                            drawCircle(color = Color(0xFF0E0E10), radius = r, center = c)
                            drawCircle(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.04f),
                                        Color.White.copy(alpha = 0.22f),
                                        Color.White.copy(alpha = 0.03f)
                                    ),
                                    start = Offset(c.x - r * 0.2f, c.y - r),
                                    end = Offset(c.x + r, c.y + r * 0.4f)
                                ),
                                radius = r - 1.dp.toPx(),
                                center = c
                            )
                            listOf(0.92f, 0.82f, 0.72f, 0.62f, 0.52f).forEach { frac ->
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.07f),
                                    radius = r * frac,
                                    center = c,
                                    style = Stroke(width = 0.8.dp.toPx())
                                )
                            }
                            drawCircle(
                                color = Color.White.copy(alpha = 0.14f),
                                radius = r - 0.5.dp.toPx(),
                                center = c,
                                style = Stroke(width = 1.dp.toPx())
                            )
                            drawCircle(color = Color(0xFF1A1A1E), radius = r * 0.30f, center = c)
                        }
                        AsyncImage(
                            model = request,
                            contentDescription = name,
                            imageLoader = loader,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .size(140.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(raised),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        name,
                        color = paper,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(148.dp)
                    )
                    val subtitle = lead.artist.ifBlank { "${tracks.size} songs" }
                    Text(
                        subtitle,
                        color = mist,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(148.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AlbumDetailPage(
    albumName: String,
    tracks: List<HomeTrack>,
    loader: ImageLoader,
    onBack: () -> Unit,
    onPlay: (List<HomeTrack>, Int) -> Unit,
    onShufflePlay: (List<HomeTrack>) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coverPx = with(LocalDensity.current) { 240.dp.roundToPx() }
    val miniPx = with(LocalDensity.current) { 40.dp.roundToPx() }
    val lead = tracks.firstOrNull()
    val artistName = lead?.artist?.ifBlank { "Unknown artist" } ?: "Unknown artist"
    val cached = remember(albumName, artistName) { AlbumTracksCache.get(albumName, artistName) }
    var displayedTracks by remember(albumName, tracks, cached) { mutableStateOf(cached ?: tracks) }
    var loadingFullAlbum by remember(albumName, artistName) { mutableStateOf(cached == null) }
    LaunchedEffect(albumName, artistName, tracks) {
        if (AlbumTracksCache.get(albumName, artistName) == null) {
            loadingFullAlbum = true
            displayedTracks = AlbumTracksCache.load(albumName, artistName, tracks)
            loadingFullAlbum = false
        } else {
            displayedTracks = AlbumTracksCache.get(albumName, artistName) ?: tracks
            loadingFullAlbum = false
        }
    }
    val coverUrl = displayedTracks.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) }
        ?: tracks.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) }
    val coverRequest = remember(context, coverUrl, coverPx) {
        trackArtworkRequest(context, coverUrl, coverPx)
    }
    val miniRequest = remember(context, coverUrl, miniPx) {
        trackArtworkRequest(context, coverUrl, miniPx)
    }
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(MuifyColors.Background)
                val shift = if (listState.firstVisibleItemIndex == 0) {
                    listState.firstVisibleItemScrollOffset.toFloat() * 1.35f
                } else {
                    Float.MAX_VALUE
                }
                val glowHeight = size.height * 0.52f
                if (shift < glowHeight) {
                    translate(top = -shift) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.00f to MuifyColors.TopWashTop.copy(alpha = 0.88f),
                                0.24f to MuifyColors.TopWashMid.copy(alpha = 0.62f),
                                0.56f to MuifyColors.TopWashLow.copy(alpha = 0.30f),
                                0.82f to MuifyColors.TopWashLow.copy(alpha = 0.10f),
                                1.00f to Color.Transparent
                            ),
                            size = size.copy(height = glowHeight)
                        )
                    }
                }
            },
        contentPadding = PaddingValues(bottom = 28.dp + LocalShellClearance.current)
    ) {
        item(key = "album-hero") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp)
            ) {
                Box(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f))
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    AsyncImage(
                        model = coverRequest,
                        contentDescription = albumName,
                        imageLoader = loader,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 6.dp)
                            .size(224.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(raised),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "Album options",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    albumName.ifBlank { "Album" },
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(
                        model = miniRequest,
                        contentDescription = null,
                        imageLoader = loader,
                        modifier = Modifier.size(22.dp).clip(CircleShape).background(raised),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        artistName,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(6.dp))
                val songCountLabel = if (displayedTracks.size == 1) "1 song" else "${displayedTracks.size} songs"
                Text(
                    if (loadingFullAlbum) "Album · Loading songs…" else "Album · $songCountLabel",
                    color = mist,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = miniRequest,
                        contentDescription = null,
                        imageLoader = loader,
                        modifier = Modifier
                            .size(width = 28.dp, height = 36.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.5.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                            .background(raised),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.width(18.dp))
                    Icon(
                        Icons.Outlined.AddCircleOutline,
                        contentDescription = "Save album",
                        tint = mist,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(18.dp))
                    Icon(
                        Icons.Outlined.ArrowCircleDown,
                        contentDescription = "Download album",
                        tint = mist,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(18.dp))
                    Icon(
                        Icons.Outlined.Share,
                        contentDescription = "Share album",
                        tint = mist,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { onShufflePlay(displayedTracks) },
                        enabled = displayedTracks.isNotEmpty()
                    ) {
                        Icon(
                            Icons.Outlined.Shuffle,
                            contentDescription = "Shuffle album",
                            tint = pink,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(pink)
                            .clickable(enabled = displayedTracks.isNotEmpty()) { onPlay(displayedTracks, 0) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = "Play album",
                            tint = Color.Black,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
        if (displayedTracks.isEmpty()) {
            item(key = "album-empty") {
                Text(
                    if (loadingFullAlbum) "Loading album tracks…" else "No songs in this album yet.",
                    color = mist,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
        } else {
            itemsIndexed(
                displayedTracks,
                key = { index, track -> "album-track:$index:${track.id.ifBlank { track.videoId ?: track.title }}" }
            ) { index, track ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPlay(displayedTracks, index) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            color = paper,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            track.artist.ifBlank { artistName },
                            color = mist,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        Icons.Outlined.MoreVert,
                        contentDescription = "Track options",
                        tint = mist,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryCards(onOpen: (String) -> Unit) {
    val chips = remember {
        listOf(
            Triple("Songs", Icons.Outlined.MusicNote, "Songs"),
            Triple("Albums", Icons.Outlined.Album, "Albums"),
            Triple("Artists", Icons.Outlined.Person, "Artists"),
            Triple("Playlists", Icons.AutoMirrored.Outlined.QueueMusic, "Playlists")
        )
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(chips, key = { it.third }) { (label, icon, key) ->
            CategoryCard(label, icon) { onOpen(key) }
        }
    }
}

@Composable
private fun CategoryCard(label: String, icon: ImageVector, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .height(42.dp)
            .clip(shape)
            .background(card)
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = pink,
            modifier = Modifier.size(18.dp)
        )
        Text(
            label,
            color = paper,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
fun BrowseGenresPage(
    onBack: () -> Unit,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) {
            Text("←  Back", color = pink)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            HomeGenres(onPick = onPick, genres = allGenres, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun HomeGenres(
    onPick: (String) -> Unit,
    onSeeAll: (() -> Unit)? = null,
    genres: List<Pair<String, Int>> = homeGenres,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Browse by Genre", onSeeAll)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            genres.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (name, art) ->
                        Box(
                            Modifier.weight(1f).height(92.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onPick(name) }
                        ) {
                            Image(
                                painterResource(art),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                    )
                                )
                            )
                            Text(
                                name,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeroCarousel(
    tracks: List<HomeTrack>,
    loader: ImageLoader,
    context: Context,
    sizePx: Int,
    favouriteEnabled: Boolean,
    playingTrack: HomeTrack?,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onPlay: (Int) -> Unit,
    onFavourite: (HomeTrack) -> Unit
) {
    val pagerState = rememberPagerState { tracks.size }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 6.dp),
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val track = tracks[page]
            val cardPlaying = isPlaying && isSameTrack(track, playingTrack)
            RecommendedCard(
                track = track,
                loader = loader,
                context = context,
                sizePx = sizePx,
                favouriteEnabled = favouriteEnabled && (track.id.isNotBlank() || track.videoId.orEmpty().length == 11),
                isPlaying = cardPlaying,
                onPlay = { if (cardPlaying) onTogglePlay() else onPlay(page) },
                onFavourite = { onFavourite(track) }
            )
        }
        if (tracks.size > 1) {
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(tracks.size) { idx ->
                    val selected = idx == pagerState.currentPage
                    Box(
                        Modifier
                            .width(if (selected) 20.dp else 5.dp)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(if (selected) pink else Color.White.copy(alpha = 0.28f))
                    )
                }
            }
        }
    }
}

@Composable
private fun RecommendedCard(
    track: HomeTrack,
    loader: ImageLoader,
    context: Context,
    sizePx: Int,
    favouriteEnabled: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onFavourite: () -> Unit
) {
    val request = remember(context, track.artworkUrl, sizePx) {
        trackArtworkRequest(context, track.artworkUrl, sizePx)
    }
    val length = trackLength(track.duration)
    val subtitle = remember(track.artist, length) {
        listOf(track.artist, length).filter { it.isNotBlank() }.joinToString("  •  ")
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(204.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MuifyColors.HeroCard)
            .clickable(onClick = onPlay)
    ) {
        if (!track.artworkUrl.isNullOrBlank()) {
            AsyncImage(
                model = request,
                contentDescription = track.title,
                imageLoader = loader,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.00f to Color.Black.copy(alpha = 0.90f),
                        0.45f to Color.Black.copy(alpha = 0.72f),
                        0.75f to Color.Black.copy(alpha = 0.22f),
                        1.00f to Color.Black.copy(alpha = 0.08f)
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.35f)
                    )
                )
        )
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.76f)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                "FOR YOU",
                color = pink,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                track.title,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 26.sp,
                lineHeight = 30.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    subtitle,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    Modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(pink)
                        .clickable(onClick = onPlay)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        if (isPlaying) "Pause" else "Play",
                        color = Color.Black,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = favouriteEnabled, onClick = onFavourite),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (track.favourite) Icons.Filled.CheckCircle else Icons.Outlined.AddCircleOutline,
                        contentDescription = if (track.favourite) "Remove from favourites" else "Add to favourites",
                        tint = if (track.favourite) pink else Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeRecentlyPlayedGrid(
    tracks: List<HomeTrack>,
    loader: ImageLoader,
    context: Context,
    sizePx: Int,
    onSeeAll: () -> Unit,
    onPlayTrack: (HomeTrack) -> Unit
) {
    val pages = remember(tracks) { tracks.chunked(6) }
    val pagerState = rememberPagerState { pages.size }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            SectionTitle("Recently Played", onSeeAll)
        }
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 14.dp,
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth()
        ) { pageIndex ->
            val pageTracks = pages[pageIndex]
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                pageTracks.chunked(2).forEach { pair ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { track ->
                            RecentGridTile(
                                track = track,
                                loader = loader,
                                context = context,
                                sizePx = sizePx,
                                modifier = Modifier.weight(1f),
                                onPlay = { onPlayTrack(track) }
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (pages.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(pages.size) { idx ->
                    val selected = idx == pagerState.currentPage
                    Box(
                        Modifier
                            .width(if (selected) 20.dp else 5.dp)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(if (selected) pink else Color.White.copy(alpha = 0.28f))
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentGridTile(
    track: HomeTrack,
    loader: ImageLoader,
    context: Context,
    sizePx: Int,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit
) {
    val request = remember(context, track.artworkUrl, sizePx) {
        trackArtworkRequest(context, track.artworkUrl, sizePx)
    }
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onPlay),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = request,
            contentDescription = track.title,
            imageLoader = loader,
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(raised),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = paper,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (track.artist.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    track.artist,
                    color = mist,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun trackArtworkRequest(context: Context, url: String?, thumbPx: Int): ImageRequest =
    ImageRequest.Builder(context)
        .data(url)
        .size(thumbPx)
        .scale(Scale.FILL)
        .precision(Precision.INEXACT)
        .decoderDispatcher(artworkDecodeDispatcher)
        .crossfade(false)
        .build()

@Composable
private fun HomeTrackRow(
    track: HomeTrack,
    loader: ImageLoader,
    context: Context,
    thumbPx: Int,
    enabled: Boolean,
    indication: Indication,
    isPlaying: Boolean = false,
    onPlay: () -> Unit,
    onFavourite: () -> Unit
) {
    val artwork = remember(context, track.artworkUrl, thumbPx) {
        trackArtworkRequest(context, track.artworkUrl, thumbPx)
    }
    val length = trackLength(track.duration)
    Row(
        Modifier.fillMaxWidth().height(60.dp).clickable(
            interactionSource = null,
            indication = indication,
            onClick = onPlay
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = artwork,
            contentDescription = null,
            imageLoader = loader,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(raised),
            contentScale = ContentScale.Crop
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                track.title,
                color = if (isPlaying) pink else paper,
                fontSize = 15.sp,
                fontWeight = if (isPlaying) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOf(track.artist, length).filter { it.isNotBlank() }.joinToString(" · "),
                color = mist, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            Modifier.size(36.dp).clip(CircleShape).clickable(
                interactionSource = null,
                indication = null,
                enabled = enabled,
                onClick = onFavourite
            ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (track.favourite) Icons.Filled.CheckCircle else Icons.Outlined.AddCircleOutline,
                contentDescription = if (track.favourite) "Remove from favourites" else "Add to favourites",
                tint = if (track.favourite) pink else Color.White.copy(alpha = 0.55f),
                modifier = Modifier.size(if (track.favourite) 22.dp else 20.dp)
            )
        }
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (isPlaying) pink else Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onPlay),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (isPlaying) Icons.Filled.Pause else Icons.Outlined.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = if (isPlaying) Color.Black else paper,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

internal fun isSameTrack(a: HomeTrack?, b: HomeTrack?): Boolean {
    if (a == null || b == null) return false
    if (a.id.isNotBlank() && b.id.isNotBlank()) return a.id == b.id
    if (!a.videoId.isNullOrBlank() && !b.videoId.isNullOrBlank()) return a.videoId == b.videoId
    return a.title.equals(b.title, ignoreCase = true) && a.artist.equals(b.artist, ignoreCase = true)
}

@Composable
private fun HomePanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(card, RoundedCornerShape(24.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, color = paper, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

private fun trackLength(milliseconds: Long): String {
    if (milliseconds <= 0L) return ""
    val seconds = milliseconds / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
