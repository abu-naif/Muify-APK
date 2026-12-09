# Phase 2.2 — Native desktop playback experiment

2026-12-09, branch `rewrite`, revision `35f83591a823f2afee76001cf35ffb284e8f46ab` (starting and ending HEAD; changes uncommitted).

**Historical first attempt: BLOCKED at native preflight. Superseded by the resumed validation below.** Owner authorized this phase, superseding the historical Phase0.2 documentation-only constraint for this work. No libmpv binary or matching development headers were found. No FFM binding or playback adapter was written against guessed headers. Independently verifiable work completed: deterministic PCM fixture generation/validation and foundation regression. Phase2.3 is **not ready**. This report does not claim decoding, cancellation, ownership or engine suitability has passed.

## Integrity and preflight evidence

Read root AGENTS.md, PROJECT, CURRENT_STATE, ROADMAP, ARCHITECTURE, ADR0003, playback specification and experiment01. `git worktree list` confirms this isolated rewrite checkout and separate original main checkout. Existing unstaged `.idea/misc.xml`, staged `.idea/vcs.xml` and untracked `.idea/.name` preserved; nothing staged, committed, pushed or merged. Original `app/`, root build/settings/properties/wrapper have no diff against HEAD. Only foundation experimental tooling and engineering documentation changed. No system package installation, binary download, backend/live-media request, physical audio or GUI launch occurred.

| Check | Actual observation |
|---|---|
| Host | Linux x86_64; existing Ubuntu package metadata identifies resolute/universe |
| Shell/desktop JDK | Ubuntu OpenJDK25.0.5.1, build25.0.5.1+2-1-26.04.1-Ubuntu; installed `openjdk-25-jdk-headless:amd64` package25.0.5.1+2-1~26.04.1 |
| Gradle/shared/Android | Existing cached Temurin17.0.21.1+2; Gradle9.8.1; shared/Android toolchain/target17, desktop25 unchanged |
| Build matrix | Existing Kotlin2.5.0, Compose1.13.0, AGP9.4.1; no dependency/build configuration edits |
| Installed libmpv | None in `ldconfig -p` or dpkg inventory; no matching library/header files found in inspected `/usr/lib`, `/lib`, `/usr/include`, `/usr/local`, `/opt`, user local/cache paths |
| Development headers | `/usr/include/mpv` absent; `pkg-config --modversion mpv` fails; no `client.h`/`stream_cb.h` reference available |
| Repository alternative | Local APT metadata: `libmpv2:amd64` and `libmpv-dev:amd64` candidate0.41.0-2ubuntu4, source `mpv`, Ubuntu universe; dev package requires runtime at the exact same version. Neither is installed. This is not0.42.0 and not a verified compatible substitute |
| Native dependencies | Existing `libavcodec62:amd64` and `libavformat62:amd64`7:8.0.1-3ubuntu2 found; no libmpv dependency graph can be loaded/checked. Their presence does not establish decoder/player availability |
| Fixture encoder | No `ffmpeg` executable/package; repository candidate7:8.0.1-3ubuntu2. AAC generation blocked |
| Other tooling | `cc`, `nm`, `readelf` available; Python3.14.4 available |
| Client/stream symbols, API version | Unverified: no binary for `nm`/`readelf` or runtime inspection |
| ABI | Unverified: no matching headers for C probe, structures, offsets, alignments, function descriptors or return contracts. Host x86_64 is not proof of a missing binary's architecture |

Native provenance is **unavailable for an actual loaded library** because none was loaded. The APT candidate's metadata identifies Ubuntu origin and amd64 architecture, not verified runtime/build provenance. Local metadata SHA256: runtime `7ab4e586007e65956669fc3a5bd3a870b6f46dd671de20a0572ce7f4ff0fd3d5`; dev `366c01526e737eab9bd053795ebec8729178ca08ca8f519346a59858e5278b86`. These describe repository artifacts that were not fetched or hashed locally. No installed alternative was found.

Available local licensing evidence: `/usr/share/doc/libavcodec62/copyright` describes LGPL/GPL source variants and default Debian GPL builds, including GPLv3+ variants. This does not establish a future libmpv binary's build flags/license. No libmpv copyright/build configuration, dependency SBOM or redistribution clearance is available. No native binaries are bundled; existing experimental desktop package gains no libmpv runtime dependency in this attempt.

