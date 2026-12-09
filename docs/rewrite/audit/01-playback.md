# Playback architecture audit

Revision: `0af856ac936802572433a9336052a72e4e547246`; branch `rewrite`; date 2026-12-08.

Evidence is static source inspection. **V** means verified implementation behavior, **R** means potential correctness/performance concern, **P** means proposal. No measured defect is claimed. Tests were read, never executed. All Kotlin references below are relative to `app/src/main/java/com/example/muify/` unless qualified otherwise. Line references apply to the inspected revision. Coverage is deepest for orchestration, byte access, handoff, seeking, cancellation and ownership; peripheral policies remain targeted inspection.

## 1. Executive summary

The active Android pipeline is a service-owned ExoPlayer with MediaSession controllers. Selected catalog items become pending requests; the current pending item races complete local audio, backend audio and NewPipe direct audio. The first source to preload 800 ms (or reach nonempty EOS) wins. The winning PreloadMediaSource is reused by the player rather than intentionally downloaded again for installation (`PlaybackService.kt:100–171`, `HybridPlaybackCoordinator.kt:72–289`, `PlaybackRace.kt:18–80`).

Hybrid playback is a one-way change of byte provider for the **same encoded representation**, not arbitrary switching between equivalent tracks/transcodes. It retains upstream blocks on disk, verifies them against a server manifest, prefetches continuation blocks and atomically switches providers. It does not require a whole intermediate track file. NewPipe direct winners use a different standalone source and do not subsequently enter this handoff (`HybridDataSource.kt:18–193`, `HybridPlaybackCoordinator.kt:264–273`).

Priority concerns are direct HTTP cancellation ownership, stale position during selection, cancellation versus shutdown completion, account-independent storage, synchronous persistence, and unverified restoration. No final rewrite architecture or engine is approved here.

## 2. Component inventory

| Component | Responsibility and lifetime | Evidence |
|---|---|---|
| PlaybackViewModel | UI controller connection, commands, optimistic state and observed progress; view-model lifetime | `PlaybackViewModel.kt:65–201,307–389` |
| PlaybackService | Player/session/cache and service coroutine scope; background playback, reporting, persistence | `PlaybackService.kt:47–328,428–503` |
| RecommendationController | Queue recommendation filling, pending-track preparation, transition reporting | `Recommendations.kt:19–243,303–445` |
| HybridPlaybackCoordinator | Current candidate/winner, temporary session, retries and diagnostics | `HybridPlaybackCoordinator.kt:20–69,72–508` |
| PlaybackRace / load control | Media3 preload, 800 ms admission; player startup and buffering | `PlaybackRace.kt:18–80`; `NativeStartupLoadControl.kt:10–76` |
| HybridPlaybackApi | Authenticated backend JSON/session operations; credential-free upstream client | `HybridPlaybackApi.kt:14–97` |
| HybridBytes / HybridDataSource | Shared byte-provider state, bounded temporary disk and memory, range validation; per-reader position/call | `HybridDataSource.kt:18–418` |
| HybridRepresentation / manifest | Format, length, identity, hashes and HTTP constraints | `HybridRepresentation.kt:12–120` |
| NewPipeAudioResolver / StandaloneAudioSource | Metadata extraction/cache, URL probes and direct chunk streaming | `NewPipeAudioResolver.kt:38–325`; `StandaloneAudioSource.kt:15–109` |
| PlaybackStore / OfflineTracks | Queue JSON and explicit durable saves | `PlaybackStore.kt:24–98`; `OfflineTracks.kt:17–66` |
| HomeRepository | Account-authenticated API client, import/polling, recommendations and reports | `HomeRepository.kt:136–137,555–578`; call sites above |

`PlaybackAudioResolvers` and `NativeAudioResolver.select` are not called by the active service/coordinator. The latter's ResolvedAudio data type is reused by NewPipe. Standalone source is active, despite its name. Experimental extractor tests/configuration must not be mistaken for production guarantees. Search of main call sites and `app/build.gradle.kts` confirms separate configuration paths; phone-only activity was identified but not fully audited.

