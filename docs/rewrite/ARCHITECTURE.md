# Muify rewrite architecture proposal

**Status: direction APPROVED FOR BOUNDED EXPERIMENT on2026-12-09; conditional technology/product choices remain.** 2026-12-08, branch `rewrite`, reference/HEAD `0af856ac936802572433a9336052a72e4e547246`. Three modules, shared state/orchestration and adaptive Compose, Android Media3, desktop libmpv/FFM candidate. Performance/resource claims are hypotheses to measure, not benchmark results.

Decision details live in [0001 modules](decisions/0001-platform-and-module-strategy.md), [0002 versions](decisions/0002-toolchain-and-dependencies.md) and [0003 engines/interop](decisions/0003-playback-engine-and-interoperability.md). Existing [feature inventory](specifications/feature-parity.md), [playback contract](specifications/playback.md), [backend operations](audit/02-backend.md), [security/licensing](audit/03-security-licensing.md) and [baseline workloads](benchmarks/baseline.md) remain authoritative scope/evidence; their proposals do not become approved policy through this document.

## Build recovery and evidence limits

Original Phase0.6 missing cached AAPT2 `9.0.1-14304508` persists as the known blocker. Phase1.0 permits retrieval only when constrained retrieval is authorized **and available**. Repository-only egress remains unconfigured; no safe pre-existing retrieval route was identified. No wrapper retrieval/build retry or new tests run; no attempt to bypass with source, configuration, dependency version or unrestricted network changes. Public upstream documentation and artifact metadata reads were made for this proposal, not application backend/media access. Build/test counts remain0 and no performance/artifact verification is claimed. See appended [verification record](audit/04-build-verification.md).

## Ownership and dependency direction

```mermaid
flowchart TD
  A[Android entry / service / OS integration] --> S[Shared state, UI, orchestration]
  D[Desktop entry / window / OS integration] --> S
  S --> T[Owned HTTP calls and account files]
  S --> P[Small playback / platform contracts]
  A --> M[Media3 adapter]
  D --> N[libmpv FFM adapter]
  M --> B[Verified encoded byte source]
  N --> B
  B --> T
```

These are responsibilities/packages, not extra modules or a prescribed interface list. Shared accepts engine/platform capabilities at construction; no shared dependency on app entry points. Android service owns playback lifetime independently of Activity; desktop process session owns it independently of window composition. UI lifetime cannot release active audio. One authoritative playback coordinator serializes accepted commands and queue state; platform engine observations acknowledge actual output/readiness. Conflated immutable StateFlow snapshots drive UI; sample progress at display-appropriate cadence without copying the queue or persisting every tick. Shared screen state can use lifecycle-aware ViewModels, but playback is not owned by a screen ViewModel.

Use a small number of concrete components: backend API client; account/session owner; playback coordinator; verified byte-source/acquisition implementation; cache/offline store; snapshot store; engine adapters and platform shell. Feature-specific screen state objects call these directly. No generic use-case classes, duplicate repository facades, event buses, service locator or DI framework. Add a boundary when it isolates an OS resource, authority/lifetime or deterministic test seam.

## Transport and acquisition

