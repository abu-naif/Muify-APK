# Muify Android UI technical specification

This document describes the **live** Jetpack Compose UI in `app/src/main/java/com/example/muify` on `main`. Sizes, colors, copy, transitions, and behavior are taken directly from the composables, not from mockups.

All screens consume centralized color tokens from [`MuifyColors`](../app/src/main/java/com/example/muify/ui/theme/MuifyColors.kt) following the **Custom Mix (Deep Punchy OLED Dark + Magenta-Plum Wash + Electric Pink Accent)** system (`#000000`, `#47122D`, `#FF2E93`, `#CECECE`, `#FFFFFF`). `MaterialTheme` uses the default Material 3 theme with system sans-serif typography.

## Window chrome, splash, and insets

- **Theme (`res/values/themes.xml`)**: `Theme.Muify` (`android:style/Theme.Material.NoActionBar`), window background `#000000`, navigation bar `#0B0810`, light status/nav icons off, contrast enforcement off.
- **Splash (`res/values/splash.xml`)**: `Theme.Muify.Starting` (`androidx.core:core-splashscreen:1.0.1`), `#000000` background, `#000000` status bar, `#0B0810` nav bar, `@drawable/muify_mark` animated icon, transitions to `Theme.Muify`.
- **Edge-to-edge (`MainActivity.kt`)**: Calls `enableEdgeToEdge` with `SystemBarStyle.dark(Color.TRANSPARENT)` for the status bar and `SystemBarStyle.dark(0xFF0B0810)` for the navigation bar.
- **Single inset + docked bottom shell model**:
  - Root `MuifyApp` draws `muifyTopWashBackground(...)` behind the entire viewport, then applies `statusBarsPadding()` and horizontal `WindowInsets.safeDrawing` to the content layer.
  - `MiniPlayer` is an inset floating card above the bottom navigation; `BottomNavigation` is aligned to `BottomCenter`. Their combined measured height is published through `LocalShellClearance`, and scrollable screens pad their bottom by `LocalShellClearance.current`.
  - `ExpandedPlayer` and `MorphingPlayerArtwork` are **pre-composed in the root overlay** (not a separate `Dialog`) and positioned off-screen (`translationY = 10000f, alpha = 0f`) when collapsed so they intercept zero touches and open with zero frame-1 mount hitch. `ExpandedPlayer` extends edge-to-edge behind the status bar and applies `statusBarsPadding()` to its floating header and `navigationBarsPadding()` to its bottom controls / Up Next sheet.

---

## 1. Color palette, ambient top wash & flat surfaces (`ui/theme/MuifyColors.kt`)

| Role | Token | Hex / Value | Where it is used |
|------|-------|-------------|------------------|
| Base app / player canvas | `BaseCanvas` / `Background` | `#000000` | Root canvas, Library, Jamming, Downloads, `Theme.Muify` |
| Bottom navigation bar | `BottomNavBar` / `BottomNav` | `#0B0810` | `BottomNavigation`, system `navigationBarColor` |
| Mini player default surface | `MiniPlayerSurface` / `FlatHeavyFill` | `#140F1A` | `MiniPlayer` fallback before artwork color extraction |
| Surface / card | `CardSurface` / `Surface` | `#120E18` | Home category chips, `HomePanel`, Library card rows, Auth card, Account/Settings/History cards, overflow menus |
| Raised placeholder / art fallback | `PlaceholderSurface` / `Placeholder` | `#1B1524` | Artwork fallbacks, search skeletons, Library icon badges, Profile stat tiles |
| Hero card fallback | `HeroCardSurface` / `HeroCard` | `#1E1122` | `RecommendedCard` (`FOR YOU` hero banner fallback) |
| Up Next default surface | `UpNextSurface` | `#06040A` | `PlayerBottomCard` fallback before artwork color extraction |
| Top ambient wash peak | `TopColor` | `#47122D` | Top-left radial glow peak, Welcome radial glow |
| Top wash vertical stops | `TopWashGradientStops` | `#3A0E26` → `#210819` → `#0D040D` → `Transparent` | Scroll-linked ambient wash on Home, Search, and Album Detail |
| Primary accent | `Accent` | `#FF2E93` | Active nav tab, `FOR YOU` label, Play CTA pills, liked heart, active chips, category chip icons, Album Play CTA |
| Text / icons on accent | `OnAccent` | `#000000` | Primary buttons (`Play`, `Get Started`, `Sign in`, `Save`, Album Play), active pills, premium avatar initial |
| Primary foreground text | `Foreground` | `#FFFFFF` | Titles, labels, active icons |
| Secondary / muted text | `Muted` | `#CECECE` | Subtitles, metadata, inactive nav icons (`72%` alpha) |
| Flat chip surface (`muifyGlass`) | `FlatChipFill` | `#120E18` (`84%` alpha) + white `11%` `1.dp` border | Filter chips, ProfileMenu, Log In pill |
| Search pill field fill | — | White `10%` unfocused / `12%` focused | `SearchField` (`CircleShape`, borderless unfocused, white `14%` focused) |
| Discover tag chips | — | White `9%` | `"Discover Something New"` wrapped pills on Search |
| Hairlines / dividers | — | White `8–14%` | List dividers, docked bar top hairlines, subtle borders |

