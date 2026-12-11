# Muify Android UI technical specification

This document describes the **live** Jetpack Compose UI in `app/src/main/java/com/example/muify` on the current branch (`UI_Improvement`). Sizes, colors, copy, transitions, and behavior are taken directly from the composables, not from mockups.

There is no shared design-token file yet—each screen declares its own private `Color` constants following a unified **obsidian + emerald-green** system (`#000000`, `#1ED760`, `#CECECE`, `#FFFFFF`). `MaterialTheme` uses the default Material 3 theme with system sans-serif typography.

## Window chrome, splash, and insets

- **Theme (`res/values/themes.xml`)**: `Theme.Muify` (`android:style/Theme.Material.NoActionBar`), window background `#000000`, navigation bar `#0A0F0C`, light status/nav icons off, contrast enforcement off.
- **Splash (`res/values/splash.xml`)**: `Theme.Muify.Starting` (`androidx.core:core-splashscreen:1.0.1`), `#000000` background, `#000000` status bar, `#0A0F0C` nav bar, `@drawable/muify_mark` animated icon, transitions to `Theme.Muify`.
- **Edge-to-edge (`MainActivity.kt`)**: Calls `enableEdgeToEdge` with `SystemBarStyle.dark(Color.TRANSPARENT)` for the status bar and `SystemBarStyle.dark(0xFF0A0F0C)` for the navigation bar.
- **Single inset + docked bottom shell model**:
  - Root `MuifyApp` draws `muifyTopWashBackground(...)` behind the entire viewport, then applies `statusBarsPadding()` and horizontal `WindowInsets.safeDrawing` to the content layer.
  - `MiniPlayer` and `BottomNavigation` are **full-width docked bars** aligned to `BottomCenter` (not floating glass pills). Their combined measured height is published through `LocalShellClearance`, and scrollable screens pad their bottom by `LocalShellClearance.current`.
  - `ExpandedPlayer` and `MorphingPlayerArtwork` are **pre-composed in the root overlay** (not a separate `Dialog`) and positioned off-screen (`translationY = 10000f, alpha = 0f`) when collapsed so they intercept zero touches and open with zero frame-1 mount hitch. `ExpandedPlayer` applies its own `WindowInsets.safeDrawing`.

---

## 1. Color palette, ambient top wash & flat surfaces

| Role | Hex / Value | Where it is used |
|------|-------------|------------------|
| Base app / player canvas | `#000000` | `Background`, `BackgroundBottom`, `playerBackground`, `ink`, Library, Downloads, `Theme.Muify` |
| Primary accent | `#1ED760` | `Accent`, `pink`, `playerAccent`, `browseAccent`, `accent`, active nav tab, Play/Pause CTA, waveform played bars, active chips, liked heart |
| Text / icons on `#1ED760` | `#000000` | Primary buttons (`Get Started`, `Sign in`, `Save`, Play/Pause CTA, Album Play), active chips, premium avatar initial |
| Primary foreground text | `#FFFFFF` | `Foreground`, `paper`, `playerText`, `browseText` |
| Secondary / muted text | `#CECECE` | `Muted`, `mist`, `playerMuted`, `browseMuted`, inactive nav icons (`72%` alpha) |
| Surface / card | `#101814` | `Surface`, Home `HomePanel`, Auth card, Account/Settings/History cards, `BrowseAllTile` base |
| Heavy docked surface | `#111914` | `FlatHeavyFill`, `MiniPlayer` background |
| Bottom navigation bar | `#0A0F0C` | `BottomNavigation`, system `navigationBarColor` |
| Raised placeholder / art fallback | `#16221B` | Home/library/history/search art fallback, search skeletons, disabled Save button |
| Circular transport / fav button fill | `#161C18` / `#181E1A` | `ExpandedPlayer` prev/next circles (`52.dp`), favourite circle (`44.dp`) |
| Outlined circular header button | `#132219` (`65%` alpha) + white `32%` `1.dp` border | `ExpandedPlayer` collapse/more buttons, `SearchScreen` menu/search buttons (`46.dp`) |
| Flat chip surface (`muifyGlass`) | `#141E18` (`78%` alpha) + white `11%` `1.dp` border | Quick Explore pills, Library pills, ProfileMenu, Log In pill |
| Search pill field fill | White `10%` unfocused / `12%` focused | `SearchField` (borderless unfocused, white `14%` focused) |
| Discover tag chips | White `9%` | `"Discover Something New"` wrapped pills on Search |
| Expanded player gradient | `#0B351D` → `#000000` | `ExpandedPlayer` vertical gradient (interpolates from `#111914` during swipe-up) |
| Up Next sheet surface | `#040A07` | `PlayerBottomCard` edge-to-edge dark obsidian-emerald surface |
| Overflow / account menu | `#121C16` | Expanded player `More` dropdown, `AccountScreens` menu |
| Recommended hero card | `#14281C` (artist/time `#CECECE`) | `RecommendedCard` |
| Profile stat tiles | `#13241A` (Songs, Plays), `#102A1E` (Likes) | `ProfilePage` |
| Membership gate card | `#0E2B1A` → `#08140D` | `SubscriptionGate` |
| Welcome background | `#000000` with radial `#0E4224` → `#072112` → transparent | `WelcomeScreen` |
| Hairlines / dividers | White `8–14%` | List dividers, bar top hairlines, subtle borders |

