# Muify Android UI technical specification

This document describes the **live** Compose UI in `app/src/main/java/com/example/muify` as of the current source. Sizes, colors, copy, and behavior are taken from the composables, not from mockups.

There is no shared design-token file. Each screen repeats the same hex values as private `Color`s. `MaterialTheme` is the default Material 3 theme with no custom typography or color scheme. Type is the system font.

Window chrome is `Theme.Muify` (`res/values/themes.xml`): no action bar, window/status/navigation `#0B0610`, light status and nav icons off, contrast enforcement off. `MainActivity` also calls `enableEdgeToEdge` with `SystemBarStyle.dark(0xFF0B0610)`. The root `MuifyApp` applies **one** `windowInsetsPadding(WindowInsets.safeDrawing)`. Home’s `LazyColumn` uses `top = 0.dp` so the header sits under that single inset. Do not add a second safe-drawing pad on Home.

## 1. Color

| Role | Hex | Where it is named |
|------|-----|-------------------|
| Background / window | `#0B0610` | `Background` in `MainActivity`, `playerBackground`, auth welcome, `ink` on account |
| Near-black top glow | `#050308` | Home `LazyColumn` drawBehind, Search top wash |
| Player top wash | `#07040C` | Expanded player gradient start |
| Surface / card | `#1C121C` | `Surface`, home `card`, account `card`, `browseSurface` |
| Raised placeholder | `#2A1524` | Home/library art fallback, search skeletons |
| Foreground text | `#F7F2F6` | `Foreground`, `paper`, `playerText`, `browseText` |
| Muted text | `#A898A8` | `Muted`, `mist`, `playerMuted`, `browseMuted` |
| Accent / play | `#FF2D78` | `Accent`, `pink`, `playerAccent`, `browseAccent`, `accent` |
| Soft pink (icons, errors, premium text) | `#FF6B9D` | Category icons, connection text, membership gold, mini error text |
| Premium badge fill text | `#FF6B9D` on 12% fill, 35% border | `PremiumBadge` only |
| Bell unread dot | `#FF3B5C` | Always on, 7.dp, not a real unread count |
| Nav pill | `#120810` | Bottom bar, white 8% border |
| Player sheet | `#140C12` | Up Next card, white 10% border |
| Overflow menu | `#24141F` | Player more-menu, profile menu (`menu`) |
| Logout confirm panel | `#241424` | Profile page |
| Logout button (unconfirmed) | `#5A2E38` | Profile page |
| Search field fill | `#1A1018` | Outlined field container |
| Hero gradient | `#3A1238` → `#8E2A62` → `#E23A86` | Recommended card |
| Popular search fallback | `#3A1848` → `#8E2A62` | Under artwork |
| Membership card | `#38253E` → `#210F20` | Subscription gate |
| Recommended badge icon | `#FFD36E` | Sparkle on hero badge |
| Disabled save button | `#2A2430` | Settings Save |
| Hairline | white 6–16% | Dividers, borders, chips |

Glass (`Modifier.muifyGlass`, default corner 18.dp): clip, linear gradient white 12% → `#FF2D78` at 10% alpha → white 4%, then 1.dp white 16% border. Used by the mini player, library chips/rows, welcome logo plate, and Log In button.

## 2. Type and density

No custom type scale. Recurring sizes:

| Use | Size / weight |
|-----|----------------|
| Screen titles (Search, Downloads, Settings, Account, Library) | 28–32.sp Bold or SemiBold |
| Section titles | 20.sp Bold |
| Song row title | 15.sp (home/library), 16.sp Bold (Up Next) |
| Song row subtitle | 12–13.sp muted |
| Hero title | 22.sp Bold |
| Expanded player title | 26.sp Bold |
| Compact swiped header title | 22.sp Bold |
| Mini player title | 14.sp Medium |
| Nav label | 11.sp, SemiBold when selected |
| Eyebrow labels | 11.sp Medium, letter-spacing 1.4–2.2.sp (`PLAYING FROM`, `SELF-HOSTED MUSIC`, membership kicker) |
| See all | 13.sp muted |

Horizontal page padding is **16.dp** almost everywhere. Search discover uses 22.dp vertical rhythm. Home feed uses 18.dp between items.

Ellipsis is `TextOverflow.Ellipsis`, one line, on titles and subtitles.

## 3. Logo and header

`MuifyLogo` draws `R.drawable.muify_mark`. Do not redraw the mark as bars.

`Header` is a 48.dp row:

