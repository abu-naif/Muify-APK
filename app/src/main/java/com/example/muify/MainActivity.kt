package com.example.muify
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import android.os.Bundle
import android.os.Trace
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.Image
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.Dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
private val Background = Color(0xFF030303)
private val BackgroundBottom = Color(0xFF030303)
private val Surface = Color(0xFF1C1C1C)
private val Accent = Color(0xFFFF2D78)
private val Foreground = Color(0xFFFFFFFF)
private val Muted = Color(0xFFAAAAAA)
private val FlatChipFill = Color.White.copy(alpha = 0.11f)
private val FlatHeavyFill = Color(0xFF212121)
private val FlatBorder = Color.White.copy(alpha = 0.09f)

internal val LocalMuifyBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
internal val LocalBackdropCapture = staticCompositionLocalOf { false }
internal val LocalShellClearance = compositionLocalOf { 0.dp }

@Composable
internal fun Modifier.muifyGlass(
    shape: Shape = RoundedCornerShape(10.dp),
    heavy: Boolean = false
): Modifier {
    val fill = if (heavy) FlatHeavyFill else FlatChipFill
    return this.clip(shape).background(fill).border(1.dp, FlatBorder, shape)
}

internal fun Modifier.muifyTopWashBackground(
    showGlow: () -> Boolean,
    scrollOffsetPx: () -> Float
): Modifier = this.drawBehind {
    val h = size.height
    drawRect(BackgroundBottom)
    if (!showGlow()) return@drawBehind
    val shift = scrollOffsetPx().coerceAtLeast(0f)
    val glowReach = h * 0.74f
    if (shift >= glowReach) return@drawBehind
    translate(top = -shift) {
        drawRect(
            brush = Brush.verticalGradient(
                0.00f to Color(0xFF775572).copy(alpha = 0.62f),
                0.14f to Color(0xFF644660).copy(alpha = 0.46f),
                0.30f to Color(0xFF4D314A).copy(alpha = 0.30f),
                0.48f to Color(0xFF3E243B).copy(alpha = 0.17f),
                0.66f to Color(0xFF281627).copy(alpha = 0.08f),
                0.84f to Color(0xFF140C15).copy(alpha = 0.03f),
                1.00f to Color.Transparent
            ),
            size = size.copy(height = glowReach)
        )
    }
}

internal class BackBridge {
    var onBack: (() -> Boolean)? = null
}