### Scroll-linked forest-emerald top wash (`Modifier.muifyTopWashBackground`)
Defined in `MainActivity.kt`:
- Draws solid `#000000` first, then (only when `showGlow()` is true) translates a deep forest-emerald top wash upward by `-scrollOffsetPx()`:
  - Vertical gradient (`0..74%` viewport height): `#0D3D22 (86%) → #0A301A (66%) → #072212 (44%) → #05170C (24%) → #030D07 (11%) → #010603 (4%) → Transparent`.
  - Overlaid top-left radial glow (`center = 18% width, 0`): `#1ED760 (22%) → #0F4A28 (16%) → #061E10 (6%) → Transparent`.
- **Where it appears**:
  - **Home** (`selectedTab == 0`) and **Search** (`selectedTab == 1`): driven by `homeListState` and `searchListState`, scrolling smoothly up into pure `#000000` black as you scroll down.
  - **Album Detail (`AlbumDetailPage`)**: shell wash is turned off; `AlbumDetailPage` draws its own tighter scroll-linked emerald wash (`52%` height, `1.35×` scroll fade) that scrolls off into pure `#000000` black.
  - **Library (`selectedTab == 2`) & Downloads (`selectedTab == 3`)**: **No green top wash** — pure `#000000` dark background.

### Flat dark surfaces (`Modifier.muifyGlass`)
Defined in `MainActivity.kt`:
- Replaced frosted blur with a crisp flat dark surface for performance and contrast: `clip(shape).background(if (heavy) FlatHeavyFill else FlatChipFill).border(1.dp, FlatBorder, shape)`.

---

## 2. Typography, marquee, and spacing

No custom type scale—uses Material 3 default system font.

| Use | Size / weight |
|-----|---------------|
| Screen titles (Downloads, Settings, Account, History) | `32.sp` Bold or SemiBold |
| Library / Profile / Recently Played titles | `28.sp` Bold or SemiBold |
| Album detail title | `26.sp` Bold |
| Hero card / Swiped player bar title | `22.sp` Bold |
| Expanded player title | `21.sp` Bold |
| Section titles / Header wordmark / Up Next heading | `20.sp` Bold |
| Search centered header title | `18.sp` SemiBold |
| Song row title | `15.sp` Regular/SemiBold/Bold |
| Mini player title / Expanded artist | `14.sp` Medium / Regular |
| Song row subtitle / chip labels | `12–13.sp` `#CECECE` |
| Bottom nav labels | `10.sp` SemiBold (selected) / Normal |
| Eyebrow labels | `11.sp` Medium, `1.2–1.6.sp` tracking (`PLAYING FROM PLAYLIST`, membership kicker) |