### Scroll-linked ambient top wash with smooth tab transition (`Modifier.muifyTopWashBackground`)
Defined in `MainActivity.kt`:
- Draws solid `#000000` first, then (scaled by animated `topWashAlpha`, `360 ms` tween when switching between wash-enabled and dark-only tabs) translates the magenta-plum top wash upward by `-lastWashScrollPx`:
  - Vertical gradient (`0..72%` viewport height): `#3A0E26 (86%) → #210819 (58%) → #0D040D (26%) → #0D040D (8%) → Transparent`.
  - Overlaid top-left radial glow (`center = 18% width, 0`): `#47122D (36%) → #210819 (18%) → Transparent`.
- **Where it appears**:
  - **Home (`selectedTab == 0`)** and **Search (`selectedTab == 1`)**: driven by `homeListState` and `searchListState`, scrolling smoothly up into pure `#000000` OLED black as you scroll down.
  - **Album Detail (`AlbumDetailPage`)**: shell wash fades out; `AlbumDetailPage` draws its own tighter scroll-linked wash (`52%` height, `1.35×` scroll fade) into `#000000`.
  - **Library (`selectedTab == 2`)**, **Jamming (`selectedTab == 3`)**, and **Downloads**: **No top wash** — pure `#000000` dark background (fades smoothly in/out over `360 ms` when switching tabs).

---

## 2. Typography, marquee, and spacing

Uses Material 3 default system sans-serif typography.

| Use | Size / weight |
|-----|---------------|
| Screen titles (Downloads, Settings, Account, History) | `32.sp` Bold or SemiBold |
| Library / Profile / Recently Played titles | `28.sp` Bold or SemiBold |
| `FOR YOU` hero title / Album detail title | `26.sp` ExtraBold / Bold |
| Expanded player title | `23.sp` Bold |
| Home section titles (`Albums`, `Recently Played`, `Recommended`) / Swiped player bar title | `22.sp` Bold |
| Header wordmark / Search title / Up Next heading | `20.sp` Bold |
| Album card title / Song row title | `15.sp` Bold / Medium / Regular |
| Mini player title / Expanded artist / Recent grid title / Category chip | `14.sp` Bold / Medium / Regular |
| Song row subtitle / Album artist / Recent grid artist | `12–13.sp` `#CECECE` |
| `FOR YOU` eyebrow / `PLAYING FROM` eyebrow | `11.sp` Bold / Medium, `1.2–1.4.sp` tracking |
| Bottom nav labels | `10.sp` SemiBold (selected) / Normal |

- **Horizontal page padding**: `18.dp` on Home and Expanded Player controls, `16.dp` on Search/Library/Downloads/Album/Account/Settings/Profile/History.
- **Overflow & marquee**: Standard rows use `maxLines = 1, overflow = TextOverflow.Ellipsis`. Player titles/artists and `PLAYING FROM` source use `MarqueeText` (`MarqueeText.kt`, `basicMarquee`, `22.dp/s`, `144.dp` spacing, continuous loop).

---

## 3. Header, logo, and profile menu

