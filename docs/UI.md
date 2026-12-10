# Muify Android UI technical specification

This document describes the **live** Jetpack Compose UI in `app/src/main/java/com/example/muify` as of the current source. Sizes, colors, copy, and behavior are taken directly from the composables, not from mockups.

There is no shared design-token file yet—each screen declares its own private `Color` constants. `MaterialTheme` uses the default Material 3 theme with no custom typography or color scheme (system sans-serif font).

## Window chrome, splash, and insets

- **Theme (`res/values/themes.xml`)**: `Theme.Muify` (`android:style/Theme.Material.NoActionBar`), window/status/navigation bar `#171619`, light status/nav icons off, contrast enforcement off.
- **Splash (`res/values/splash.xml`)**: `Theme.Muify.Starting` (`androidx.core:core-splashscreen:1.0.1`), `#171619` background, `@drawable/muify_mark` animated icon, transitions to `Theme.Muify`.
- **Edge-to-edge (`MainActivity.kt`)**: Calls `enableEdgeToEdge` with `SystemBarStyle.dark(0xFF171619)`.
- **Single inset + floating dock model**:
  - Root `MuifyApp` applies `statusBarsPadding()` and horizontal `WindowInsets.safeDrawing`.
  - The floating bottom dock (`MiniPlayer` + `BottomNavigation`) is aligned `BottomCenter` with `navigationBarsPadding()`. Its measured height is published through `LocalShellClearance`, and scrollable screens pad their bottom by `LocalShellClearance.current` so content scrolls smoothly behind the frosted glass dock.
  - `ExpandedPlayer` is a full-screen `Dialog` (`usePlatformDefaultWidth = false`, `decorFitsSystemWindows = false`) that applies its own `WindowInsets.safeDrawing`.

---

## 1. Color palette & glass surface

| Role | Hex / Value | Where it is used |
|------|-------------|------------------|
| App background / window | `#171619` | `Background` in `MainActivity`, `Theme.Muify`, `Theme.Muify.Starting` |
| Player / account dark base | `#0B0610` | `playerBackground`, `ink` in `AccountScreens` |
| Player top wash | `#07040C` | Expanded player vertical gradient start → `#0B0610` |
| Welcome background | `#262227` with `#423940` radial glow | `WelcomeScreen` |
| Surface / card | `#1C121C` | `Surface`, Home `HomePanel`, Auth card, Account/Settings/History cards |
| Raised placeholder / art fallback | `#2A1524` | Home/library/history art fallback, search skeletons |
| Search field fill | `#242126` | `SearchField` container, light glass fallback |
| Heavy glass fallback | `#1A171C` | `muifyGlass(heavy = true)` fallback |
| Foreground text | `#F7F2F6` | `Foreground`, `paper`, `playerText`, `browseText` |
| Muted text | `#A898A8` | `Muted`, `mist`, `playerMuted`, `browseMuted` |
| Subtle link / ellipsis | `#C8BDC4` | Header text links (`History`/`Search`), Up Next `⋯` |
| Primary accent | `#FF2D78` | `Accent`, `pink`, `playerAccent`, `browseAccent`, `accent` |
| Header premium avatar fill | `#FF4284` (with `#201019` text) | `Header` profile circle |
| Mini player heart (liked) | `#FF6198` | `MiniPlayer` favourite icon |
| Soft pink (errors, links, badge) | `#FF6B9D` | `gold` in Auth/Account, status text, `PremiumBadge` |
| Nav selected tint | `#FFB4D0` | Selected tab icon/label in `BottomNavigation` (unselected: `#FFFFFF`) |
| Recommended hero card | `#452132` (artist/time `#D4A8B6`) | `RecommendedCard` |
| Profile stat tiles | `#3A2A32` (Songs, Plays), `#24383A` (Likes) | `ProfilePage` |
| Welcome primary CTA | `#F3DCE4` fill / `#38232D` text | `Get Started` button |
| Expanded Play/Pause CTA | `#FFFAF4` → `#E8DFDA` gradient / `#221C20` icon | `PlayPauseButton` (`72.dp`) |
| Mini / Swiped Play/Pause CTA | `#FFFFFF` fill / `#221C20` icon | `PlayPauseButton` (`40.dp`, `light = true`) |
| Player sheet segmented bar | `#191619` track, `#494247` selected tab | `PlayerBottomCard` |
| Player sheet grab handle | `#827981` | `PlayerBottomCard` (`32×3.dp`) |
| Overflow menu | `#24141F` | Expanded player `More` dropdown |
| Membership gate card | `#38253E` → `#210F20` | `SubscriptionGate` |
| Disabled Save button | `#2A2430` | `SettingsPage` Save button |
| Bell unread dot (fallback) | `#FF3B5C` | `Header` bell icon (when `onBell` is used without `linkLabel`) |
| Hairlines / dividers | White `8–16%` | List dividers, field borders |