## 3. End-to-end playback sequence

```mermaid
sequenceDiagram
    participant UI as UI / PlaybackViewModel
    participant MC as MediaController / MediaSession
    participant S as PlaybackService / ExoPlayer
    participant Q as RecommendationController
    participant H as HybridCoordinator
    participant C as Local / Backend / NewPipe
    UI->>MC: stop, setMediaItems, prepare, play
    MC->>S: selected item normalized to pending attempt
    S->>Q: timeline/play/tick callbacks
    Q->>H: prepare current pending item
    H->>C: concurrent source acquisition and Media3 preload
    C-->>H: first playable threshold
    H->>S: replace item with winning preloaded source, seek, prepare
    H->>C: cancel losers, release discarded preloads/leases
    S-->>MC: player events and progress
    MC-->>UI: state projection
```

V Initialization: service initializes repository, launches extractor warmup, reads saved queue, sets pins, constructs SimpleCache/upstream/resolver/factory, player/load control, coordinator and recommendations, installs listeners, restores paused queue, creates session and starts one-second watcher (`PlaybackService.kt:74–328`). The factory closure references the coordinator only after construction. Audio focus is delegated by `setAudioAttributes(..., true)`, noisy-device handling enabled and local wake mode requested (`:144–151`). Actual OS/decoder behavior was not exercised.

Controller connects asynchronously on Android's main executor; latest pending queue/clear is applied on connection. UI sends stop before replacement, followed by prepare/play (`PlaybackViewModel.kt:65–164`). Session callback cancels caching and recommendation work before normalizing the selected item (`PlaybackService.kt:284–302`). Normal pending URI opens throw; preparation proceeds via recommendation callbacks, not the normal resolver.

Service lifetime exceeds activity lifetime. Task removal persists queue and stops service only if not play-when-ready or queue empty; destruction releases player/session/cache and cancels jobs (`PlaybackService.kt:476–503`). Controller release on view-model clear does not explicitly stop playback (`PlaybackViewModel.kt:383–389`). Persistence restores queue/index/position/shuffle/repeat paused, but cannot restore an in-memory preload or backend lease. Restoration of real hybrid/direct winners is not covered by the local-file control test.

## 4. Source-selection state machine

```text
current pending item + valid 11-character video ID
  -> launch backend prepare + local candidate + server candidate + NewPipe candidate
  -> acquire source -> Media3 preload at captured position
  -> first non-null candidate -> install winning preload
  -> all null / 90 s wait expires -> failedItem; explicit retry required
  -> queue item changed -> discard result
finally: cancel candidate/preparation jobs; release nonwinning preloads;
         asynchronously close discarded byte sessions and release known lease
```

V Local: known library ID and nonempty explicit offline file, otherwise positive known cache content length and complete cached interval. Partial stream cache is excluded from race (`PlaybackService.kt:113–130`). V All three candidates launch even with a complete local copy; backend preparation and metadata work are not deferred until cache miss (`HybridPlaybackCoordinator.kt:115–243`).

V Backend: response video identity checked; permanent-ready source can win. Temporary hybrid representation requires a valid source or ready original. Original-ready can be installed via verified handoff before preload. Poll interval rises from 500 ms by 250 ms to 2.5 s; failed states terminate as coded. Only prepare HTTP 405/501 sets legacy fallback; a no-winner result then permits legacy import/poll resolution (`HybridPlaybackCoordinator.kt:115–188,245–289`; `Recommendations.kt:360–411`). A permanent-ready source that fails verification returns null rather than trying every other backend source.

V NewPipe: decoder eligibility AAC/Opus from Android codec enumeration; tries cached verified metadata, invalidates on failure, then up to two fresh attempts. Each lookup/probe phase has a 20 s coroutine timeout; each playable preload separately has 20 s. Candidate URL verification ranks at most three sources, races one-byte range probes and cancels losers (`HybridPlaybackCoordinator.kt:189–243,522–525`; `NewPipeAudioResolver.kt:148–265`). Metadata extraction uses an interruptible global lock; metadata HTTP client has 10 s call timeout. Direct playback client removes whole-call timeout.