- `MuifyLogo` draws `R.drawable.muify_mark` (`28.dp` beside `"Muify"` in `Header`, and on splash/subscription gate).
- `Header` (`MainActivity.kt`, height `44.dp`):
  - **Leading**: `28.dp` `MuifyLogo` + `8.dp` gap + `"Muify"` (`20.sp` Bold, `-0.4.sp` tracking, `#FFFFFF`). Tapping returns to Home (`openPlace(0, null)`).
  - **Trailing action**:
    - **Home**: Profile avatar only (`showSearchIcon = false`).
    - **Library**: `40.dp` circular `Icons.Outlined.Search` icon beside the profile avatar (`showSearchIcon = true`, matching header style).
    - **Downloads & Settings**: `"Search"` text link (`12.sp`, `#CECECE`).
  - **Profile avatar**: `30.dp` circle, fill `MuifyColors.Accent` (`#FF2E93`) if `premium` else `MuifyColors.Placeholder`, centered initial (`13.sp` Bold `#000000` when premium, else `#FFFFFF`).
- `ProfileSidebarDrawer` (`AccountScreens.kt`) opens when the profile avatar is tapped. Its dark surface extends behind the status bar, with inset content containing the profile card, **Recents**, **Jam session**, **Account**, **Settings and privacy**, and **Log out**. The main shell slides right together with the drawer; a dimmed strip can be tapped to close it. Swipe left on the open drawer or strip to close it; swiping does not open it. The drawer is pre-composed off-screen and animated through a graphics layer to reduce opening hitches.

---

## 4. App shell, bottom navigation & player morph architecture

`MuifyApp` (`MainActivity.kt`) layers (bottom to top):
1. **Page content**: Signed-out screens **or** `accountPage` overlay (`profile`, `settings`, `account`, `history`, `recent`, `genres`, `album`, `downloads`) **or** active tab (`0` Home, `1` Search, `2` Library, `3` Jamming).
2. **`ProfileSidebarDrawer`** behind the translated main shell; a scrim covers the exposed shell while open.
3. **`ExpandedPlayer`** (pre-composed whenever a track is loaded; off-screen at `translationY = 10000f, alpha = 0f` when collapsed, slides up via GPU `graphicsLayer` as `playerProgressState` goes `0f → 1f`).
4. **`MiniPlayer`** (wrapped in a **stationary** `pointerInput` gesture `Box` anchored above `BottomNavigation` supporting both **vertical swipe-up** to expand the player and **horizontal left/right swipe** to skip Next/Previous with directional touch-slop lock and GPU `graphicsLayer` slide animation; visual `MiniPlayer` translates up by `-p * collapsedTopPx` and fades out over `0..0.42`).
5. **`MorphingPlayerArtwork`** (GPU-only shared-artwork morph from `MiniPlayer`'s `42.dp` `4.dp`-rounded thumb to `ExpandedPlayer`'s full-bleed `screenWidth × heroHeight` `0.dp`-corner top artwork via `TransformOrigin(0f, 0f)`, `scaleX/Y`, `translationX/Y`).
6. **`BottomNavigation`** (layered above `ExpandedPlayer` and translated smoothly downward by `p * navBarHeightPx` as the player opens).

- **Gesture & spring physics**:
  - Driven by synchronous `MutableFloatState` (`playerProgressState`) + `derivedStateOf` visibility flags and lambda getters (`() -> Float`, `() -> Boolean`) read only inside `graphicsLayer` / `drawBehind`.
  - Snap animation uses `spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 750f)` with fling `initialVelocity` continuation.

**BottomNavigation** (`MainActivity.kt`):
- Bottom bar, `#0B0810` fill, `1.dp` top white `8%` hairline, `navigationBarsPadding()`, content height `46.dp`, `verticalAlignment = Alignment.Bottom` (`padding(top = 6.dp, bottom = 1.dp)`).
- Four equal tabs: **Home** (`R.drawable.ic_nav_home`), **Search** (`R.drawable.ic_nav_search`), **Library** (`R.drawable.ic_nav_library`), **Jamming** (`R.drawable.ic_jamming`) — all custom transparent-silhouette drawables (`22.dp`, tinted `#FF2E93` when selected, `#CECECE` at `72%` alpha when unselected), `1.dp` gap, label `10.sp`.
- **Downloads** is reached via **Library → Downloads** (`accountPage = "downloads"`).

---

## 5. Home & Album detail (`ConnectedHomeScreen.kt`)

`LazyColumn` with `contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp + LocalShellClearance.current)` and `18.dp` spacing (individual sections apply `16.dp` horizontal padding so the hero slider and horizontal carousels bleed cleanly to the screen edges).

