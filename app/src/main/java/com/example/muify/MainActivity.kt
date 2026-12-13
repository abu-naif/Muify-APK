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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.outlined.Add
import kotlinx.coroutines.Job
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.verticalDrag
import kotlin.math.abs
import kotlin.math.sin
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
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
import com.example.muify.ui.theme.CanvasTheme
import com.example.muify.ui.theme.MuifyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import okhttp3.HttpUrl
private val Background = MuifyColors.Background
private val Surface = MuifyColors.Surface
private val Accent = MuifyColors.Accent
private val Foreground = MuifyColors.Foreground
private val Muted = MuifyColors.Muted
private val FlatChipFill = MuifyColors.FlatChipFill
private val FlatHeavyFill = MuifyColors.FlatHeavyFill
private val FlatBorder = Color.White.copy(alpha = 0.11f)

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

private val FullCanvasTurn = (2.0 * Math.PI).toFloat()

@Composable
private fun Modifier.ambientCanvasBackground(
    moving: Boolean,
    theme: CanvasTheme,
    scrollPhase: () -> Float
): Modifier {
    val drift = if (moving) {
        val transition = rememberInfiniteTransition(label = "Ambient canvas")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = FullCanvasTurn,
            animationSpec = infiniteRepeatable(tween(durationMillis = 7600, easing = LinearEasing)),
            label = "Ambient canvas drift"
        )
    } else {
        null
    }

    return drawWithCache {
        val isAsh = theme == CanvasTheme.ASH_PLUM
        val ash = if (isAsh) {
            Brush.verticalGradient(
                0f to MuifyColors.CanvasAshTop,
                0.5f to MuifyColors.CanvasAshMid,
                1f to MuifyColors.CanvasAshBottom,
                endY = size.height.coerceAtLeast(1f)
            )
        } else null
        val purpleTint = if (isAsh) null else Brush.verticalGradient(
            0f to MuifyColors.TopColor.copy(alpha = 0.30f),
            0.55f to MuifyColors.TopColor.copy(alpha = 0f),
            endY = size.height.coerceAtLeast(1f)
        )
        val glow = if (isAsh) MuifyColors.CanvasSoftPlum else MuifyColors.TopColor
        val plum = Brush.radialGradient(
            0f to glow.copy(alpha = if (isAsh) 0.70f else 1f),
            0.38f to glow.copy(alpha = 0.44f),
            0.72f to glow.copy(alpha = 0.13f),
            1f to glow.copy(alpha = 0f),
            center = Offset(size.width * 0.50f, size.height * 0.26f),
            radius = maxOf(size.height * 0.67f, size.width * 0.80f, 1f)
        )
        onDrawBehind {
            val idlePhase = drift?.value ?: 0f
            val scroll = if (moving) sin(scrollPhase()) else 0f
            if (ash == null) {
                drawRect(MuifyColors.BaseCanvas)
                purpleTint?.let { drawRect(it) }
            } else {
                val shift = (sin(idlePhase) * 0.15f + scroll * 0.10f) * size.height
                translate(top = shift) {
                    drawRect(ash, topLeft = Offset(0f, -shift), size = size)
                }
            }
            val glowX = if (moving) sin(idlePhase + FullCanvasTurn / 4f) * size.width * 0.36f else 0f
            val glowY = (sin(idlePhase) * 0.22f - scroll * 0.14f) * size.height
            translate(left = glowX, top = glowY) {
                drawRect(plum, topLeft = Offset(-glowX, -glowY), size = size)
            }
        }
    }
}

internal class BackBridge {
    var onBack: (() -> Boolean)? = null
}

class MainActivity : ComponentActivity() {
    internal val backBridge = BackBridge()
    private val pendingJamCode = mutableStateOf<String?>(null)