- Logo 32.dp + 8.dp gap + “Muify” 18.sp SemiBold. The whole cluster is an 8.dp rounded click that calls `onHome` (`openPlace(0, null)`).
- Trailing: either a **bell** (Home and Search) or a **search** icon (Library, Downloads, Settings).
- Bell: 40.dp hit target, icon 22.dp, red dot 7.dp at top-end with padding top 8.dp / end 9.dp. Opens listening history for the current tab. The dot is decorative and always visible.
- Search icon: 40.dp, 8.dp padding, opens search **and focuses the keyboard** (`openSearch`).
- Profile avatar: 36.dp circle. Fill is accent if `premium` else white 8%. 1.dp white 22% border. Initial is the user’s display name first letter, else `"M"` on Home when both are blank. Header default parameter is `"N"` but live callers pass a real initial or `"M"`.
- **No PREMIUM pill in the header.** Premium is the avatar fill plus the badge inside the menu and profile card.
- `premium` is false when signed out. While signed in and the account user is still null, it is treated as premium (`user?.isPremium() ?: true`) so the avatar does not flash grey during load. Once the user loads, only a real premium account stays pink.

Profile menu (`ProfileMenu`): 268.dp wide, 22.dp corners, `#24141F`, white 8% border, padding 16.dp. Anchored `TopEnd` with `padding(top = 44.dp, end = 12.dp)`. A full-screen click (no ripple) dismisses it. Rows: Profile, Account & membership, Settings, Log out (pink). **Menu logout is immediate** (clears session, playback, stack, Home). Profile-page logout asks “Log out of Muify on this device?” with Stay / Log out.

## 4. Shell

`MuifyApp` column, top to bottom:

1. Signed-out screens, **or** an `accountPage` overlay, **or** the selected tab.
2. Mini player, if signed in, not on the membership gate, and not on the account editor. Hidden when there is no current track (`MiniPlayer` returns immediately).
3. Bottom nav, if signed in, not on the gate, and not a full page.

Full pages (`accountPage` is `account` or `history`) hide the bottom nav. Account also hides the mini player. History keeps the mini player.

Bottom nav: inset pill, horizontal padding 16.dp, bottom 12.dp, height 70.dp, corner 28.dp, fill `#120810`, border white 8%. Tabs: Home, Search, Library, Downloads. Icon 22.dp, label 11.sp, 2.dp gap, then a 16×2.dp accent tick when selected. Selected color accent, otherwise muted. Tab clicks call `openPlace(index, null)`. Search from the tab does **not** open the keyboard.

Expanded player is a full-screen `Dialog` (`usePlatformDefaultWidth = false`, `decorFitsSystemWindows = false`) so it covers the shell. It applies its own safe-drawing inset.

## 5. Home

File: `ConnectedHomeScreen.kt`. Test tag `home-feed` stays on the `LazyColumn`, not a wrapper.

Top glow is drawn **behind the list** (`drawBehind`), height 280.dp, `#050308` → `#0B0610` → transparent. Content padding: start/end 16.dp, top 0, bottom 24.dp. Item spacing 18.dp.

Order of items (keys must stay unique):

1. `header` — `Header` with bell.
2. `search` — fake field, height 50.dp, pill (25.dp radius), white 6% fill, white 10% border, search icon 18.dp muted, placeholder “Search for songs, artists, albums…” 14.sp. Tap opens Search and the keyboard. It is not a real text field.
3. `connection` — only if `state.error != null` and the user is not in the sign-in flow. Panel title “Connection”, error in pink, Retry. Network failures are stored as `error = null`, so offline Home shows the last cache with **no banner**. A real HTTP error (for example signed-out 401 text) still shows. Recommendation failures do not set this banner. There is **no top progress bar**.
4. `hero` — if recommendations are non-empty. First **8** recommended tracks in `HomeHeroCarousel`. Key stays `"hero"`.
5. `quick-explore` — always.
6. `genres` — six genre tiles, See all opens the genre page.
7. `recent-title` + `recent-row` — only if history is non-empty. First **12** unique plays. Hidden when empty. **Not** `ServerHome.recent` and not the library shelf.
8. `empty-shelf` — only if home data loaded, hero tracks empty, library tracks empty, shelf empty, and history empty. Copy: “Your shelf is empty” / “Add songs to your library to see them here.”
9. `recommended-title` + rows — up to 20 recommendation tracks. No See all. Keys `track:${id or videoId}`.

### Recommended carousel