### Real-time frosted glass (`Modifier.muifyGlass`)
Defined in `MainActivity.kt` using `io.github.kyant0:backdrop:1.0.0`:
- Captures the underlying page via `rememberLayerBackdrop()` + `.layerBackdrop(...)` (provided via `LocalMuifyBackdrop`).
- Guarded by `LocalBackdropCapture`: glass composables inside the captured subtree render their solid fallback (`#242126` or `#1A171C`) so the layer never draws into itself.
- **Regular (`heavy = false`)**: `2.dp` blur, `#161218` at `26%` alpha, `1.dp` white `25%` border, `1.dp` white `34%` highlight, and a subtle diagonal white specular sheen (`12%` → `2.5%` → transparent → `5.5%`). Used by Home fake search bar, Quick Explore pills, Library chips, Search/Downloads filter pills, ProfileMenu, Log In button, and the Expanded Player Up Next sheet.
- **Heavy (`heavy = true`)**: `16.dp` blur, `#161218` at `78%` alpha, fallback `#1A171C`. Used by `MiniPlayer` and `BottomNavigation`.

---

## 2. Typography, marquee, and spacing

No custom type scale—uses Material 3 default system font.

| Use | Size / weight |
|-----|---------------|
| Screen titles (Search, Downloads, Settings, Account, History) | `32.sp` Bold or SemiBold |
| Library / Profile / Recently Played titles | `28.sp` Bold or SemiBold |
| Expanded player title | `26.sp` Bold |
| Hero card / Swiped player bar title | `22.sp` Bold |
| Section titles / Header wordmark | `20.sp` Bold |
| Up Next heading | `18.sp` Bold |
| Song row title | `15.sp` Regular/SemiBold/Bold |
| Mini player title | `14.sp` Medium |
| Song row subtitle / chip labels | `12–13.sp` muted |
| Nav labels | `11.sp` SemiBold |
| Eyebrow labels | `11.sp` Medium, `1.4–1.6.sp` tracking (`PLAYING FROM`, membership kicker) |

- **Horizontal page padding**: `18.dp` on Home, `16.dp` on Search/Library/Downloads/Account/Settings/Profile/History, `18.dp` on Expanded Player.
- **Vertical rhythm**: `18.dp` between Home items and Downloads items, `22.dp` on Search Discover, `10.dp` on Library.
- **Overflow & marquee**: Standard rows use `maxLines = 1, overflow = TextOverflow.Ellipsis`. Player titles/artists and `PLAYING FROM` source use `MarqueeText` (`MarqueeText.kt`, `basicMarquee`, `22.dp/s` velocity, `144.dp` loop spacing, continuous loop with `0ms` delay).

---

## 3. Header, logo, and profile menu