R 90 s is the result-wait budget, not a proven bound on structured child shutdown or remote backend processing. Backend API cancellation calls Call.cancel (`HybridPlaybackApi.kt:69–95`). Losing Media3 preload releases its source; synchronous direct HTTP opens do not retain Call handles (`StandaloneAudioSource.kt:48–73`; `NewPipeAudioResolver.kt:285–298`). Thus prompt cessation of all losing network work is **not verified**. A backend request can have caused remote work before local cancellation; release can only use a lease ID actually received. Cleanup scope is independent of service scope and never explicitly closed (`HybridPlaybackCoordinator.kt:42,277–288,466–478`).

## 5. Source handoff and seek semantics

V Accepted hybrid representations: m4a/AAC or WebM/Opus, positive known length <=64 MiB, fixed 65,536-byte blocks. Temporary URL restricted to HTTPS standard-port Googlevideo hosts, future expiry, empty source headers; invalid URL can leave source null. Identifier and strong validator syntax checked (`HybridRepresentation.kt:12–63`). This is the hybrid contract, not a claim that normal ExoPlayer accepts only these formats.

V Reads fetch complete blocks; upstream blocks are written to a random-access preview and SHA-256 recorded. Already-read blocks can be served from preview. At 16 MiB or preview pause, reads wait for provider change/unpause/close. Server continuation retains up to 16 nearby blocks. Range requests require exact 206, Content-Range, Content-Length, compatible MIME, identity encoding and matching ETag when present; exact body size and server block hashes checked (`HybridDataSource.kt:64–132,272–335`; `HybridRepresentation.kt:103–114`). HTTP 200 range-ignore is rejected.

V Handoff verifies every observed preview hash against manifest, fetches 1–16 continuation blocks off-thread, checks seek generation/current read block, verifies preview again under lock, sets server provider, cancels active calls, deletes preview and wakes waiters (`HybridDataSource.kt:134–193`). It preserves encoded byte offsets and player/decoder state; this is not a cross-codec handoff. Active `switch` requests one block before initial preload, four for later monitoring. It does **not** pass a time anchor (`HybridPlaybackCoordinator.kt:353–365`). Optional five-second timed MediaExtractor coverage and eight-second probe deadline exist in `HybridDataSource.kt:195–261` but are not used by this active call. Do not claim active handoff guarantees five seconds of playable continuation.

V Seek callback invalidates continuation generation; DataSource.open records new offset and invalidates again. Seek invalidation cancels active timed probe, not every ordinary block fetch. Handoff refuses stale prebuffer if generation/read position changes; monitor can retry. Already committed byte-compatible blocks remain usable (`HybridDataSource.kt:54–62,167–191`; `PlaybackService.kt:180–182`).

V HybridDataSource returns EOS at remaining zero and caps read length; open beyond representation end fails. With explicit requested length beyond EOF, returned open length can exceed internally readable remainder (`HybridDataSource.kt:384–406`). R callers may rely on this declaration; adapter contract needs a test. Standalone source uses 512 KiB direct chunks, no intermediate disk, exact range validation, early-body EOF error, response close on chunk end (`StandaloneAudioSource.kt:30–107`; `NewPipeAudioResolver.kt:44,308–325`).

## 6. Queue and playback-state ownership

| State | Authority / projections |
|---|---|
| Timeline, index, position, play intent, shuffle/repeat | ExoPlayer; MediaController projection; UI StateFlows and optimistic pendingSelection |
| Candidate/winner/lease/restore item | Coordinator, with per-session bytes and monitor jobs |
| Recommendations and pending resolution | RecommendationController cursor/tokens/preparation state; mutates player queue |
| Saved queue | PlaybackStore snapshot, not live authority |
| Listening seconds | Service history generation and sampled counter; recommendation cursor consumes it |
| Current/next cache pins | Service recomputes using player next index; startup initially uses saved index+1 |