- **Horizontal page padding**: `18.dp` on Home and Expanded Player, `16.dp` on Search/Library/Downloads/Album/Account/Settings/Profile/History.
- **Overflow & marquee**: Standard rows use `maxLines = 1, overflow = TextOverflow.Ellipsis`. Player titles/artists and `PLAYING FROM` source use `MarqueeText` (`MarqueeText.kt`, `basicMarquee`, `22.dp/s`, `144.dp` spacing, continuous loop).

---

## 3. Header, logo, and profile menu

- `MuifyLogo` draws `R.drawable.muify_mark` (used beside `"Muify"` in `Header` at `28.dp`, and on splash/subscription gate).
- `Header` (`MainActivity.kt`, height `44.dp`):
  - **Leading**: `28.dp` `MuifyLogo` + `8.dp` gap + `"Muify"` (`20.sp` Bold, `-0.4.sp` tracking, `#FFFFFF`). Tapping returns to Home (`openPlace(0, null)`).
  - **Trailing action**:
    - Home: `40.dp` circular `Icons.Outlined.Search` icon beside the profile avatar (`showSearchIcon = true`; Home fake search bar and `"History"` text link are removed).
    - Library, Downloads & Settings: `"Search"` text link (`12.sp`, `#CECECE`).
  - **Profile avatar**: `30.dp` circle, fill `#1ED760` if `premium` else `#18241D`, centered initial (`13.sp` Bold `#000000` when premium, else `#FFFFFF`). **No PREMIUM pill in the header.**
- `ProfileMenu` (`AccountScreens.kt`): `268.dp` wide, `muifyGlass(RoundedCornerShape(22.dp))`, `16.dp` padding, anchored `TopEnd` (`top = 44.dp, end = 12.dp`). Shows display name, `@username`, `PremiumBadge`, divider, and rows: **Profile**, **Account & membership**, **Settings**, **Log out** (`#1ED760`, immediate logout).

---

## 4. App shell, bottom navigation & player morph architecture

`MuifyApp` (`MainActivity.kt`) layers (bottom to top):
1. **Page content**: Signed-out screens **or** `accountPage` overlay (`profile`, `settings`, `account`, `history`, `recent`, `genres`, `album`) **or** active tab (`0` Home, `1` Search, `2` Library, `3` Downloads).
2. **`ProfileMenu`** overlay (when open).
3. **`ExpandedPlayer`** (pre-composed whenever a track is loaded; off-screen at `translationY = 10000f, alpha = 0f` when collapsed, slides up via GPU `graphicsLayer` as `playerProgressState` goes `0f → 1f`).
4. **`MiniPlayer`** (wrapped in a **stationary** `pointerInput` gesture `Box` anchored above `BottomNavigation` so vertical drags have zero coordinate feedback loop and never cancel mid-drag; visual `MiniPlayer` translates up by `-p * collapsedTopPx` and fades out over `0..0.42`).
5. **`MorphingPlayerArtwork`** (GPU-only shared-artwork morph from `MiniPlayer`'s `42.dp` `4.dp`-rounded thumb to `ExpandedPlayer`'s full-width `24.dp`-rounded cover art via `TransformOrigin(0f, 0f)`, `scaleX/Y`, `translationX/Y`).
6. **`BottomNavigation`** (layered above `ExpandedPlayer` and translated smoothly downward by `p * navBarHeightPx` as the player opens).

- **Gesture & spring physics**:
  - Driven by a synchronous `MutableFloatState` (`playerProgressState`) + `derivedStateOf` visibility flags and lambda getters (`() -> Float`, `() -> Boolean`) read only inside `graphicsLayer` / `drawBehind` (zero per-frame recomposition or layout passes).
  - Snap animation uses `spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 750f)` with fling `initialVelocity` continuation.

