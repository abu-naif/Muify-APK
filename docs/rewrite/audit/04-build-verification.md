# Phase 0.6 — original Android build verification

2026-12-08. Branch `rewrite`, isolated worktree `/home/voidplacer/canvas/Muify-APK-rewrite`. HEAD and original inspected revision both `0af856ac936802572433a9336052a72e4e547246`. This is a controlled execution report, not successful application verification. The current authorization supersedes the historical Phase 0.2 execution restriction.

## Integrity and safety

`git worktree list`, `git status --short`, `git rev-parse HEAD`, `git diff --stat HEAD`, and `git diff HEAD -- app build.gradle.kts settings.gradle.kts gradle gradlew gradlew.bat gradle.properties` verified the isolated branch and no tracked application/build differences. Original checkout remains on main and was not modified. Existing unstaged `.idea/misc.xml`, staged `.idea/vcs.xml`, untracked `.idea/.name`, `AGENTS.md` and rewrite documentation preserved. Ignored local.properties supplies the installed SDK path; no application configuration override was introduced.

Inspected settings/root/app Gradle scripts, catalog, daemon criteria, wrapper properties/script, manifest overlays, test implementations and prior audits/specification. Only one application module; no buildSrc, included build, custom deployment/publishing/network task or custom signing configuration found in inspected build definitions. Standard plugin execution is third-party code, not exhaustively audited. Repositories: filtered Google plugin repository, Maven Central, Plugin Portal; dependencies Google/Maven Central and group-filtered JitPack. Foojay resolver can provision JDKs; automatic toolchain download disabled for project invocations. SDK download disabled for build attempt. No production signing, install/connected-test, publish, live test, application launch or backend/media operation executed. No system tools installed, dependencies upgraded, commits or pushes.

External network isolation: project commands ran under `unshare -Urn` with only loopback brought up. Successful namespace creation and `ip link set lo up` verified this mechanism; no external interface inherited. `--offline` also prevents normal dependency retrieval. No unrestricted-network retry was made: safe repository-only retrieval was not configured in this bounded run. Standard dependency retrieval remains an allowed follow-up with repository-constrained egress; missing cache entries are not proof artifacts are unavailable upstream.

## Environment: observed versus declared

Host Ubuntu 26.04.1 LTS, Linux 7.0.0-48-generic, x86_64. Shell Java OpenJDK Ubuntu 25.0.5.1; Gradle launcher uses it. Installed `/usr/lib/jvm` entries identify this JDK. Cached Eclipse Temurin JDK 17.0.21.1+2 is actually selected by Gradle daemon criteria (`toolchainVersion=17`), confirmed in new daemon logs and buildEnvironment toolchain output. JVM target/source compatibility 17; daemon heap 2048 MiB.

Checked-in wrapper actually runs Gradle 9.6.0 (revision `3f750f03d77e42327c5f9fcb9992110088330a32`), embedded Kotlin 2.3.21, Groovy 4.0.32, Ant 1.10.17. Embedded Kotlin is not the application compiler. Cached distribution already extracted with `.zip.ok`; archive itself absent. Distribution properties specify services.gradle.org and SHA256 `bbaeb2fef8710818cf0e261201dab964c572f92b942812df0c3620d62a529a01`. Wrapper files match audited Git revision. SHA256: gradlew `3238afb2aed5cb16eb7d6718077e7138059108f007b54179e9cc157c5a6e0e89`; wrapper JAR `76805e32c009c0cf0dd5d206bddc9fb22ea42e84db904b764f3047de095493f3`. These establish local identity, not independent upstream authentication; cached extracted distribution was not reauthenticated against an upstream archive.

AGP root declaration 9.0.1 is used (its AAPT2 coordinate appears in the actual failure). Catalog 9.5.3 alias is unused, not a second effective AGP. Cache also contains AGP 9.4.1; presence does not select it. Compose plugin declared 2.2.21; AGP 9.0.1 cached POM requests Kotlin Gradle plugin 2.2.10, caches contain both 2.2.10 and 2.2.21. App buildEnvironment reports no app-local classpath dependencies; full effective compiler classpath was not established before compilation failed. Do not substitute embedded Gradle Kotlin or stdlib version for verified compiler execution. Foojay convention declared 1.0.0; offline settings configuration succeeds.