V Toggle pauses/resumes or prepares error/idle; ended playback seeks default. Previous uses Media3 seekToPrevious (including framework restart semantics), next uses next media item. Jump prepares and plays; shuffle toggles; repeat cycles off/all/one. Clear pauses and clears queue (`PlaybackViewModel.kt:108–201`). Recommendation mutations use `applying`, restoration uses `restoring`, coordinator replacement uses `installing` to suppress recursive callbacks. Ordering matters: release prior winner on transition, avoid handling internal replacements as user transitions, invalidate jobs on manual replacement (`PlaybackService.kt:179–218`; `Recommendations.kt:90–175`).

V Recommendation response guards use fillToken, seed identity, repeat state and queue-video deduplication. Pending preparation is prioritized current then next, guarded by video/current status and retry time. Legacy resolve imports and polls until ready/failure/timeout; replacement searches pending video rather than blindly reusing index (`Recommendations.kt:188–243,303–411`). Queue walking generally bounds traversal by item count. Historical suggestions/manual queue total growth has not been bounded by measurement or exhaustively proven.

R Seek while candidate race is active can be overwritten: `prepare` captures position once (`HybridPlaybackCoordinator.kt:77`) and installs that value (`:275`); same-item identity guards do not compare seek generation. Async restoration of prior winner URI scans the queue later under a shared installing flag (`:446–463`); overlapping mutations need deterministic tests. UI optimism duplicates state temporarily and keys selection partly by media ID; repeated selection of the same track needs examination.

## 7. Threading and concurrency model

V Service owns `SupervisorJob + Dispatchers.Main.immediate`. Player callbacks, queue orchestration and watcher run on its player/application thread; framework media loading is on Media3's playback/loader infrastructure. Preload uses player.playbackLooper and shared allocator. API requests use OkHttp enqueue callbacks, body reading/JSON parsing on callback workers. Supported codec discovery runs on Default; cache lookup, whole caching and pre-resolution on IO; handoff uses runInterruptible(IO). NewPipe serializes extraction with ReentrantLock and performs lookup via runInterruptible(IO) (`PlaybackService.kt:56,77,366–425`; `PlaybackRace.kt:65–69`; `HybridPlaybackApi.kt:69–95`; `NewPipeAudioResolver.kt:148–184`).

V HybridBytes uses one monitor lock, wait/notify, atomic Call slots; network execute outside lock, preview file read/write and hash verification/bookkeeping inside lock. Coordinator active reference is volatile; much remaining state assumes main-thread ownership. Cache eviction uses TreeSet and volatile pin snapshot (`HybridDataSource.kt:27–132`; `PlaybackService.kt:508–548`). Cache library callback synchronization is not proven here.

R Persistence serializes the entire queue and synchronously writes/renames files under global lock on player thread, including startup/task removal/destruction and approximately five-second position changes (`PlaybackStore.kt:70–94`; `PlaybackService.kt:307–325`). No jank measurement exists. Whole CacheWriter blocks an IO worker with cancellation hook. Destruction cancels jobs without joining them before cache.release; potential concurrent writer shutdown requires verification (`PlaybackService.kt:409–425,484–501`). No deadlock or starvation was reproduced; preview waiters depend on eventual monitor/close progress.

## 8. Caching and offline behavior

V Stream cache is filesDir/stream-cache, nominal 512 MiB. LRU evicts unpinned spans; current and next track protected. Limit can be exceeded if only pinned spans remain; it is not a hard disk cap (`PlaybackService.kt:72,84–89,332–339,536–545`). Cache key is `muify://track/<encoded id>` (`PlaybackStore.kt:100`). Completeness requires content metadata length and full interval for local race.

V Normal playback uses CacheDataSource with ignore-cache-on-error. Racing permanent/direct/hybrid sources bypass this cache-write wrapper; local race is read-only. Thus not all playback bytes populate stream cache. Whole-track cache fill is a separate backend stream read. Next-track whole caching and NewPipe pre-resolution start with <=20 s remaining; whole caching also finishes the departed track and legacy playable tracks. Queue replacement cancels these jobs, but pinning alone does not serialize readers/writers (`PlaybackService.kt:129–140,198–201,341–425`). R same media can be fetched via direct/hybrid plus separate backend whole cache or explicit save; startup competition and duplication are possible, not measured.