`HorizontalPager`, page spacing 12.dp. If more than one page, end content padding 36.dp so the next card peeks. Dots: active 7.dp pink, inactive 6.dp white 28%, 3.dp horizontal padding.

`RecommendedCard`: height 176.dp, corner 22.dp, pink horizontal gradient. Artwork, if any, is the right 62% width, cropped. A left-to-right scrim (`#1A0A14` at ~94%, ~72%, then transparent) keeps the text readable. Badge: sparkle 12.dp gold, “Recommended for you” 11.sp, white 16% pill. Title 22.sp Bold, artist 13.sp white 82%, both one line. Play control: 32.dp pink circle, white play 18.dp, label “Play Now” 14.sp SemiBold. The whole card is the click target.

Tap plays that track inside the **full** recommended list (not only the 8), matching by id and video id.

Artwork requests: decode size in pixels (hero 360.dp, row 48.dp, recent card 112.dp), `Scale.FILL`, `Precision.INEXACT`, shared `artworkDecodeDispatcher` (IO, parallelism 2), **crossfade off**.

### Quick Explore

Title 20.sp Bold. Four equal cards, height 78.dp, gap 8.dp, corner 16.dp, white 5% fill, white 10% border. Icon 22.dp `#FF6B9D`, label 12.sp, gap 6.dp. Labels: Songs, Albums, Artists, Playlists. They open the **library category** (`libraryFromShortcut = true`). Back returns to Home. They do not open Search.

### Browse by Genre

Home shows six tiles, three per row, gap 10.dp, height 92.dp, corner 16.dp. Photos:

| Name | Drawable |
|------|----------|
| Pop | `genre_pop` |
| Hip-Hop | `genre_hiphop` |
| Rock | `genre_rock` |
| R&B | `genre_rnb` |
| EDM | `genre_edm` |
| Indie | `genre_indie` |

Bottom scrim transparent → black 72%. Name 14.sp SemiBold, white, bottom-start padding 10.dp. Tap sets the search query to that word and opens Search **without** forcing the keyboard (`openBrowse`).

See all opens `accountPage = "genres"` (`BrowseGenresPage`), still inside the shell. Same grid, plus extra names that **reuse** those six photos (there are no extra assets): Jazz and Soul and Gospel → R&B; Lo-fi, Folk, Ambient, Focus → Indie; Classical, Latin, K-Pop, Piano → Pop; Country, Metal, Blues, Punk → Rock; Afrobeats, Reggae, Disco → EDM. The page scrolls vertically. Back is “←  Back” in pink. Picking a genre searches it; back from Search returns to this page because the stack holds `0:genres`.

### Recently Played

Source: `GET /api/history`, newest first, distinct by library id, else video id, else title. Empty history hides the section. Do not fall back to `home.recent` (that list is library `last_played`, limit 8, and was treated as the wrong data).

Row cards: width and art 112.dp, corner 16.dp, fallback `raised`. Title 13.sp, artist 12.sp. Horizontal gap 12.dp. Tap plays that index in the visible 12.

See all: “See all” 13.sp + 16.dp chevron. Opens `accountPage = "recent"`. Full unique list, rows 60.dp, art 48.dp corner 10.dp, title 15.sp, artist 12.sp, gap 4.dp. No heart. Empty copy: “Songs you play show up here.” Title 28.sp SemiBold. Back returns Home.

### Recommended list rows

`HomeTrackRow`: height 60.dp, art 48.dp corner 10.dp, title 15.sp, subtitle “artist · m:ss” 12.sp (duration omitted if ≤ 0). Duration is milliseconds. Heart 36.dp hit target: filled 22.dp pink when favourite, outline 20.dp white 55% otherwise. Disabled while home is loading or the track id is blank (pending recommendations cannot be favourited from Home). Play chip 34.dp, white 8% circle, outline play 18.dp. Row click and play chip both play the index in the full recommended list.

### Connection panel

`HomePanel`: surface card, corner 24.dp, padding 18.dp, title 18.sp SemiBold, content gap 12.dp.

## 6. Search

File: `BrowseScreens.kt`.

Two visual modes. `atTop = focused || query is not blank || category != "All"`.

**Discover** (`!atTop`): header with bell, title “Search” 32.sp Bold, subtitle “Find songs, artists, albums, playlists and more” 14.sp muted, then the field, then `SearchDiscover`.

**Results** (`atTop`): the big title and header are hidden so the field sits at the top. Category chips follow. There is **no back chevron** beside the field.

Top wash: 240.dp, `#050308` → `#0B0610` → transparent. Page padding horizontal 16.dp, top 8.dp.