**BottomNavigation** (`MainActivity.kt`):
- Docked full-width bar, `#0A0F0C` fill, `1.dp` top white `8%` hairline, `navigationBarsPadding()`, content height `46.dp`, `verticalAlignment = Alignment.Bottom` (`padding(top = 6.dp, bottom = 1.dp)`).
- Four equal tabs: **Home**, **Search**, **Library**, **Downloads**. Icon `21.dp`, `1.dp` gap, label `10.sp`. Selected tint `#1ED760`, unselected `#CECECE` at `72%` alpha.

---

## 5. Home & Album detail (`ConnectedHomeScreen.kt`)

`LazyColumn` with `contentPadding = PaddingValues(start = 18.dp, top = 8.dp, end = 18.dp, bottom = 24.dp + LocalShellClearance.current)` and `18.dp` spacing.

Order of items (unique keys required):
1. `header` — `Header` with `MuifyLogo`, Search icon, and profile avatar.
2. `connection` — Only when `state.error != null && !state.needsSignIn`.
3. `hero` — First **8** recommended tracks in `HomeHeroCarousel` (`145.dp` tall, `#14281C` fill, 48% art / 52% text).
4. `quick-explore` — 4 equal `36.dp` pills (`Songs`, `Albums`, `Artists`, `Playlists`) that open Library directly to that category.
5. `albums` — **Albums** (`HomeAlbums`, replacing Browse by Genre): Horizontal `LazyRow` (`12.dp` gap) of up to 12 albums derived from the user's listening history (`recent`) with library fallback (excluding single-track self-titled singles). Prefetches the first 6 albums' full tracklists in the background via `AlbumTracksCache` (`YouTubeMusicClient.shared.albumTracks`). Tapping opens `AlbumDetailPage` (`accountPage = "album"`).
6. `recent-title` + `recent-played` — First **12** unique plays from `GET /api/history` (`112.dp` square cards). Chevron opens `RecentlyPlayedPage`.
7. `empty-shelf` — Only when all sections are empty.
8. `recommended-title` + `HomeTrackRow`s — Up to 20 tracks.

### Album detail page (`AlbumDetailPage`)
- Scrollable `LazyColumn` with its own scroll-linked emerald top wash fading cleanly to `#000000`.
- Top bar: circular `38.dp` dark back button (left), centered `224.dp` rounded (`10.dp`) album cover, circular `38.dp` overflow button (right).
- Album title (`26.sp` Bold), `22.dp` circular artist thumbnail + artist name (`14.sp` SemiBold), `"Album · N songs"` metadata (`13.sp` `#CECECE`).
- Action row: mini album art preview (`28×36.dp`), Save (`AddCircleOutline`), Download (`ArrowCircleDown`), Share (`Share`) on the left; `#1ED760` Shuffle icon + `52.dp` `#1ED760` circular Play button (black `30.dp` Play icon) on the right.
- Tracklist rows loaded immediately from `AlbumTracksCache` (or fetched via `YouTubeMusicClient.shared.albumTracks` and cached). Clicking any track plays the album queue from that index.

---

## 6. Search (`BrowseScreens.kt`)

Padding horizontal `16.dp`, top `8.dp`, bottom `LocalShellClearance.current`. Shares `searchListState` with `MainActivity` to drive the scroll-to-black top wash.