## Recovery, deliberately not executed

Inspect current configured metadata first; cached versions may disappear/change:

```sh
apt-cache policy libmpv2 libmpv-dev ffmpeg
apt-get --simulate install --no-install-recommends \
  libmpv2=0.41.0-2ubuntu4 libmpv-dev=0.41.0-2ubuntu4 ffmpeg=7:8.0.1-3ubuntu2
```

**Optional owner-run system provisioning for a separate0.41 compatibility experiment**, after reviewing the simulated dependency changes:

```sh
sudo apt-get install --no-install-recommends \
  libmpv2=0.41.0-2ubuntu4 libmpv-dev=0.41.0-2ubuntu4 ffmpeg=7:8.0.1-3ubuntu2
pkg-config --modversion mpv
pkg-config --cflags --libs mpv
dpkg-query -W libmpv2 libmpv-dev ffmpeg
ldconfig -p | rg libmpv
readelf -h /usr/lib/x86_64-linux-gnu/libmpv.so.2
sha256sum /usr/lib/x86_64-linux-gnu/libmpv.so.2 /usr/include/mpv/client.h /usr/include/mpv/stream_cb.h
nm -D --defined-only /usr/lib/x86_64-linux-gnu/libmpv.so.2 | rg 'mpv_(client_api_version|create|initialize|set_option_string|command|wait_event|get_property|stream_cb_add_ro|terminate_destroy)'
cat /usr/share/doc/libmpv2/copyright
```

These are recovery commands, not evidence of installation, symbol availability or compatibility. An isolated0.41 experiment is justified as a **proposal** because the configured repository supplies an exact runtime/header pair with package provenance. Its stream contract, cancellation behavior and ABI must be inspected independently before implementation. It would be an explicit deviation from ADR0003 and would not validate0.42.0. No substitution was made here.

For the primary0.42.0 experiment, supply an approved auditable build/package plus its exact associated headers, build flags, dependency inventory and notices. No exact0.42 installation command is asserted: the configured repository has no such candidate. Do not change repositories, fetch arbitrary binaries or use master headers to bypass this gate. Once provisioned, repeat preflight, inspect the exact headers, write a native header ABI probe, then bind and run isolated native tests. There is no evidence yet warranting switching to GStreamer, and switching would need its own prerequisites.

## Independently completed fixture work

`foundation/desktopApp/experiments/generate_fixture.py` uses Python standard library only. It emits two seconds of owned synthetic mono16-bit little-endian PCM in WAV:48,000Hz,96,000 frames,400Hz triangle, sample range−7680..7680. Integer samples remove floating-point generator variation. One reusable240-byte period is submitted800 times; the generator does not materialize the whole file. Python object construction and wave/filesystem buffering still allocate/copy: no zero-copy or allocation-rate claim. SHA reading uses bounded8192-byte chunks. Existing destinations are refused with exclusive creation.

Generated ignored artifact: `foundation/desktopApp/build/playback-fixtures/triangle-400hz.wav`,192,044 bytes, SHA256 `fd8b3057e3180489b69ee445b46d4c00f3e1615e5dc41893f013fdef8b0292aa`.

Three independent fixture assertions: container metadata/every sample/EOF against an alternate triangle formula; repeat generation and fixed hash; preservation of an existing destination. Final focused run:3 passed,0 failed,0 skipped in0.075s. This checks PCM data, not playback or encoded-stream integration. AAC generation/decode is unexecuted. After an approved ffmpeg installation, a candidate reproduction command is:

```sh
ffmpeg -nostdin -n -i foundation/desktopApp/build/playback-fixtures/triangle-400hz.wav \
  -map_metadata -1 -c:a aac -b:a 96k -movflags +faststart \
  foundation/desktopApp/build/playback-fixtures/triangle-400hz.m4a
```

That command was not run; encoder priming/container duration and output hash must be measured against the installed encoder. No copyrighted input or live service is involved.

## Native scenario outcomes and resource measurements