Order of items (unique keys required):
1. `header` — `Header` with `MuifyLogo`, `"Muify"`, and profile avatar (`showSearchIcon = false`, `16.dp` horizontal padding).
2. `connection` — Only when `state.error != null && !state.needsSignIn`.
3. `hero` — **`HomeHeroCarousel`** (first **8** recommended tracks):
   - Near edge-to-edge `HorizontalPager` (`contentPadding = PaddingValues(horizontal = 6.dp)`, `~97%` screen width, `204.dp` tall, `RoundedCornerShape(18.dp)`) with full-bleed artwork and a left-to-right dark gradient scrim.
   - Left overlay: `"FOR YOU"` accent label (`11.sp` Bold, `1.2.sp` tracking, no icon), bold title (`26.sp` ExtraBold), `Artist • Duration` (`13.sp`), pill `▶ Play` button (`36.dp`, `#FF2E93` fill, black text/icon), and working Favourite heart toggle (supports both library tracks and external `videoId` tracks via `HomeViewModel.toggleFavouriteTrack`).
   - Centered pagination indicator below: active accent pill (`20×5.dp`), inactive muted dots (`5×5.dp`).
4. `quick-explore` — **`CategoryCards`**: Edge-to-edge horizontal `LazyRow` (`contentPadding = PaddingValues(horizontal = 16.dp)`) of 4 dark bordered pills (`42.dp` tall, `RoundedCornerShape(12.dp)`, `#120E18` fill, white `10%` border, `#FF2E93` `18.dp` icon + white `14.sp` label): **Songs**, **Albums**, **Artists**, **Playlists** (no heading above).
5. `albums` — **`HomeAlbums`**:
   - `"Albums"` (`22.sp` Bold) header with `>` chevron (`onOpenLibrary("Albums")`).
   - Edge-to-edge horizontal `LazyRow` (`contentPadding = PaddingValues(horizontal = 16.dp)`, `16.dp` spacing) of up to 12 albums derived from listening history (`recent`) with library fallback.
   - **Vinyl-peek sleeve**: `140.dp` rounded (`12.dp`) album cover on left with a `Canvas`-drawn dark vinyl record (`126.dp`, concentric grooves + sheen) peeking out from behind the right edge (`164.dp` total width), followed by bold album title and muted artist name.
   - Prefetches the first 6 albums' full tracklists via `AlbumTracksCache` (`YouTubeMusicClient.shared.albumTracks`). Tapping opens `AlbumDetailPage`.
6. `recent-played` — **`HomeRecentlyPlayedGrid`**:
   - `"Recently Played"` (`22.sp` Bold) header with `>` chevron (`RecentlyPlayedPage`).
   - Swipeable `HorizontalPager` (`contentPadding = PaddingValues(horizontal = 16.dp)`, `pageSpacing = 14.dp`) paging across up to **24** recent plays from `GET /api/history` in **6-song 2-column × 3-row pages** (`56.dp` rounded `10.dp` thumbnail + bold `14.sp` title + muted `12.sp` artist), with matching centered pill/dot pagination indicators below.
7. `empty-shelf` — Only when all sections are empty.
8. `recommended-title` + `HomeTrackRow`s — Up to 20 tracks with instant optimistic favourite toggle (works for both library and `videoId`-only tracks).

### Album detail page (`AlbumDetailPage`)
- Scrollable `LazyColumn` with its own scroll-linked magenta-plum top wash fading cleanly to `#000000`.
- Top bar: circular `38.dp` dark back button (left), centered `224.dp` rounded (`10.dp`) album cover, circular `38.dp` overflow button (right).
- Album title (`26.sp` Bold), `22.dp` circular artist thumbnail + artist name (`14.sp` SemiBold), `"Album · N songs"` metadata (`13.sp` `#CECECE`).
- Action row: mini album art preview (`28×36.dp`), Save, Download, Share on left; `#FF2E93` Shuffle icon + `52.dp` `#FF2E93` circular Play button (black `30.dp` Play icon) on right.
- Tracklist rows loaded from `AlbumTracksCache` (or fetched via `YouTubeMusicClient.shared.albumTracks`).

---

## 6. Search (`BrowseScreens.kt`)

Padding horizontal `16.dp`, top `8.dp`, bottom `LocalShellClearance.current`. Shares `searchListState` with `MainActivity` to drive the scroll-to-black top wash.