V Explicit offline save checks admin enablement and target existence, fetches track URL, copies response to Android AtomicFile on OkHttp callback worker, rejects empty/interrupted save and rolls back on error. Five-minute call timeout; filename is SHA-256 of track ID under noBackupFilesDir/saved-audio (`OfflineTracks.kt:18–64`). No full digest/expected-length verification or per-track concurrent-save coalescing is implemented there. Existing nonempty file suffices for local eligibility; normal resolver only checks exists. AtomicFile gives write rollback, not a demonstrated complete recovery policy for abandoned files after process death.

V Playback JSON, stream keys and offline paths do not include account identity. Logout clears session/catalog caches and playback snapshot but does not delete these audio stores (`HomeRepository.kt:555–566`). R cross-account ID collisions/access policy and active service re-persisting cleared state require owner-approved behavior and tests. No startup sweep of hybrid preview files was found in the inspected ownership path; normal close/handoff deletes its own preview. Crash leftovers and offline retention/eviction remain open.

## 9. Failure handling and recovery

V Race failure retains failed item and suppresses automatic retry; prepare command can allow retry or restore original pending item. Winner error invalidates direct metadata and cancels monitor/heartbeat; it does not itself close/release hybrid bytes/lease. Explicit retry releases active source, replaces pending and seeks default rather than preserving prior position (`HybridPlaybackCoordinator.kt:65–69,399–427`). R failed-winner resource retention can last until retry/transition/destruction.

V Winning hybrid heartbeat runs each 30 s. 401/403/404/410 stops winner; transient IO can recover. Monitor polls original each second for <=180 s; verified original success switches provider, failed/fallback/mismatch/authorization can stop playback rather than silently substitute different bytes. Stop pauses/stops, closes bytes, cancels heartbeat, releases lease asynchronously (`HybridPlaybackCoordinator.kt:292–365`). Lease cleanup failure is swallowed; backend expiry guarantees are unknown.

V History starts when playing, samples each second, caps sample interval contribution at two seconds, reports every 15 s and attempts final report under NonCancellable. Generation prevents stale counter updates; reporting failures are separate from audio (`PlaybackService.kt:428–473`). Recommendation skip/complete/transition reporting separately classifies listened fraction and launches best-effort jobs (`Recommendations.kt:414–445`). R final noncancellable requests may outlive service teardown and use the current shared account session; attribution and shutdown timing need tests.

## 10. Existing behavioral guarantees and test coverage

Tests below specify intended assertions, not successful results this session. The handoff test name says every offset, but its assertions sample cross-block/final-tail reads and then a full read; it does not enumerate every seek offset. Test paths are under `app/src/`.

| Tests inspected | Specified behavior / constraints |
|---|---|
| `test/java/com/example/muify/HybridBytesTest.kt:24–53` | Cross-block and final-tail reads, nonsequential mismatch rejection, ignored range rejection, byte equality and no later upstream request after handoff; local JVM HttpServer fixtures, not live media |
| `test/java/com/example/muify/HybridRepresentationTest.kt:28–48` | Block sizing and manifest identity/length/count/ETag rejection |
| `test/java/com/example/muify/NativeAudioResolverTest.kt:48,288–333` | Independent AAC resolution/handoff, server/denied/legacy skip, server cancels native lookup, timeout/failure retains server; experimental resolver guarantees do not cover active race |
| `test/java/com/example/muify/HttpsAudioExtractorTest.kt:14–39`, `DirectPlayerAudioExtractorTest.kt:23` onward | Fixture metadata/context/identity/range validation; startup threshold helper assertions |
| `test/java/com/example/muify/AudioSampleCoverageTest.kt:7–24` | Five-second coverage, anchor/tail/gap logic as pure policy |
| `androidTest/java/com/example/muify/NativeStartupBufferTest.kt:21–90` | Real AAC fixture MediaExtractor continuation and ten-second startup gate; Android APIs required; active race uses 800 ms instead |
| `androidTest/java/com/example/muify/PlaybackTest.kt:30–102` | Local silent WAV UI/service controls, seek thumb, shuffle/repeat, next/previous and background playback; no hybrid/backend winner coverage |
| `androidTest/java/com/example/muify/YouTubeMusicLiveTest.kt:9` | Live search dependency; unsuitable as deterministic offline acceptance |