Two modes via `atTop = focused || query.isNotBlank() || category != "All"`:
- **Discover (`!atTop`)**:
  - **Custom header (`52.dp`)**: `46.dp` outlined circular menu button (`Icons.AutoMirrored.Outlined.Sort`, opens profile menu) on left, centered `"Search"` (`18.sp` SemiBold), `46.dp` outlined circular search button on right (focuses input + opens keyboard).
  - **`SearchField`**: Full-pill (`CircleShape`) `OutlinedTextField`, borderless unfocused (`Color.White.copy(alpha = 0.10f)` fill, `0.12f` + `14%` border when focused), leading `22.dp` thin white search icon, placeholder `"What do you want to listen to?"` (`15.sp`), `#1ED760` cursor, trailing Clear button when non-empty.
  - **`SearchDiscover`**:
    1. **Discover Something New** (`20.sp` Bold): Wrapped `FlowRow` (`10.dp` gaps) of soft `CircleShape` pills (`Color.White.copy(alpha = 0.09f)`): `Reggae`, `Pop`, `Jazz`, `Peaceful`, `Soothing`, `Soft`, `Hip Hop`. Tap searches immediately.
    2. **Browse all** (`20.sp` Bold): 2-column grid (`12.dp` gaps) of `118.dp`-tall `RoundedCornerShape(16.dp)` cards with dedicated offline photographic drawables (`res/drawable-nodpi/browse_*.jpg`), dark bottom scrim, and bottom-left white `15.sp` SemiBold labels: **Live Events** (with top-right white `"New"` pill badge), **Desi**, **Love**, **Instrumental**, **Acoustic**, **Chill**, **Hip Hop**, **Workout**. Tap searches that category.
    3. **Recent Searches** (when non-empty): Saved terms with `"Clear"` action.
- **Results (`atTop`)**:
  - `SearchField` moves to the top, followed by `SearchResultHeader` pill chips (`All`, `Songs`, `Albums`, `Artists`, `Playlists` — selected `#1ED760` with black text, unselected `muifyGlass(CircleShape)`).
  - Blank query shows up to 20 cached `rememberedSongs`; active query shows Top Result, Songs, Artists, Albums.

---

## 7. Library (`LibraryScreen.kt`)

Pure `#000000` dark background (no green top wash). Real backend data only (never `sampleHomeData`).
- **Header**: `Header` with `"Search"` text link.
- **Menu**: `"Library"` (`28.sp` Bold), 4 equal `36.dp` pills (**Playlists**, **Albums**, **Artists**, **Songs**), `LibraryMenuRow`s (**Liked Songs**, **Downloads**, **Recently Played**), and `"Your Playlists"`.
- **Albums list**: Shows `52.dp` rounded album artwork thumbnails alongside album name and song count; tapping opens `AlbumDetailPage`.
- **Back links & liked hearts**: `#1ED760`.

---

## 8. Downloads (`BrowseScreens.kt`)

Pure `#000000` dark background (no green top wash).
- `Header` with `"Search"` link, `"Downloads"` (`32.sp` Bold), description, filter pills (`All`, `Queued`, `Downloading`, `Failed`, `On device`), and download rows with `#1ED760` progress bar.

---

## 9. Player (`PlayerUi.kt` & `MarqueeText.kt`)

### Mini player (`MiniPlayer`)
- Docked full-width `#111914` bar with `1.dp` top white `8%` hairline (becomes transparent during swipe-up morph while `ExpandedPlayer` rises behind it).
- Row (`padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 5.dp)`): `42.dp` artwork (`4.dp` corner, hidden while `MorphingPlayerArtwork` is active), `12.dp` gap, `MarqueeText` title (`14.sp` Medium white) + subtitle (`#CECECE` `12.sp`), `40.dp` Favourite heart (`#1ED760` when liked), `40.dp` Play/Pause icon (`26.dp` white).
- Bottom edge: `1.2.dp` hairline `PlaybackSeekBar` (`#1ED760` played line) that **hides instantly** (`alpha = 0f`) the moment swipe-up begins (`progress > 0.001f`).

### Expanded player (`ExpandedPlayer`)
- Background: vertical gradient `#0B351D` → `#000000` (interpolating smoothly from `#111914` during swipe-up), `WindowInsets.safeDrawing`, horizontal padding `18.dp`, bottom padding `12.dp`.
- **Header (`52.dp`, `8.dp` top spacer)**:
  - Left: `46.dp` outlined circular button (`#132219` `65%` + white `32%` `1.dp` border) with `22.dp` down chevron (`"Close player"`).
  - Center: `"PLAYING FROM PLAYLIST"` / `"PLAYING FROM ALBUM"` / `"PLAYING FROM"` (`11.sp`, `#CECECE`, `1.2.sp` tracking) + `MarqueeText` source (`16.sp` SemiBold white).
  - Right: matching `46.dp` outlined circular button with `20.dp` `MoreVert` + `#121C16` dropdown (`"Save on this device"` / `"Saving"` / `"Saved on this device"`).
