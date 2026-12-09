# Backend contract audit — Phase 0.4

Date: 2026-12-08. Branch: `rewrite`. Inspected commit: `0af856ac936802572433a9336052a72e4e547246`.

## 1. Executive summary and evidence scope

The active client exposes **35 explicit Muify method/path operations**, plus **one server-supplied artwork GET family** whose exact paths are not defined by the client (36 inventory entries). External YouTube/NewPipe operations are separate and not counted. Counts distinguish methods on the same path, but not query variations or repeated calls. This is a client contract reconstruction, not a server specification.

**V** = verified static client behavior; **U** = server guarantee or runtime behavior unverified; **R** = inferred risk; **P** = proposal requiring review. None of the server guarantees below were independently verified. No HTTP requests, application execution, builds or tests occurred. No source changes or technology decisions were made.

Read alongside [playback audit](01-playback.md) and [behavioral contract](../specifications/playback.md); playback concurrency is not re-audited here. Source references below are relative to `app/src/main/java/com/example/muify/` at the inspected commit. `HR` = `HomeRepository.kt`; `HA` = `HybridPlaybackApi.kt`; `HC` = `HybridPlaybackCoordinator.kt`; `REP` = `HybridRepresentation.kt`; `BYTES` = `HybridDataSource.kt`.

Availability: a targeted file-name inventory of the rewrite checkout found no Python backend source, OpenAPI/Swagger specification or backend schema package. Existing documents are UI/navigation/native-audio notes and rewrite documents, not authoritative API definitions. Top-level inspection of the other explicitly listed workspace root found only agent support metadata. The original sibling checkout was not searched or modified. Backend source is therefore **not available in the inspected authorized material**, rather than proven nonexistent elsewhere. No clone, private-resource retrieval or service access was attempted. FastAPI remains owner-reported context from reconnaissance.

## 2. API inventory and schema references

### Shared request profiles

Each inventory row inherits its profile's headers/authentication, status/error handling, timeout/retry/cancellation rules. Row-specific behavior overrides that profile.

- **J (HR:175–213):** base-relative endpoint; cookie jar attaches matching cookies, no explicit bearer header; body → `Content-Type: application/json`; no body produces GET except explicit DELETE. Successful HTTP **2xx** must contain a JSON object (even otherwise unused responses); 204/empty is not specially handled. Non-2xx becomes `HomeApiException(status, error string or generic message)`. HTTP 401 clears persisted session, cached home/library and playback snapshot; other caches are not all cleared there. JSON bodies are buffered with `body.string()` without an explicit size cap. Connect/read/whole-call timeouts 15/25/35 seconds. Asynchronous calls cancel via `Call.cancel()` on coroutine cancellation. No application retry loop in this helper; transport defaults are not an exactly-once guarantee. Redirects disabled.
- **H (HA:13–97):** same authenticated client/timeouts, both redirect options disabled, JSON bodies for prepare and empty bodies for heartbeat; any 2xx accepted, 204 maps to empty object, other success bodies must be objects. Non-2xx → status-bearing exception with generic message; transport failures lose original detail. Cancellation calls `Call.cancel()`. Unlike J, HTTP 401 does **not** clear repository session/caches. No generic retry loop.
- **B:** binary request through repository client (same matching cookie jar and disabled redirects), response consumed through Media3 or offline byte stream. No J 401 cleanup; status/EOF handling depends on consumer. No explicit bearer header. Consumer-specific timeouts described below.
- **O:** authenticated original byte ranges through HA, H client transport settings, strict range verification (§4); tracked active calls support cancellation. Upstream temporary bytes use a derived client with no cookies or origin/proxy authenticators.

`{id}` etc. denote encoded path segments. HR generally uses Java form-style URL encoding for path/query values; `streamUrl` instead uses path-segment construction. HA limits identifiers to `[A-Za-z0-9_-]{1,128}` and checks exact session/original paths and origin. Reserved-character compatibility should be confirmed; don't assume all IDs are UUIDs.

### Active operation inventory

“None” request means no body/query beyond the path. Response labels refer to schema notes immediately below. Unconsumed fields are not promises of absence.