Missing directly observed coverage: active three-way race ordering/cancellation; stalled direct open; rapid same-track requests; seek during race/handoff; preview cap wait and release; heartbeat authorization expiry; cache release with active writers; account switch; actual process death and corrupted snapshot; concurrent offline saves. Runtime/platform SDK constraints prevent simply moving all tests to commonTest. Byte identity, range rules, queue order, stale attempt rejection and budget/cancellation policy are strong candidates for portable behavioral fixtures, after decoupling Android APIs. Live fixture/extractor tests need explicit separate execution scope.

## 11. Verified performance-sensitive operations

- Per hybrid missing block: allocate full 64 KiB (short final block excepted), fetch exact range; hash server blocks; upstream writes preview plus digest. Supply copies into player's buffer (`HybridDataSource.kt:104–129,272–325`).
- Continuation insert reconstructs/sorts a map and retains at most 16 blocks (~1 MiB); preview up to 16 MiB per byte session, representation <=64 MiB (`HybridDataSource.kt:91–123`). Limits are per session, not a demonstrated global cap across concurrent candidates/cleanup.
- Preview disk I/O, deletion and manifest comparison under shared monitor; no lock timing measurements (`HybridDataSource.kt:72–89,110–129,167–190`).
- Race can concurrently preload three alternatives and probe three direct URLs; shared allocator avoids deliberately copying a winner into a new source (`PlaybackRace.kt:65–77`). No measured aggregate buffer bound.
- Service polls every second even paused; UI progress polls every 250 ms only with subscribers and play intent. Backend winner monitoring polls every second until handoff/deadline, heartbeat 30 s (`PlaybackService.kt:307–325`; `PlaybackViewModel.kt:347–373`).
- Whole queue JSON serialization/writing, SHA filename formatting, NewPipe metadata buffering (8 MiB response guard), direct 512 KiB requests and two fresh lookup attempts are concrete work, not measured bottlenecks.

## 12. Potential correctness and performance risks

Priority is investigation order, not measured severity.

1. **R High:** direct HTTP Call ownership absent during blocking open; losing preload cancellation does not establish prompt network cancellation. Test stalled headers/body and release latency.
2. **R High:** race captures position before asynchronous work; seek on same item may be overwritten by install. Introduce no design yet; specify desired ordering first.
3. **R High:** shared account-independent storage and active reports/service state during logout; determine owner-approved retention/access semantics.
4. **R High:** cancel-without-join before cache release and independent cleanup scope; verify eventual resource/lease closure and process shutdown.
5. **R Medium:** synchronous snapshot writes on player thread and repeated full-queue serialization; quantify after execution is authorized.
6. **R Medium:** failed winner cancels lease maintenance without immediate full release; remote expiry/local resource lifetime uncertain.
7. **R Medium:** hybrid preview-cap wait, polling failures, candidate buffers and duplicate backend/direct/cache/save work; assess bounded total work and starvation recovery.
8. **R Medium:** persistence restoration loses ephemeral source state; `PlaybackStore.kt:208` recognizes host `hybrid` while active URIs use `race`. JSON omits source URIs regardless, reconstructing library IDs or pending direct IDs; verify that all restored variants reenter appropriate resolution and do not misrepresent ready state.

No measured regressions, deadlocks, leaks or successful failure reproductions are asserted.

## 13. Platform dependencies and portability assessment

These are P responsibility boundaries, not approved interfaces or modules.