- `MuifyLogo` draws `R.drawable.muify_mark` (used on splash/subscription gate; do not redraw as bars).
- `Header` (`MainActivity.kt`, height `44.dp`):
  - **Leading**: `"Muify"` text (`20.sp` Bold, `-0.4.sp` tracking, `#F7F2F6`). Clicking calls `onHome` (`openPlace(0, null)`).
  - **Trailing action**: Live screens pass a `linkLabel` text button (`12.sp`, `#C8BDC4`):
    - Home & Search: `"History"` → opens listening history (`accountPage = "history"`).
    - Library, Downloads & Settings: `"Search"` → opens Search with keyboard focused (`openSearch`).
    - *(Fallback branches for the bell icon with `#FF3B5C` dot and search icon remain in `Header` if `linkLabel` is omitted.)*
  - **Profile avatar**: `30.dp` circle, fill `#FF4284` if `premium` else white `8%`, centered initial (`13.sp` Bold `#201019`). While signed in and user is still loading, `premium` defaults to `true` (`user?.isPremium() ?: true`) to avoid grey flash. **No PREMIUM pill in the header.**
- `ProfileMenu` (`AccountScreens.kt`): `268.dp` wide, `muifyGlass(RoundedCornerShape(22.dp))`, `16.dp` padding, anchored `TopEnd` (`top = 44.dp, end = 12.dp`) over a full-screen dismiss layer. Shows display name, `@username`, `PremiumBadge` (if premium), divider, and rows: **Profile**, **Account & membership**, **Settings**, **Log out** (`#FF6B9D`, immediate logout).

---

## 4. App shell & bottom navigation

`MuifyApp` (`MainActivity.kt`) layers:
1. **Backdrop-captured content**: Signed-out screens **or** `accountPage` overlay (`profile`, `settings`, `account`, `history`, `recent`, `genres`) **or** the active tab (0 Home, 1 Search, 2 Library, 3 Downloads).
2. **Floating bottom dock** (`BottomCenter`, `navigationBarsPadding()`):
   - `MiniPlayer` (shown when signed in, not on membership gate, not on `account`, and a track is loaded).
   - `10.dp` gap when both MiniPlayer and BottomNavigation are visible.
   - `BottomNavigation` (hidden on `fullPage` overlays `account` and `history`, signed-out screens, and membership gate).
3. **ProfileMenu** overlay (when open).
4. **ExpandedPlayer** full-screen `Dialog` (when `playerExpanded && playback.track != null`).

**BottomNavigation** (`MainActivity.kt`):
- Inset floating glass bar: `padding(horizontal = 10.dp, bottom = 7.dp)`, height `61.dp`, `muifyGlass(RoundedCornerShape(23.dp), heavy = true)`.
- Four equal tabs: **Home**, **Search**, **Library**, **Downloads**. Icon `23.dp`, `2.dp` gap, label `11.sp` SemiBold. Selected tint `#FFB4D0`, unselected `#FFFFFF`.
- Tab clicks call `openPlace(index, null)`. Bottom-nav Search does **not** auto-open the keyboard.

---

## 5. Home

File: `ConnectedHomeScreen.kt`. `LazyColumn` with `contentPadding = PaddingValues(start = 18.dp, top = 8.dp, end = 18.dp, bottom = 24.dp + LocalShellClearance.current)` and `18.dp` item spacing. No top progress bar and no top glow gradient.

Order of items (unique keys required):
1. `header` — `Header` with `"History"` link.
2. `search` — Fake search bar: `muifyGlass(RoundedCornerShape(12.dp))`, padding `12.dp`, muted `18.dp` search icon, placeholder `"Search songs, artists, albums..."` (`14.sp`). Tap opens Search and focuses the keyboard.
3. `connection` — Shown only when `state.error != null && !state.needsSignIn`. `HomePanel("Connection")` (`#1C121C`, `24.dp` corner, `18.dp` padding) with pink error text and Retry button. Network failures keep cached `filesDir/home.json` with `error = null` (no offline banner).
4. `hero` — Shown when recommendations are non-empty. First **8** recommended tracks in `HomeHeroCarousel`.
5. `quick-explore` — Always visible.
6. `genres` — 6 genre tiles; chevron opens `BrowseGenresPage`.
7. `recent-title` + `recent-played` — Shown only when `GET /api/history` is non-empty (first **12** unique plays; never `ServerHome.recent`).
8. `empty-shelf` — Only when home data loaded and hero, library tracks, shelf, and history are all empty (`"Your shelf is empty"` / `"Add songs to your library to see them here."`).
9. `recommended-title` (`"Recommended"`) + rows — Up to 20 recommendation tracks (`key = "track:${id or videoId}"`).