| # / profile | Method / relative path | Query or body | Consumed success schema; behavior / calling subsystem | Source |
|---|---|---|---|---|
| 01 J | POST `/api/login` | `{username:string trimmed,password:string,otp?:string trimmed}`; OTP omitted if blank | `{user:User}`; auth UI | HR:215–221; HomeViewModel:105 |
| 02 J | POST `/api/signup` | `{username,password,displayName,email?,invitation?}` strings; trim except password, omit blank optional values | `{user:User}`; registration UI | HR:223–234; HomeViewModel:109 |
| 03 J | GET `/api/subscription/status` | None | `{user:User}`; membership gate/status recovery | HR:236–237 |
| 04 J | POST `/api/subscription/request` | `{}` | Object ignored; follows with #03; membership request | HR:239–242 |
| 05 J | POST `/api/favourites/{id}` | `{}` | `{favourite?:boolean}` defaults false; **toggle**, home/library | HR:244–247 |
| 06 J | POST `/api/favourites` | `{trackId:string}` | `{favourite:boolean}` required confirmation; explicit set true, playback | HR:250–257 |
| 07 J | DELETE `/api/favourites/{id}` | None | `{favourite:boolean}` required confirmation; explicit set false | HR:250–257 |
| 08 J | GET `/api/tracks` | `scope=library&limit=1000&offset=int` | `{tracks:Track[],total:number,stored:number,limit:number}`; sequential pages, max 20, empty page stops; library | HR:260–296 |
| 09 J | GET `/api/playlists` | None | `{playlists:Playlist[]}`; library | HR:277,333–338 |
| 10 J | GET `/api/favourites` | None | `{tracks:Track[]}`; library | HR:278–296 |
| 11 J | GET `/api/playlists/{id}` | None | `{tracks:Track[]}`; playlist detail | HR:308–310 |
| 12 J | GET `/api/home` | None | Home object; home feed, cached on success | HR:340–345,492–513 |
| 13 J | GET `/api/me` | None | Account object; account UI and after settings write | HR:516–518,642–654 |
| 14 J | GET `/api/settings` | None | Settings object; account settings UI | HR:520–522,656–672 |
| 15 J | PATCH `/api/account` | `{displayName:string,email:string}` trimmed | `{user:User}`; account edit | HR:524–530 |
| 16 J | PATCH `/api/settings` | `{displayName:string trimmed,autoDownload:boolean}` | Object ignored; follows with #13; settings edit | HR:532–538 |
| 17 J | GET `/api/history` | None | `{history:[{id:string,listenedSeconds?:number=0,track:Track}]}`; history/recent plays | HR:540–549 |
| 18 J | GET `/api/version` | None | `{build?:string=""}`; account build info | HR:551–553 |
| 19 J | POST `/api/logout` | `{}` | Object ignored; failure swallowed, local cleanup still occurs | HR:555–566 |
| 20 J | GET `/api/tracks/{id}` | None | `{track:Track}`; metadata/legacy preparation polling/offline save | HR:571–573 |
| 21 J | GET `/api/search` | `scope=local&q=string` encoded | `{local:Track[]}`; local stored search | HR:575–578; SearchViewModel:15–22 |
| 22 J | GET `/api/explore` | None | `{trending?:Track[]=[]}`; malformed individual rows skipped; search popular | HR:581–587 |
| 23 J | POST `/api/downloads` | `{videoId,title,artist,album,artistId,albumId:string,duration:number seconds,thumbnail?:string}` | `{track:Track}`; catalog import, legacy resolution, pending favourite import | HR:589–598; Recommendations:397–411; PlaybackViewModel:222 |
| 24 J | GET `/api/recommendations/next` | `limit=1..20`, optional nonblank `trackId`, 11-character `videoId`, `exclude` comma-separated distinct 11-character IDs, max 40 | `{recommendations?:Recommendation[]=[]}`; malformed rows skipped; home/queue | HR:601–612 |
| 25 J | POST `/api/listening-events` | `{type,source:string,position,duration:number seconds,videoId?,trackId?,fromVideoId?,fromTrackId?:string}`; blank IDs omitted | Object ignored; recommendation skip/complete/transition reports | HR:615–628; Recommendations:414–445 |
| 26 J | POST `/api/tracks/{id}/play` | `{}` | `{historyId:string}`; listening session creation | HR:630–631; PlaybackService:428–473 |
| 27 J | POST `/api/history/{historyId}` | `{seconds:number}` | Object ignored; accumulated listening report, every ~15 s plus final | HR:633–635; PlaybackService:428–473 |
| 28 J | GET `/api/playback-settings` | None | `{offline_enabled:boolean}` strict required boolean; save permission check | HR:637–638; OfflineTracks:24–26 |
| 29 B | GET `/api/stream/{id}` | None normally; framework may add byte ranges; offline request adds `X-Muify-Offline: 1` when returned URL points here | Audio binary; playback/cache uses constructed path; save uses returned `streamUrl` (not guaranteed same path) | HR:567–569; PlaybackService:90–140,341–425; OfflineTracks:28–64 |
| 30 H | POST `/api/playback/prepare/{videoId}` | `{requestId:UUID string,client:"android",hybridVersion:1,supportedRepresentations:string[]}` active path | Preparation object (§4); playback candidate selection | HA:21–33; HC:115–125 |
| 31 H | GET `/api/playback/sessions/{sessionId}` | None | Preparation/status object; selection polling and winner monitoring | HA:35; HC:145–187,292–338 |
| 32 H | POST `/api/playback/sessions/{sessionId}/heartbeat` | Empty body | Success object or 204; renewal; 30 s interval, selected auth/not-found/gone statuses stop winner | HA:36; HC:292–310 |
| 33 H | DELETE `/api/playback/sessions/{sessionId}` | None | Success object or 204; best-effort release, errors swallowed by cleanup caller | HA:37–39; HC:340–351,466–478 |
| 34 H | GET `/api/playback/sessions/{sessionId}/manifest` | None; returned `manifestUrl` must equal this path | Manifest (§4); verification | HA:41–44; HC:353–365; REP:67–89 |
| 35 O | GET `/api/stream/original/{sessionId}/{representationId}` | `Range`, `Accept-Encoding: identity`, `If-Match` validator when supplied | Exact 206 binary with matching metadata/hash; random access continuation | HA:46–52; BYTES:272–335 |
| 36 B | GET server-supplied artwork URL (`/api/artwork` family mentioned in service) | URL query/path supplied in metadata; no fixed client schema | Image binary; matching cookies required for backend art; Coil and notification loader | HR:139–161,747–750; PlaybackService:258–267 |

