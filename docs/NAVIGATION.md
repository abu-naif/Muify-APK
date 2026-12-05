# Muify navigation and back stack

Custom stack in `MainActivity`. Not Navigation Compose.

## Tabs

| Index | Screen |
|------:|--------|
| 0 | Home |
| 1 | Search |
| 2 | Library |
| 3 | Downloads |

`openPlace(tab, page)` pushes `"$selectedTab:$accountPage"` then switches.  
`openPlace(0, null)` clears the stack and goes to Home root.  
The app exits only from Home with nothing open (no menu, player, auth form, or stack).

## Account / overlay pages (`accountPage`)

Handled before the tab `else` branch:

| `accountPage` | UI | Shell (nav + mini player) |
|---------------|----|---------------------------|
| `profile` | Profile | yes |
| `settings` | Settings | yes |
| `account` | Account edit | **full page** (no bottom nav) |
| `history` | Listening history (bell) | **full page** |
| `recent` | Recently Played see-all | yes |
| `genres` | Browse by Genre see-all | yes |

`fullPage = accountPage == "account" || accountPage == "history"`.

## `goBack` order (one step each time)

1. Close profile menu  
2. Collapse expanded player  
3. Dismiss logout confirm  
4. Auth form → welcome  
5. **Search inner** (`consumeSearchBack`)  
6. **Library inner** (`consumeLibraryBack`)  
7. Pop tab/page stack  
8. Clear leftover `accountPage`  
9. Else if not Home → tab 0  

## Search inner back

Bound while Search is visible (`onBindBack` → `consumeSearchBack`):

1. Category ≠ `All` → set `All` (back to discover chips/header)  
2. Else non-blank query → clear query  
3. Else focused → unfocus and hide keyboard  
4. Else do not consume → stack pop  

Browse by Category cards set local `category` only. They never call `openPlace(2, …)`.

`atTop = focused || query.isNotBlank() || category != "All"`.

## Library inner back

Bound while Library is visible.

| How you opened the category | Back does |
|-----------------------------|-----------|
| From **Library menu** chips | Close opened list if any, else category → `menu` (stay on Library) |
| From **Home Quick Explore** (`libraryFromShortcut = true`) | Close opened list if any, else **pop stack** → previous screen (usually Home) |

On-screen “← Back” follows the same rule (`openedFromOutside` / `onLeave`).

When the stack leaves Library for another tab, category resets to `menu` and `libraryFromShortcut` clears.

## Home shortcuts

| Control | Action | Back |
|---------|--------|------|
| Quick Explore Songs / Albums / Artists / Playlists | `libraryCategory = label`, `libraryFromShortcut = true`, `openPlace(2, null)` | Previous place (Home) |
| Browse by Genre tile | `openPlace(1, null)` with search seed = genre word | Search inner, then previous |
| Browse by Genre See all | `openPlace(0, "genres")` | Home |
| Recently Played See all | `openPlace(0, "recent")` | Home |
| Bell | `openPlace(selectedTab, "history")` | Previous tab + page |
| Logo / title | `openPlace(0, null)` | Clears stack → Home root |

## Why Quick Explore used to land on Library

`LibraryScreen` always treated “category ≠ menu” as an inner step and set category back to `menu`. Quick Explore opened Library already on Songs/Albums/…, so the first back showed the Library menu instead of Home.

Fix: `libraryFromShortcut` / `openedFromOutside`. Only in-library category picks consume back into the Library menu.

## Related code

- `MainActivity.kt` — `openPlace`, `goBack`, `libraryFromShortcut`, binders  
- `LibraryScreen.kt` — `onBindBack`, `openedFromOutside`, `onLeave`  
- `BrowseScreens.kt` — Search `onBindBack`, category chips  
- `ConnectedHomeScreen.kt` — Quick Explore, genres, recently played