| Requested work | Outcome |
|---|---|
| FFM bindings, version inspection, C ABI probe | BLOCKED; no bindings/signatures/layouts guessed; no JNI/JNA/generator introduced |
| Native player initialization/options/events/commands/state/errors/shutdown | BLOCKED; no adapter or production interface finalized |
| Ordinary WAV/AAC decoding, null output, pause/resume/seek/EOS | BLOCKED; WAV bytes only verified; neither native decoding nor audible output verified |
| Custom protocol open/read/seek/size/cancel/close | BLOCKED; no callback or buffer transfer executed |
| Partial reads/offsets/EOF/invalid seek/multiple seeks/read failure | BLOCKED at native boundary; fixture EOF check is not stream-callback verification |
| Blocked-read cancellation, stop during preparation/read | BLOCKED; no cancellation latency or deadlock conclusion |
| Engine-owned close, callback quiescence/arena-release ordering | BLOCKED; no ownership/lifetime safety claim |
| Repeated players/streams, native init/source failures, partial-init cleanup | BLOCKED; no native resource counts or leak conclusion |

No native integration tests executed:0 passed,0 failed,0 runner-skipped; the above groups are **blocked/unexecuted**, not passing or runner-skipped tests. No subprocess native harness is present because there is no native implementation to isolate.

Initialization/startup/seek/cancellation latency, read callback count, requested/delivered bytes, live stream/cookie/arena counts, JVM heap, RSS, CPU, allocations, warm-up/measured iteration distributions and teardown drift are **not measured**. Missing observations are not zeros. The generator's240-byte PCM period and8192-byte hash-read bound are source-level capacities, not measured playback buffer capacities. No observations of libmpv/FFmpeg/JVM/OS playback buffering exist. Null/physical output conditions: neither run. The only timed observations here are test/build durations, which are not playback performance.

## Foundation regression and reproduction

From repository root:

```sh
python3 -m unittest discover -s foundation/desktopApp/experiments -v
mkdir -p foundation/desktopApp/build/playback-fixtures
# Use a new output path if it already exists; generator intentionally refuses replacement.
python3 foundation/desktopApp/experiments/generate_fixture.py \
  foundation/desktopApp/build/playback-fixtures/triangle-400hz.wav
```

From `foundation/`:

```sh
JAVA_HOME=/home/voidplacer/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 \
./gradlew --offline --no-daemon --console=plain \
  -Dorg.gradle.java.installations.paths=/usr/lib/jvm/java-25-openjdk-amd64,/home/voidplacer/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 \
  :shared:desktopTest :shared:testAndroidHostTest \
  :androidApp:assembleDebug :androidApp:assembleRelease :androidApp:lintDebug \
  :desktopApp:compileKotlin :desktopApp:createDistributable :desktopApp:packageDeb \
  --rerun-tasks --continue
```

Actual result: **BUILD SUCCESSFUL in1m13s,142 tasks executed**, offline with all tests forced to rerun. Local transient full log `/tmp/codex-monitor-127598f9-2d43-4e38-aad7-efb1bc67248d-.log`. XML reports show4 shared desktop +4 Android host executions:8 passed,0 failures/errors/skips. Including the final fixture run: **11 passed,0 failed,0 runner-skipped** (7 unique test methods,11 executions across targets). Earlier fixture verification also passed before the review correction; it is not counted again.

Android debug and minified unsigned release APKs, Linux image and `.deb` regenerated successfully. Lint0 errors/4 warnings; existing tooling deprecation warnings persist. No original application tasks or live tests ran. Source/build definitions unchanged; no production feature migration.

Class-header reinspection: shared desktop5 classes and Android5 classes major61; Android debug2/release2 entry classes major61; desktop3 entry classes major69. None contains `java/lang/foreign` references. No FFM dependency was introduced anywhere. Android packaging passes, but API24/device execution remains unverified. Packaged runtime release reports25.0.5.1; launcher config retains `--enable-native-access=ALL-UNNAMED`. This verifies configuration/image creation, **not execution of an FFM downcall/upcall**. No native-access runtime success is claimed. No libmpv is bundled or dynamically required by this unchanged shell.

## Focused critical review, correction and next gate