### Schema interpretation (client parser, not authoritative server types)

HR uses manual `JsonObject` access, not generated DTO deserialization. Extra keys are ignored by access; missing required keys/wrong structures can throw. `text` accepts primitive content (including numbers/booleans), with JSON null → null; therefore a nominal string type below is the intended consumption, not strict validation. Optional defaults do not universally tolerate malformed nonprimitive types. HR:641–756 is the authoritative parser reference.

| Schema | Required structure and consumed fields / defaults |
|---|---|
| Track (HR:704–712) | `id` primitive content required. `title,artist,album` text default `""`; `favourite` boolean default false; `duration` numeric seconds converted to Long milliseconds, default 0; `artworkUrl,streamUrl` nullable/blank→null URL resolved against backend; `videoId` nullable text; `status` defaults `ready`. Missing status can therefore falsely imply readiness if server schema changes. |
| Playlist (HR:333–338) | `id` required primitive content; `name,description` default empty; `count` Int default 0; `artworkUrl` nullable resolved URL. |
| User (HR:674–702) | `id` required; `username,displayName,email` default empty; `role` default `user`; `subscription` nullable object. Subscription: `status` default `inactive`, `starts_at,expires_at,requested_at,retry_at` nullable Double; `admin_access` default false; `can_request` true; `request_message,rejection_reason` empty. Epoch seconds interpretation confirmed for `expires_at` by premium check; other timestamp units not independently established. |
| Account (HR:642–654) | `user` required; optional `settings.autoDownload` defaults true; optional stats `tracks,likes,plays` default 0 when stats absent; present stats use required numeric access. |
| Settings (HR:656–672) | `user,settings,storage` objects required; `settings.autoDownload` defaults true; `storage.musicBytes,diskFree,diskTotal,maxTracks`, top-level `storedTracks` numeric tolerant Long default 0; `build` empty. |
| Home (HR:492–513) | `greeting,name`, `stats`, `weekly[]`, `dailyMix:Track[]` required; stats `plays,likes,tracks,listenedSeconds` numbers required, listened seconds truncated then divided to minutes. Optional hero object requires `title,tracks`, defaults subtitle/kicker empty. Weekly takes first four, card title/artist empty, artwork nullable. `recent:Track[]` optional empty, deduplicated by track ID. |
| Recommendation (HR:714–745) | Optional nested `track` preferred over top-level fields. Video ID must be length 11 or row dropped; nullable track ID; title fallback `Untitled` for absent/blank top-level title; artist/album empty; duration seconds defaults 0, clamped nonnegative then ms; artwork from nested artwork or top-level thumbnail; status nested/top-level then `external`. |
| History | See #17; no event timestamp consumed. HR numeric helper for required counts reads Double then Long; tolerant helper accepts Long/Double or returns 0. Integer widths/overflow and all server-side nullability remain U. |

### Inactive/experimental definitions

`PlaybackAudioResolvers.kt:24–107`, `HttpsAudioExtractor.kt:19–25,52–85` and `DirectPlayerAudioExtractor.kt:95–140` define configurable metadata GET (adds video ID query) and direct player POST (context/video ID/content checks), plus protocol-v2 capability plumbing. The active service does not instantiate this resolver selector (prior audit §§2,10); they are excluded from the count. HA can send `hybridVersion:2,nativeExtractionSupported:true`, but active HC calls the default v1. These are experimental client paths, not evidence of obsolete server routes. `app/src/phoneOnly/.../StandalonePlaybackActivity.kt` adds no direct HTTP request construction found in targeted inspection; it is an experimental variant, not a new API contract. No playlist create/edit/delete or standalone OTP enrollment/verification/reset endpoint was found in active request construction; absence in client is not proof the backend lacks them.

