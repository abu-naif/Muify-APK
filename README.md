# Muify (Android)

Native Android client for Muify. Kotlin, Jetpack Compose, Media3. Talks to the same FastAPI backend as the website.

**Package:** `com.example.muify`  
**minSdk 24 · compile/targetSdk 35 · Compose BOM 2024.12 · Media3 1.5.1**

Related backend/website (do not edit from this app repo unless you mean to):  
`/home/abunaif/Documents/AndroidStudioProjects/Muify-/`

## Docs in this repo

| File | What it covers |
|------|----------------|
| [README.md](README.md) | Setup, architecture, features |
| [docs/NAVIGATION.md](docs/NAVIGATION.md) | Tabs, pages, back stack, Quick Explore / Search categories |
| [docs/UI.md](docs/UI.md) | Full UI technical spec: tokens, every screen, and design decisions |

## Run

1. Open the project in Android Studio.
2. On first launch the app asks whether to use a Muify server. Enter its address (stored by `ServerConfig.kt` in SharedPreferences `muify_server`), or continue without a server. Change it later from Settings or the gear on the sign-in screen.
3. Build and install the **debug** variant.

```bash
./gradlew :app:installDebug
```

Session cookie: `senak_session` in SharedPreferences `muify_session`.

## Architecture (short)

```
MainActivity
  ├── Home (tab 0)     HomeViewModel + ConnectedHomeScreen
  ├── Search (tab 1)   SearchViewModel + SearchScreen
  ├── Library (tab 2)  LibraryViewModel + LibraryScreen
  ├── Downloads (tab 3)
  ├── account pages    profile / settings / account / history / recent / genres
  └── PlaybackService  Media3 + Recommendations queue
```

Navigation is a small custom stack in `MainActivity` (`openPlace` / `goBack`), not Navigation Compose. Details: [docs/NAVIGATION.md](docs/NAVIGATION.md).

### Important source files

| Area | Files |
|------|--------|
| Shell / back | `MainActivity.kt` |
| Home feed | `ConnectedHomeScreen.kt`, `HomeViewModel.kt`, `HomeRepository.kt` |
| Search | `BrowseScreens.kt`, `SearchViewModel.kt` |
| Library | `LibraryScreen.kt`, `LibraryViewModel.kt` |
| Player UI | `PlayerUi.kt` |
| Playback | `PlaybackService.kt`, `PlaybackViewModel.kt`, `Recommendations.kt` |
| Auth / account | `AuthScreens.kt`, `AccountScreens.kt`, `AccountViewModel.kt` |

## Backend APIs the app uses

Base URL: the address the user entered (`ServerConfig.baseUrl()`). Without a server, search uses YouTube Music directly and playback uses NewPipe only; Library, favourites, history, recommendations and device saves are off.

| Call | Role |
|------|------|
| `GET /api/home` | Home shelf, hero, library-order recent |
| `GET /api/history` | Real recently played (used on Home) |
| `GET /api/recommendations/next` | Home “Recommended for you” + player queue fill |
| `GET /api/explore` | Search empty-state trending |
| Search / library / favourites / downloads / auth | Same routes as the website |

Auth and premium gate match the website. Non-premium users see the membership gate and do not load home.

## Home screen behavior

- **Recommended carousel** (above Quick Explore): first 8 songs from the recommendation API.
- **Quick Explore**: Songs / Albums / Artists / Playlists → library lists for that category. Back returns to **Home** (not the Library menu).
- **Browse by Genre**: six tiles on Home; **See all** opens a full genre page on Home. Tap searches that genre word.
- **Recently Played**: `GET /api/history` (unique tracks). **See all** opens a Home page; back returns Home.
- **Recommended for you**: up to 20 songs from the recommendation API (seed = first history/recent track, else first hero track).

Home cache: `filesDir/home.json` (survives cache clear). Offline Home keeps last data and does **not** show a connection banner for network failures. Real HTTP errors (e.g. 401) still surface their server message.

## Search behavior

- Discover: trending, recent searches, Browse by Category.
- Category cards (Songs / Albums / Artists / Playlists) stay on Search and select that chip. They do **not** open Library.
- Back on Search: category → All, then clear query, then unfocus. Then the tab stack pops.
- Header / home search opens Search and focuses the keyboard. Bottom-nav Search does not auto-open the keyboard.
- No “Searching…” once at least one song is visible. No row spinner for prepare-on-tap.

## Playback

- `PlaybackService` owns the player, stream cache (`filesDir/stream-cache`, 512MB), and recommendation rolling queue (10 ahead; refresh after 4 heard songs).
- Pending / not-ready tracks import then play; search taps swap the mini player immediately.
- Connection error string only when the device has no internet (`ACCESS_NETWORK_STATE`).
- Prefetch next track in the last 20 seconds of the current song.
- After changing service code, restart the app process so an already-running service picks it up.

## Design tokens

| Token | Value |
|-------|--------|
| Background | `#0B0610` |
| Surface | `#1C121C` |
| Accent | `#FF2D78` |
| Foreground | `#F7F2F6` |
| Muted | `#A898A8` |
| Player sheet | `#140C12` |
| Premium badge | `#FF6B9D` |

Logo: `R.drawable.muify_mark` / `MuifyLogo`. Genre thumbs: `drawable-nodpi/genre_*`.

## Tests

```bash
./gradlew :app:compileDebugKotlin
# Instrumentation (device/emulator):
./gradlew :app:connectedDebugAndroidTest
```

Notable tests: `MusicSearchTest`, `HomeScrollTest` (tag `home-feed` on the Home `LazyColumn`). Extra `HomeState` / `HomeContent` / `SearchScreen` parameters stay at the **end** with defaults so positional test calls keep compiling.

## Conventions worth keeping

- Do not feed `sampleHomeData` into Library.
- Do not invent lyrics; Lyrics tab shows “Lyrics are currently unavailable.”
- Do not reimplement server ranking (`recommend.py`); client only requests and queues.
- Website/backend under `Muify-/` is separate; change APIs there only when you intend a server change.
- Analyzer / `compileDebugKotlin` is the compile check used in day-to-day work.