- **Artwork**: Full column width `screenWidth - 36.dp` square with `24.dp` rounded corners (in `phoneOnly` builds with `BuildConfig.PLAYER_TERMINAL_MODE = true`, replaced by `PlaybackTerminalView` showing live playback/latency/cache logs).
- **Title row (`22.dp` below art)**: `MarqueeText` title (`21.sp` Bold white) + `4.dp` gap + `MarqueeText` artist (`14.sp` `#CECECE`) on the left; `44.dp` circular dark Favourite button (`#181E1A` fill, white `8%` border, `21.dp` heart in `#1ED760` when liked else white) on the right.
- **Waveform seek bar (`WaveformSeekBar`, `18.dp` below title)**:
  - `56.dp` tall canvas with 44 deterministic organic vertical pill bars (`3.2.dp` stroke, `StrokeCap.Round`) per track. Played bars `#1ED760`, buffered white `22%`, unplayed white `13%`. Supports both tap-to-seek and horizontal drag scrubbing.
  - Live timestamps (`12.sp` `#CECECE`) `8.dp` below (`position` left, `duration` right).
- **Transport row (`SpaceBetween`, `18.dp` top padding)**:
  - Shuffle (`44.dp` target, `24.dp` icon, `#1ED760` when active).
  - Previous: `52.dp` dark circle (`#161C18`) with `24.dp` white `Icons.Filled.SkipPrevious`.
  - Play/Pause: `68.dp` `#1ED760` circle (`0.95f` press scale) with `32.dp` **black** `Icons.Filled.Pause` / `PlayArrow`.
  - Next: `52.dp` dark circle (`#161C18`) with `24.dp` white `Icons.Filled.SkipNext`.
  - Repeat (`44.dp` target, `24.dp` icon, `#1ED760` when active).
- **Bottom Up Next indicator (`22.dp` below transport)**: Centered `40.dp × 4.dp` white `36%` pill handle (tappable to open Up Next; swiping up anywhere on the player page also opens Up Next).

### Up Next sheet (`PlayerBottomCard`) & compact bar (`SwipedPlayerBar`)
- **Completely hidden (`peekPx = 0f`, `alpha = 0f`)** while on the Player page so nothing overlaps the transport controls.
- **Sheet container**: Edge-to-edge (`fillMaxWidth()`, `#040A07` background, no outer box border, no segmented tabs). Opens smoothly via spring (`stiffness = 650f`) when swiping up anywhere on the player page or tapping the bottom handle.
- **Header**: Centered `40×4.dp` white `36%` grab handle, bold `"Up Next"` (`20.sp`) on left, `Icons.AutoMirrored.Outlined.PlaylistAdd` (`24.dp` white) on right.
- **Queue rows (`LazyColumn`, `14.dp` spacing)**: `48.dp` rounded (`6.dp`) artwork, `15.sp` SemiBold white title, `13.sp` `#CECECE` `"artist • m:ss"`, trailing `22.dp` `Icons.Outlined.DragHandle` (`=` icon, white `70%`).
- **Compact header (`SwipedPlayerBar`)**: Fades in as `expand` goes `0.4 → 1.0`. `68.dp` art (`8.dp` corner), `22.sp` Bold title, `13.sp` subtitle, `40.dp` white play/pause (`light = true`), and hairline beside-times seek bar.

---

## 10. Auth & membership (`AuthScreens.kt`)