## 3. Authentication and authorization contracts

**V:** login/signup return a User and rely on server `Set-Cookie`, rather than extracting a token from JSON. OTP is optional login input, UI labeled authenticator code (up to six characters); no OTP challenge protocol is implemented (`AuthScreens.kt:215–266`). Username/email/display name/invitation trimming and password preservation are visible; passwords are not persisted by HR. No password-reset or session-refresh request is present.

Cookie jar (`HR:83–136,164–173`) merges cookies by name/domain/path, restores one persisted `senak_session` cookie lazily and attaches only unexpired cookies satisfying `Cookie.matches(url)`. The named cookie is stored using `cookie.toString()` in private Android SharedPreferences; other cookies remain memory-only. Expiry clears the persisted named session. `hasSession()` checks persisted name/expiry, not server validity. Domain/path/Secure/HttpOnly and expiry are parsed from actual server attributes; **their issued values, SameSite behavior and server revocation rules are unknown**. Private preferences are not evidence of encryption or complete backup protection. Session-cookie process persistence and clock dependence need platform parity review.

**V:** logout is best effort remotely and clears named cookie, home/recommendation/library-related caches and playback snapshot locally. It does not delete stream-cache/offline audio or explicitly stop active service work. The jar can retain other cookie names. J 401 cleanup is narrower than full logout; binary/H requests do not invoke it. HR caches/storage are account-independent. AccountViewModel logout and HomeViewModel epochs protect some UI results, not all concurrent playback/reporting; see playback contract I10. There is no distinct switch-account API: switching uses logout/login semantics and shared mutable session state.

**V:** User premium check grants admin/superadmin, otherwise active subscription with absent/future expiry in epoch seconds (`HR:44–58`). Membership `admin_access` is exposed but is not this check. HomeViewModel:123–229 gates entry, and on 403 may fetch subscription status; 401 routes toward sign-in. These are UI rules, not proof of server authorization enforcement. Offline saving separately checks global `offline_enabled` before fetching metadata/audio; `autoDownload` is a different account setting.

Credential separation: API, backend streaming, offline download and artwork share repository cookie matching; JSON stream/artwork values resolve against backend but can be absolute external URLs. Cookies are not attached indiscriminately, yet same-domain paths allowed by the issued cookie can receive them. Backend redirects are disabled, including artwork/audio clients derived from it; this avoids following backend-provided redirects but requires direct responses. Temporary hybrid and NewPipe clients have no cookies/authenticators; NewPipe additionally filters private headers and validates redirect targets. YouTube Music uses a separate no-cookie client. No actual credential leak is demonstrated; broad cookie scope, absolute metadata URLs and inconsistent auth invalidation require review.

## 4. Media preparation and streaming contracts (priority)

### Preparation and lifecycle

**V client expectation:** active prepare sends a random request UUID, `client:"android"`, v1 and runtime-supported representation names. It requires matching string `videoId` and eventually a string `trackId`; optional `sessionId` is retained for cleanup. It consumes `state` values `ready,preparing,hybrid,fallback,failed` for branching/diagnostics, optional `permanent.status`, `original.status`, `representation` and nested `error.code`. This is a partial parser, **not a complete allowed state-transition graph**. Permanent `ready` opens constructed `/api/stream/{trackId}`; it does not use a status-returned permanent URL. Hybrid state with session can open valid temporary bytes or ready original. Status must continue matching video identity. IDs for video preparation match `[A-Za-z0-9_-]{11}`; catalog track/history IDs are otherwise opaque.

Selection polls starting 500 ms, adds 250 ms up to 2.5 s; result wait is 90 s, not a proven end-to-end cancellation deadline. Only prepare 405/501 enables legacy import/poll fallback if no winner. Legacy #23/#20 polling is every 2 s, 120 s elapsed timeout, ready succeeds, failed/cancelled fails (`Recommendations.kt:397–411,609–610`). Search can queue a pending catalog video rather than wait for permanent media (`SearchViewModel.kt:144–164`). Original monitor polls at 1 s up to 180 s; failed/fallback/original failed ends winner. Non-auth HTTP status failures can be retried there; ordinary verification/transport IOException stops it. Heartbeat every 30 s ignores transient I/O; 401/403/404/410 ends authorization locally. Release is best effort, with no confirmed server acknowledgement persistence. All values are existing configurations, not rewrite requirements.

**U:** UUID idempotency, preparing after client disconnect, maximum lease TTL, renewal grace, stream validity after release, session ownership/account binding, server work cancellation, cleanup when a cancelled prepare never yields its lease, and valid status transitions. A UUID in a request is not proof of deduplication.

### Representation and byte protocol

