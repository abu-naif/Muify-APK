# Muify (Android)

Native Android music player for Muify, written in Kotlin with Jetpack Compose and Media3 (ExoPlayer).
It works in two modes:

- **With a Muify server:** sign in to your self-hosted Muify server (the same FastAPI backend as the website) for your library, playlists, favourites, history and recommendations.
- **Without a server:** search YouTube Music and play songs directly on the phone through NewPipe Extractor. No account needed.

**Package:** `com.example.muify` · **minSdk** 24 · **compile/targetSdk** 35 · **Java/Kotlin target** 17

Related backend/website (separate repo; change it only when you mean to change the server):
`/home/abunaif/Documents/AndroidStudioProjects/Muify-/`

---

## Contents

1. [Features](#features)
2. [Quick start](#quick-start)
3. [Building a production APK](#building-a-production-apk)
4. [Architecture](#architecture)
5. [Server and no-server modes](#server-and-no-server-modes)
6. [Playback pipeline](#playback-pipeline)
7. [Search](#search)
8. [Lyrics](#lyrics)
9. [Storage and caches](#storage-and-caches)
10. [Backend API](#backend-api)
11. [Build configuration](#build-configuration)
12. [Design tokens](#design-tokens)
13. [Tests](#tests)
14. [Conventions](#conventions)
15. [Known limitations](#known-limitations)

Other docs: [docs/NAVIGATION.md](docs/NAVIGATION.md) (tabs, back stack) · [docs/UI.md](docs/UI.md) (screen-by-screen UI spec) · [docs/NATIVE_AUDIO.md](docs/NATIVE_AUDIO.md) (playback race experiments).

---

## Features

| Feature | With server | Without server |
|---|:---:|:---:|
| Search songs, albums, artists (YouTube Music) | ✅ | ✅ |
| Play any song | ✅ server or NewPipe, whichever is faster | ✅ NewPipe direct |
| Synced and plain lyrics | ✅ | ✅ |
| Background playback, notification, lock-screen controls | ✅ | ✅ |
| Mini player with swipe left/right to skip | ✅ | ✅ |
| Player colours taken from the song's artwork | ✅ | ✅ |
| Home: recommendations, recently played, albums, genres | ✅ | Search shortcut only |
| Library: songs, albums, artists, playlists | ✅ | — |
| Favourites | ✅ | — |
| Listening history | ✅ | — |
| Up-next recommendations (autoplay) | ✅ | — |
| Save songs on the device for offline playback | ✅ | — |
| Account, membership and settings | ✅ | Server settings only |

Other behaviour:

- **First launch** asks "Use my Muify server" or "Continue without a server".
- **The server address** is entered in the app and checked before it is saved. It can be changed from **Settings** or from the **⚙️ gear** at the top right of the sign-in screen.
- **Jamming** (listen together) is a "coming soon" tab.

---

## Quick start

### Requirements

- Android Studio (recent stable)
- Android SDK Platform 35
- JDK 17. Gradle downloads one automatically through the foojay toolchain resolver.
- An emulator or a phone with USB debugging enabled

### Run with live preview

1. Open this folder in Android Studio and wait for the Gradle sync to finish.
2. Pick an emulator or a connected phone, choose the `app` configuration and the **debug** variant, and press **Run ▶**.
3. Turn on **Settings → Editor → Live Edit** ("Push edits automatically"). Changes inside composable functions then appear on the running app in about a second.
4. Changes to services, view models or Gradle files need **Run ▶** again. After changing `PlaybackService`, restart the app process so the running service picks up the change.

From the command line:

```bash
./gradlew :app:installDebug       # build and install the debug app
./gradlew :app:assembleDebug      # APK: app/build/outputs/apk/debug/app-debug.apk
```

### First launch

1. Choose **Use my Muify server** and enter the address, for example `music.example.com`.
   - `https://` is added if you leave it out.
   - `http://` works for servers on your own network, but it is not encrypted.
2. Sign in, or create an account on that server.
3. Or choose **Continue without a server** to search and play straight away.

---

## Building a production APK

1. In `app/build.gradle.kts`, raise `versionCode` (1, 2, 3…) for every release and set `versionName`.
   - Change `applicationId` away from `com.example.muify` if you plan to publish on Google Play, which rejects `com.example`.
2. In Android Studio: **Build → Generate Signed App Bundle or APK → APK**.
3. Create a keystore with **Create new…**:
   - Store it **outside** the project folder.
   - Back it up together with its passwords. Without it you can never ship an update to installed copies.
4. Choose the **release** variant. The APK is written to `app/release/app-release.apk`.
5. Test the release APK on a real phone before sharing it. Release builds are shrunk by R8 (`isMinifyEnabled`, `isShrinkResources`); classes created by reflection need rules in `app/proguard-rules.pro`.

The `release` build type has no signing config in Gradle, so `./gradlew assembleRelease` on its own produces an **unsigned** APK.

---

## Architecture

```
MainActivity  ──  MuifyApp (single Compose tree, custom navigation stack)
  │
  ├─ Setup / auth     ServerModeChoiceScreen, ServerAddressScreen, SignedOutScreens, SubscriptionGate
  ├─ Home (tab 0)     ConnectedHomeScreen      ← HomeViewModel
  ├─ Search (tab 1)   SearchScreen             ← SearchViewModel  ← YouTubeMusicClient
  ├─ Library (tab 2)  LibraryScreen            ← LibraryViewModel (server only)
  ├─ Jamming (tab 3)  JammingComingSoonScreen
  ├─ Pages            profile · settings · account · history · recent · genres · album
  └─ Player overlay   MiniPlayer, ExpandedPlayer (Up Next / Lyrics sheet)  ← PlaybackViewModel
                                    │  MediaController
                                    ▼
                      PlaybackService (Media3 MediaSessionService, ExoPlayer)
                        ├─ HybridPlaybackCoordinator  → server stream ∥ NewPipe race
                        ├─ RecommendationController   → up-next queue from the server
                        └─ ExoAudioCache, PlaybackStore (queue restore)

Data:  HomeRepository (OkHttp + kotlinx.serialization, session cookie)  ← MuifyBackend singleton
       ServerConfig (server mode + address)   LyricsRepository (LRCLIB / YouTube Music)
```

- **No dependency-injection framework, Room or Navigation Compose.** View models get `MuifyBackend.repository`, a process-wide singleton.
- **Navigation** is a small stack in `MainActivity` (`openPlace` / `goBack`). See [docs/NAVIGATION.md](docs/NAVIGATION.md).
- **The player runs in a separate service.** `PlaybackService` owns ExoPlayer, and the UI talks to it through a Media3 `MediaController`, so music keeps playing with the UI closed.
- **State** is held in `StateFlow`s inside view models and collected with `collectAsStateWithLifecycle`.

### Source map (`app/src/main/java/com/example/muify`)

| Area | Files |
|---|---|
| App shell, navigation, header, bottom nav | `MainActivity.kt` |
| Server mode and address | `ServerConfig.kt`, `ServerScreens.kt` |
| Sign-in, sign-up, membership gate | `AuthScreens.kt` |
| Home | `ConnectedHomeScreen.kt`, `HomeViewModel.kt`, `HomeSections.kt` |
| Search | `BrowseScreens.kt`, `SearchViewModel.kt`, `YouTubeMusicClient.kt` |
| Library | `LibraryScreen.kt`, `LibraryViewModel.kt` |
| Account, settings, history | `AccountScreens.kt`, `AccountViewModel.kt` |
| Server API client, caches, session | `HomeRepository.kt` |
| Player UI (mini, expanded, Up Next, lyrics) | `PlayerUi.kt`, `MarqueeText.kt` |
| Player state for the UI | `PlaybackViewModel.kt` |
| Media service, cache, history reporting | `PlaybackService.kt` |
| Source race (local / server / NewPipe) | `HybridPlaybackCoordinator.kt`, `PlaybackRace.kt`, `HybridPlaybackApi.kt`, `HybridDataSource.kt`, `HybridRepresentation.kt` |
| NewPipe direct audio | `NewPipeAudioResolver.kt`, `NativeAudioResolver.kt`, `HttpsAudioExtractor.kt`, `DirectPlayerAudioExtractor.kt`, `StandaloneAudioSource.kt` |
| Buffering policy | `NativeStartupLoadControl.kt`, `ServerAudioCoverage.kt` |
| Up-next recommendations | `Recommendations.kt` |
| Queue persistence, media item helpers | `PlaybackStore.kt` |
| Saved-on-device songs | `OfflineTracks.kt` |
| Lyrics | `LyricsRepository.kt` |
| Playback diagnostics terminal | `AttemptTerminal.kt`, `HybridDiagnostics.kt` |
| Colours | `ui/theme/MuifyColors.kt` |

---

## Server and no-server modes

`ServerConfig` stores the mode (`UNSET`, `SERVER`, `STANDALONE`) and the address in SharedPreferences `muify_server`. It exposes them as a `StateFlow`, so screens react as soon as the user changes them.

- **Checking an address.** `ServerConfig.normalize()` adds `https://` when missing and keeps only scheme, host and port. `ServerConfig.probe()` then calls `GET /api/version`: any JSON reply (or 401/403 with a JSON body) counts as a Muify server.
- **Finding the server.** `HomeRepository` and `HybridPlaybackApi` read `ServerConfig.baseUrl()` on every request, so the address can change while the app and the playback service are running. With no server configured, requests throw `NoServerException` instead of going out.
- **Changing to a different address** calls `HomeRepository.forgetServerData()`. This drops the session cookie, the cached home, library, recommendations and trending lists, and the saved player queue. Switching between server and no-server mode with the **same** address keeps the sign-in.
- **What the screens do without a server:**
  - Home shows a "No server connected" card.
  - Library shows a "Library needs a server" screen.
  - The avatar opens Settings.
  - Favourite and Save show a "Connect a Muify server" message.
  - Recommendations and history reporting are skipped.
- **Plain-HTTP servers.** `android:usesCleartextTraffic="true"` is set in the manifest so `http://` addresses on a home network work. Sign-ins to such servers are unencrypted.

Session: cookie `senak_session`, kept in SharedPreferences `muify_session`. A 401 response clears the session and the cached data.

---

## Playback pipeline

When a song is chosen, `HybridPlaybackCoordinator.prepare()` picks the audio source:

1. **Phone first.** If the song is saved on the device or fully cached, it plays from there with no network.
2. **Race.** Otherwise candidates are tried in parallel, and the first one to buffer playable audio wins:
   - **Case A** (library song that is ready and has a stream URL): the Muify stream gets a **1.5 s head start**. If no audio byte has arrived by then, NewPipe starts in parallel.
   - **Case B** (anything else): `/api/playback/prepare` and NewPipe start together.
   - **No server connected:** NewPipe is the only runner.
3. **NewPipe.** Looks up direct audio URLs, range-checks them, and retries once. The next song's URL is resolved in advance during the last 20 seconds of the current song.
4. **Buffering** (`NativeStartupLoadControl`): 10–15 s on mobile data, 15–50 s on Wi-Fi.
5. **Cache retention** (`decideCacheRetention`):
   - On mobile data, a song is kept in the cache only if played to the end.
   - On Wi-Fi, a song is kept once 50% has been played.
6. **Up-next queue.** `RecommendationController` keeps 10 suggestions ahead, using the server's `/api/recommendations/next`. It backs off from 30 s up to 5 min when that call fails.
7. **History.** `PlaybackService` reports plays and listened seconds to the server every 15 s.
8. **Restore.** `PlaybackStore` saves the queue, so the last song comes back after a restart.

Debug, `benchmark` and `phoneOnly` builds log each attempt to the in-app playback terminal and to logcat under the tag `MuifyHybrid`.

---

## Search

- **Sources:**
  - Songs, artists and albums come straight from the YouTube Music web API (`YouTubeMusicClient`, `WEB_REMIX` client). No server is needed for this.
  - With a server, the user's saved songs (`/api/search?scope=local`) are merged in, and the empty search page shows trending songs (`/api/explore`).
- **Typing:** each keystroke cancels the previous search, and a new one starts 250 ms after the last key.
  - Songs are requested first.
  - Artists and albums follow once songs have answered.
- **Caching:** results are cached in memory for 5 minutes (48 queries). Album track lists are cached for 15 minutes.
- **Discover page:** trending (server only), recent searches, "Discover Something New" tags and Browse by Category. Category cards stay on Search and select a chip.
- **Back button order:** category → All, then clear the text, then hide the keyboard, then leave Search.
- **Measured** on an emulator with a debug build:
  - YouTube Music answers in about 0.7–0.8 s.
  - Results appear about 1–1.5 s after the last key.
  - Scrolling is smooth (about 3.5% slow frames).
  - While typing the list clears on every key, which is the main remaining source of visible jank.

---

## Lyrics

Lyrics are fetched **on the phone**, so they work with or without a server (`LyricsRepository`).

1. **Phone cache:** `filesDir/lyrics/<sha1>.json`, up to 600 songs. "No lyrics found" is remembered for 3 days; network failures are never cached.
2. **LRCLIB exact match:** `lrclib.net/api/get` by title, artist, album and duration. Returns synced (LRC) and plain lyrics.
3. **LRCLIB search:** the result must match the title, be within ±3 s of the song's length, and synced lyrics are preferred.
4. **YouTube Music:** the lyrics tab of the `next` response gives an `MPLY…` browse ID, and browsing it returns plain text with the credited source (for example Musixmatch).

Matching details:
- Titles are cleaned first: "(Official Video)", "[Lyrics]", "feat. …" and an "Artist - " prefix are removed. "(Live)" and "(Remix)" are kept because they change the lyrics.
- The first credited artist is used, without YouTube's " - Topic" suffix.

The UI is a **Lyrics** tab in the player's pull-up sheet, also reachable from the **LYRICS** shortcut under the player controls.
- **Synced lyrics:**
  - The current line is highlighted and the list follows the song, pausing for 4 s after the user scrolls.
  - Tapping a line jumps the song to that point.
  - Short-pause blank lines are hidden; breaks of 8 s or more show as ♪.
- **Plain lyrics** scroll by hand. Each song shows its source.
- The current song's lyrics load when it starts, and the next song's are fetched in advance.

Lyrics are never invented. When no source has them the panel shows "Lyrics are currently unavailable."

---

## Storage and caches

| What | Where | Limit / notes |
|---|---|---|
| Server mode and address | SharedPreferences `muify_server` | Kept when caches or the session are cleared |
| Session cookie | SharedPreferences `muify_session` | Cleared on 401, logout or address change |
| Audio cache | `cacheDir/exo_audio_cache` | 150 MB, least recently used removed first |
| Hybrid session bytes | `cacheDir/hybrid` | Temporary |
| Artwork | `cacheDir/artwork` (Coil) | 32 MB (16 MB on low-RAM phones) |
| Songs saved on device | `noBackupFilesDir/saved-audio` | Server mode only |
| Home, library, recommendations, trending | `filesDir/*.json` | Survive a cache clear; offline Home shows the last data |
| Recently searched songs | `filesDir/searched.json` | |
| Player queue | `filesDir` (`PlaybackStore`) | Restored on launch |
| Lyrics | `filesDir/lyrics` | 600 songs |

---

## Backend API

The base URL is the address the user entered (`ServerConfig.baseUrl()`). Main routes:

| Route | Used for |
|---|---|
| `GET /api/version` | Address check, update check |
| `POST /api/login`, `/api/signup`, `/api/logout` | Auth |
| `GET /api/me`, `GET/POST /api/settings`, `POST /api/account` | Account and settings |
| `GET /api/subscription/status`, `POST /api/subscription/request` | Membership gate |
| `GET /api/home` | Home shelf and hero |
| `GET /api/history`, `POST /api/history/{id}` | Recently played, listened seconds |
| `GET /api/recommendations/next` | Home recommendations and up-next queue |
| `POST /api/listening-events` | Skip/finish signals for recommendations |
| `GET /api/explore` | Trending on the search page |
| `GET /api/search?scope=local` | Saved-song search |
| `GET /api/tracks`, `/api/tracks/{id}`, `POST /api/tracks/{id}/play` | Library and play start |
| `GET /api/playlists`, `/api/playlists/{id}` | Playlists |
| `GET/POST /api/favourites`, `DELETE /api/favourites/{id}` | Favourites |
| `POST /api/downloads` | Import a YouTube Music song into the library |
| `GET /api/stream/{id}` | Audio stream |
| `POST /api/playback/prepare/{videoId}`, `/api/playback/sessions/{id}…` | Hybrid playback sessions |
| `GET /api/playback-settings` | Whether device saves are allowed |

Auth and the premium gate behave as on the website: non-premium accounts see the membership gate and Home does not load.

---

## Build configuration

**Toolchain:** Gradle 9.6 (wrapper), Android Gradle Plugin 9.x, Kotlin Compose compiler plugin 2.2.21, JDK 17. Core-library desugaring is enabled for `java.nio` on old Android versions.

**Main libraries:**

| Library | Version |
|---|---|
| Compose BOM (Material 3, icons-extended) | 2025.10.01 |
| Media3 (ExoPlayer, Session, OkHttp data source) | 1.5.1 |
| OkHttp | 4.12.0 |
| kotlinx.serialization JSON | 1.7.3 |
| Coil (Compose) | 2.7.0 |
| NewPipe Extractor | v0.27.1 (JitPack) |
| Lifecycle ViewModel / Runtime Compose | 2.8.7 |
| core-splashscreen | 1.0.1 |
| kyant0 backdrop | 1.0.0 |

**Build types:**

| Type | Purpose |
|---|---|
| `debug` | Day-to-day development, with diagnostics |
| `release` | R8 minify and resource shrinking; needs signing (see above) |
| `phoneOnly` | Experiment: NewPipe-only player, package suffix `.phoneonly`. See [docs/NATIVE_AUDIO.md](docs/NATIVE_AUDIO.md) |
| `benchmark` | Profileable release-like build, package suffix `.benchmark` |

**Optional Gradle properties** (pass with `-P`):

| Property | Effect |
|---|---|
| `muify.audioResolverMode` | `SERVER_RESOLVED` (default), `NATIVE_METADATA` or `NATIVE_DIRECT` (benchmark only) |
| `muify.nativeAudioMetadataUrl` | Metadata endpoint for `NATIVE_METADATA` mode |
| `muify.nativeDirect*` | Approved upstream config for the `phoneOnly` / `benchmark` experiments |
| `muify.testBuildType` | Build type used for instrumentation tests (default `debug`) |

---

## Design tokens

Colours live in `ui/theme/MuifyColors.kt`. Screens use its aliases, so change colours there rather than in each screen.

| Token | Value | Used for |
|---|---|---|
| `Background` / `BaseCanvas` | `#000000` | App canvas |
| `TopColor` | `#47122D` | Top wash, welcome glow, expanded-player gradient start |
| `Accent` | `#FF2E93` | Buttons, active tab, highlights |
| `OnAccent` | `#000000` | Text on accent |
| `Foreground` | `#FFFFFF` | Main text |
| `Muted` | `#CECECE` | Secondary text |
| `Surface` / `CardSurface` | `#120E18` | Cards, menus |
| `MiniPlayerSurface` | `#140F1A` | Mini player |
| `BottomNavBar` | `#0B0810` | Bottom navigation |
| `PlaceholderSurface` | `#1B1524` | Artwork placeholders |
| `UpNextSurface` | `#06040A` | Up Next / Lyrics sheet |

The expanded player and mini player tint themselves from the current song's artwork. Logo: `MuifyLogo` (`R.drawable.muify_mark`). Full screen-by-screen spec: [docs/UI.md](docs/UI.md).

---

## Tests

```bash
./gradlew :app:compileDebugKotlin          # quick compile check
./gradlew :app:testDebugUnitTest           # JVM unit tests
./gradlew :app:connectedDebugAndroidTest   # instrumentation tests (needs a device/emulator)
```

| Suite | Covers |
|---|---|
| `LyricsParsingTest` | LRC parsing, active line, title cleaning, artist split, LRCLIB match choice, YouTube Music lyrics parsing |
| `DataSaverPolicyTest` | Cache retention on mobile data vs Wi-Fi |
| `HybridBytesTest`, `HybridRepresentationTest` | Hybrid stream byte handling and manifest validation |
| `NativeAudioResolverTest`, `HttpsAudioExtractorTest`, `DirectPlayerAudioExtractorTest`, `AudioSampleCoverageTest` | Direct-audio resolution and buffering checks |
| `MusicSearchTest`, `HomeScrollTest` (instrumented) | Search screen and Home feed (`home-feed` test tag) |
| `PlaybackTest`, `NativeStartupBufferTest`, `YouTubeMusicLiveTest` (instrumented) | Playback startup and live YouTube Music parsing |

New parameters on `HomeState`, `HomeContent`, `ConnectedHomeScreen`, `SearchScreen` and `SettingsPage` go at the **end** with defaults, so positional calls in tests keep compiling.

---

## Conventions

- Never invent lyrics. Show "Lyrics are currently unavailable." when no source has them.
- Do not reimplement the server's recommendation ranking (`recommend.py`). The client only requests and queues.
- Do not feed `sampleHomeData` into Library.
- Server-only features must check `ServerConfig.current().connected` and degrade quietly without a server, rather than showing network errors.
- Keep the server address dynamic: never hardcode a server URL. Read `ServerConfig.baseUrl()` at request time.
- The website and backend (`Muify-/`) are a separate repo. Change APIs there only when you intend a server change.

---

## Known limitations

- **No autoplay without a server:** the queue stops after the songs you picked, because suggestions are ranked by the server.
- **Server addresses must be at the root**, like `https://music.example.com`. A server behind a path like `/muify` is not supported.
- **Unofficial APIs:** YouTube Music search and NewPipe extraction can break when YouTube changes them. Update NewPipe Extractor when playback stops resolving.
- **Lyrics licensing:** LRCLIB and YouTube Music lyrics are fine for personal or self-hosted use. A Play Store release would need a licensed provider such as Musixmatch or LyricFind.
- **Release builds** have no signing config in Gradle, and the package is still `com.example.muify`.