Two modes via `atTop = focused || query.isNotBlank() || category != "All"`:
- **Animated search-bar transition on tap**:
  - `SearchField` observes `it.hasFocus` so tapping the search bar immediately triggers `atTop = true` (even before typing).
  - The centered `"Search"` header (`20.sp` Bold, no left/right circular icons) smoothly collapses via `AnimatedVisibility(shrinkVertically + fadeOut, 260 ms FastOutSlowInEasing)` so the full-width search bar glides upward smoothly.
  - The body cross-fades and subtly slides (`AnimatedContent`, `240–260 ms`) between `SearchDiscover` and search results.
- **`SearchField`**: Full-pill (`CircleShape`) `OutlinedTextField`, borderless unfocused (`White 10%` fill, `12%` + `14%` border when focused), leading `22.dp` search icon, placeholder `"What do you want to listen to?"`, `#FF2E93` cursor, trailing Clear button when non-empty.
- **Discover (`!atTop`)**:
  1. **Discover Something New** (`20.sp` Bold): Wrapped `FlowRow` of soft `CircleShape` pills (`Reggae`, `Pop`, `Jazz`, `Peaceful`, `Soothing`, `Soft`, `Hip Hop`).
  2. **Browse all** (`20.sp` Bold): 2-column grid of `118.dp` rounded (`16.dp`) cards with dedicated offline photographic drawables (`res/drawable-nodpi/browse_*.jpg`): **Live Events** (with `"New"` badge), **Desi**, **Love**, **Instrumental**, **Acoustic**, **Chill**, **Hip Hop**, **Workout**.
  3. **Recent Searches** (when non-empty) with `"Clear"` action.
- **Results (`atTop`)**: `SearchResultHeader` pill chips (`All`, `Songs`, `Albums`, `Artists`, `Playlists`), cached `rememberedSongs` when blank, or Top Result / Songs / Artists / Albums.

---

## 7. Library (`LibraryScreen.kt`)

Pure `#000000` dark background (no top wash), populated from backend library data.
- The **Your Library** header contains the profile avatar, Search, and a `+` action to create a playlist.
- **Playlists**, **Albums**, and **Artists** filter chips narrow the list; an active filter or opened collection has a close control.
- The default list includes **Liked Songs**, playlists, albums, and artists. Liked Songs uses a plum-to-pink gradient heart tile; playlist rows show artwork or a placeholder and song count.
- Library and playlist lists use keyed lazy items and size-limited artwork requests on the artwork decode dispatcher to reduce scrolling work.

---

## 8. Jamming & Downloads (`MainActivity.kt`, `BrowseScreens.kt`)

- **Jamming (`JammingComingSoonScreen`, tab 3)**: Pure `#000000` dark background with `Header`, centered accent-tinted `ic_jamming` badge, `"Jamming"` title, and `"Coming soon"` placeholder card.
- **Downloads (`DownloadsScreen`, via Library → Downloads)**: Pure `#000000` dark background, `"Downloads"` (`32.sp` Bold), filter pills (`All`, `Queued`, `Downloading`, `Failed`, `On device`), and download rows with `#FF2E93` progress bar.

---

## 9. Player (`PlayerUi.kt` & `MarqueeText.kt`)

### Dynamic song-artwork color palette (`extractArtworkPalette`)
- Extracts two cached colors per artwork URL (`artworkPaletteCache`):
  - **`backdrop`**: deep rich cover-art hue used for `ExpandedPlayer`, `MiniPlayer`, `SwipedPlayerBar`, and `PlayerBottomCard` (Up Next) backgrounds.
  - **`accent`**: luminous, high-contrast cover-art hue (clamped saturation & lightness) animated onto the Play/Pause button, `WaveformSeekBar` played bars, active heart, shuffle, repeat, and status text.
  - Tinted translucent circular icon buttons (`iconCircleColor`) derive from `backdrop` so the back chevron, 3-dot menu, heart, and prev/next circles harmonize with each song's cover art.

### Mini player (`MiniPlayer`)
- Inset, rounded floating card whose background animates to the current song's `backdrop` color (fallback `#140F1A`, `1.dp` top white `8%` hairline; transparent during swipe-up morph).
- **Horizontal swipe to skip**: Swiping left skips to Next track, swiping right goes to Previous track, with directional touch-slop lock and smooth `graphicsLayer` content slide/fade.
- Row (`padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 5.dp)`): `42.dp` artwork (`4.dp` corner), `MarqueeText` title (`14.sp` Medium white) + subtitle (`#CECECE` `12.sp`), `40.dp` add/check control that opens the Saved in sheet, `40.dp` Play/Pause icon (`26.dp` white).
- Bottom edge: `1.2.dp` hairline `PlaybackSeekBar` that hides instantly (`alpha = 0f`) when swipe-up starts.