class MainActivity : ComponentActivity() {
    internal val backBridge = BackBridge()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(0xFF181818.toInt())
        )
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (backBridge.onBack?.invoke() == true) return
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        })
        // Keep the existing initialization ordering until the backend's
        // threading requirements are known. Trace this synchronous startup cost.
        Trace.beginSection("MuifyBackend.initialize")
        try {
            MuifyBackend.initialize(applicationContext)
        } finally {
            Trace.endSection()
        }
        setContent {
            MaterialTheme {
                MuifyApp()
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun MuifyApp(homeData: HomeData = sampleHomeData) {
    val homeModel: HomeViewModel = viewModel()
    val playerModel: PlaybackViewModel = viewModel()
    // Do not create SearchViewModel or index the library on a Home-only launch.
    LaunchedEffect(homeModel, playerModel) {
        homeModel.state
            .map { it.data }
            .distinctUntilChanged()
            .map { data -> data?.let { it.tracks + it.hero?.tracks.orEmpty() } }
            .flowOn(Dispatchers.Default)
            .collect { tracks ->
                if (tracks == null) return@collect
                // Playback may be Media3/main-thread confined. Keep this call on Main.
                Trace.beginSection("Muify.syncFavourites")
                try {
                    playerModel.syncFavourites(tracks)
                } finally {
                    Trace.endSection()
                }
            }
    }
    val accountModel: AccountViewModel = viewModel()
    val accountState by accountModel.state.collectAsStateWithLifecycle()
    val homeState by homeModel.state.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var libraryCategory by rememberSaveable { mutableStateOf("menu") }
    var libraryFromShortcut by rememberSaveable { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var accountPage by rememberSaveable { mutableStateOf<String?>(null) }
    var authScreen by rememberSaveable { mutableStateOf("welcome") }
    var playerExpanded by rememberSaveable { mutableStateOf(false) }
    var playerDragOffsetPx by remember { mutableFloatStateOf(Float.NaN) }
    val appScope = rememberCoroutineScope()
    val rootScreenHeightPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenHeightDp.dp.toPx().coerceAtLeast(1f)
    }
    var consumeLibraryBack by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var consumeSearchBack by remember { mutableStateOf<(() -> Boolean)?>(null) }
    val backStack = rememberSaveable(saver = listSaver(
        save = { it.toList() },
        restore = { saved -> mutableStateListOf<String>().apply { addAll(saved) } }
    )) { mutableStateListOf<String>() }
    // Kept above the tab branch so Home retains its position after navigation.
    val homeListState = rememberHomeListState()
    var openedAlbumName by rememberSaveable { mutableStateOf("") }
    var openedAlbumTracks by remember { mutableStateOf<List<HomeTrack>>(emptyList()) }
    var downloads by remember(homeData.downloads) { mutableStateOf(homeData.downloads) }
    val menuDismiss = remember { MutableInteractionSource() }
    var sawSignIn by remember { mutableStateOf(false) }
    fun place(tab: Int, page: String?) = "$tab:${page.orEmpty()}"
    fun openPlace(tab: Int, page: String?) {
        menuOpen = false
        if (tab == selectedTab && page == accountPage) return
        // Home with nothing on top is the root. Back from there leaves the app.
        if (tab == 0 && page == null) {
            backStack.clear()
            selectedTab = 0
            accountPage = null
            return
        }
        backStack.add(place(selectedTab, accountPage))
        selectedTab = tab
        accountPage = page
    }
    fun goBack() {
        if (menuOpen) {
            menuOpen = false
            return
        }
        if (playerExpanded) {
            playerExpanded = false
            return
        }
        if (accountState.confirmLogout) {
            accountModel.staySignedIn()
            return
        }
        if (homeState.needsSignIn && authScreen != "welcome") {
            authScreen = "welcome"
            homeModel.clearError()
            return
        }
        if (accountPage == null && consumeSearchBack?.invoke() == true) return
        if (accountPage == null && consumeLibraryBack?.invoke() == true) return
        if (backStack.isNotEmpty()) {
            val previous = backStack.removeAt(backStack.lastIndex)
            selectedTab = previous.substringBefore(':').toIntOrNull() ?: 0
            accountPage = previous.substringAfter(':', "").ifEmpty { null }
            if (selectedTab != 2) {
                libraryCategory = "menu"
                libraryFromShortcut = false
            }
            return
        }
        if (accountPage != null) {
            accountPage = null
            return
        }
        if (selectedTab != 0) selectedTab = 0
    }
    val backHost = LocalContext.current as? MainActivity
    SideEffect {
        backHost?.backBridge?.onBack = {
            val onAuthForm = homeState.needsSignIn && authScreen != "welcome"
            val inApp = !homeState.needsSignIn && homeState.gate == null && (selectedTab != 0 || backStack.isNotEmpty())
            val canGoBack = menuOpen || playerExpanded || accountState.confirmLogout || accountPage != null || onAuthForm || inApp
            if (!canGoBack) false else {
                goBack()
                true
            }
        }
    }
    DisposableEffect(backHost) {
        onDispose { backHost?.backBridge?.onBack = null }
    }
    LaunchedEffect(homeState.needsSignIn) {
        if (homeState.needsSignIn) {
            sawSignIn = true
            menuOpen = false
            accountPage = null
            backStack.clear()
            authScreen = "welcome"
        } else if (sawSignIn) {
            sawSignIn = false
            accountModel.refresh()
        }
    }
    LaunchedEffect(homeState.gate?.id) {
        if (homeState.gate == null) return@LaunchedEffect
        playerModel.clearPlayback()
        menuOpen = false
        if (accountPage != "account") {
            accountPage = null
            backStack.clear()
            selectedTab = 0
        }
    }
    LaunchedEffect(accountPage) {
        if (accountPage != "profile") accountModel.staySignedIn()
        when (accountPage) {
            "settings" -> accountModel.loadSettings()
            "history" -> accountModel.loadHistory()
        }
    }
    val user = accountState.account?.user
    val profileInitial = user?.displayName?.trim()?.take(1)?.uppercase()?.ifEmpty { null }
        ?: homeState.data?.name?.trim()?.take(1)?.uppercase().orEmpty().ifEmpty { "M" }
    val premium = if (homeState.needsSignIn) false else user?.isPremium() ?: true
    var focusSearch by rememberSaveable { mutableStateOf(false) }
    var searchSeed by rememberSaveable { mutableStateOf("") }
    val openSearch = {
        focusSearch = true
        openPlace(1, null)
    }
    val openHistory = { openPlace(selectedTab, "history") }
    val openBrowse = { term: String ->
        searchSeed = term
        focusSearch = false
        openPlace(1, null)
    }
    val toggleMenu = {
        if (!homeState.needsSignIn) menuOpen = !menuOpen
    }
    val leaveAccount = {
        menuOpen = false
        accountPage = null
        backStack.clear()
        selectedTab = 0
        playerModel.clearPlayback()
        homeModel.signedOut()
    }
    val fullPage = accountPage == "account" || accountPage == "history"

    val pageBackdrop = rememberLayerBackdrop()
    var dockHeight by remember { mutableIntStateOf(0) }
    val showTopWash = !homeState.needsSignIn && homeState.gate == null && accountPage != "album"
    val onHomeRoot = showTopWash && accountPage == null && selectedTab == 0
    Box(
        modifier = Modifier
            .fillMaxSize()
            .muifyTopWashBackground(
                showGlow = { showTopWash },
                scrollOffsetPx = {
                    if (!onHomeRoot) 0f
                    else if (homeListState.firstVisibleItemIndex == 0) {
                        homeListState.firstVisibleItemScrollOffset.toFloat()
                    } else {
                        Float.MAX_VALUE
                    }
                }
            )
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    ) {
        val dockPad = with(LocalDensity.current) { dockHeight.toDp() }
        CompositionLocalProvider(LocalMuifyBackdrop provides pageBackdrop, LocalShellClearance provides dockPad) {
        Box(Modifier.fillMaxSize().layerBackdrop(pageBackdrop)) {
        CompositionLocalProvider(LocalBackdropCapture provides true) {
        Box(Modifier.fillMaxSize()) {
            if (homeState.needsSignIn) {
                SignedOutScreens(
                    screen = authScreen,
                    busy = homeState.busy,
                    error = homeState.error,
                    onShowLogin = { authScreen = "login"; homeModel.clearError() },
                    onShowSignup = { authScreen = "signup"; homeModel.clearError() },
                    onSignIn = homeModel::signIn,
                    onSignUp = homeModel::signUp,
                    modifier = Modifier.fillMaxSize()
                )
            } else when (accountPage) {
                "profile" -> ProfilePage(
                    account = accountState.account,
                    confirmLogout = accountState.confirmLogout,
                    onSettings = { openPlace(selectedTab, "settings") },
                    onHistory = { openPlace(selectedTab, "history") },
                    onAskLogout = accountModel::askLogout,
                    onStay = accountModel::staySignedIn,
                    onLogout = { accountModel.logout(leaveAccount) },
                    modifier = Modifier.fillMaxSize()
                )
                "settings" -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        Header(profileInitial, openSearch, toggleMenu, premium, onHome = { openPlace(0, null) }, showSearchIcon = false, linkLabel = "Search", onLink = openSearch)
                    }
                    SettingsPage(
                        account = accountState.account,
                        settings = accountState.settings,
                        saving = accountState.saving,
                        message = accountState.message,
                        error = accountState.error,
                        onAccount = { openPlace(selectedTab, "account") },
                        onProfile = { openPlace(selectedTab, "profile") },
                        onSave = accountModel::saveSettings,
                        onCheckUpdate = accountModel::checkUpdate,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                "account" -> AccountPage(
                    account = accountState.account,
                    saving = accountState.saving,
                    message = accountState.message,
                    error = accountState.error,
                    onBack = ::goBack,
                    onSave = accountModel::saveAccount,
                    modifier = Modifier.fillMaxSize()
                )
                "history" -> HistoryPage(
                    history = accountState.history,
                    loading = accountState.loading,
                    error = accountState.error,
                    onBack = ::goBack,
                    onPlay = { track -> playerModel.play(listOf(track), 0) },
                    modifier = Modifier.fillMaxSize(),
                    loader = playerModel.imageLoader
                )
                "recent" -> RecentlyPlayedPage(
                    tracks = homeState.played,
                    loader = playerModel.imageLoader,
                    onBack = ::goBack,
                    onPlay = playerModel::play,
                    modifier = Modifier.fillMaxSize()
                )
                "genres" -> BrowseGenresPage(
                    onBack = ::goBack,
                    onPick = openBrowse,
                    modifier = Modifier.fillMaxSize()
                )
                "album" -> AlbumDetailPage(
                    albumName = openedAlbumName,
                    tracks = openedAlbumTracks,
                    loader = playerModel.imageLoader,
                    onBack = ::goBack,
                    onPlay = { tracks, index -> playerModel.playFromPlaylist(tracks, index, openedAlbumName) },
                    onShufflePlay = { tracks ->
                        if (tracks.isNotEmpty()) {
                            playerModel.playFromPlaylist(tracks.shuffled(), 0, openedAlbumName)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                else -> {
                    val gateUser = homeState.gate
                    if (gateUser != null) {
                        SubscriptionGate(
                            user = gateUser,
                            busy = homeState.busy,
                            error = homeState.error,
                            onRefresh = homeModel::refreshMembership,
                            onWatch = homeModel::watchMembership,
                            onRequest = homeModel::requestMembership,
                            onAccount = {
                                accountModel.refresh()
                                openPlace(0, "account")
                            },
                            onLogout = { accountModel.logout(leaveAccount) },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (selectedTab == 0) {
                    ConnectedHomeScreen(
                        Modifier.fillMaxSize(), homeModel, playerModel.imageLoader,
                        playerModel::play, listState = homeListState, onSearch = openSearch,
                        onProfile = toggleMenu, premium = premium, profileInitial = profileInitial,
                        onHome = { openPlace(0, null) },
                        onOpenLibrary = { label ->
                            libraryCategory = label
                            libraryFromShortcut = true
                            openPlace(2, null)
                        },
                        onHistory = openHistory,
                        onBrowse = openBrowse,
                        onOpenRecent = { openPlace(0, "recent") },
                        onOpenGenres = { openPlace(0, "genres") },
                        onOpenAlbum = { albumName, tracks ->
                            openedAlbumName = albumName
                            openedAlbumTracks = tracks
                            openPlace(0, "album")
                        }
                    )
                } else if (selectedTab == 2) {
                    val libraryModel: LibraryViewModel = viewModel()
                    LibraryScreen(
                        model = libraryModel,
                        loader = playerModel.imageLoader,
                        onPlay = playerModel::play,
                        onPlayFromPlaylist = playerModel::playFromPlaylist,
                        onLibraryChanged = homeModel::refresh,
                        onTracks = playerModel::syncFavourites,
                        onSearch = openSearch,
                        onProfile = toggleMenu,
                        premium = premium,
                        profileInitial = profileInitial,
                        onDownloads = { openPlace(3, null) },
                        onHistory = { openPlace(2, "history") },
                        category = libraryCategory,
                        onCategory = {
                            libraryCategory = it
                            if (it == "menu") libraryFromShortcut = false
                        },
                        onHome = { openPlace(0, null) },
                        onBindBack = { consumeLibraryBack = it },
                        modifier = Modifier.fillMaxSize(),
                        openedFromOutside = libraryFromShortcut,
                        onLeave = ::goBack,
                        onOpenAlbum = { albumName, tracks ->
                            openedAlbumName = albumName
                            openedAlbumTracks = tracks
                            openPlace(2, "album")
                        }
                    )
                } else if (selectedTab == 1) {
                    val searchModel: SearchViewModel = viewModel()
                    LaunchedEffect(homeModel, searchModel) {
                        homeModel.state
                            .map { it.data }
                            .distinctUntilChanged()
                            .map { data ->
                                data?.let { (it.tracks + it.hero?.tracks.orEmpty()).distinctBy { track -> track.id } }
                            }
                            .flowOn(Dispatchers.Default)
                            .collect { seed ->
                                if (seed != null) searchModel.setLocalSeed(seed)
                            }
                    }
                    SearchScreen(
                        model = searchModel,
                        loader = playerModel.imageLoader,
                        onPlay = playerModel::play,
                        onBack = ::goBack,
                        modifier = Modifier.fillMaxSize(),
                        onHome = { openPlace(0, null) },
                        onProfile = toggleMenu,
                        premium = premium,
                        profileInitial = profileInitial,
                        openKeyboard = focusSearch,
                        onKeyboardOpened = { focusSearch = false },
                        onHistory = openHistory,
                        initialQuery = searchSeed,
                        onInitialQueryConsumed = { searchSeed = "" },
                        onBindBack = { consumeSearchBack = it }
                    )
                } else {
                    DownloadsScreen(
                        modifier = Modifier.fillMaxSize(),
                        downloads = downloads,
                        onRetry = { item ->
                            downloads = downloads.map {
                                if (it.song.id == item.song.id) it.copy(status = DownloadStatus.QUEUED, progress = 0f) else it
                            }
                        },
                        onRemove = { item -> downloads = downloads.filterNot { it.song.id == item.song.id } },
                        onSearch = openSearch,
                        onProfile = toggleMenu,
                        premium = premium,
                        profileInitial = profileInitial,
                        onHome = { openPlace(0, null) }
                    )
                }
                }
            }
        }
        }
        }

        val showShell = !homeState.needsSignIn && homeState.gate == null
        val showTabs = showShell && !fullPage
        val showPlayer = showShell && accountPage != "account"
        val playback by playerModel.state.collectAsStateWithLifecycle()
        val collapsedPlayerOffsetPx = (rootScreenHeightPx - dockHeight.toFloat()).coerceAtLeast(1f)
        val playerExpandProgress = when {
            !playerDragOffsetPx.isNaN() ->
                ((collapsedPlayerOffsetPx - playerDragOffsetPx) / collapsedPlayerOffsetPx).coerceIn(0f, 1f)
            playerExpanded -> 1f
            else -> 0f
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { dockHeight = it.height }
        ) {
            if (showPlayer) MiniPlayer(
                playback, playerModel.progress, playerModel.imageLoader,
                onOpen = {
                    playerDragOffsetPx = Float.NaN
                    playerExpanded = true
                },
                onToggle = playerModel::toggle,
                onSeek = playerModel::seek,
                onFavourite = { playerModel.favourite(homeModel::refresh) },
                onDragStart = {
                    if (playback.track != null) playerDragOffsetPx = collapsedPlayerOffsetPx
                },
                onDragDelta = { dy ->
                    if (!playerDragOffsetPx.isNaN()) {
                        playerDragOffsetPx = (playerDragOffsetPx + dy).coerceIn(0f, collapsedPlayerOffsetPx)
                    }
                },
                onDragEnd = { velocityY ->
                    if (!playerDragOffsetPx.isNaN()) {
                        val current = playerDragOffsetPx
                        val open = current < collapsedPlayerOffsetPx * 0.82f || velocityY < -400f
                        appScope.launch {
                            val target = if (open) 0f else collapsedPlayerOffsetPx
                            animate(
                                initialValue = current,
                                targetValue = target,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ) { v, _ -> playerDragOffsetPx = v }
                            playerExpanded = open
                            playerDragOffsetPx = Float.NaN
                        }
                    }
                },
                modifier = Modifier.graphicsLayer {
                    alpha = (1f - playerExpandProgress * 3.5f).coerceIn(0f, 1f)
                }
            )
            if (showTabs) {
                Box(Modifier.graphicsLayer { translationY = playerExpandProgress * dockHeight.toFloat() }) {
                    BottomNavigation(
                        selectedTab = selectedTab,
                        onTabSelected = { openPlace(it, null) }
                    )
                }
            } else if (showPlayer) {
                Box(Modifier.fillMaxWidth().background(Color(0xFF212121)).navigationBarsPadding())
            }
        }
        }

        if (menuOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = menuDismiss, indication = null) { menuOpen = false }
            )
            ProfileMenu(
                account = accountState.account,
                onProfile = { openPlace(selectedTab, "profile") },
                onAccount = { openPlace(selectedTab, "account") },
                onSettings = { openPlace(selectedTab, "settings") },
                onLogout = { menuOpen = false; accountModel.logout(leaveAccount) },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 44.dp, end = 12.dp)
            )
        }
    }
        val showPlayerOverlay = !homeState.needsSignIn && homeState.gate == null && accountPage != "account"
        val overlayPlayback by playerModel.state.collectAsStateWithLifecycle()
        val overlayCollapsedPx = (rootScreenHeightPx - dockHeight.toFloat()).coerceAtLeast(1f)
        if (showPlayerOverlay && overlayPlayback.track != null && (playerExpanded || !playerDragOffsetPx.isNaN())) {
            ExpandedPlayer(
                overlayPlayback, playerModel.progress, playerModel.imageLoader,
                onDismiss = {
                    playerDragOffsetPx = Float.NaN
                    playerExpanded = false
                },
                onToggle = playerModel::toggle, onSeek = playerModel::seek,
                onPrevious = playerModel::previous, onNext = playerModel::next,
                onShuffle = playerModel::shuffle, onRepeat = playerModel::repeat,
                onFavourite = { playerModel.favourite(homeModel::refresh) },
                onSave = playerModel::saveOnDevice, onQueueItem = playerModel::jumpTo,
                externalOffsetPx = if (!playerDragOffsetPx.isNaN()) playerDragOffsetPx else null,
                collapsedOffsetPx = overlayCollapsedPx
            )
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun PlayerHost(
    playerModel: PlaybackViewModel,
    onLibraryChanged: () -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit
) {
    val playback by playerModel.state.collectAsStateWithLifecycle()
    MiniPlayer(playback, playerModel.progress, playerModel.imageLoader,
        onOpen = { onExpandedChange(true) }, onToggle = playerModel::toggle, onSeek = playerModel::seek,
        onFavourite = { playerModel.favourite(onLibraryChanged) })
    if (expanded && playback.track != null) {
        ExpandedPlayer(
            playback, playerModel.progress, playerModel.imageLoader, onDismiss = { onExpandedChange(false) },
            onToggle = playerModel::toggle, onSeek = playerModel::seek,
            onPrevious = playerModel::previous, onNext = playerModel::next,
            onShuffle = playerModel::shuffle, onRepeat = playerModel::repeat,
            onFavourite = { playerModel.favourite(onLibraryChanged) },
            onSave = playerModel::saveOnDevice, onQueueItem = playerModel::jumpTo
        )
    }
}

@Composable
fun Header(initial: String = "N", onSearch: () -> Unit = {}, onProfile: () -> Unit = {}, premium: Boolean = true, onHome: () -> Unit = {}, onBell: (() -> Unit)? = null, showSearchIcon: Boolean = true, linkLabel: String? = null, onLink: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onHome),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MuifyLogo(Modifier.size(28.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Muify",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                color = Foreground
            )
        }

        Spacer(Modifier.weight(1f))

        if (linkLabel != null && onLink != null) {
            Text(
                linkLabel,
                color = Color(0xFFC8BDC4),
                fontSize = 12.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onLink).padding(horizontal = 8.dp, vertical = 8.dp)
            )
        } else if (onBell != null) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBell),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Notifications,
                    contentDescription = "Listening history",
                    tint = Foreground,
                    modifier = Modifier.size(22.dp)
                )
                Box(
                    Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 9.dp)
                        .size(7.dp).clip(CircleShape).background(Color(0xFFFF3B5C))
                )
            }
        } else if (showSearchIcon) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = "Search",
                tint = Foreground,
                modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onSearch).padding(8.dp)
            )
        }

        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (premium) Color(0xFFFF4284) else Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onProfile),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initial,
                color = Color(0xFF201019),
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
fun Greeting() {
    Column {
        Text(
            text = "Good afternoon",
            color = Muted,
            fontSize = 16.sp
        )

        Spacer(Modifier.height(3.dp))

        Text(
            text = "Naif",
            color = Foreground,
            fontWeight = FontWeight.Bold,
            fontSize = 37.sp
        )
    }
}