| Client-required shape / behavior | Source and limits | Unverified server guarantee |
|---|---|---|
| Representation `{id,container,codec,mimeType:string,contentLength:integer,blockSize:integer,sourceUrl?:string,expiresAt?:string,sourceHeaders:object,upstreamValidator?:string}` | REP:30–63. Strict nonstring integer length 1..64 MiB, blockSize 65,536. Only advertised `m4a/aac`→`audio/mp4`, `webm/opus`→`audio/webm`. ID safe 1..128 characters. | Which formats/lengths server actually supports; whether desktop capabilities/client names accepted. These restrictions concern hybrid, not all ordinary playback. |
| Temporary source eligibility | HTTPS port 443 Googlevideo domain/subdomain, no userinfo, empty sourceHeaders, future `yyyy-MM-dd'T'HH:mm:ssXXX` expiry. Invalid source can be null while original remains usable. Optional validator must have strong quoted syntax. | Actual URL expiry/renewal, clock skew, regional/IP binding, validator stability. |
| Original-ready object | `status:"ready",manifestUrl:string,streamUrl:string,etag:string`; exact session manifest/original paths validated; origin cannot change (HA:41–64). | When original is complete/random-access; whether immutable for lease lifetime. |
| Manifest | REP:67–89: `representationId:string,contentLength:integer,blockSize:integer,hashAlgorithm:"SHA-256",fileSha256:64 lowercase hex,blockHashes:64 lowercase hex[]`. Count = ceiling(length/blockSize); original JSON `etag` must equal quoted `sha256-{fileSha256}`. | Trust/authenticity and publication atomicity; not a signed manifest. Client compares metadata and per-block hashes, not independently recomputing entire file digest before play. |
| Range requests | BYTES:272–335: complete block GET with `Range: bytes=start-end`, `Accept-Encoding: identity`, optional `If-Match`. Exact 206, exact Content-Range including total, exact numeric Content-Length, matching MIME ignoring case/parameters, absent or identity encoding, exact ETag when expected. Body must contain exactly requested bytes. | Ranges available before full download, strong conditional request semantics, 412/416 behavior, stable total/bytes across retries and concurrent sessions. |
| Same-representation handoff | Manifest must match all observed upstream block hashes; server blocks hash-verified; continuation staged before atomic provider change. Same encoded sequence, not codec/song equivalence (BYTES:134–193). | Original byte-for-byte preservation rather than transcoding/remuxing; manifest and stream consistency under replacement/eviction. |

**V:** ignored range HTTP 200, short/excess bodies, wrong length/MIME/encoding/validator/hash fail hybrid reads; they are not silently accepted as continuation. Direct NewPipe uses separately validated 512 KiB chunks and early EOF errors. Ordinary `/api/stream` uses Media3 behavior rather than the hybrid validator; no stronger complete-file/range guarantee can be inferred from that adapter. A complete cache hit needs known length and full byte coverage; partial stream cache cannot win as complete local audio. Server incomplete-file handling is U.

Offline save (`OfflineTracks.kt:24–64`) checks enablement, returns if target already exists, fetches track metadata and requires non-null `streamUrl`, then GETs it with offline header and five-minute whole-call timeout. Response must be 2xx/nonempty, copied directly to atomic file with rollback on interruption/failure; no expected whole length/digest check or concurrent-save coalescing is added. Filename hashes track ID without account identity. Thus “saved” is not independently verified representation completeness/entitlement. Download/import #23 prepares backend storage; it is distinct from explicit local offline save and from speculative stream caching.

## 5. Application data contracts