SDK `/home/voidplacer/Android/Sdk`: platforms android-35 and android-37.0; build-tools 36.0.0; platform-tools 37.0.3; emulator and API-37.0 system image present. Application declares compile/target 35, minimum 24. Effective build-tools selection not verified. AVD Medium_Phone/API_37.0 configured, no emulator launched. Explicit SDK `platform-tools/adb devices -l` returned zero devices. adb is not on shell PATH. Gradle modules, transforms and distribution caches existed before this phase; this is not a clean-cache reproducibility test. No user init scripts found in inspected Gradle home.

## Commands and outcomes

Commands run from isolated worktree. Reusable exact project invocation prefix:

```sh
unshare -Urn sh -c 'ip link set lo up && GRADLE_USER_HOME=/home/voidplacer/.gradle ./gradlew --offline --no-daemon --console=plain -Dorg.gradle.java.installations.auto-download=false TASKS'
```

Replace `TASKS` with each literal argument list below. For build command also include `-Dcom.android.tools.sdkDownload=false` before task names.

| Invocation | Actual result | Duration/cache |
|---|---|---|
| `./gradlew --offline --no-daemon --console=plain --version` (outside namespace, no project execution) | exit 0, versions above | no task |
| Initial namespace `./gradlew … :app:tasks --all` without GRADLE_USER_HOME | exit 1: namespace maps user to root; wrapper tried inaccessible `/root/.gradle` | immediate environment failure, corrected explicit Gradle home |
| `:app:tasks --all` | exit 0, discovered assembleDebug/Release/Benchmark/PhoneOnly and testDebugUnitTest | Gradle 8 s; 1 executed; configuration cache stored |
| `:app:assembleDebug :app:assembleRelease :app:assembleBenchmark :app:assemblePhoneOnly :app:testDebugUnitTest :app:dependencies --configuration debugRuntimeClasspath --continue` | exit 1 during graph/configuration-cache serialization, before compilation/tests | Gradle 7 s; configuration cache discarded |
| `:app:dependencies --configuration debugRuntimeClasspath` separately | exit 0; no FAILED markers in graph | Gradle 6 s; 1 executed; configuration cache stored |
| `:app:buildEnvironment` | exit 0; selected Temurin 17; app-local classpath empty | Gradle 6 s; 1 executed; configuration cache stored |

Build failure chain: `:app:packageDebugResources` Aapt2Input binaryDirectory → detachedConfiguration2 → no cached `com.android.tools.build:aapt2:9.0.1-14304508` in offline mode. This is an environment/cache blocker surfaced while serializing configuration cache, not demonstrated application compilation failure or proven Gradle compatibility defect. All four requested variants and JVM test task remain unexecuted; no independent release/benchmark/phoneOnly success/failure established. Repetition would encounter the same prerequisite; no further build retries. Release declares no signing configuration, benchmark debug signing, phoneOnly inherits debug; no release signing attempted.

Warnings: Android metrics cannot write `/root/.android/analytics.settings` inside namespace; Gradle deprecated features incompatible with Gradle 10 (not individually diagnosed). Problems and failed configuration-cache reports generated under `build/reports/`; no APK, merged manifest or test report generated. Monitor full task/dependency/buildEnvironment logs temporarily in `/tmp/codex-monitor-{d0d9a215-a413-4750-96b9-fedbd3c9d108,04a36c6f-11f9-4a05-a028-5a649387eafa,c14c7336-e1fb-43f7-87bd-7581fb0dec9f}-.log`; temporary logs are not durable project evidence. Essential results are persisted here.

## Correctness coverage

Actual executed tests **0; passed 0; failed 0; runner-skipped 0**. Twenty JVM methods blocked before execution, not reported as passed/skipped by a runner. Inspected offline candidates:

| JVM suite | Methods | Scope / result |
|---|---:|---|
| HybridBytesTest | 3 | loopback HTTP range, mismatch, handoff/preview cleanup; blocked |
| HybridRepresentationTest | 2 | identity/length/ETag/block validation; blocked |
| NativeAudioResolverTest | 4 | loopback TLS tone fixture, resolver selection, cancellation and timeout; blocked |
| DirectPlayerAudioExtractorTest | 5 | request construction and synthetic response parsing, no live requests; blocked |
| HttpsAudioExtractorTest | 3 | synthetic metadata/startup coverage; blocked |
| AudioSampleCoverageTest | 2 | deterministic coverage/tail/gap logic; blocked |
| ExampleUnitTest | 1 | arithmetic smoke; blocked |