One review cycle completed for the actual deliverables. Review found the initial reproducibility assertion only compared two outputs of the same generator; it could miss a deterministic waveform change. Added the measured fixed SHA256 oracle and reran all3 fixture tests successfully. Every sample already has a separate formula oracle. Reviewed bounded output construction, no whole-file read, exclusive destination creation and preserved unrelated changes. A failed write can leave a partial generated fixture; inspect/hash or regenerate under a fresh name rather than treating it as valid evidence. Python cache files are ignored locally.

Native signatures, use-after-free, callback lifetimes, exception boundaries, cancellation blocking, deadlocks, polling, stream resources and teardown cannot be reviewed experimentally without the missing implementation. These remain mandatory P0 gates; foundation packaging and fixture correctness do not satisfy them.

ADR0003: no implemented engine/interop deviation; primary0.42 remains unvalidated. Ubuntu desktop JDK vendor continues the documented Phase2.1 difference. The proposed0.41 compatibility experiment is explicitly separate and unexecuted. Retain libmpv **provisionally as the investigation candidate**, with no production adoption recommendation; absence of prerequisites is not evidence against its API or evidence for GStreamer. Resume Phase2.2 after exact runtime/header provisioning. Phase2.3 is not ready; stop here.

## Resumed native validation — 2026-12-09

Owner explicitly authorized Ubuntu repository libmpv **0.41.0 for this experiment only**, with matching development headers. This does not accept it for production, reject 0.42.0, or finalize the engine/architecture. Earlier missing-prerequisite observations above are historical.

### Verified native preflight

- Installed runtime and development packages: libmpv2:amd64 and libmpv-dev:amd64 **0.41.0-2ubuntu4**, source mpv, Ubuntu resolute/universe. Local APT policy agrees; dpkg verification reports no changed package files.
- Exact loaded library: /usr/lib/x86_64-linux-gnu/libmpv.so.2.5.0, ELF64 little-endian x86-64, build ID 93bdc4d339372bff884245bc337bada38342f070.
- SHA256 library: 2051bdd3bce70349ffa9513c5db4ac0d7fa4aad869004b243f39da93768e8bc5.
- Matching /usr/include/mpv/client.h SHA256 3c073236a09cb456c6e80587d5523c8771c32fb22ca014e0f99cc3d43905b75c; stream_cb.h SHA256 188e58b6d14383e15a5dffdc4ecebbdfbf2e412b9c099ff21b571f747a8ce32d.
- nm verifies exported create, initialize, terminate_destroy, command, wait_event, set_option_string, stream_cb_add_ro and client_api_version.
- Independent C probe compiled with GCC15.2.0 (Ubuntu15.2.0-16ubuntu1), -Wall -Wextra -Werror, linked against installed libmpv. Header and actual runtime API both **131077 (2.5)**. Pointer/int/int64 sizes8/4/8; stream structure48 bytes, alignment8, cookie/read/seek/size/close/cancel offsets0/8/16/24/32/40; event24 bytes, id/error/data offsets0/4/16. Runner asserts these observations before compiling/running FFM.
- Actual JDK: Ubuntu OpenJDK25.0.5.1+2-1-26.04.1-Ubuntu. FFM downcalls and native-thread upcalls executed successfully with explicit native access.
- FFmpeg installed **7:8.0.1-3ubuntu2**; libavcodec62/libavformat62 same revision. Native AAC encoder available and executed.
- ldd resolves the dependency graph (local build/native-experiment/ldd.txt); no missing dependency reported. /usr/share/doc/libmpv2/copyright explicitly describes packaged binaries as **GPL-3+** due to libsmbclient linkage. This is not an LGPL distribution candidate. Exact dependency source/build inventory, notices/source obligations, codec rights and owner distribution approval remain open. No native binaries redistributed.

### Implementation and executed checks

Experimental Java25 FFM code, C ABI probe and Python runner live solely under foundation/desktopApp/experiments. No production adapter or Phase2.3 orchestration. Typed invokeExact downcalls and explicitly described upcall signatures use installed ABI evidence. One control/event-drain thread operates the engine; native callbacks never call libmpv. Open performs no blocking setup; an already opened local FileChannel supplies bounded positional reads. Native destination memory is borrowed only for the read duration. Each callback catches Throwable and returns an API error (void callbacks record failure).