| Area | Verified client behavior / consistency assumptions | Unknown / compatibility concern |
|---|---|---|
| Library and playlists | Tracks paged by increasing row-count offset, max 20 pages of 1000; then separate playlist/favourite requests assembled into cached snapshot. Array order retained. Playlist details unpaginated; playlist count/artwork supplied. | No snapshot/version token: concurrent mutation can skip/duplicate paged rows or disagree with favourites/counts. Total/ordering stability, truncation semantics and playlist duplicate entries not specified. No client playlist write routes found. |
| Favourites | Library/home toggle endpoint; playback explicit desired true/false operations. Return boolean drives UI. | Toggle cannot safely be replayed after ambiguous response. Set operations look idempotent by intent, but server behavior/side effects are unverified. Import-then-favourite can partially succeed. |
| Home/explore/recommendations | Server ranks lists; client takes first four weekly shelves, dedups recent by track ID; trending malformed rows skipped; recommendation fields support nested track or external video. Queue excludes/dedups video IDs and guards stale fills; home recommendation cache/refresh is local policy. | No cursor, ranking version, freshness contract or recommendation attribution token. Catalog ID vs video ID relationships and cross-account ID uniqueness unknown. |
| Search and imports | Stored search is backend query; public catalog search is external. Search debounces 250 ms and limits input to 200 characters (SearchViewModel:79–106); independent sections can fail. Import sends client metadata and duration in seconds, returns pending/ready track; polling reuses returned ID. | Server validation/canonical metadata authority, duplicate import behavior, storage quota errors, concurrent import dedup and cancellation unknown. |
| Account/membership | Subscription timestamps, roles and local premium check described in §3; profile/settings mutations followed by separate reads where indicated. | No revision/If-Match or conflict handling; read-your-writes not proven. Settings write can succeed while follow-up read fails. Membership request can succeed before status lookup fails. |
| Listening/history | #26 returns history ID; #27 sends **accumulated** sampled seconds (not client delta) periodically and at end. Recommendation events are a separate stream: skip/complete/transition with source and positional/duration seconds. Event reports are best effort and must not stop audio (PlaybackService:428–473; Recommendations:414–445). History order preserved by parser; UI interprets newest unique plays. | Does server assign or add seconds? Repeated final report may duplicate totals if additive. No event UUID/idempotency key in #25/#26/#27. Ordering, dedup, account binding, timestamp timezone, retention and report retry rules unknown. Same-video transitions can suppress reports; no authoritative event timestamp sent. |
| Artwork/metadata | Relative/absolute URLs resolved; Coil uses repository client, bounded memory/disk cache, ignores cache headers; notification art also authenticated. `streamUrl` is URL-resolved by same helper. | Assumes stable artwork URLs; replacement at same URL may remain stale. Image MIME/dimensions/size and privacy/cache invalidation not contracted. Arbitrary absolute metadata URLs need origin policy review. |
| Downloads/offline | Server import, autoDownload account preference, offline_enabled gate, stream cache and explicit saved file are separate concepts. | Permission enforcement server-side, offline entitlement after expiry/logout, deletion/retention and content versioning require owner/backend input. Local retention is not proof of authorized use. |

No server timestamps are consumed for track ordering or cache freshness. Membership time fields are numeric, expiry specifically epoch seconds; temporary-source expiry is a formatted timestamp. Durations and listening values cross the wire in seconds while playback UI uses milliseconds. Do not silently normalize every timestamp into one format. No general API pagination is implemented beyond library tracks; “unpaginated” describes the client request, not proof the server returns all data.

## 6. External service dependencies (separate from Muify)

| Dependency / purpose | Client-visible protocol/authentication/platform facts | Reliability, fallback and unresolved restrictions |
|---|---|---|
| YouTube Music public catalog | `YouTubeMusicClient.kt:24–113`: POST public `/youtubei/v1/search?alt=json`; WEB_REMIX context with date-derived client version, language/region, optional visitor data; song/artist/album filter; Origin/User-Agent/client-name/client-version and optional visitor-ID headers. Separate NO_COOKIES client, no Muify credentials. Renderer JSON traversal; unique hits by ID, max 20 songs or 8 artist/album results; largest HTTPS thumbnail. Android clock/LruCache/locale + JVM HTTP/JSON. | Unofficial changeable renderer/protocol; connect/read/call 8/12/15 s; cancellation cancels call; no application retry loop. Cache 48 queries, five-minute freshness. Visitor data held in memory. Default redirect behavior not overridden on this isolated client. Stored search remains separate; catalog errors visible per section, not a guaranteed equivalent-result fallback. No live protocol verification. |
| NewPipe metadata/extraction | `NewPipeAudioResolver.kt:38–115,148–265,394–407`: NewPipe YouTube service extraction; only progressive eligible audio; Android runtime codec discovery supplies AAC/Opus eligibility. JVM NewPipe dependency and serialized extractor lock. Cookie/authenticator-free transport, strips cookie/authorization/proxy-authorization/host request headers; metadata HTTPS:443 allowlist covers YouTube/Googlevideo/ytimg and specific Google API hosts. | Metadata 10 s call cap, 8 MiB body guard; extraction/probe phases have coroutine timeout and two fresh attempts after cache invalidation. Up to three URL probes raced; loser cancellation available. HTTP protocol details internally generated by installed dependency were not exhaustively enumerated; not a stable backend contract. |
| Googlevideo audio | NewPipe probe and standalone chunk GETs; HTTPS:443 Googlevideo host validation; no cookies/authenticators; explicit byte ranges/identity encoding. Safe redirects limited to three and validated hosts, codes 301/302/307/308. Temporary backend-provided URL also points here but belongs to hybrid contract (§4). | Signed/expiring URLs and content availability can fail; direct metadata invalidated on winner error; direct open cancellation remains uncertain. Playback client has no whole-call timeout. Direct winner does not enter hybrid continuation; independent backend/local candidates may win. |
| External artwork | Public thumbnail HTTPS URLs may originate in YouTube search; rendered by image loaders. No special login flow. | Availability/content changes, image resource limits and privacy need review. Backend cookie matching remains relevant to any metadata-selected URL. |