### Field

`OutlinedTextField`, pill, single line, max 200 characters. Placeholder 15.sp. Fill `#1A1018`. Border white 10% unfocused, 16% focused. Cursor accent. Leading search icon muted. Trailing clear (Close) only when the query is non-empty. IME action Search hides the keyboard.

Home / header / Library / Downloads search sets `openKeyboard`. On the next frame the field requests focus and shows the keyboard, then clears the flag. Bottom-nav Search does not.

Genre picks set `initialQuery` and do not open the keyboard.

### Discover content

Spacing 22.dp. Bottom padding 24.dp.

1. **Browse by Category** — same four cards as Quick Explore (78.dp, pink icons). They set the local chip (`Songs`, `Albums`, `Artists`, `Playlists`). They do **not** open Library.
2. **Recent Searches** — only if non-empty. Stored in SharedPreferences `muify_search` / `recent`, up to 8 lines. “Clear” drops them. Each row: history icon 18.dp, term 15.sp, forward arrow 16.dp, vertical padding 12.dp, hairline white 8%. Tap fills the query.
3. **Popular Searches** — first 6 of `GET /api/explore` trending, loaded only after Search is composed. Two-column cards, height 112.dp, gap 10.dp, bottom 10.dp, corner 18.dp. Fallback gradient under the artwork. Scrim `#140810` at 80% → 40%. Title 15.sp Bold, subtitle “Song” 12.sp white 75%, arrow 16.dp at the end. Tap searches the title.

### Result chips

Horizontal scroll, gap 8.dp: All, Songs, Albums, Artists, Playlists. Selected: accent fill, white 14.sp text, no extra border color change beyond accent. Unselected: transparent, white 16% border, foreground text. Padding horizontal 16.dp, vertical 8.dp, pill.

Empty query + a category shows **only the chips** and a weighted spacer. No “Searching…”, no “No songs found.” Choosing All with an empty unfocused field returns to discover.

### Results list

“Searching…” 14.sp plus four skeleton rows (`SearchPlaceholder`) only while the query is non-blank, results are still pending, **and** nothing visible yet. Skeletons: 44.dp art `#2A1524` corner 14.dp, bars 12.dp / 10.dp, widths alternating 72% and 56%, second bar 34%, color `#3A2434`. As soon as one song (or an error, or artists/albums for that filter) is visible, the placeholder hides. There is no spinner inside the scrolling list for the search itself.

List spacing 18.dp, bottom padding 24.dp.

- **All**: top result if any song, then Songs (with “See all ›” that sets Songs), then artists if loaded and non-empty or errored, then albums the same way.
- **Songs / Artists / Albums**: that section only. Section “See all ›” is hidden when already inside that chip.
- **Playlists**: static “No playlists found.” Search does not query playlists.
- Empty songs after both loads finish: “No songs found.” Same pattern for artists and albums.
- Artist tap sets category Songs and query to the artist name (200 chars).
- Album tap sets Songs and query `"title artist"`.

Top result card: corner 16.dp, white 6% fill, white 10% border, padding 10.dp. Art 56.dp corner 10.dp. Title 16.sp SemiBold, subtitle “Song · artist” 13.sp. Trailing play 36.dp accent circle, or a 22.dp accent spinner if `preparingId` matches. Current play path does not set `preparingId`, so the spinner stays inactive.

Song rows: art 48.dp, title 15.sp SemiBold, subtitle 13.sp, vertical padding 4.dp. Optional outlined play circle 34.dp, white 22% border, icon 18.dp. Artists use a circle art shape and subtitle “Artist”.

Tap hides the keyboard and plays immediately. The current song stops, the clicked song is placed on the mini player, and buffering happens there. No “Preparing audio…” row state.

Errors render as muted text. If any of local/songs/artists/albums errors is set, a “Retry search” button in accent appears.

## 7. Library

File: `LibraryScreen.kt`. Real backend data only. Never `sampleHomeData`.

Header uses the **search** icon (not the bell). Title block is the first lazy item.

Menu (`category == "menu"` and no opened collection): title “Library” 28.sp Bold, subtitle “{n} songs on your shelf · {stored} / {limit} stored” 13.sp. Then a row of glass chips (corner 18.dp, vertical padding 14.dp, icon 20.dp pink, label 11.sp): Playlists, Albums, Artists, Songs. Then rows:

- Liked Songs — “{n} songs” — opens category `Liked`
- Downloads — “Saved on this phone” — tab 3
- Recently Played — “Listening history” — history page on the library tab
- Your Playlists 20.sp Bold, or “No playlists yet.”