Per-engine shared arena owns callback stubs and a reusable **32768-byte** native read buffer. One copy into the caller's buffer per successful read; no per-read payload allocation or full-file buffering. Metadata segment/view wrappers may allocate; no allocation-profiler or zero-copy claim. The local fixture files are generated test inputs, not playback spools. Protocol state remains strongly reachable until terminate_destroy returns; input and arena release follows destruction. This intentionally single-stream harness rejects overlapping opens; no generalized provider abstraction.

Reproduction from repository root:
```sh
python3 -m unittest discover -s foundation/desktopApp/experiments -v
python3 foundation/desktopApp/experiments/run_native.py
LC_ALL=C timeout 35s java --enable-native-access=ALL-UNNAMED   -cp foundation/desktopApp/build/native-experiment NativePlayback   foundation/desktopApp/build/native-experiment/fixture.m4a custom 20
```

Runner uses five separate JVMs, each timeout30s and five init/destroy cycles. Event waits have8s bounds; cancellation latch wait5s. Final run: **25/25 cycles pass**: local PCM, local AAC, callback PCM, callback AAC and blocked callback cancellation, five each. Additional callback AAC stress: **20/20 cycles pass** in one JVM. Fixture tests **3/3 pass** using existing per-sample formula and fixed SHA256 oracle. PCM SHA256 fd8b3057e3180489b69ee445b46d4c00f3e1615e5dc41893f013fdef8b0292aa; generated AAC/M4A SHA256 480b44430beea8ccb250eb948fb967a4ce9abc9e0a6b80ebb5c3e06dec0d61bb.

Decode checks observe PLAYBACK_RESTART, seek to1s using absolute+exact, another restart, and END_FILE without decoder error. Callbacks exercise known length, positional byte seek, EOF and capped short reads. PCM custom path issues2 byte seeks; AAC1 (time seek can be served from native buffering). These are **headless decoding/event checks with null audio**, not sample-exact decoded-output comparison, measured seek-target precision or audible physical playback. General random seek fuzzing, injected callback exceptions and concurrent source replacement remain untested.

Cancellation deliberately blocks the first read on a latch; native terminate_destroy invokes concurrent cancel, wakes the read to return-1, closes stream and joins engine threads. Every custom cycle reports1 open/1 close and no recorded callback exception. Cancellation-before-open and production network cancellation are not claimed. All five blocked cycles complete; native callbacks/arenas remain alive through destruction.

### Actual measurements (final five-cycle groups)

Times are milliseconds, process CPU is coarse total process CPU delta, including JVM/native startup. Initialization boundary includes file/stub setup and protocol registration. Startup is load submission to playback-restart event; seek is command to restart event, neither is audible latency. Zero placeholders in cancel group's startup/seek columns mean inapplicable.

| Metric | Observed |
|---|---|
| Initialization, all groups | 3.600–29.795 ms |
| Local PCM startup / seek | 16.112–18.434 / 0.174–0.377 ms |
| Local AAC startup / seek | 6.630–8.973 / 0.282–0.365 ms |
| Custom PCM startup / seek | 16.656–19.022 / 0.163–0.231 ms |
| Custom AAC startup / seek | 7.126–10.564 / 0.298–0.340 ms |
| Native cancel entry to blocked read exit | 0.010–0.030 ms |
| Cancellation cycle, complete init/load/destroy | 6.750–31.836 ms |
| Custom PCM reads / delivered bytes per cycle | 17 / 384044 (includes rereading; fixture192044 bytes) |
| Custom AAC reads / delivered bytes per cycle | 2 / 32956 |
| Blocked scenario reads / delivered bytes | 1 / 0 |
| Application payload buffer | 32768 bytes per live engine; freed with arena |
| Post-teardown heap used, five-cycle groups | 12693456–20059032 bytes; no forced GC |
| Post-teardown RSS, five-cycle groups | 116368–166772 KiB |
| Post-teardown file descriptors / threads | 6 / 18 throughout |
| Per-cycle process CPU, all groups | 20–140 ms |
| Playback wall duration per cycle | roughly1.05–1.09s after seeking halfway through2s fixture |