### Home components
- **Recommended carousel (`HomeHeroCarousel` / `RecommendedCard`)**:
  - `HorizontalPager`, `12.dp` page spacing, `28.dp` end peek when > 1 page. No pager dots.
  - Card: height `145.dp`, corner `15.dp`, fill `#452132`. Split layout: **left 48%** full-bleed artwork, **right 52%** vertically centered text column (`16.dp` horizontal padding): title (`22.sp` Bold white, max 2 lines, `26.sp` line height), artist (`15.sp` `#D4A8B6`), duration (`14.sp` `#D4A8B6`). Whole card taps to play that track inside the full recommended list.
- **Quick Explore**: `"Quick Explore"` (`20.sp` Bold) + 4 equal `36.dp` text-only glass pills (`muifyGlass(RoundedCornerShape(18.dp))`, `13.sp`): **Songs**, **Albums**, **Artists**, **Playlists**. Opens Library directly to that category (`libraryFromShortcut = true`); back returns to Home.
- **SectionTitle**: `20.sp` Bold title + optional trailing `22.dp` white `KeyboardArrowRight` chevron icon (`contentDescription = "See all"`).
- **Browse by Genre**:
  - 3-column grid, `10.dp` gap, height `92.dp`, corner `16.dp`, bottom scrim transparent → black `72%`, white `14.sp` SemiBold label at bottom-start (`10.dp` padding).
  - Home shows 6 genres (`Pop`, `Hip-Hop`, `Rock`, `R&B`, `EDM`, `Indie`). Chevron opens `BrowseGenresPage` (`accountPage = "genres"`) showing all **24 genres**, each with its own photo in `res/drawable-nodpi/genre_*.jpg` (Pop, Hip-Hop, Rock, R&B, EDM, Indie, Jazz, Lo-fi, Soul, Classical, Country, Metal, Folk, Latin, K-Pop, Afrobeats, Ambient, Blues, Reggae, Punk, Disco, Gospel, Piano, Focus).
  - Tap sets Search query to that genre without opening the keyboard (`openBrowse`).
- **Recently Played**:
  - Horizontal `LazyRow` (`12.dp` gap) of `112.dp` square cards (`16.dp` corner, `#2A1524` fallback), `13.sp` title, `12.sp` artist.
  - Chevron opens `RecentlyPlayedPage` (`accountPage = "recent"`): `"←  Back"` pink button, `"Recently Played"` `28.sp` SemiBold, `60.dp` rows (`48.dp` art corner `10.dp`, title `15.sp`, `"artist · m:ss"` `12.sp`).
- **Recommended rows (`HomeTrackRow`)**: Height `60.dp`, `48.dp` art (`10.dp` corner), `15.sp` title, `"artist · m:ss"` `12.sp`, `36.dp` heart hit target (pink `22.dp` filled / white `55%` `20.dp` outline; disabled when loading or `track.id` is blank), `34.dp` white `8%` play circle (`18.dp` icon).
- **Artwork loading**: Decoded at exact pixel buckets (hero `360.dp`, recent `112.dp`, row `48.dp`) with `Scale.FILL`, `Precision.INEXACT`, shared `artworkDecodeDispatcher` (`Dispatchers.IO.limitedParallelism(2)`), crossfade off.

---

## 6. Search

File: `BrowseScreens.kt`. Padding horizontal `16.dp`, top `8.dp`, bottom `LocalShellClearance.current`.