Menu rows: padding horizontal 14.dp vertical 12.dp, glass icon plate 40.dp corner 12.dp, title 15.sp Medium, subtitle 12.sp, chevron 14.dp muted. Divider white 6% inset 66.dp. Liked and the shortcut rows set `showDivider = false`.

Category pages show “←  Back” in pink and the category name (Liked Songs, or the category string). Back from a category opened **inside** Library returns to the menu. Back from a category opened by **Home Quick Explore** returns to Home (`openedFromOutside`). If a playlist/artist/album list is open, the first back closes that list (`openedTitle`).

Songs / Liked: `LibraryTrackRow` height 60.dp, art 48.dp corner 10.dp, title 15.sp, “artist · m:ss” 12.sp. Favourite is the text glyph ♥ / ♡ 18.sp, pink or muted, padding 8.dp. Empty songs: “No songs yet. Search for something and it will be kept here.” Empty likes: “No liked songs yet.”

Artists: grouped by artist or “Unknown artist”, sorted by count descending then name. Subtitle “{n} songs”. Opens a titled track list.

Albums: only tracks with a non-blank album. Subtitle is the first artist, else “{n} songs”. Empty: “Album names appear when a download includes them.”

Playlists page: Favourites row (count), then playlist cards. Playlist row height 68.dp, glass corner 16.dp, art 52.dp corner 12.dp, “{n} songs”, play circle 36.dp white 8%.

Opened list empty: “No songs in this list yet.” Loading with no tracks: five skeleton rows (40.dp plate, 55% and 32% bars).

Sign-in copy if needed: “Sign in to see your library.” Errors are pink with Retry.

Liked keys in the lazy list are `liked:${track.id}`.

## 8. Downloads

`DownloadsScreen`. Header with search icon. Title “Downloads” 32.sp Bold. Body: “Songs already on the server play from there and buffer as they stream. This list is only what the server is still fetching.” 14.sp, line height 22.sp.

Filters in a 2-column grid of 48.dp buttons, corner 22.dp, gap 8.dp: All, Queued, Downloading, Failed, On device. Selected fill accent with black label; unselected surface with muted label. Custom 18.dp canvas icons (back chevron, list marks, download arrow, phone).

Empty copy depends on the filter (nothing waiting / none queued / none downloading / no failures / none on device).

Rows reuse `SongSummary`: 44.dp plate corner 14.dp with a ♪ glyph in accent, title and artist. Status name lowercased with spaces. Downloading shows `LinearProgressIndicator`. Failed has Retry. Every row has Remove. This list is the in-memory `homeData.downloads` sample path unless something else writes it; it is not the stream cache.

## 9. Player

### Mini player

Shown above the nav when a track exists. Outer padding horizontal 12.dp vertical 6.dp. Glass, corner 18.dp, inner padding horizontal 10.dp vertical 4.dp.

Seek bar on top (no time labels, pink thumb with a soft halo). Then a row: art 36.dp corner **14.dp** (not 10), title 14.sp Medium, subtitle 12.sp. Subtitle is the error string if any, else “Buffering…” while buffering, else the artist. The text block’s content description is “Open now playing” and expands the player. Play/pause is 40.dp accent, white 28% ring, icon ~48% of the button (about 19.dp). Pause icon when `state.playing`.

Connection copy “Could not play this song. Check your connection and try Play again.” appears only when the player has an error, the device has no `NET_CAPABILITY_INTERNET` (not `VALIDATED`), and the item is not waiting for audio (blank id and status not ready). “Could not connect to the audio player.” is a controller-connect failure.

### Resting expanded player

Full-screen dialog. Background `#07040C` → `#0B0610`. Safe drawing applied here.

The page column scrolls. Bottom padding 120.dp leaves room for the resting sheet. Horizontal padding 18.dp. Top spacer 48.dp so the header is not flush with the status bar inset.

Header row height 52.dp:

- Chevron down, “Close player”.
- Center: “PLAYING FROM” 11.sp, letter-spacing 1.4.sp, muted. Under it the album if non-blank, else **“Your queue.”** 16.sp SemiBold, one line. Horizontal padding 48.dp so it clears the icons.
- More: dropdown `#24141F`. One item: “Save on this device”, “Saving”, or “Saved on this device”. Disabled while that id is saving.

Artwork: **`fillMaxWidth(0.86f)` and `aspectRatio(1f)`**, corner 18.dp, black fallback. Do not enlarge it.