Twenty-cycle custom AAC follow-up: post-teardown RSS reaches209504 KiB; final three209200/209400/209504 KiB. Heap reaches42037296 bytes without forced GC; descriptors6/threads18 throughout,1 open/1 close each cycle. Growth slows but this is **not proof of a stable memory bound or absence of native retention**. Native allocator/JVM attribution and a longer representative steady-state workload remain open. Engine demux cap1MiB is an option, not a bound on all decoder/JVM/native allocations. Raw transient measurements are in foundation/desktopApp/build/native-experiment/results.txt and repeated.txt; no arbitrary acceptance thresholds adopted.

### Focused review and regression

Review found and corrected: repeated native cancel calls overwrote the first cancellation timestamp (now atomic first-write); reusable direct-buffer release initially relied on GC (now arena-owned); input-close failure could bypass arena release (nested finally). A failed subprocess also exposed numeric-locale requirements; runner explicitly uses LC_ALL=C. Final25-cycle native run follows those corrections; the additional20-cycle run follows only an optional iteration-count parameter addition.

Forced offline foundation regression after native validation: **BUILD SUCCESSFUL in1m27s,142 tasks executed**. Shared desktop4 + Android host4 tests: **8 passed,0 failures/errors/skips**. Android debug/minified unsigned release, lint (0 errors/4 existing warnings), desktop compilation, Linux image and .deb all pass. Existing Java17/shared + Java25/desktop build separation unchanged. Experimental harness is compiled by javac separately and intentionally not included in the production launcher/package; packaged FFM launch is therefore unverified. Original app/root build untouched, existing IDE changes preserved, no installs/commits/pushes/live media.

### Gate assessment and remaining limits

Native prerequisite, independently checked Linux ABI, FFM initialization/destruction, ordinary/custom PCM and AAC decode-event, byte seek, time seek-event and blocked-read native cancellation capability checks pass for **this installed0.41 package**. No critical libmpv capability failure was reproduced and no engine fallback is justified by these results.

**The complete Phase2.2 acceptance gate is not yet closed; Phase2.3 is not ready.** Remaining evidence includes RSS/native-memory retention attribution and representative resource stability, seek-target/output verification beyond events, packaged FFM execution, and Windows/macOS ABI/runtime validation. Physical output/devices, gapless transitions, production streaming/orchestration and distribution/licensing acceptance are explicitly outside these verified results. Next targeted work is native/JVM allocation attribution against this reproducible repeated-cycle harness, then seek-output and packaged-launch verification; do not restart general architecture discovery or silently accept0.41 for production.

## Linux output, transport cancellation and resource follow-up

All checks used the same installed libmpv 0.41.0/API 2.5. The native harness remains experimental.