Two modes via `atTop = focused || query.isNotBlank() || category != "All"`:
- **Discover (`!atTop`)**: `Header` with `"History"` link, `"Search"` (`32.sp` Bold), `SearchField`, then `SearchDiscover`.
- **Results (`atTop`)**: Header and big title hide so `SearchField` moves to the top, followed by `SearchResultHeader` chips. No back arrow beside the field.

### Search details
- **Field (`SearchField`)**: Pill `OutlinedTextField` (`CircleShape`), single line, max 200 chars, placeholder `"Search for songs, artists, albums..."` (`15.sp`), fill `#242126`, border white `10%` unfocused / `16%` focused, accent cursor, trailing Clear button when non-empty, IME Search hides keyboard.
- **Discover (`SearchDiscover`)**: `22.dp` vertical spacing:
  1. **Browse by Category** — 4 category pills (`Songs`, `Albums`, `Artists`, `Playlists`) that select the local Search chip (do **not** open Library).
  2. **Recent Searches** — Up to 8 saved terms (`SharedPreferences` `muify_search` / `recent`), `"Clear"` action, rows with history icon `18.dp`, term `15.sp`, forward arrow `16.dp`, white `8%` divider.
  3. **Popular Searches** — First 6 from `GET /api/explore`, rendered as clean text rows (`15.sp` + forward arrow + white `8%` divider). Tap fills query.
- **Result chips (`SearchResultHeader`)**: Horizontal scroll (`8.dp` gap): `All`, `Songs`, `Albums`, `Artists`, `Playlists`. Selected: white `16%` fill (`18.dp` corner); unselected: `muifyGlass(RoundedCornerShape(18.dp))`.
- **Blank query while `atTop`**: Displays up to 20 cached previously searched songs (`rememberedSongs`) if available, otherwise empty spacer.
- **Active query**:
  - `"Searching…"` + 4 skeleton rows (`SearchPlaceholder`) appear **outside** the list only while pending and zero hits are visible.
  - **All**: Top result card, Songs (`"See all ›"`), Artists, Albums. **Playlists**: static `"No playlists found."`.
  - Tap on any song hides keyboard and starts playback immediately (no row-level `"Preparing audio…"` state). Errors render muted with an accent `"Retry search"` button.

---

## 7. Library

File: `LibraryScreen.kt`. Real backend data only (never `sampleHomeData`). Padding horizontal `16.dp`, bottom `LocalShellClearance.current`.

- **Header**: `"Search"` text link.
- **Menu (`category == "menu"` and no opened collection)**:
  - Title `"Library"` (`28.sp` Bold).
  - Row of 4 equal `36.dp` text-only glass pills (`muifyGlass(RoundedCornerShape(18.dp))`, `13.sp`): **Playlists**, **Albums**, **Artists**, **Songs**.
  - Flat text-only `LibraryMenuRow`s (`15.sp` Medium title, `12.sp` muted subtitle, `14.dp` chevron, `12.dp` vertical padding): **Liked Songs** (`"{n} songs"`), **Downloads** (`"Saved on this phone"` → tab 3), **Recently Played** (`"Listening history"` → history page).
  - `"Your Playlists"` (`20.sp` Bold) + `PlaylistRow`s (`64.dp` tall, `52.dp` art corner `12.dp`, title `15.sp`, `"{n} songs"` `12.sp`, `36.dp` play circle) or `"No playlists yet."`.
- **Category & opened collection pages**: Show `"←  Back"` (pink) + title (`28.sp` Bold). Back closes opened collection → returns to Library menu (or pops back to Home if `openedFromOutside`).
- **Track rows (`LibraryTrackRow`)**: `60.dp` tall, `48.dp` art (`10.dp` corner), `15.sp` title, `"artist · m:ss"` `12.sp`, text heart glyph `♥` / `♡` (`18.sp`, pink or muted).

---

## 8. Downloads

File: `BrowseScreens.kt` (`DownloadsScreen`). Padding horizontal `16.dp`, bottom `LocalShellClearance.current`.