### Expanded player (`ExpandedPlayer`)
- **Full-bleed edge-to-edge top album artwork**:
  - Spans 100% width and extends behind the status bar and floating header (`heroHeight = (screenHeight * 0.65f).coerceIn(400.dp, 620.dp)`, `ContentScale.Crop`).
  - **Top legibility scrim**: `Black 55% → Transparent` over the top `22%` of the artwork.
  - **Floating header (`statusBarsPadding()`, `52.dp`)**: `44.dp` tinted translucent circular down-chevron button (left), centered `"PLAYING FROM ..."` + `MarqueeText` source, `44.dp` tinted circular `MoreVert` button (right) with `"Save on this device"` dropdown.
  - **Progressive bottom blur & multi-stop fade**: Blurred copy (`22.dp` blur on Android 12+, graceful gradient fallback on API < 31) masked with `CompositingStrategy.Offscreen` + `BlendMode.DstIn` so the top stays sharp and the bottom ~35% blurs softly into the dynamic `fadeSeamColor` / `backdrop` background.
  - **Track info inside the faded lower artwork zone**: `MarqueeText` title (`23.sp` Bold white) + `MarqueeText` artist (`14.sp` `#CECECE`) on the left, `44.dp` tinted circular add/check control on the right, opening the Saved in sheet.
  - (In `phoneOnly` builds with `BuildConfig.PLAYER_TERMINAL_MODE = true`, replaces the artwork with `PlaybackTerminalView` showing live playback/race/latency/cache logs.)
- **Lower controls** (shifted down for balanced breathing room above `navigationBarsPadding()`):
  - **Waveform seek bar (`WaveformSeekBar`)**: `54.dp` tall canvas with 44 deterministic vertical pill bars (`3.2.dp` stroke, `StrokeCap.Round`); played bars use `animatedAccentColor`. Live timestamps (`12.sp` `#CECECE`) below.
  - **Transport row**: Shuffle (`animatedAccentColor` when active), Previous (`52.dp` `iconCircleColor`), Play/Pause (`68.dp` `animatedAccentColor` circle with auto-contrast icon tint), Next (`52.dp` `iconCircleColor`), Repeat (`animatedAccentColor` when active).
  - **Bottom Up Next handle**: Centered `40.dp × 4.dp` white `36%` pill handle (tappable, or swipe up anywhere on the player page).

### Saved in sheet (`SavedInSheet.kt`)
- The add/check control in both players opens this sheet for the current track. It starts at a partial height (approximately 46% of the screen) and can be dragged by its header to a full-height state below the status bar, collapsed, or dismissed.
- **Liked Songs** and playlist rows toggle the track's membership. The Liked Songs tile uses the Library's plum-to-pink gradient and heart; playlists show rounded artwork or a placeholder. A **New playlist** row is at the bottom of the list, with no duplicate action beside the title.
- In the expanded state, **Cancel** attempts to revert changes made while the sheet was open; **Done** closes it. The header also offers playlist search and sorting by recent order, name, or song count. Creating a playlist from the sheet adds the current track.
- The sheet keeps a fixed full height and animates its vertical translation. Its keyed `LazyColumn` scrolls independently; a downward drag at the top of the list can collapse or dismiss the sheet. Artwork requests are downsampled and decoded on the shared artwork dispatcher, and the search controls remain outside the list to keep item indices stable.

### Up Next sheet (`PlayerBottomCard`) & compact bar (`SwipedPlayerBar`)
- **Completely hidden (`peekPx = 0f`, `alpha = 0f`)** while on the Player page.
- **Dynamic background**: Adapts smoothly to the current song's `backdrop` color (darkened to blend seamlessly with the player).
- **No overlap with top bar**: `SwipedPlayerBar` measures its full height including `statusBarsPadding()` (`onSizeChanged` placed *before* `statusBarsPadding()`) with an `8.dp` gap below, and `PlayerBottomCard` applies `navigationBarsPadding()`.
- **Header**: Grab handle, bold `"Up Next"` (`20.sp`) on left, `PlaylistAdd` icon on right.
- **Queue rows**: `48.dp` rounded (`6.dp`) artwork, `15.sp` SemiBold title, `13.sp` `"artist • m:ss"`, trailing `DragHandle` icon.