Title 26.sp Bold, artist 15.sp. Heart 28.dp, accent when favourite, otherwise foreground. Disabled while `favouriteBusy`. Pending tracks import then toggle; the heart must not flip if the import already returned the desired state.

Seek: times **below** the bar (`PlaybackTimes` 12.sp muted, space-between). Track is 3.dp, white 16% rail, accent 35% buffered, accent played. Thumb is accent 6.dp with a 10.dp accent 22% halo. Inset 12.dp. Drag is horizontal; release seeks. Semantics: “Seek song” and “Playback position”.

Transport, space-evenly, top padding 6.dp: shuffle, previous, pause, next, repeat. Side icons 48.dp targets, glyphs 28.dp, accent when shuffle is on or repeat is not off. Repeat icon switches to repeat-one when mode is one. Play/pause **72.dp** with a glow ring `(size + 16).dp` at accent 28%, plus the white 28% border. Labels: “Shuffle on/off”, “Previous song”, “Next song”, “Repeat one/all/off”, “Pause”/“Play”.

Status line under the controls, if any: error, else “Buffering…”, else `state.message`. Color `#FF6B9D`, 13.sp, one line.

Then 22.dp + 28.dp spacers. No vertical `weight` inside this scrolling column.

### Up Next sheet

Fixed-height column aligned to the bottom, horizontal margin 10.dp, bottom 8.dp. Corner 32.dp, fill `#140C12`, border white 10%, padding horizontal 12.dp vertical 8.dp. Grab handle 36×4.dp, white 45%, pill.

Segmented control: black 35% pill, padding 4.dp. Tabs Up Next / Lyrics / Details, 13.sp, selected accent fill and white SemiBold, otherwise muted Medium, vertical padding 8.dp.

- Up Next: “Nothing is queued next.” or a `LazyColumn` with **no scrollbar**. Rows: art 48.dp corner 10.dp, title 16.sp Bold, artist 13.sp, menu icon 22.dp white 55% (visual only, not a drag handle). Vertical padding 8.dp. Tap jumps to that queue index. List `weight(1f)` is legal because the sheet is a fixed-height column, not the scrolling page.
- Lyrics: only “Lyrics are currently unavailable.” 14.sp, vertical padding 24.dp. Do not invent lyrics.
- Details: Title, Artist, Album if non-blank, Duration if > 0, formatted `m:ss`. Labels 12.sp muted, values 15.sp, two lines max, vertical padding 6.dp. This column scrolls on its own.

### Swipe-up compact header

`expand` goes from 0 (sheet peek) to 1 (sheet as tall as it can be). Sheet height = peek 112.dp + travel. Travel is viewport height minus header reserve 116.dp minus 8.dp gap, at least the peek. The sheet cannot cover the compact header.

Header fade starts after expand 0.4 and is full at 1. The big page fades out from expand 0.15 to 1.

Compact bar (`SwipedPlayerBar`): art **68.dp** corner 14.dp, title **22.sp** Bold, subtitle 13.sp (error / “Buffering…” / artist). Seek with times **beside** the bar (12.sp, 10.dp gaps). Beside-times thumb is **white** 7.dp, no halo, inset 4.dp. Play/pause **60.dp**, `flat = true`: accent fill, **no glow and no white ring**.

### Scroll and dismiss rules

Both the player page and the Up Next list scroll. Nested scroll in Compose 1.7 prefers the outer parent on pre-scroll, so the connections are written so:

- Dragging the list up grows the sheet until expand is 1, then the list scrolls.
- Dragging the list down collapses the sheet only when the list is at the top (index 0 and offset 0). On Lyrics/Details the list-held check is skipped (`panel == "up"`).
- Dragging the page down collapses the sheet before the page scrolls up.
- Fling thresholds: about 700 px/s to snap open or shut; otherwise snap to 1 if expand > 0.42, else 0. Spring animation.
- Dismiss (close player) only when the sheet is fully collapsed **and** page scroll is 0 **and** (if the panel is Up Next) the list is at the top. Threshold 96.dp, or a quarter of that with a downward fling over 1200. Otherwise the offset springs back.
- Do not use `BoxWithConstraints` for the sheet height. Viewport comes from `onSizeChanged`.

## 10. Auth and membership

Signed-out flow replaces the shell. System back from login/signup returns to welcome before it can exit.

### Welcome

Background `#0B0610` plus two blurred pink strokes (`WelcomeWave`, accent `#FF2D78` and `#FF5C93`). Horizontal padding 28.dp, top 36.dp, bottom 20.dp.