| Responsibility | Existing coupling | Portability, constraints and guarantees / unknowns |
|---|---|---|
| Orchestration/source race | ExoPlayer, MediaItem, Uri, SystemClock, preload API | Policy/attempt state can be common; preserve first-playable admission, cancellation, stale-attempt rejection; desktop preload equivalence unknown |
| Queue/state | Media3 timeline and extras, Android ViewModel | Order/repeat/recommendation policy portable; native engine must retain authoritative position/state; shuffle restoration algorithm not specified |
| Source resolution | Android codec enumeration, NewPipe/JVM extraction | Identity/eligibility policy portable; codec inventory platform-specific, NewPipe JVM library feasibility per target unresolved |
| Network byte access | OkHttp/JVM, Media3 BaseDataSource | Range validation and bounded provider state potentially portable; ensure cancel interrupts I/O, seek correctness, response/credential ownership |
| Cache/storage | Media3 SimpleCache/database, Android AtomicFile/context, java.io | Cache policy portable; durable filesystem and cache backend platform-specific; atomic writes and account partitioning need requirements |
| Decode/render | ExoPlayer, MediaCodec capabilities, MediaExtractor probe | Platform responsibility; progressive seek/read callbacks and format support essential; AAC/Opus licensing/distribution and target support unverified |
| Lifecycle | Service, wake/focus/noisy handling, MainActivity | Platform responsibility; background survival, focus policy and device-route behavior must be specified per OS |
| System controls | MediaSession, notification artwork/authenticated loader | Platform adapter; state/commands consistent across UI and OS controls; desktop media integrations need investigation |

Acquisition is already separable from decoding via byte-offset read contracts. Hybrid mode incurs bounded preview disk and block copies for identity verification; direct mode streams into the engine buffer. P evaluate engine read callbacks before introducing whole-track files, IPC copies or duplicated buffering. A decoder that requires only file paths may change startup/disk cost materially. Decoder sample probes should not be confused with audio output or with byte-identity checks.

## 14. Desktop playback engine capability requirements

P Evaluate capabilities, do not select an engine: progressive AAC/M4A and Opus/WebM support; known-length random-access reads/ranges; seek and reopen at byte offsets; bounded buffering and time-based readiness; cancellation of blocked opens/reads; reusable preloaded data or equivalent low-copy admission; deterministic source disposal; EOS/short-tail/error semantics; safe callback threading and device output/focus integration. Distinguish engine seek positions (time) from source offsets (bytes). Verify lifetime of caller buffers and cross-language calls, codec discovery, pause/resume/device changes, latency, packaging and OS media integration. All engine/platform cost and licensing claims require later evidence.

## 15. Unverified assumptions and open questions

- Backend lease expiration, cancellation/idempotency, range availability, hashes/ETag stability and original/permanent representation relationship; only client expectations verified.
- Promptness of Media3 release/cancellation and safety of reusing track selector/allocator during parallel preloads; no runtime execution.
- Seek during race, automatic transition into a not-yet-ready item, restoration after process death and expired signed URLs.
- Offline/account policy, content invalidation/versioning, concurrent saves, crash-preview cleanup and actual disk cap.
- Full queue pruning policy, listening attribution on account changes, report ordering and complete extractor cancellation/body-read edge cases.
- Experimental phone-only activity behavior and all build variant differences; no claim of complete variant coverage.
- Physical audio output, audio focus interruptions, Bluetooth/noisy handling, memory/CPU/disk/network cost and desktop feasibility.

## 16. Recommended next investigation

P Produce an offline behavioral matrix and sanitized protocol fixtures for selection, seek, handoff, cancellation and recovery. Prioritize stalled direct open, seek-before-winner, rapid queue replacement, lease expiry and service destruction with active writers. Review backend protocol evidence supplied by the owner; no live access needed initially. Agree account retention/access behavior before translating cache semantics. Obtain approval for execution/measurement scope, then validate bounded cancellation and resource ownership. The optional timed probe currently requires exactly one AAC track (`ServerAudioCoverage.kt:13–47`); it is a demux/sample coverage check, not evidence of decoded output. Desktop capability comparison follows these requirements; final engine, stack, boundaries and user-visible changes remain owner decisions.