- **Welcome (`WelcomeScreen`)**: Pure `#000000` base with radial deep forest-emerald glow (`#0E4224` → `#072112` → transparent). `"Get Started"` pill (`52.dp`, `#1ED760` fill, `#000000` SemiBold text), `"Log In"` pill (`52.dp`, `muifyGlass(RoundedCornerShape(26.dp))`).
- **Login / Signup (`AuthCard`)**: Centered `#101814` card (`32.dp` corner), `48.dp` `#1ED760` submit pill with `#000000` text, footer toggle link in `#1ED760`.
- **Subscription gate (`SubscriptionGate`)**: `#0E2B1A` → `#08140D` gradient card (`#1ED760` `15%` border), `#1ED760` accents.

---

## 11. Profile, account, settings, history (`AccountScreens.kt`)

- **ProfilePage**: `72.dp` `#1ED760` avatar, display name, `@username` + `#1ED760` `PremiumBadge`, three `StatTile`s (`#13241A`, `#102A1E`, `#13241A`), `ActionRow`s (`Settings`, `Listening history`, `Log out`).
- **AccountPage** (`fullPage`): `#101814` card, `#1ED760` Save pill (black text).
- **SettingsPage**: `Header` with `"Search"` link, `#101814` cards, pinned bottom Save pill (`#1ED760` with black text, disabled `#16221B`).
- **HistoryPage** (`fullPage`, nav hidden, mini player kept): `#101814` rows with `48.dp` artwork (`#16221B` fallback).

---

## 12. Constraints & invariants for any redesign

- Keep **one** `statusBarsPadding()` + horizontal `safeDrawing` inset on `MuifyApp` and pass bottom clearance via `LocalShellClearance`. `ExpandedPlayer` manages its own `safeDrawing` inset.
- Keep `MiniPlayer` swipe-up `pointerInput` on a **stationary** wrapper `Box` (never on a translating `graphicsLayer` node) and keep `ExpandedPlayer` / `MorphingPlayerArtwork` pre-composed off-screen when collapsed to prevent frame-1 jumps.
- Keep `MorphingPlayerArtwork` target size/position/corners (`screenWidth - 36.dp`, `24.dp` radius) synced with `ExpandedPlayer` cover art.
- Keep `Home` free of a top loading bar and offline connection banner (`filesDir/home.json` cache).
- `Recently Played` on Home must come from `GET /api/history`, never `ServerHome.recent`.
- Keep Library and Downloads pure `#000000` dark (no green top wash).
- Keep `HomeContent`, `HomeState`, and `SearchScreen` new parameters at the **end with defaults** so `HomeScrollTest` and `MusicSearchTest` positional calls keep compiling.
- Never feed `sampleHomeData` into Library.

---

## 13. Source map

| UI area | File |
|---------|------|
| Window, `muifyTopWashBackground`, `muifyGlass`, `Header`, `BottomNavigation`, `MuifyLogo`, player morph shell | `MainActivity.kt` |
| Home, `HomeAlbums`, `AlbumDetailPage`, `AlbumTracksCache`, genres (`allGenres`), recently played page | `ConnectedHomeScreen.kt` |
| Search (`SearchField`, `SearchDiscover`, `BrowseAllTile`), downloads | `BrowseScreens.kt` |
| Library | `LibraryScreen.kt` |
| Mini player, expanded player, `WaveformSeekBar`, `MorphingPlayerArtwork`, Up Next sheet, swiped bar | `PlayerUi.kt` |
| Continuous scrolling player text | `MarqueeText.kt` |
| Welcome, login/signup, membership gate | `AuthScreens.kt` |
| Profile menu, profile, account, settings, history, `PremiumBadge` | `AccountScreens.kt` |
| Playback diagnostics terminal (mounted in `phoneOnly`) | `AttemptTerminal.kt` |
| Browse all category thumbnails (`browse_*.jpg`) & genre photos (`genre_*.jpg`) | `app/src/main/res/drawable-nodpi/` |
| Custom back stack & navigation rules | `docs/NAVIGATION.md` |