Glass logo plate 84.dp, corner 26.dp, logo 46.dp. Wordmark “Muify” 40.sp SemiBold. Eyebrow “SELF-HOSTED MUSIC” 11.sp, letter-spacing 2.2.sp.

Pager height 176.dp, three pages. Lead and highlight are 32.sp SemiBold, line height 38.sp. Highlight is accent. Body 15.sp muted, line height 21.sp.

1. “Your music,” / “anywhere.” / “A private, self-hosted music experience. Stream, organize, and enjoy your collection across all your devices.”
2. “One library,” / “every device.” / “Desktop and Android play the same songs from this server.”
3. “Search once,” / “keep it here.” / “Find a song and Muify stores it for the next time you press play.”

Get Started: height 52.dp, pill, gradient `#FF5C93` → accent, white 28% border, play icon 18.dp, label 16.sp SemiBold. Opens signup.

Log In: same height, glass, 16.sp Medium. Opens login.

Dots: selected 8.dp white, others 7.dp white 28%, gap 7.dp.

### Login / signup card

Centered card, corner 32.dp, surface fill, padding horizontal 24.dp vertical 28.dp. The column is at least the viewport tall and scrolls with the IME (`imePadding`).

Logo 48.dp. Title 30.sp SemiBold: “Welcome back” or “Create account”. Subtitle 14.sp: “Sign in to your music on this server.” or “A private shelf on this Muify server.”

Fields (`AuthField`): label 14.sp, gap 6.dp, height 48.dp, corner 16.dp, fill black 25%, border white 10%, text 16.sp, cursor accent. Password uses the platform transformation.

- Signup: Name (≤ 40), Email optional (≤ 254, email keyboard), Username, Invitation code (if required), Password.
- Login: Username, Authenticator code if enabled (≤ 6, number keyboard), Password.

Errors 14.sp `#FF6B9D`. Primary button height 48.dp, corner 24.dp, accent, white text. Disabled at 40% accent. Labels: “Please wait…”, “Create account”, “Sign in”. Enabled when username and password are set, and signup also needs a name.

Footer: “New here? Create account” or “Already have an account? Sign in”. The action word is `#FF6B9D`.

### Subscription gate

Shown for a signed-in non-premium user. Home is not loaded. Polls membership every 15 seconds.

Logo 36.dp + “Muify” 20.sp. Hero card corner 32.dp, gradient `#38253E` → `#210F20`, gold 15% border, padding 24.dp. Icon plate 64.dp corner 16.dp, gold 10% fill, gold 25% border, premium icon 32.dp.

Kicker “YOUR PRIVATE MUSIC MEMBERSHIP” 11.sp gold, letter-spacing 1.6.sp. Title “Unlock Muify Premium” 30.sp SemiBold, line height 36.sp.

Status copy:

| Status | Body |
|--------|------|
| pending | Request is with the administrator; the page checks automatically. |
| rejected | Not approved; can request again when allowed. |
| revoked | Premium removed; account, playlists, favourites, and history stay. |
| expired | Membership ended. |
| active | “Checking your membership…” |
| else | Account is ready; request membership or ask an admin. |

Feature lines, gold 18.dp icons, 14.sp: Stream your music; Discover songs and artists; Create personal playlists; Listen across your devices.

Status chip: “Membership status” plus a gold pill (`membershipLabel`: Pending approval, Active, Request rejected, Access revoked, Expired, Inactive). Optional request time, rejection reason, and retry time via `formatWhen` (short date, medium time).

Pending: box “Awaiting administrator approval”. Otherwise “Request Subscription” 48.dp pill, disabled when busy or `canRequest` is false, with `requestMessage` under it.

Footer row: Refresh Status (gold), Account settings (muted), Logout (muted). Footnote 12.sp centered: “Memberships are managed by your administrator. No payment details required.”

## 11. Profile, account, settings, history

### Profile page

Not a full-screen overlay in the `fullPage` sense; bottom nav stays. Card corner 32.dp, padding 24.dp, centered. Avatar 80.dp accent circle, initial 30.sp. Name 24.sp SemiBold, @username muted. Premium badge if premium.

`PremiumBadge`: “♕  PREMIUM”, 10.sp Bold, letter-spacing 1.sp, color `#FF6B9D`, fill 12%, border 35%, pill, padding horizontal 10.dp vertical 5.dp.