---

## 10. Auth, profile, account, settings & history (`AuthScreens.kt`, `AccountScreens.kt`)

- **Welcome (`WelcomeScreen`)**: `#000000` base with radial `WelcomeRadialStart` (`#47122D`) glow, `52.dp` `#FF2E93` `"Get Started"` pill (black text), `52.dp` `muifyGlass` `"Log In"` pill.
- **Login / Signup (`AuthCard`)**: Centered `#120E18` card (`32.dp` corner), `48.dp` `#FF2E93` submit pill (black text).
- **ProfilePage**: `72.dp` `#FF2E93` avatar, display name and `@username`, three `#1B1524` `StatTile`s, `ActionRow`s (`Settings`, `Listening history`, `Log out`).
- **AccountPage / SettingsPage / HistoryPage**: `#120E18` cards, `#FF2E93` Save pills (black text), `48.dp` history artwork rows.

---

## 11. Constraints & invariants for any redesign

- Keep **one** `statusBarsPadding()` + horizontal `safeDrawing` inset on `MuifyApp` and pass bottom clearance via `LocalShellClearance`. `ExpandedPlayer` manages its own `statusBarsPadding()` / `navigationBarsPadding()` for full-bleed artwork.
- Keep `MiniPlayer` swipe `pointerInput` on a **stationary** wrapper `Box` (never on a translating `graphicsLayer` node) and keep `ExpandedPlayer` / `MorphingPlayerArtwork` pre-composed off-screen when collapsed to prevent frame-1 jumps.
- Keep `MorphingPlayerArtwork` target geometry (`screenWidth × heroHeight`, `0.dp` corner radius) synced with `ExpandedPlayer` full-bleed artwork.
- On `SwipedPlayerBar`, keep `.onSizeChanged` **before** `.statusBarsPadding()` so `PlayerBottomCard` never overlaps the compact top bar.
- Keep `Home` free of a top loading bar and offline connection banner (`filesDir/home.json` cache).
- `Recently Played` on Home must come from `GET /api/history`, never `ServerHome.recent`.
- Keep Library, Jamming, and Downloads pure `#000000` dark (no top wash) with smooth `360 ms` wash alpha fade across tab switches.
- Keep `HomeContent`, `HomeState`, and `SearchScreen` new parameters at the **end with defaults** so `HomeScrollTest` and `MusicSearchTest` positional calls keep compiling.
- Never feed `sampleHomeData` into Library.

---

## 12. Source map

| UI area | File |
|---------|------|
| Centralized color palette tokens | `ui/theme/MuifyColors.kt` |
| Window, `muifyTopWashBackground`, `muifyGlass`, `Header`, `BottomNavigation`, `JammingComingSoonScreen`, `MuifyLogo`, player morph shell | `MainActivity.kt` |
| Home (`HomeHeroCarousel`, `CategoryCards`, `HomeAlbums`, `HomeRecentlyPlayedGrid`), `AlbumDetailPage`, `AlbumTracksCache`, genres, recently played page | `ConnectedHomeScreen.kt` |
| Search (`SearchField`, animated header/body transition, `SearchDiscover`, `BrowseAllTile`), downloads | `BrowseScreens.kt` |
| Library filters, collections, playlists, and track rows | `LibraryScreen.kt` |
| Saved in sheet and playlist membership controls | `SavedInSheet.kt` |
| Mini player (horizontal swipe + dynamic color), full-bleed expanded player, `extractArtworkPalette`, `WaveformSeekBar`, `MorphingPlayerArtwork`, Up Next sheet, swiped bar | `PlayerUi.kt` |
| Continuous scrolling player text | `MarqueeText.kt` |
| Welcome, login/signup | `AuthScreens.kt` |
| Profile sidebar, profile, account, settings, history | `AccountScreens.kt` |
| Playback diagnostics terminal (mounted in `phoneOnly`) | `AttemptTerminal.kt` |
| Browse all thumbnails (`browse_*.jpg`), genre photos (`genre_*.jpg`), nav icons (`ic_nav_home.png`, `ic_nav_search.png`, `ic_nav_library.png`, `ic_jamming.png`) | `app/src/main/res/drawable-nodpi/` & `drawable/` |
| Custom back stack & navigation rules | `docs/NAVIGATION.md` |