- **Header**: `"Search"` text link.
- **Title & copy**: `"Downloads"` (`32.sp` Bold) + `"Songs already on the server stream from there. This list shows what the server is fetching."` (`14.sp` muted).
- **Filters**: Horizontal scrollable row (`8.dp` gap) of pills (`18.dp` corner, `13.sp`): **All**, **Queued**, **Downloading**, **Failed**, **On device**. Selected: white `16%` fill; unselected: `muifyGlass`.
- **Rows**: `SongSummary` + `Retry` (when failed) or `Remove` (otherwise) + status detail (`Queued`, `Downloading · N%`, `Failed`, `On device`) + `3.dp` accent `LinearProgressIndicator` while downloading.

---

## 9. Player (`PlayerUi.kt` & `MarqueeText.kt`)

### Mini player (`MiniPlayer`)
- Floating above `BottomNavigation`: `padding(horizontal = 12.dp)`, `muifyGlass(RoundedCornerShape(17.dp), heavy = true)`, inner padding `horizontal = 10.dp, vertical = 4.dp`.
- Top row: `36.dp` artwork (`14.dp` corner, black fallback), `12.dp` gap, `MarqueeText` title (`14.sp` Medium) + subtitle (`state.error` if set, else `MarqueeText` artist `12.sp` muted—**no `"Buffering…"` text**).
- Trailing controls: Favourite heart `IconButton` (`48.dp` target, `22.dp` icon, `#FF6198` when liked, disabled when `track.id` is blank or `favouriteBusy`) + `40.dp` white `PlayPauseButton` (`flat = true, light = true`, `#221C20` icon).
- Bottom edge: `PlaybackSeekBar(..., hairline = true)` (`2.dp` stroke, no thumb).

### Expanded player (`ExpandedPlayer`)
- Full-screen `Dialog` with its own `rememberLayerBackdrop()` so the Up Next sheet blurs the player behind it.
- Background: vertical gradient `#07040C` → `#0B0610`, `WindowInsets.safeDrawing`, horizontal padding `18.dp`, bottom padding `120.dp` for the resting sheet.
- **Header (`52.dp`, `8.dp` top spacer)**: Down chevron (`"Close player"`), centered `"PLAYING FROM"` (`11.sp`, `1.4.sp` tracking) + `MarqueeText` source (`state.playlistName ?: track.album.ifBlank { "Your queue" }`, `16.sp` SemiBold), trailing More menu (`#24141F` dropdown: `"Save on this device"` / `"Saving"` / `"Saved on this device"`).
- **Artwork**: Square `(screenWidth - 36.dp) * 0.86f`, `18.dp` corner, black fallback, decoded with `Precision.EXACT`.
- **Title & Heart**: `MarqueeText` title (`26.sp` Bold) + `MarqueeText` artist (`15.sp` muted) + `28.dp` heart icon (`playerAccent` when liked, else `playerText`).
- **Seek bar**: `PlaybackSeekBar(..., showTimes = true, lightThumb = true)` — `3.dp` rail (white `16%` track, accent `35%` buffered, accent played), `4.dp` **white** thumb (no halo), timestamps `12.sp` muted below.
- **Transport** (`SpaceEvenly`, `18.dp` top padding): Shuffle, Previous, **72.dp Play/Pause** (warm white gradient `#FFFAF4` → `#E8DFDA`, white `85%` border, `#221C20` `33.dp` icon, `0.95f` press scale), Next, Repeat (`Repeat` / `RepeatOne`). Side targets `48.dp` with `28.dp` icons (accent when active).
- **Status line**: `state.error ?: state.message` in `#FF6B9D` `13.sp` (no `"Buffering…"` text).