Stat tiles corner 22.dp, padding 14.dp, value 26.sp SemiBold: Songs, Likes, Plays. Action rows corner 20.dp, padding 16.dp: Settings, Listening history.

Log out button height 48.dp, pill, `#5A2E38`. Confirm panel corner 24.dp, `#241424`: “Log out of Muify on this device?”, Stay (white 6%) and Log out (accent).

### Account page

Full page (no nav, no mini player). “←  Back” in `#FF6B9D`. Title “Your account” 32.sp. Membership card, then a form card corner 28.dp padding 18.dp. Display name ≤ 40, email ≤ 254. Helper: “Your email helps the administrator identify your account. It is not used for payments.” Fields are outlined, corner 14.dp, fill `#0B0610`, border white 8–12%. Save height 48.dp pill, “Saving…” / “Save account”, disabled when busy or the name is blank.

Membership card lists Status, Started, Expires. If a start exists and expiry is null, Expires reads “Lifetime membership”. Missing dates are an em dash.

### Settings

Header with search icon above the page (the page itself has no back control; system back pops). Title “Settings” 32.sp. Link “Account & membership details  →” in gold. Same name field. Checkbox row corner 20.dp: “Download when you press play” / “Songs already stored play immediately.” Checked color accent.

Storage card: music bytes, stored/max songs, disk free/total. `formatBytes` is the usual KB/MB ladder in `AccountScreens.kt`.

Update card: “Check for update”, “Version {build}”, “Compares this copy with the version on your server.” Button height 40.dp corner 12.dp, white 8%. “Checking…” while saving.

Save is a 52.dp accent pill, disabled unless dirty, not saving, and the name is non-blank. Disabled fill `#2A2430`. “Profile” link centered in gold. **Refresh was removed** from Settings.

### Listening history

Full page (nav hidden, mini player kept). “←  Back”. Title “Listening history” 32.sp. Loading: “Loading your plays…”. Empty: “Plays you start from now on are listed here.” Rows: corner 18.dp, surface fill, padding 14.dp, title and artist, listen length on the right (`formatListen`). This is the bell page. It is **not** the Home Recently Played list (that one is unique tracks, no durations of the listen).

## 12. Decisions that are easy to undo by accident

- Home has no loading bar. Cache is `filesDir/home.json`. Offline does not show “Could not reach Muify…”.
- Recently Played is history, not `home.recent` and not the daily mix.
- The carousel above Quick Explore is recommendation songs, not `hero.tracks`. `hero.tracks` is only part of the empty-shelf check.
- Quick Explore opens Library and must return to the previous screen. Search category cards stay on Search.
- Genre See all is a Home page, not Search. Only six real photos exist; extras reuse them.
- Search has one field. “Searching…” is outside the list and disappears when any hit is visible. No back arrow on the field. Home search opens the keyboard; the tab does not.
- Playlist search is an empty state, not a library jump.
- Player art stays 86% width. Sheet max stops under the compact header. Both scrolls stay. No scrollbar. Lyrics stay the unavailable sentence.
- Hearts on Home are real favourites and disabled without a library id. Library likes use text hearts, not the icon.
- Header has no premium pill. Badge text is “♕  PREMIUM” in `#FF6B9D`.
- Logo is the drawable. Greeting “Good afternoon / Naif”, `FeaturedCard`, `ShelfSection`, `DailyMixSection`, and `ListeningSection` still compile but are **not** on the live home. Their gold (`#E1BA84`, `#E7BA7B`) and purple cards (`#38273E`, `#2E1D32`) are the old shelf look. Do not put them back on Home.
- Extra parameters on `HomeContent`, `HomeState`, and `SearchScreen` stay at the end with defaults so `HomeScrollTest` and `MusicSearchTest` positional calls keep compiling.
- Duplicate lazy keys crash. Duration displayed to users is `m:ss` from milliseconds.
- One safe-drawing inset on the shell. Player dialog adds its own because it is outside that padding.

## 13. Source map

| UI | File |
|----|------|
| Window, glass, header, nav, logo, dead shelf cards | `MainActivity.kt` |
| Home, genres, recent page | `ConnectedHomeScreen.kt` |
| Search, downloads | `BrowseScreens.kt` |
| Library | `LibraryScreen.kt` |
| Mini, expanded, sheet, seek | `PlayerUi.kt` |
| Welcome, auth, membership gate | `AuthScreens.kt` |
| Menu, profile, account, settings, history, premium badge | `AccountScreens.kt` |
| Unused daily mix / listening | `HomeSections.kt` |
| Back stack | `docs/NAVIGATION.md` |