    private fun extractJamCode(intent: android.content.Intent?): String? {
        val uri = intent?.data ?: return null
        val segments = uri.pathSegments ?: return null
        if (segments.size >= 2 && segments[0].equals("jam", ignoreCase = true)) {
            val code = segments[1].filter(Char::isLetterOrDigit).uppercase()
            if (code.length == 6) return code
        }
        return null
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        extractJamCode(intent)?.let { pendingJamCode.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        extractJamCode(intent)?.let { pendingJamCode.value = it }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(0xFF0B0810.toInt())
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
                MuifyApp(
                    initialJamCode = pendingJamCode.value,
                    onJamCodeConsumed = { pendingJamCode.value = null }
                )
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun MuifyApp(
    homeData: HomeData = sampleHomeData,
    initialJamCode: String? = null,
    onJamCodeConsumed: () -> Unit = {}
) {
    val homeModel: HomeViewModel = viewModel()
    val playerModel: PlaybackViewModel = viewModel()
    val libraryModel: LibraryViewModel = viewModel()
    val libraryState by libraryModel.state.collectAsStateWithLifecycle()
    val jamState by playerModel.jam.collectAsStateWithLifecycle()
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
    val applicationContext = LocalContext.current.applicationContext
    val appearancePreferences = remember(applicationContext) {
        applicationContext.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE)
    }
    var canvasTheme by remember(appearancePreferences) {
        mutableStateOf(CanvasTheme.fromPreference(appearancePreferences.getString("canvas_theme", null)))
    }
    var canvasMoving by remember(appearancePreferences) {
        mutableStateOf(appearancePreferences.getBoolean("canvas_moving", true))
    }
    var themeDialogOpen by rememberSaveable { mutableStateOf(false) }
    var accountPage by rememberSaveable { mutableStateOf<String?>(null) }
    var authScreen by rememberSaveable { mutableStateOf("welcome") }
    val server by ServerConfig.state.collectAsStateWithLifecycle()
    // First launch: "choice" (server or not) then "address". Later edits use the server editor.
    var setupStep by rememberSaveable { mutableStateOf("choice") }
    var showServerEditor by rememberSaveable { mutableStateOf(false) }
    var loginNext by remember { mutableStateOf(false) }
    var savedInOpen by rememberSaveable { mutableStateOf(false) }
    var pendingAddToNewPlaylistTrack by remember { mutableStateOf<HomeTrack?>(null) }
    var playerExpanded by rememberSaveable { mutableStateOf(false) }
    val playerProgressState = remember { mutableFloatStateOf(if (playerExpanded) 1f else 0f) }
    var playerAnimJob by remember { mutableStateOf<Job?>(null) }
    val appScope = rememberCoroutineScope()
    val density = LocalDensity.current
    var rootHeightPx by remember { mutableIntStateOf(0) }
    val fallbackScreenHeightPx = with(density) {
        LocalConfiguration.current.screenHeightDp.dp.toPx().coerceAtLeast(1f)
    }
    val screenHeightPx = rootHeightPx.toFloat().takeIf { it > 0f } ?: fallbackScreenHeightPx
    fun animatePlayerTo(open: Boolean, velocityPxPerSec: Float = 0f) {
        playerAnimJob?.cancel()
        playerExpanded = open
        val start = playerProgressState.floatValue
        val target = if (open) 1f else 0f
        val initialVelocity = (-velocityPxPerSec / screenHeightPx.coerceAtLeast(1f)).coerceIn(-12f, 12f)
        playerAnimJob = appScope.launch {
            animate(
                initialValue = start,
                targetValue = target,
                initialVelocity = initialVelocity,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 750f
                )
            ) { v, _ -> playerProgressState.floatValue = v }
        }
    }
    var consumeLibraryBack by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var consumeSearchBack by remember { mutableStateOf<(() -> Boolean)?>(null) }
    val backStack = rememberSaveable(saver = listSaver(
        save = { it.toList() },
        restore = { saved -> mutableStateListOf<String>().apply { addAll(saved) } }
    )) { mutableStateListOf<String>() }
    // Kept above the tab branch so Home and Search retain scroll positions and drive the top glow.
    val homeListState = rememberHomeListState()
    val searchListState = rememberLazyListState()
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
        if (savedInOpen) {
            savedInOpen = false
            return
        }
        if (showServerEditor) {
            showServerEditor = false
            return
        }
        if (server.mode == ServerMode.UNSET && setupStep != "choice") {
            setupStep = "choice"
            return
        }
        if (menuOpen) {
            menuOpen = false
            return
        }
        if (playerExpanded || playerProgressState.floatValue > 0.001f) {
            animatePlayerTo(false)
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
            val inSetup = showServerEditor || (server.mode == ServerMode.UNSET && setupStep != "choice")
            val canGoBack = savedInOpen || inSetup || menuOpen || playerExpanded || accountState.confirmLogout || accountPage != null || onAuthForm || inApp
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
            authScreen = if (loginNext) "login" else "welcome"
            loginNext = false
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
    var jamSheetOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initialJamCode, homeState.needsSignIn, homeState.gate) {
        val code = initialJamCode ?: return@LaunchedEffect
        if (homeState.needsSignIn || homeState.gate != null) return@LaunchedEffect
        playerModel.joinJam(code)
        jamSheetOpen = true
        onJamCodeConsumed()
    }
    LaunchedEffect(accountPage) {
        if (accountPage != "profile") accountModel.staySignedIn()
        if (server.connected) when (accountPage) {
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
    var showCreatePlaylist by rememberSaveable { mutableStateOf(false) }
    var createPlaylistName by rememberSaveable { mutableStateOf("") }
    var createPlaylistBusy by remember { mutableStateOf(false) }
    var createPlaylistError by remember { mutableStateOf<String?>(null) }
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
    // Without a server there is no account menu: the avatar opens Settings (server address).
    val toggleMenu: () -> Unit = {
        if (!server.connected) {
            openPlace(selectedTab, "settings")
        } else if (!homeState.needsSignIn) {
            menuOpen = !menuOpen
        }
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
    fun resetShell() {
        menuOpen = false
        accountPage = null
        backStack.clear()
        selectedTab = 0
        libraryCategory = "menu"
        libraryFromShortcut = false
    }
    val applyServer: (HttpUrl) -> Unit = { url ->
        // A different server means a different account: drop the old session, caches and queue.
        if (ServerConfig.current().url != url.toString().trimEnd('/')) {
            homeModel.repository.forgetServerData()
            playerModel.clearPlayback()
        }
        showServerEditor = false
        resetShell()
        loginNext = true
        authScreen = "login"
        ServerConfig.useServer(url)
    }
    val applyStandalone: () -> Unit = {
        showServerEditor = false
        resetShell()
        ServerConfig.useStandalone()
    }
    val openServerEditor: () -> Unit = {
        menuOpen = false
        showServerEditor = true
    }
    var lastServer by remember { mutableStateOf(server) }
    LaunchedEffect(server) {
        if (server != lastServer) {
            lastServer = server
            accountModel.refresh()
        }
    }

    val pageBackdrop = rememberLayerBackdrop()
    var miniPlayerHeightPx by remember { mutableIntStateOf(0) }
    var navBarHeightPx by remember { mutableIntStateOf(0) }
    val showShellRoot = server.mode != ServerMode.UNSET && !showServerEditor &&
        !homeState.needsSignIn && homeState.gate == null
    val showTabsRoot = showShellRoot && !fullPage
    val showPlayerRoot = showShellRoot && accountPage != "account"
    val playback by playerModel.state.collectAsStateWithLifecycle()
    val hasActiveTrack = playback.track != null
    val dockHeight = (if (showPlayerRoot && hasActiveTrack) miniPlayerHeightPx else 0) +
        (if (showTabsRoot) navBarHeightPx else 0)
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val drawerWidthDp = (screenWidthDp * 0.82f).coerceAtMost(320.dp)
    val drawerWidthPx = with(density) { drawerWidthDp.toPx() }
    val drawerAnim = remember { Animatable(if (menuOpen) 1f else 0f) }
    LaunchedEffect(menuOpen) {
        drawerAnim.animateTo(
            targetValue = if (menuOpen) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 480f
            )
        )
    }
    val drawerVisible by remember { derivedStateOf { drawerAnim.value > 0.001f } }
    val drawerDragState = rememberDraggableState { dx ->
        if (drawerWidthPx > 0f) {
            val next = (drawerAnim.value + dx / drawerWidthPx).coerceIn(0f, 1f)
            appScope.launch { drawerAnim.snapTo(next) }
        }
    }
    fun settleDrawerClose(velocityPxPerSec: Float) {
        val shouldClose = velocityPxPerSec < -450f || drawerAnim.value < 0.72f
        val target = if (shouldClose) 0f else 1f
        if (shouldClose) menuOpen = false
        val initialVelocity = if (drawerWidthPx > 0f) {
            (velocityPxPerSec / drawerWidthPx).coerceIn(-12f, 12f)
        } else 0f
        appScope.launch {
            drawerAnim.animateTo(
                targetValue = target,
                initialVelocity = initialVelocity,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 480f
                )
            )
        }
    }
    val canvasScrollPhase = remember { mutableFloatStateOf(0f) }
    val canvasScrollScale = with(LocalDensity.current) { 340.dp.toPx() }
    val canvasScrollConnection = remember(canvasScrollScale) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (consumed.y != 0f) {
                    canvasScrollPhase.floatValue =
                        (canvasScrollPhase.floatValue - consumed.y / canvasScrollScale) % FullCanvasTurn
                }
                return Offset.Zero
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (canvasTheme == CanvasTheme.ASH_PLUM) MuifyColors.CanvasAshTop else MuifyColors.BaseCanvas)
            .onSizeChanged { rootHeightPx = it.height }
    ) {
    // Connected paper-push main shell: GPU-only translationX (zero per-frame recomposition)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { translationX = drawerAnim.value * drawerWidthPx }
            .then(
                if (showShellRoot && accountPage == "account") {
                    Modifier.background(MuifyColors.AccountCanvas)
                } else {
                    Modifier.ambientCanvasBackground(
                        moving = showShellRoot && canvasMoving,
                        theme = canvasTheme,
                        scrollPhase = { canvasScrollPhase.floatValue }
                    )
                }
            )
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (canvasMoving) Modifier.nestedScroll(canvasScrollConnection) else Modifier)
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    ) {
        val dockPad = with(LocalDensity.current) { dockHeight.toDp() }
        CompositionLocalProvider(LocalMuifyBackdrop provides pageBackdrop, LocalShellClearance provides dockPad) {
        Box(Modifier.fillMaxSize().layerBackdrop(pageBackdrop)) {
        CompositionLocalProvider(LocalBackdropCapture provides true) {
        Box(Modifier.fillMaxSize()) {
            if (server.mode == ServerMode.UNSET) {
                if (setupStep == "address") {
                    ServerAddressScreen(
                        initialUrl = server.url,
                        onConnected = applyServer,
                        onStandalone = applyStandalone,
                        onBack = { setupStep = "choice" },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    ServerModeChoiceScreen(
                        onUseServer = { setupStep = "address" },
                        onStandalone = applyStandalone,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else if (showServerEditor) {
                ServerAddressScreen(
                    initialUrl = server.url,
                    onConnected = applyServer,
                    onStandalone = applyStandalone,
                    onBack = { showServerEditor = false },
                    modifier = Modifier.fillMaxSize(),
                    standaloneLabel = "Use without a server"
                )
            } else if (homeState.needsSignIn) {
                SignedOutScreens(
                    serverLabel = server.url.substringAfter("://"),
                    onServerSettings = openServerEditor,
                    screen = authScreen,
                    busy = homeState.busy,
                    error = homeState.error,
                    authConfig = homeState.authConfig,
                    onShowLogin = { authScreen = "login"; homeModel.clearError(); homeModel.refreshAuthConfig() },
                    onShowSignup = { authScreen = "signup"; homeModel.clearError(); homeModel.refreshAuthConfig() },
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
                    modifier = Modifier.fillMaxSize(),
                    loader = playerModel.imageLoader,
                    saving = accountState.saving,
                    message = accountState.message,
                    error = accountState.error,
                    onUploadAvatar = accountModel::uploadAvatar
                )
                "settings" -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        Header(profileInitial, openSearch, toggleMenu, premium, onHome = { openPlace(0, null) }, showSearchIcon = false, linkLabel = "Search", onLink = openSearch)
                    }
                    if (!server.connected) StandaloneSettingsPage(
                        settings = server,
                        onChangeServer = openServerEditor,
                        modifier = Modifier.fillMaxSize()
                    ) else SettingsPage(
                        serverSection = {
                            ServerSettingsSection(server, onChangeServer = openServerEditor, onStandalone = applyStandalone)
                        },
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
                    onChangePassword = accountModel::changePassword,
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
                "jam" -> JamPage(
                    state = jamState,
                    loader = playerModel.imageLoader,
                    shareLink = playerModel::jamShareLink,
                    onBack = ::goBack,
                    onStart = playerModel::startJam,
                    onJoin = playerModel::joinJam,
                    onLeave = playerModel::leaveJam,
                    onEnd = playerModel::endJam,
                    onToggleGuestControl = playerModel::jamToggleGuestControl,
                    onSelectTrack = playerModel::jamSelectTrack,
                    onRemoveTrack = playerModel::jamRemoveTrack,
                    onAddTrack = playerModel::jamAddTrack,
                    onSearchSongs = {
                        focusSearch = true
                        openPlace(1, null)
                    },
                    modifier = Modifier.fillMaxSize()
                )
                "downloads" -> DownloadsScreen(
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
                    if (selectedTab == 0) {
                    ConnectedHomeScreen(
                        Modifier.fillMaxSize(), homeModel, playerModel.imageLoader,
                        playerModel::play, listState = homeListState, onSearch = openSearch,
                        onProfile = toggleMenu, premium = premium, profileInitial = profileInitial, avatarUrl = user?.avatarUrl,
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
                        },
                        standalone = !server.connected,
                        onConnectServer = openServerEditor,
                        playingTrack = playback.track,
                        isPlaying = playback.playing,
                        onTogglePlay = playerModel::toggle
                    )
                } else if (selectedTab == 2 && !server.connected) {
                    ServerRequiredScreen(
                        title = "Library needs a server",
                        body = "Your songs, playlists and favourites are stored on your Reso server. Connect one to see them here.",
                        onConnect = openServerEditor,
                        modifier = Modifier.fillMaxSize(),
                        header = {
                            Header(profileInitial, openSearch, toggleMenu, premium, onHome = { openPlace(0, null) },
                                showSearchIcon = false, linkLabel = "Search", onLink = openSearch)
                        }
                    )
                } else if (selectedTab == 2) {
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
                        onDownloads = { openPlace(2, "downloads") },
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
                        },
                        onCreatePlaylist = {
                            createPlaylistError = null
                            showCreatePlaylist = true
                        }
                    )
                } else {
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
                        onBindBack = { consumeSearchBack = it },
                        listState = searchListState,
                        jamRoom = jamState.room,
                        onAddToJam = playerModel::jamAddTrack,
                        onOpenJam = { jamSheetOpen = true },
                        onLeaveJam = playerModel::leaveJam,
                        playingTrack = playback.track,
                        isPlaying = playback.playing,
                        onTogglePlay = playerModel::toggle
                    )
                }
                }
            }
        }
        }
        }

        }
    }
        val overlayTrack = playback.track
        val effectiveNavPx = if (showTabsRoot) navBarHeightPx else 0
        val effectiveMiniPx = if (showPlayerRoot && overlayTrack != null) miniPlayerHeightPx else 0
        val overlayCollapsedTopPx = (screenHeightPx - effectiveNavPx - effectiveMiniPx).coerceAtLeast(1f)
        val miniBarVisible by remember {
            derivedStateOf { playerProgressState.floatValue < 0.45f }
        }
        val navBarVisible by remember {
            derivedStateOf { playerProgressState.floatValue < 0.999f }
        }
        var miniDragging by remember { mutableStateOf(false) }
        val miniSlideOffsetPx = remember { mutableFloatStateOf(0f) }
        var miniSlideJob by remember { mutableStateOf<Job?>(null) }
        val miniSwipeThresholdPx = with(density) { 68.dp.toPx() }
        val miniMaxDragPx = with(density) { 148.dp.toPx() }
        val miniSlideTravelPx = with(density) { 120.dp.toPx() }
        fun settleMiniHorizontal(velocityX: Float) {
            miniSlideJob?.cancel()
            val current = miniSlideOffsetPx.floatValue
            val goNext = current < -miniSwipeThresholdPx || velocityX < -550f
            val goPrev = current > miniSwipeThresholdPx || velocityX > 550f
            miniSlideJob = appScope.launch {
                if (goNext || goPrev) {
                    val exitTarget = if (goNext) -miniSlideTravelPx else miniSlideTravelPx
                    animate(
                        initialValue = current,
                        targetValue = exitTarget,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = 1100f
                        )
                    ) { v, _ -> miniSlideOffsetPx.floatValue = v }
                    if (goNext) playerModel.next() else playerModel.previous()
                    val enterStart = if (goNext) miniSlideTravelPx * 0.45f else -miniSlideTravelPx * 0.45f
                    miniSlideOffsetPx.floatValue = enterStart
                    animate(
                        initialValue = enterStart,
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = 750f
                        )
                    ) { v, _ -> miniSlideOffsetPx.floatValue = v }
                } else {
                    animate(
                        initialValue = current,
                        targetValue = 0f,
                        initialVelocity = velocityX.coerceIn(-2500f, 2500f),
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = 750f
                        )
                    ) { v, _ -> miniSlideOffsetPx.floatValue = v }
                }
            }
        }
        val readProgress: () -> Float = { playerProgressState.floatValue }
        val readMorphing: () -> Boolean = {
            val v = playerProgressState.floatValue
            v > 0.001f && v < 0.999f
        }
        val currentCollapsedTopPx by rememberUpdatedState(overlayCollapsedTopPx)

        val openSavedIn = {
            if (!server.connected || homeState.needsSignIn) {
                playerModel.favourite(homeModel::refresh)
            } else {
                libraryModel.loadPlaylistMemberships()
                savedInOpen = true
            }
        }

        if (showPlayerRoot && overlayTrack != null) {
            ExpandedPlayer(
                playback, playerModel.progress, playerModel.imageLoader,
                onDismiss = { animatePlayerTo(false) },
                onToggle = playerModel::toggle, onSeek = playerModel::seek,
                onPrevious = playerModel::previous, onNext = playerModel::next,
                onShuffle = playerModel::shuffle, onRepeat = playerModel::repeat,
                onFavourite = openSavedIn,
                onSave = playerModel::saveOnDevice, onQueueItem = playerModel::jumpTo,
                expandProgress = readProgress,
                collapsedTopPx = { currentCollapsedTopPx },
                onDragProgressDelta = { dy ->
                    playerAnimJob?.cancel()
                    playerProgressState.floatValue =
                        (playerProgressState.floatValue - dy / currentCollapsedTopPx).coerceIn(0f, 1f)
                },
                onDragProgressEnd = { velocityY ->
                    val open = playerProgressState.floatValue > 0.80f && velocityY <= 650f
                    animatePlayerTo(open, velocityY)
                },
                hideCoverArtwork = readMorphing,
                lyrics = playerModel.lyrics,
                onRetryLyrics = playerModel::retryLyrics,
                onOpenJam = { jamSheetOpen = true },
                jamActive = jamState.room != null,
                jamLabel = jamState.room?.let { "Open Jam · ${it.code} (${it.participantCount})" } ?: "Start / Join Jam"
            )
        }

        if (showPlayerRoot && overlayTrack != null && (miniBarVisible || miniDragging)) {
            val bottomOffsetDp = with(density) { effectiveNavPx.toDp() }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomOffsetDp)
                    .then(if (!showTabsRoot) Modifier.navigationBarsPadding() else Modifier)
                    .fillMaxWidth()
                    .onSizeChanged { if (it.height > 0) miniPlayerHeightPx = it.height }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var overX = 0f
                            var overY = 0f
                            val drag = awaitTouchSlopOrCancellation(down.id) { change, over ->
                                overX = over.x
                                overY = over.y
                                change.consume()
                            } ?: return@awaitEachGesture
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            tracker.addPosition(drag.uptimeMillis, drag.position)
                            val isHorizontal = abs(overX) >= abs(overY) && playerProgressState.floatValue <= 0.001f
                            if (isHorizontal) {
                                miniSlideJob?.cancel()
                                miniSlideOffsetPx.floatValue =
                                    (miniSlideOffsetPx.floatValue + overX).coerceIn(-miniMaxDragPx, miniMaxDragPx)
                                val finished = horizontalDrag(drag.id) { change ->
                                    val dx = change.positionChange().x
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    miniSlideOffsetPx.floatValue =
                                        (miniSlideOffsetPx.floatValue + dx).coerceIn(-miniMaxDragPx, miniMaxDragPx)
                                }
                                val velocityX = if (finished) tracker.calculateVelocity().x else 0f
                                settleMiniHorizontal(velocityX)
                            } else {
                                playerAnimJob?.cancel()
                                miniSlideJob?.cancel()
                                miniSlideOffsetPx.floatValue = 0f
                                miniDragging = true
                                val firstDy = overY
                                playerProgressState.floatValue =
                                    (playerProgressState.floatValue - firstDy / currentCollapsedTopPx).coerceIn(0f, 1f)
                                val finished = verticalDrag(drag.id) { change ->
                                    val dy = change.positionChange().y
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    playerProgressState.floatValue =
                                        (playerProgressState.floatValue - dy / currentCollapsedTopPx).coerceIn(0f, 1f)
                                }
                                miniDragging = false
                                val velocityY = if (finished) tracker.calculateVelocity().y else 0f
                                val open = playerProgressState.floatValue > 0.16f || velocityY < -350f
                                animatePlayerTo(open, velocityY)
                            }
                        }
                    }
            ) {
                MiniPlayer(
                    playback, playerModel.progress, playerModel.imageLoader,
                    onOpen = { animatePlayerTo(true) },
                    onToggle = playerModel::toggle,
                    onSeek = playerModel::seek,
                    onFavourite = openSavedIn,
                    hideArtwork = readMorphing,
                    hideProgressBar = { playerProgressState.floatValue > 0.001f },
                    transparentBackground = { playerProgressState.floatValue > 0.001f },
                    contentSlideOffsetPx = { miniSlideOffsetPx.floatValue },
                    jamActive = jamState.room != null,
                    onJam = { jamSheetOpen = true },
                    modifier = Modifier.graphicsLayer {
                        val p = playerProgressState.floatValue.coerceIn(0f, 1f)
                        translationY = -p * currentCollapsedTopPx
                        alpha = (1f - p / 0.42f).coerceIn(0f, 1f)
                    }
                )
            }
        }

        if (showPlayerRoot && overlayTrack != null) {
            MorphingPlayerArtwork(
                track = overlayTrack,
                loader = playerModel.imageLoader,
                progress = readProgress,
                collapsedTopPx = { currentCollapsedTopPx }
            )
        }

        if (showTabsRoot && navBarVisible) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { if (it.height > 0) navBarHeightPx = it.height }
                    .graphicsLayer {
                        translationY = playerProgressState.floatValue.coerceIn(0f, 1f) * navBarHeightPx.toFloat()
                    }
            ) {
                BottomNavigation(
                    selectedTab = selectedTab,
                    onTabSelected = { openPlace(it, null) },
                    onCreatePlaylist = {
                        createPlaylistError = null
                        showCreatePlaylist = true
                    }
                )
            }
        }
        // Dim scrim over the pushed-aside main shell while ProfileSidebarDrawer is open
        if (drawerVisible) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(Color.Black.copy(alpha = drawerAnim.value * 0.55f))
                    }
                    .draggable(
                        orientation = Orientation.Horizontal,
                        state = drawerDragState,
                        onDragStopped = { velocity -> settleDrawerClose(velocity) }
                    )
                    .clickable(interactionSource = menuDismiss, indication = null) { menuOpen = false }
            )
        }
    } // End connected paper-push main shell

        // Pre-composed full-height ProfileSidebarDrawer (kept off-screen when closed for zero frame-1 mount jump)
        if (showShellRoot) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(drawerWidthDp)
                    .then(
                        if (drawerVisible) {
                            Modifier.draggable(
                                orientation = Orientation.Horizontal,
                                state = drawerDragState,
                                onDragStopped = { velocity -> settleDrawerClose(velocity) }
                            )
                        } else Modifier
                    )
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = drawerAnim.value
                            translationX = if (p <= 0.001f) -drawerWidthPx - 100f else (p - 1f) * drawerWidthPx
                            alpha = if (p <= 0.001f) 0f else 1f
                        }
                ) {
                    ProfileSidebarDrawer(
                        account = accountState.account,
                        onProfile = { openPlace(selectedTab, "profile") },
                        onHistory = { openPlace(selectedTab, "history") },
                        onAccount = { openPlace(selectedTab, "account") },
                        onSettings = { openPlace(selectedTab, "settings") },
                        onLogout = { menuOpen = false; accountModel.logout(leaveAccount) },
                        modifier = Modifier.fillMaxSize(),
                        loader = playerModel.imageLoader,
                        onTheme = { themeDialogOpen = true }
                    )
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(1.dp)
                            .background(Color.White.copy(alpha = 0.08f))
                    )
                }
            }
        }

        if (showShellRoot && themeDialogOpen) {
            ThemeDialog(
                selected = canvasTheme,
                moving = canvasMoving,
                onMovingChange = { enabled ->
                    canvasMoving = enabled
                    appearancePreferences.edit().putBoolean("canvas_moving", enabled).apply()
                },
                onDismiss = { themeDialogOpen = false },
                onSelect = { theme ->
                    canvasTheme = theme
                    appearancePreferences.edit().putString("canvas_theme", theme.preferenceValue).apply()
                    themeDialogOpen = false
                    menuOpen = false
                }
            )
        }

        // Spotify-style Jam bottom sheet with smooth vertical popup animation
        AnimatedVisibility(
            visible = jamSheetOpen,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(180))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        jamSheetOpen = false
                    }
            )
        }
        AnimatedVisibility(
            visible = jamSheetOpen,
            enter = slideInVertically(animationSpec = tween(280)) { it },
            exit = slideOutVertically(animationSpec = tween(220)) { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            JamPage(
                state = jamState,
                loader = playerModel.imageLoader,
                shareLink = playerModel::jamShareLink,
                onBack = { jamSheetOpen = false },
                onStart = playerModel::startJam,
                onJoin = playerModel::joinJam,
                onLeave = playerModel::leaveJam,
                onEnd = playerModel::endJam,
                onToggleGuestControl = playerModel::jamToggleGuestControl,
                onSelectTrack = playerModel::jamSelectTrack,
                onRemoveTrack = playerModel::jamRemoveTrack,
                onAddTrack = playerModel::jamAddTrack,
                onSearchSongs = {
                    jamSheetOpen = false
                    if (playerProgressState.floatValue > 0.1f) animatePlayerTo(false)
                    focusSearch = true
                    openPlace(1, null)
                }
            )
        }

        // Spotify-style two-state swipeable "Saved in" sheet (half-expanded -> swipe up to full)
        val savedInTrack = playback.track
        if (savedInOpen && savedInTrack != null) {
            SavedInSheet(
                track = savedInTrack,
                liked = savedInTrack.favourite,
                likedBusy = playback.favouriteBusy,
                playlists = libraryState.playlists,
                playlistTrackKeys = libraryState.playlistTrackKeys,
                playlistBusyIds = libraryState.playlistBusyIds,
                loader = playerModel.imageLoader,
                onToggleLiked = { playerModel.favourite(homeModel::refresh) },
                onTogglePlaylist = { playlist, add ->
                    libraryModel.setTrackInPlaylist(playlist.id, savedInTrack, add)
                },
                onNewPlaylist = {
                    pendingAddToNewPlaylistTrack = savedInTrack
                    createPlaylistError = null
                    showCreatePlaylist = true
                },
                onDismiss = { savedInOpen = false }
            )
        }

        // Spotify-style Create Playlist bottom sheet with smooth slide-up animation
        AnimatedVisibility(
            visible = showCreatePlaylist,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(180))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        if (!createPlaylistBusy) showCreatePlaylist = false
                    }
            )
        }
        AnimatedVisibility(
            visible = showCreatePlaylist,
            enter = slideInVertically(animationSpec = tween(260)) { it },
            exit = slideOutVertically(animationSpec = tween(200)) { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(Color(0xFF120E18))
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 22.dp)
                    .padding(top = 10.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .width(40.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.24f))
                    )
                }
                Text("Create playlist", color = Foreground, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Give your playlist a name. It is saved to your account.",
                    color = Muted,
                    fontSize = 13.sp
                )
                OutlinedTextField(
                    value = createPlaylistName,
                    onValueChange = { if (it.length <= 80) createPlaylistName = it },
                    singleLine = true,
                    placeholder = { Text("My playlist", color = Muted.copy(alpha = 0.55f)) },
                    enabled = !createPlaylistBusy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Foreground,
                        unfocusedTextColor = Foreground,
                        focusedContainerColor = Color(0xFF1B1524),
                        unfocusedContainerColor = Color(0xFF1B1524),
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                        cursorColor = Accent
                    )
                )
                createPlaylistError?.let { err ->
                    Text(err, color = Accent, fontSize = 12.sp)
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable(enabled = !createPlaylistBusy) {
                                pendingAddToNewPlaylistTrack = null
                                showCreatePlaylist = false
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Cancel", color = Foreground, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                    Button(
                        enabled = !createPlaylistBusy && createPlaylistName.isNotBlank(),
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = Color.White,
                            disabledContainerColor = Accent.copy(alpha = 0.35f),
                            disabledContentColor = Color.White.copy(alpha = 0.6f)
                        ),
                        onClick = {
                            createPlaylistBusy = true
                            createPlaylistError = null
                            libraryModel.createPlaylist(createPlaylistName) { result ->
                                createPlaylistBusy = false
                                result.onSuccess { created ->
                                    createPlaylistName = ""
                                    showCreatePlaylist = false
                                    val toAdd = pendingAddToNewPlaylistTrack
                                    pendingAddToNewPlaylistTrack = null
                                    if (toAdd != null) {
                                        libraryModel.setTrackInPlaylist(created.id, toAdd, add = true)
                                    } else {
                                        openPlace(2, null)
                                        libraryCategory = "Playlists"
                                    }
                                }.onFailure { err ->
                                    createPlaylistError = err.message ?: "Could not create playlist."
                                }
                            }
                        }
                    ) {
                        Text(
                            if (createPlaylistBusy) "Creating…" else "Create",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun PlayerHost(
    playerModel: PlaybackViewModel,
    onLibraryChanged: () -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onOpenJam: (() -> Unit)? = null,
    jamRoom: JamRoomState? = null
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
            onSave = playerModel::saveOnDevice, onQueueItem = playerModel::jumpTo,
            onOpenJam = onOpenJam,
            jamLabel = jamRoom?.let { "Open Jam · ${it.code} (${it.participantCount})" } ?: "Start / Join Jam"
        )
    }
}