### Up Next sheet (`PlayerBottomCard`) & swipe-up compact bar (`SwipedPlayerBar`)
- **Sheet container**: Bottom-aligned, horizontal margin `10.dp`, bottom `8.dp`, height `maxSheetDp` translated via `translationY` (`sheetShiftPx`) so the list never jumps during drag. Surface: `muifyGlass(RoundedCornerShape(21.dp))`, `12.dp` padding.
- **Grab handle**: `32×3.dp` pill in `#827981`.
- **Segmented tabs**: `#191619` container (`15.dp` corner, `4.dp` padding), selected tab `#494247` (`11.dp` corner, `12.sp` Bold `#F7F2F6`), unselected transparent (`12.sp` Medium muted): **Up Next** / **Lyrics** / **Details**.
  - **Up Next**: `"Next in queue"` (`18.sp` Bold) + `LazyColumn` (no scrollbar). Rows: `43.dp` art (`6.dp` corner), `15.sp` Bold title, `"artist · m:ss"` `13.sp` muted, trailing `"⋯"` (`#C8BDC4`).
  - **Lyrics**: `"Lyrics are currently unavailable."` (`14.sp` muted). Do not invent lyrics.
  - **Details**: Scrollable `Title`, `Artist`, `Album` (if non-blank), `Duration` (if > 0).
- **Compact header (`SwipedPlayerBar`)**: Fades in as `expand` goes `0.4 → 1.0` (main page fades out `0.15 → 1.0`). `68.dp` art (`8.dp` corner), `22.sp` Bold title, `state.error ?: track.artist` `13.sp`, `40.dp` white play/pause (`light = true`), and hairline beside-times seek bar (`besideTimes = true, hairline = true`).
- **Gesture physics**:
  - `peek = 112.dp`, max sheet stops `12.dp` below the measured compact header height.
  - Drag handle / sheet gestures live on the fixed outer player box (`sheetDrag` + `NestedScrollConnection`s) and coast naturally using `splineBasedDecay` (min fling velocity `80 px/s`) rather than snapping open/closed.
  - Downward dismiss works only when sheet is collapsed (`expand == 0`), page scroll is `0`, and (on Up Next) queue list is at top (`96.dp` threshold or `> 24.dp` with fling `> 1200 px/s`).

---

## 10. Auth & membership (`AuthScreens.kt`)

- **Welcome (`WelcomeScreen`)**: Background `#262227` with a `#423940` radial glow at top-left. Top `"Muify"` (`18.sp` SemiBold) + white `8%` hairline. Bottom-anchored 3-page `HorizontalPager` (`150.dp` tall; lead & highlight both `32.sp` SemiBold `#F7F2F6`, body `15.sp` muted), white pager dots (`8.dp` / `7.dp`), `"Get Started"` pill (`52.dp`, `#F3DCE4` fill, `#38232D` text), `"Log In"` pill (`52.dp`, `muifyGlass(RoundedCornerShape(26.dp))`).
- **Login / Signup (`AuthCard`)**: Centered `#1C121C` card (`32.dp` corner, `24×28.dp` padding, `imePadding`). Text `"Muify"` (`18.sp`), title `30.sp` SemiBold (`"Welcome back"` / `"Create account"`), `AuthField` inputs (`48.dp`, `16.dp` corner, black `25%` fill, white `10%` border), `48.dp` accent submit pill, footer toggle link in `#FF6B9D`.
- **Subscription gate (`SubscriptionGate`)**: Shown for signed-in non-premium users (Home not loaded, polls every 15s). `36.dp` `MuifyLogo` + `"Muify"` `20.sp`, gradient card `#38253E` → `#210F20` (`32.dp` corner, `#FF6B9D` `15%` border), status chip, feature list, `"Request Subscription"` pill (or `"Awaiting administrator approval"`), footer actions (`Refresh Status`, `Account settings`, `Logout`).

---

## 11. Profile, account, settings, history (`AccountScreens.kt`)