**Recommend OkHttp5.5.1**, shared in JVM intermediate source set, with coroutines adapters and serialization. All four targets execute JVM code: Ktor portability has no immediate engine advantage. [Ktor3.6.2 engines](https://ktor.io/docs/client-engines.html) evaluated: OkHttp engine adds Ktor plugins/pipelines around the same transport; CIO offers coroutine channels but another socket/TLS behavior to validate; Java engine fits desktop but not all Android versions; Darwin/WinHttp require native targets we do not propose. Ktor is credible if future non-JVM targets or common HTTP APIs become concrete requirements. No measured allocation/throughput ranking exists.

OkHttp gives request headers/ranges, streaming response sources, reusable connections and Call.cancel; coroutine cancellation must explicitly cancel Call and close bodies. `execute` on an I/O dispatcher alone does not prove interruption. Bound operation concurrency with admission limits as well as dispatcher limits (synchronous calls need their own admission), separate demand versus speculative priorities, and finite cancellable deadlines. Reuse clients/pools where trust policy permits; separate authenticated API/media/artwork policy from credential-free external transport, including cookies, redirects and interceptors. Per-account cookies cannot mutate a later session on late responses. Do not assume sharing a pool makes clients share credentials; inspect interceptor/jar configuration explicitly.

Preserve all35 explicit backend operations and artwork family in the existing operation table, grouped into auth/account, catalog/library/mutations, recommendations/history/reporting and preparation/lease/binary operations. One typed API client and explicit request owners suffice; DTOs mirror audited schemas, tolerate documented optional fields and classify malformed/oversized responses. No new endpoints or automatic mutation retries while idempotency is unknown. Search cancels obsolete work and fences results by query generation. Errors distinguish auth, cancellation, protocol/identity, unavailable resource, storage and decoder/device; no private URLs/tokens in reports.

Byte acquisition remains application-owned. Each selection has attempt/queue-entry/account epoch identities, each byte source has representation identity, total length and read coverage. Preload-ready cannot stand in for first audio. Race first-playable candidates with bounded fanout; adopt winner's buffers and close losers, including resources arriving after cancellation. Seek generation prevents old prebuffer/selection installation. Representation verifier checks range status/length/encoding/validators/block evidence before provider commit. Same track/codec is insufficient. Compatible continuation preserves one logical encoded stream and decoder; mismatches fail without splicing bytes. Backend guarantees are still unknown and block production acceptance. Engine byte offsets and requested media time are distinct.

Demand reads control production; no unbounded channels or whole-response byte arrays. Buffer pools have explicit ownership and aggregate byte accounting, including race losers and pending cleanup. Source open/read may block only on designated I/O/native threads, never UI or engine-control locks. Cancellation invalidates publication immediately, then closes network/storage and wakes waiters; completion means measured quiescence, not merely Job.cancel. Cache eviction honors active-reader ownership; source shutdown precedes cache release. Cleanup failures are observable and bounded; server lease release is best effort until documented server TTL/idempotency semantics exist.

## Persistence, cache and accounts

Start with schema-versioned structured files: small atomic JSON settings/session/queue snapshots; separate account metadata indexes and verified media files. Single writer per state file, temp+atomic replacement where supported, migration/version/checksum validation, crash reconciliation and fail-safe corrupt-state handling. Avoid full catalog rewrites per event; debounce/coalesce snapshots and record logical bytes written. Persist logical queue/IDs/position, not expiring URLs or leases; restore paused unless approved behavior says otherwise. Large media uses streamed files and explicit complete/partial state, size/digest checks and coalesced per-representation writes. Stream cache, offline saves and artwork have separate policies/account namespaces but one accountable disk/memory budget; no second engine-managed network cache by default.

| Storage option | Fit / disposition |
|---|---|
| Structured files | Small bounded settings/queue/metadata; lowest initial machinery; atomic cross-file transactions are absent, document ordering/recovery |
| Room KMP | Typed SQLite migrations/queries, transactions and observable relations, but processor/driver/schema overhead; adopt only when offline catalog relations/partial updates and consistency need it |
| SQLDelight | Explicit SQL, generated APIs and platform drivers; credible alternative if query control dominates, still schema/driver/tooling overhead |
| SQLite directly | Small library surface but manual SQL/migrations/mapping and concurrency; no current demonstrated advantage |

Database trigger: measured file parse/rewrite cost or real cross-entity transactional/query requirements exceed bounded file design, not an arbitrary row count. No relational database now. Persistent whole-track saves must remain supported; sample Downloads UI does not define actual offline policy.

Session owner supplies account epoch, credential access and child scopes. API completion, cookies, cache metadata and reports bind to captured epoch; old work cannot repopulate current state. Partition files by opaque stable account identity and representation, not just track ID. Android Keystore protects encryption keys with credentials in private backup-excluded storage; Windows Credential Manager/DPAPI, macOS Keychain and Linux Secret Service are platform adapters. If secure storage is absent (e.g. Linux desktop without unlocked service), offer explicit nonpersistent sign-in rather than silently plaintext persistence; owner review required for final UX. OS stores do not solve backend revocation or entitlement. Account switch/logout playback stop/continue, retained offline access, deletion and backup behavior remain explicit unresolved owner policies, not implied deletion. Design supports invalidation and policy injection without selecting them.

## Feature and contract coverage

All27 production features remain in scope; no removals approved. Use feature-parity.md rows as the acceptance ledger, attaching each to implementation/tests later. Auth/account/subscription use session owner and API; home/discovery/search/recommendations use screen state+API with stale-result fencing; library/favourites/playlists/import/history use API and account snapshots; queue/full player/mini-player/system controls/background behavior use one coordinator and platform session; settings/offline/cache/artwork use stores/platform adapters. The two incomplete surfaces (Downloads sample UI and unavailable Lyrics) retain documented status; experimental phone-only/direct-resolution capabilities require explicit scope review, not silent graduation or removal. External search/extraction still needs a compatible maintained adapter and rights review; engine adoption cannot remove it.

Playback scenarios map to owners without creating20 interfaces:

| Existing scenarios | Responsible seam / validation |
|---|---|
| S01–S05 selection/latest intent/seeks/stop | coordinator identity+engine acknowledgements, gated scheduler/output oracle |
| S06–S10 loser cancellation/late resources/failure/representation | acquisition ownership, transport fixtures, byte verifier; decoder continuity separately |
| S11–S13 holes/eviction/shutdown | store span pins, wait gates and close ledger |
| S14 restoration | snapshot transaction/crash points plus actual process restart |
| S15–S16 account/offline | epoch fencing+approved policy; cannot invent oracle before policy approval |
| S17 outage | finite cancellable recovery schedule; injected failure and newest intent |
| S18 queue/shuffle/repeat/recommendations | coordinator, deterministic traversal and stale-result fences |
| S19 UI detach/system control | Android service/media session, desktop process owner/native controls |
| S20 aggregate budgets/backpressure | demand/speculation admission and aggregate counters, memory/disk pressure |

Android integration uses MediaSessionService, audio focus, noisy/route changes, notification and OS lifecycle rules. Desktop requires Windows media transport controls, macOS Now Playing/remote commands and Linux MPRIS, sleep/resume/output changes and application quit handling. AWT tray is not a substitute for system media controls. Specific OS API bindings and credential stores require later platform spikes, not claims of cross-platform verification. Native controls and UI project the same command/state authority. Errors require visible actionable state without leaking internal implementation into product UI.

Tests: common pure contract tests with virtual time/gated sources, shared JVM loopback transport/storage fixtures, Android host+device adapters and desktop native integration. Preserve existing offline byte tests as reference; do not copy known defects into new acceptance assertions. Run all20 scenarios, with policy-dependent assertions deferred explicitly. Feature ledger and35-operation fixture coverage guard parity; platform accessibility/media controls/backup and packaging need OS tests. Ten performance measurements remain as specified in baseline.md, including output capture rather than ready callbacks for audible timing.

## Bounded proof of concept

**Design only; do not implement until owner approval.** One Linux host experiment, no backend/credentials/live media. Limit to three modules above, one blank adaptive screen/play-stop-seek controls and synthetic local audio; no auth/catalog/backend UI or repository rewrite. Keep original app build unchanged. Proposed sequence is at most one primary engine investigation and one fallback; report a failed stage rather than spending open-ended time on environment administration.

Environment: approved checksummed toolchains/SDK37.2 and dependencies, Linux audio output or explicitly labeled virtual sink, libmpv release header plus audited local binary, JDK25, network namespace with loopback only, existing test fixtures or generated PCM/AAC with recorded provenance/hash. Android compilation on Linux is possible, device audio is a separate gate. No Windows/macOS execution claims; their runners and native binaries are later mandatory gates.

After implementation, discover actual Gradle tasks, record exact command lines and resolved graph. Expected operations (names provisional until discovery): `:androidApp:assembleDebug`, minified release-equivalent packaging, shared desktop/Android host tests and desktopApp integration runner; execute packaged Linux image, not just IDE run. No release signing. Enable native access explicitly and record client API/build configuration.

| Experiment | Executable pass/fail oracle |
|---|---|
| Toolchain | Both Android library/application and desktop JVM compile under pinned matrix, no experimental Android integration escape hatch; minified Android build and packaged Linux launch succeed; actual resolved compiler/R8/Compose/Coil graph archived |
| Supplied input decode | Read only opaque application protocol, compare supplied bytes/ranges to full-file oracle; decode known PCM and AAC fixtures to captured PCM or marked sink; no engine external network |
| Random access | Initial seek0, near/far/tail and nonsequential reads; exact byte oracle matches; correct EOF/short reads, including seek during pending read; record decoder time precision rather than invent tolerance |
| Continuation | Gated providers expose identical encoded fixture; switch at block boundaries and after random reads without resetting decoder; output equals uninterrupted control within documented deterministic decoder representation. Corrupt block/length/range rejects before contaminated bytes; no stale-generation commit |
| Cancellation | Stall open setup, read, range response and capacity wait independently; signal cancellation and await callbacks/requests/resources quiescent; no stale output/publication, double close or retained source. A5-second harness watchdog fails deadlock detection only, not a product latency budget |
| Teardown |100 create/play/seek/cancel/destroy cycles; zero open streams/calls/cookies/arenas/owned jobs at each settled boundary; close ledger balances; no native callback after arena release. Failures captured, not swallowed |
| Memory | Configure application buffer limit8MiB for experiment, account every owned chunk and assert ≤limit including losers. Stream100MiB synthetic source without whole-file materialization. Record native/RSS/heap high-water and per-cycle drift; application cap is not proof native memory bounded. Persistent native growth or opaque unbounded read-ahead blocks adoption pending explanation |
| CPU/latency | Baseline protocol warm-ups/repetitions, JFR/process CPU+wall time, copied bytes, PSS/RSS, startup/play/seek/cancel/transition distributions. Output timestamps versus callback times separate; no comparative superiority or arbitrary product acceptance thresholds |

The numeric fixture size, cycles, buffer cap and watchdog are reproducible experiment parameters, **not approved product budgets**. Pass requires correctness/resource accounting plus measurements; no fabricated CPU target. If sample-exact output is not deterministic, document decoder conversion/resampler configuration and use marked waveform continuity with an explicitly justified tolerance before judging pass.

Stop primary if matching stream ABI cannot be obtained, callback teardown cannot be proven, blocked I/O cannot wake, continuation corrupts/resets audio, or distributable binaries cannot be supplied. Repeat same oracle with GStreamer appsrc once; no relaxing byte/cancellation requirements to force success. If FFM alone fails while engine API works, bounded JNI/JNA comparison requires a documented reason and owner approval before adding a native component. If both engines fail, report capability gap and request review of native/custom pipeline or playback contract; do not silently replace hybrid playback with full downloads.

## Approval and remaining risks

Owner approval needed for three-module/KMP/Compose strategy and platform floors; provisional toolchain/dependency matrix including targetSDK behavior; desktop engine/native runtime/licensing/packaging approach; and bounded experiment scope. Separate product decisions remain logout/switch, offline retention/authorization, incompatible fallback/retry, shuffle/previous/recommendation details, backup and diagnostics. No decision is ACCEPTED.

Unverified: original compilation/tests/artifacts; proposed matrix shrinker and binary compatibility; native engine ABIs/bundles/callback lifetimes/memory/cancellation; physical audio performance; Windows/macOS OS adapters and packaging; backend range/identity/lease/auth/idempotency guarantees; extractor and asset/source redistribution rights. Documentation is sufficient for owner review and experiment approval, not implementation acceptance.

## Phase2.1 validation note — 2026-12-09

Owner authorized the foundation only, excluding native playback/FFM/backend integration. [Experiment01](experiments/01-kmp-foundation.md) records implemented separate foundation/ build and successful Android/JVM compile,8 host-test executions, Android debug/minified unsigned packaging and Linux image/.deb. Java17/25 separation checked. Explicit source-set edges replaced a template matcher after Android intermediate membership failed inspection. Full architecture sections above remain proposed product design; exact native engines/distribution/targetSDK migration are not accepted. Phase2.1 does not implement the larger playback proof of concept described above and does not authorize its execution next.