- **Packaged runtime.** `python3 foundation/desktopApp/experiments/verify_output.py` clones the existing Linux image into a temporary directory, adds the harness JAR, changes the copy's entry point and invokes its actual native launcher. The launcher uses the bundled JDK and original native-access flags. The harness loads the host libmpv and exercises downcalls and stream upcalls. The original image, production entry point and package definitions are untouched. This checks the executable image on this Linux host. Installation of the .deb and runtime distribution across hosts remain unverified.
- **Decoded seek.** At 1.000375 s, the custom stream produces exactly the expected PCM suffix, 47,982 mono 16-bit frames beginning at frame 48,018. The nonperiodic fixture makes a shifted suffix distinguishable. AAC uses a full decode from the same engine as its alignment reference. The sought and reference suffixes contain 48,238 frames. The first 110 frames differ, and every later frame matches exactly. This measures the observed prefix difference for this codec/fixture only. The paused load followed by seek and resume avoids pre-seek audio in the capture. Physical output and active-output discontinuity remain unmeasured.
- **Cancellation.** The sandbox initially rejected socket creation. The approved loopback-only rerun confirmed the native callback thread was blocked in the JVM socket dispatcher before destruction. Cancel closed the owned socket, the callback returned after 0.825 ms (0.446 ms on the final rerun), close balanced open, and the peer observed EOF. This exercises native-to-transport interruption. HTTP headers, range/body cancellation and request startup still need separate coverage.
- **120 AAC cycles.** Two concurrent child JVMs, each with `-Xms24m -Xmx96m -XX:NativeMemoryTracking=summary -XX:+UnlockDiagnosticVMOptions -XX:+PrintNMTStatistics`, ran 60 load/start/seek/EOF cycles each. Recreated-engine RSS at cycles 20/40/60 was 217,176/218,056/239,600 KiB. Persistent-engine RSS was 158,028/158,992/159,868 KiB, with 60 opens and 60 closes and a return to 7 FDs and 19 threads after destruction, matching the recreated process at exit. Both had 26 MiB committed heap and approximately 108 MiB JVM-tracked committed memory at exit. NMT does not account for libmpv/FFmpeg's own allocator. The ~78 MiB gap between RSS values after destruction is not explained by tracked JVM commitments. These concurrent trials characterize retention and lifecycle, rather than establish a CPU or latency budget.
- **Gapless and allocator probes.** Persistent reuse initially incurred ~396 ms on repeated null-output playback-restart events. With `-Dexperiment.gapless=no`, persistent restart at the twentieth cycle was 2.291 ms and the recreated control was 4.932 ms. Both passed 20 cycles. This ties the reproduced latency to the null-output gapless configuration. It does not justify disabling gapless for production. After teardown, optional glibc `malloc_trim` lowered RSS from 198,172 to 189,644 KiB (recreated) and 137,748 to 127,096 KiB (persistent). Some resident pages were reclaimable; the trim did not close the gap and does not distinguish retained live allocations from other allocator mappings. Avoid per-track teardown as the default experimental comparison, and retain allocator investigation for the remaining recreated drift.
- **Transfer and cancellation stress.** An untimed null sink decoded a 105,024,044-byte PCM fixture through a 32 KiB application payload buffer in 3,221 callback reads with balanced ownership. Copy count was 105,449,984 bytes including rereads. `ao-null-untimed=yes` advanced the sink without realtime pacing. The initial attempt with only the core `untimed` option hit the event timeout and was corrected. A separate 100-cycle blocked-read destruction run passed with one open and one close per cycle and zero supplied bytes. That run verifies repeated cancellation/teardown, separately from the 60-cycle play/seek/EOF tests.

Raw cycle and GC logs are generated under `foundation/desktopApp/build/native-experiment/`. To repeat, run `run_native.py` first and use the emitted `fixture.m4a` with the Java harness modes `persistent 60`, `custom 60` and `cancel 100`. Pass `-Dexperiment.gapless=no -Dexperiment.trim=true` before the class name to repeat the optional diagnostics. The Linux evidence supports continuing with a persistent experimental engine and hybrid source verification. Long-run retention, real media and devices, HTTP cancellation, cross-platform native execution and licensing remain separate gates.

## Verified HTTP handoff through the Linux decoder

The opt-in shared desktop test passes the actual `VerifiedEncodedStream` to libmpv's custom stream callbacks via a test-only seekable channel. Two local HTTP routes serve different strong ETags and the same fixture bytes. The handoff is forced at byte 65,536. The alternate serves the staged block and later demand ranges within a single libmpv stream. The oracle compares the complete signed 16-bit output against the same decoder reading the uninterrupted local file. PCM matched 96,000 samples and AAC matched 576,512 samples exactly. The AAC demuxer probed the tail on the primary before switching, and the PCM demuxer sought back to zero after switching. Both captures therefore exercise nonsequential access as well as verified continuation.

Run from the rewrite root with the installed, independently checked 0.41/API 2.5 binary and headers:

```sh
python3 foundation/desktopApp/experiments/run_native.py
cd foundation/desktopApp/build/native-experiment
ffmpeg -nostdin -loglevel error -y -stream_loop 5 -i fixture.wav -c:a aac -b:a 128k continuity.m4a
cd ../../..
JAVA_HOME=/home/voidplacer/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 \
  ./gradlew --offline --no-daemon --console=plain \
  -Dorg.gradle.java.installations.paths=/usr/lib/jvm/java-25-openjdk-amd64,/home/voidplacer/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 \
  -PnativeContinuity :shared:desktopTest :shared:testAndroidHostTest
```

The optional test runs on the full JDK 25; ordinary shared host tests retain Java 17. The adapter blocks the experimental callback while awaiting a verified block, uses a bounded 32 KiB heap scratch buffer, and copies through the existing native buffer. This demonstrates exact output across a verified provider switch before the decoder consumes further bytes. Realtime output timing, device playback, production callback design and native execution on other operating systems remain open.