No service was contacted and no extraction functionality implemented. Dependency licenses, redistribution obligations, codec distribution and service terms/access/download restrictions were **not verified** here; these require the planned security/licensing review. No legal conclusion or claim of permission follows from existing working code.

## 7. Error handling, retries and consistency

Verified handling is operation-specific: J extracts a top-level textual `error`; H preserves status but genericizes message; HC consumes sanitized nested `error.code`. There is no universal error schema, refresh-token flow, documented Retry-After handling or negotiated protocol-version discovery. Redirects fail as non-2xx on backend JSON paths. A body-less successful DELETE can work through H (204 special case) but fail through J, including explicit unfavourite. This is a compatibility requirement to confirm, not a proposal to change server behavior.

No application-wide write retry policy exists. Underlying transport reconnection/retry defaults, user retries, periodic reports and a response lost after server commit can all produce repeated effects. No exactly-once assumption is safe. Particularly:

- Favourite **toggle**, membership request, import, begin-play and listening-event creation can duplicate or reverse effects unless server deduplicates.
- Explicit favourite set/delete, account/settings PATCH and accumulated history seconds may be replay-safe by intent, but actual mutation semantics remain U.
- Prepare includes requestId, but dedup scope/TTL and cancellation are U; heartbeat/release idempotency is also U.
- Follow-up reads are independent operations; local UI errors do not prove write failure. Library/cache snapshots have no server revision or account partition; stale responses can overwrite newer state if not fenced by every consumer.

P: future contract fixtures should model “committed mutation, lost response,” duplicated/out-of-order reports, cancelled prepare with late lease, 204/401/403/405/410/412/416/429/5xx and malformed/oversized JSON. These are future verification proposals, not tests added or run. Never introduce automatic write retries merely because a networking replacement offers them.

## 8. Networking performance and serialization requirements

P capabilities for evaluation, without selecting a library or final API:

| Capability | Evidence / efficient mechanism to preserve or verify |
|---|---|
| Streaming binary and disk backpressure | Existing audio ranges and offline copy consume streams without whole-track in-memory buffering; preserve bounded incremental reads/writes and exact EOF/error checks. Keep network/disk off playback callbacks where possible. |
| Random-access and identity | Exact Range, Content-Range, Content-Length, MIME/encoding and conditional ETag checks; per-block SHA-256; expose status/headers before body consumption. Do not decompress encoded byte ranges or transparently replace representation. |
| Cancellation and lifetime | Async JSON/probes cancel underlying calls; tracked hybrid block calls cancel on closure. Preserve these hooks; evaluate blocked direct opens, late response disposal and quiescence. Closing a coroutine alone is insufficient evidence. |
| Connection reuse / concurrency | Repository client and derived clients already permit connection reuse; preserve efficient pooling while isolating auth. Bound aggregate candidates/probes/cache/save/cleanup work, not only per-call buffers. No measured pool/concurrency baseline exists. |
| Authentication/redirect isolation | Cookie matching/persistence needed for API/artwork/audio; cookie-free upstream/external requests; explicit redirects/origin restrictions. Avoid turning backend 3xx into browser login pages or forwarding credentials across hosts. |
| Timeout policy | Connect/read/call/deadline controls independently, polling with monotonic time, long streams without arbitrary total-call cutoff where appropriate; cancellation still bounded/observable. Existing numeric settings are references, not approved new defaults. |
| JSON compatibility | Preserve field names, nesting, units, nullable/default distinctions and tolerance intentionally. Required-object failures and malformed row skipping differ across parsers; adding strict DTOs can change behavior. Bound JSON body size after review; current J/H have no explicit guard. |
| Offline testability and observability | Injectable transport/clock/storage, controlled byte streams/status/headers/cancellation barriers; count useful/discarded bytes, allocations, disk writes and active ownership. Separate physical-network measurements from deterministic protocol fixtures. |

Existing streaming, authenticated artwork transport, cookie-free clients, atomic offline writes and reusable network clients are useful mechanisms, not automatically reasons to replace them. KMP sharing must preserve platform transport/security integration and avoid needless copies. No networking engine or serialization technology is selected.

## 9. Verified behavior versus unverified server guarantees

| V — client evidence | U — cannot conclude from it |
|---|---|
| Cookie matching/expiry, local premium gate, offline header/gate | Actual cookie flags, server authorization, revocation, entitlement and account isolation |
| UUID prepare, lease heartbeat/delete and polling | Idempotency, lease TTL, cancellation, cleanup after disconnect and state transition guarantees |
| Exact range/hash/manifest validation | Server serves immutable complete bytes, atomic manifest publication, conditional/range support under all states |
| Separate permanent and original sources | Their representations are identical or interchangeable; client deliberately verifies continuation rather than assuming this |
| Accumulated report counters and explicit desired favourite operations | Reports are assignments/deduplicated; writes can safely be retried |
| Offset pagination / cached server arrays | Stable order/snapshot consistency, completeness and read-your-writes |