These are all existing JVM suites, hence `:app:testDebugUnitTest` is the appropriate offline subset. Native resolver tests use local HTTPS server and existing test-only TLS fixture; certificate/key contents are not reproduced here. Some timeout tests use real scheduling, so repeatability is not equivalent to virtual-time determinism. Reproduce with above namespace prefix and `:app:testDebugUnitTest`; reports expected `app/build/reports/tests/testDebugUnitTest/` only after execution.

Instrumentation: MusicSearchTest 5 fake-data tests including debounce/stale responses; HomeScrollTest 1 synthetic 1000-track list; PlaybackTest 1 generated 120-second silent WAV control/background scenario; NativeStartupBufferTest 2 local tone/decoder tests; ExampleInstrumentedTest 1 smoke test. All 10 unexecuted, require build, device/API support and verified device network isolation; activity/service startup may otherwise invoke backend work even with local media. YouTubeMusicLiveTest 1 explicitly excluded for live external service access. No connected test command run. Existing suite coverage does not establish process-death persistence or full queue/latest-intent guarantees; specification scenarios remain separate proposed work.

## Dependency and artifact evidence

Offline **metadata graph**, not packaged SBOM or proof all artifact binaries cached: Kotlin stdlib 2.2.21; coroutines core 1.8.1; Media3 1.5.1; OkHttp 4.12.0; NewPipeExtractor v0.27.1; Coil 2.7.0; serialization JSON 1.7.3; Compose BOM 2025.10.01 selects UI/foundation/tooling 1.9.4, Material3 1.4.0, icons extended 1.7.8. Lifecycle runtime/viewmodel Compose declared 2.8.7 resolves **2.9.4**. Backdrop 1.0.0; activity-compose 1.9.3. Debug graph includes tooling/test-manifest; release graph not independently resolved. Metadata resolution success does not remove missing AAPT2 binary blocker.

No generated merged manifests or APKs available: exported-component additions from dependencies, effective permissions/backup rules, version metadata, ABI/native libraries, APK byte size, baseline-profile packaging and optimized/shrunk contents are **unverified**. No comparison of generated output to source is possible.

Static declarations only: applicationId/namespace com.example.muify, version 1/1.0; debug default identity, benchmark suffix .benchmark, phoneOnly suffix .phoneonly. Main manifest exports MainActivity, PlaybackService exported=false/mediaPlayback. Permissions INTERNET, ACCESS_NETWORK_STATE, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK, WAKE_LOCK; allowBackup=true with no source custom backup rules. PhoneOnly disables backup and removes main activity/service, exports StandalonePlaybackActivity. Benchmark adds shell profileable. Release minifies and shrinks resources using optimized ProGuard defaults; benchmark inherits release, phoneOnly inherits debug. No explicit ABI filter/native build or baseline-profile plugin/configuration found; transitive native libraries/profiles cannot be ruled out without APK inspection.

## Disposition

See [performance workloads](../benchmarks/baseline.md). No application/runtime performance measurements. Architecture and technology **evaluation can proceed** against static contracts and explicit unknowns; no technology selection approved. Reproducible build/correctness/packaging gates remain open. Bounded follow-up: supply missing AAPT2 through inspected repositories under constrained egress, rerun original tasks without source/configuration changes, inventory further missing artifacts if any, then inspect manifests/APKs and run offline suites. Device measurements additionally require isolated authorized physical device and safe workload harness. No application defect fixed or KMP implementation started.

## Phase 1.0 recovery disposition — 2026-12-08

No additional original-app build/test execution. The new request conditionally authorizes dependency retrieval when repository-constrained access is available. That route remains unconfigured in this environment; unrestricted Gradle network execution was not substituted. Missing AAPT2 `9.0.1-14304508` is the last verified blocker, not a newly reproduced failure. Counts remain zero executed/passed/failed/runner-skipped, no APK/merged manifest. Public upstream documentation and Maven metadata/POM retrieval for architecture research do not populate Gradle artifact caches or establish a repository-confined wrapper retrieval path. No source/toolchain/build configuration changed. Architecture evaluation proceeded; recovery remains a bounded follow-up rather than a prerequisite to owner review.