- **ProfilePage** (shell stays visible): Scrolling column (`16.dp` padding, `14.dp` spacing). `72.dp` accent avatar (`28.sp` SemiBold), `28.sp` Bold display name, `@username` + `PremiumBadge` (`"♕  PREMIUM"`, `10.sp` Bold `#FF6B9D` on `12%` fill / `35%` border). Three `72.dp` rounded (`16.dp`) `StatTile`s (`#3A2A32` Songs, `#24383A` Likes, `#3A2A32` Plays). Flat `ActionRow`s (`Settings`, `Listening history`, `Log out`) with `›` and white `8%` divider. Logout confirmation shows two `40.dp` `muifyGlass` pills (`Stay` / `Log out`).
- **AccountPage** (`fullPage`, no nav/mini player): `"←  Back"` (`#FF6B9D`), `"Your account"` `32.sp`, `MembershipCard`, `#1C121C` form card (`28.dp` corner) with Display name (≤ 40), Email (≤ 254), and `48.dp` accent Save pill.
- **SettingsPage**: `Header` with `"Search"` link above a scrollable column (`"Settings"` `32.sp`, `MembershipCard`, `"Account & membership details  →"`, Display name field, `"Download when you press play"` checkbox card, storage stats card, `"Check for update"` card) + pinned bottom footer (`padding(bottom = 12.dp + LocalShellClearance.current)`) with `52.dp` Save pill (disabled `#2A2430` unless dirty) and `"Profile"` link.
- **HistoryPage** (`fullPage`, nav hidden, mini player kept): `"←  Back"`, `"Listening history"` `32.sp`, `#1C121C` rows (`18.dp` corner, `14.dp` padding) with `48.dp` artwork (`10.dp` corner, `#2A1524` fallback), title, artist, and right-aligned listen duration (`formatListen`).

---

## 12. Constraints & invariants for any redesign

- Keep **one** `statusBarsPadding()` + horizontal `safeDrawing` inset on `MuifyApp` and pass bottom clearance via `LocalShellClearance` so glass docks blur scrolling content underneath. `ExpandedPlayer` manages its own `safeDrawing` inset.
- Never apply `muifyGlass` inside `LocalBackdropCapture == true` without the fallback check (causes recursive HWUI render overflow).
- Keep `Home` free of a top loading bar and offline connection banner (`filesDir/home.json` cache).
- `Recently Played` on Home must come from `GET /api/history`, never `ServerHome.recent`.
- Quick Explore pills open **Library** and pop back to **Home**; Search category pills stay on **Search**.
- Keep `HomeContent`, `HomeState`, and `SearchScreen` new parameters at the **end with defaults** so `HomeScrollTest` and `MusicSearchTest` positional calls keep compiling.
- Never feed `sampleHomeData` into Library. Never invent lyrics (keep `"Lyrics are currently unavailable."`).
- Unused legacy composables (`Greeting`, `FeaturedCard`, `ShelfSection`, `DailyMixSection`, `ListeningSection`, `WelcomeWave`) still compile in `MainActivity.kt` / `HomeSections.kt` / `AuthScreens.kt` but are **not** mounted on live screens—do not reintroduce them.

---

## 13. Source map

| UI area | File |
|---------|------|
| Window, `muifyGlass`, `Header`, `BottomNavigation`, `MuifyLogo`, shell | `MainActivity.kt` |
| Home, genres (`allGenres`), recently played page | `ConnectedHomeScreen.kt` |
| Search, downloads | `BrowseScreens.kt` |
| Library | `LibraryScreen.kt` |
| Mini player, expanded player, Up Next sheet, swiped bar, seek bar | `PlayerUi.kt` |
| Continuous scrolling player text | `MarqueeText.kt` |
| Welcome, login/signup, membership gate | `AuthScreens.kt` |
| Profile menu, profile, account, settings, history, `PremiumBadge` | `AccountScreens.kt` |
| Playback diagnostics terminal (currently mounted in `phoneOnly`) | `AttemptTerminal.kt` |
| Unused legacy home sections | `HomeSections.kt` |
| Custom back stack & navigation rules | `docs/NAVIGATION.md` |