@Composable
fun FeaturedCard(
    playing: Boolean,
    onPlayClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Surface, RoundedCornerShape(36.dp))
            .padding(
                start = 24.dp,
                end = 24.dp,
                top = 25.dp,
                bottom = 25.dp
            )
    ) {
        Text(
            text = "ON YOUR SHELF",
            color = Color(0xFFE1BA84),
            fontSize = 13.sp,
            letterSpacing = 3.sp,
            fontWeight = FontWeight.Medium
        )

        Spacer(Modifier.height(18.dp))

        Text(
            text = "ANIMAL: SATRANGA (Lyrical Video) Ranbir K,Rashmika|Sandeep|Arijit,Shreyas,Siddharth-Garima|Bhushan K",
            color = Foreground,
            fontSize = 31.sp,
            lineHeight = 40.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(18.dp))

        Text(
            text = "T-Series",
            color = Muted,
            fontSize = 18.sp
        )

        Spacer(Modifier.height(28.dp))

        Box(
            modifier = Modifier
                .background(Accent, RoundedCornerShape(50.dp))
                .clickable { onPlayClick() }
                .padding(
                    horizontal = 25.dp,
                    vertical = 15.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (playing) "Ⅱ  Pause" else "▷  Play",
                color = Color.Black,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun ShelfSection(shelf: List<ShelfItem>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Surface,
                RoundedCornerShape(36.dp)
            )
            .padding(24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "On the shelf",
                color = Foreground,
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(Modifier.weight(1f))

            Text(
                "See all",
                color = Color(0xFFE7BA7B),
                fontSize = 14.sp
            )
        }

        Spacer(Modifier.height(18.dp))

        shelf.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { item ->
                    ShelfCard(item.title, Modifier.weight(1f), item.subtitle)
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
fun ShelfCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "1 songs"
) {
    Column(
        modifier = modifier
            .background(
                Color(0xFF2E1D32),
                RoundedCornerShape(17.dp)
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(122.dp)
                .background(
                    Color(0xFF261A2B),
                    RoundedCornerShape(
                        topStart = 17.dp,
                        topEnd = 17.dp
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "Music Video",
                color = Muted,
                fontSize = 13.sp
            )
        }

        Column(
            modifier = Modifier.padding(12.dp)
        ) {
            Text(
                title,
                color = Foreground,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(4.dp))

            Text(
                subtitle,
                color = Muted,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
fun BottomNavigation(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit
) {
    val tabs = listOf(
        "Home" to Icons.Filled.Home,
        "Search" to Icons.Filled.Search,
        "Library" to Icons.Filled.LibraryMusic,
        "Downloads" to Icons.Filled.Download
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF181818))
            .navigationBarsPadding()
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(53.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, (title, icon) ->
                val selected = index == selectedTab
                val color = if (selected) Color.White else Color(0xFF8E8E8E)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onTabSelected(index) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(icon, contentDescription = title, tint = color, modifier = Modifier.size(21.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(
                        title,
                        color = color,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

@Composable
fun MuifyLogo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.muify_mark),
        contentDescription = "Muify",
        modifier = modifier
    )
}