## 10. Security and compatibility risks

R (not reproduced vulnerabilities): inconsistent 401 cleanup and unfenced account changes; account-independent audio/cache/snapshot keys; session stored without demonstrated encryption/backup policy; shared cookie scope for metadata URLs; arbitrary absolute stream/artwork URLs; artwork ignores HTTP cache headers; unbounded buffered JSON; mutable signed URL expiry and device clock assumptions; insufficient offline completeness checks; duplicate writes/reports after ambiguous failures. Existing backend origin is hardcoded; it is deliberately omitted from this report, as are credentials, cookies, signing values and private resource URLs.

Compatibility risks include server success-body expectations (especially J DELETE/204), permissive string parsing/default `ready` status, form-style path encoding, library pagination truncation, platform-dependent codecs, hardcoded `client:"android"`, protocol v1/v2 differences, and unofficial extractor/search changes. None justify unilateral backend changes. Security fixes that change visible account/offline behavior need owner policy approval, while server enforcement still requires confirmation.

## 11. Prioritized questions for original backend developers

Priority describes dependency, not urgency inferred from a measured incident. Request sanitized schemas/sample responses and written guarantees, not credentials or live access.

| Priority / question | Why it matters / blocking scope |
|---|---|
| P0: Is original immutable and byte-identical to temporary representation? How are representation ID, digest/ETag and manifest published atomically and bound to stream/session? | Blocks claiming safe hybrid continuation and its acceptance oracle. Does not block unrelated UI inventory. |
| P0: Which ranges are readable during preparation? Exact 206/Content-Length/Content-Range/If-Match semantics, 412/416 behavior, compression, expiry and eviction guarantees? | Blocks production random-access/handoff compatibility and engine adapter validation. |
| P0: Session lease TTL/renewal grace, release semantics, account binding and requestId idempotency scope/TTL? What happens if client never receives sessionId or disconnects? | Blocks guaranteed cleanup/auth lifetime and safe prepare retry policy. |
| P0: Cookie name/flags/domain/path/expiry, logout revocation, concurrent sessions/account switching and 401/403 semantics across JSON/audio/artwork? | Blocks finalized cross-platform session security and account-boundary acceptance. |
| P0: Does offline permission imply access after logout/membership expiry/account change? Are track IDs global, and can two accounts map same ID to different bytes? | Backend input plus owner product decision; blocks offline isolation/retention contract, not schema documentation. |
| P1: Are history seconds assignment/max/delta? Are begin-play/listening-events deduplicated or order-sensitive? Any existing idempotency mechanism for imports, favourites and subscription requests? | Blocks reliable report accounting and automatic mutation retries. Existing one-shot calls can be modeled while unresolved. |
| P1: Supply preparation/status/error schemas and legal transitions; v1/v2 support, non-Android client support, supported representations and length limits? | Blocks final media negotiation; no new endpoint or version may be presumed. |
| P1: Exact success/status/body contracts, especially DELETE/204; rate limits/Retry-After; transient errors; write/read consistency and pagination order/versioning? | Needed for compatibility acceptance; does not require selecting a networking library now. |
| P2: Feed/recommendation ordering/freshness, playlist duplicates, history ordering/timestamps, metadata/artwork versioning, quotas and maximum response sizes? | Refines fidelity, cache policy and bounds; mostly nonblocking for capability investigation. |
| P2: Where are authorized server source/specifications and sanitized fixtures maintained? What external extraction/download permissions and deployment assumptions are supported? | Evidence availability and next security/licensing review; no remote retrieval authorized by this audit. |

## 12. Architecture implications, blockers and next step

P: a future implementation needs binary streaming with random access and strict verification, explicit cancellation/resource completion, separate authenticated and credential-free requests, controllable deadlines/concurrency, durable account-aware session handling and compatible JSON interpretation. These are capabilities, not approved layers/interfaces/modules. Backend remains outside rewrite scope; any required protocol change must be explicitly approved.

There is **no blocker to this completed client-side audit or the next feature inventory**. Missing backend evidence blocks asserting production hybrid safety, lease cleanup guarantees, safe automatic mutation retries and finalized account/offline policy. Runtime cancellation/performance/platform codec evidence remains separate and unmeasured. Feed ranking internals, exact server implementation and most descriptive metadata details are nonblocking unknowns. Unknowns should not be filled with an invented backend design.

**Next planned investigation: feature inventory and security/licensing review**, using repository evidence and authorized material. Obtain developer answers/fixtures for the prioritized questions in parallel through owner coordination; no messages were sent by this audit. No tests, server changes, engine selection or additional investigation is performed in this session.