@Composable
fun Header(initial: String = "N", onSearch: () -> Unit = {}, onProfile: () -> Unit = {}, premium: Boolean = true, onHome: () -> Unit = {}, onBell: (() -> Unit)? = null, showSearchIcon: Boolean = true, linkLabel: String? = null, onLink: (() -> Unit)? = null, avatarUrl: String? = null, avatarLoader: coil.ImageLoader? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (premium) Accent else MuifyColors.Placeholder)
                .clickable(onClick = onProfile),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initial,
                color = if (premium) MuifyColors.OnAccent else Foreground,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            if (!avatarUrl.isNullOrBlank() && avatarLoader != null) {
                coil.compose.AsyncImage(
                    model = avatarUrl,
                    imageLoader = avatarLoader,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (linkLabel != null && onLink != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                linkLabel,
                color = Color(0xFFCECECE),
                fontSize = 12.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onLink).padding(horizontal = 8.dp, vertical = 8.dp)
            )
        } else if (onBell != null) {
            Spacer(Modifier.width(4.dp))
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
                        .size(7.dp).clip(CircleShape).background(Accent)
                )
            }
        } else if (showSearchIcon) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = "Search",
                tint = Foreground,
                modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onSearch).padding(8.dp)
            )
        }

        Spacer(Modifier.weight(1f))

        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onHome),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(R.drawable.reso_wordmark_r),
                contentDescription = "R",
                modifier = Modifier.size(21.dp)
            )
            Text(
                text = "eso",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
                color = Foreground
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
            color = Accent,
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
                color = Accent,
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
                MuifyColors.Surface,
                RoundedCornerShape(17.dp)
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(122.dp)
                .background(
                    MuifyColors.Placeholder,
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
fun JammingComingSoonScreen(
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
    onProfile: () -> Unit = {},
    premium: Boolean = true,
    profileInitial: String = "M",
    onHome: () -> Unit = {}
) {
    Column(
        modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(bottom = LocalShellClearance.current)
    ) {
        Header(
            initial = profileInitial,
            onSearch = onSearch,
            onProfile = onProfile,
            premium = premium,
            onHome = onHome,
            showSearchIcon = false,
            linkLabel = "Search",
            onLink = onSearch
        )
        Box(
            Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 24.dp)
            ) {
                Box(
                    Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MuifyColors.Surface)
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_jamming),
                        contentDescription = "Jamming",
                        tint = Accent,
                        modifier = Modifier.size(48.dp)
                    )
                }
                Text(
                    "Jamming",
                    color = Foreground,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Accent.copy(alpha = 0.14f))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        "Coming soon",
                        color = Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    "Listen together with friends in real time.",
                    color = Muted,
                    fontSize = 14.sp
                )
            }
        }
    }
}

@Composable
fun BottomNavigation(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    onCreatePlaylist: () -> Unit = {}
) {
    val tabs = listOf(
        "Home" to R.drawable.ic_nav_home,
        "Search" to R.drawable.ic_nav_search,
        "Library" to R.drawable.ic_nav_library
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MuifyColors.BottomNav.copy(alpha = 0.86f))
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, (title, iconRes) ->
                val selected = index == selectedTab
                val color = if (selected) Accent else MuifyColors.Muted.copy(alpha = 0.78f)
                BounceNavItem(
                    label = title,
                    color = color,
                    selected = selected,
                    onClick = { onTabSelected(index) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = title,
                        tint = color,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            BounceNavItem(
                label = "Create",
                color = MuifyColors.Muted.copy(alpha = 0.88f),
                selected = false,
                onClick = onCreatePlaylist,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "Create playlist",
                    tint = MuifyColors.Muted.copy(alpha = 0.88f),
                    modifier = Modifier.size(27.dp)
                )
            }
        }
    }
}

@Composable
private fun BounceNavItem(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pulse = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.82f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "navPressScale"
    )
    Column(
        modifier = modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    scope.launch {
                        pulse.snapTo(0.82f)
                        pulse.animateTo(
                            1.14f,
                            animationSpec = spring(dampingRatio = 0.45f, stiffness = 900f)
                        )
                        pulse.animateTo(
                            1f,
                            animationSpec = spring(dampingRatio = 0.55f, stiffness = 600f)
                        )
                    }
                    onClick()
                }
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.graphicsLayer {
                val s = pressScale * pulse.value
                scaleX = s
                scaleY = s
            }
        ) {
            icon()
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            color = color,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
fun MuifyLogo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.muify_icon),
        contentDescription = "Reso",
        modifier = modifier.clip(RoundedCornerShape(7.dp))
    )
}


