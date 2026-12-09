# Post-crash integrity and regression verification

2026-12-10, recovery only, on `rewrite-recovery-checkpoint-2026-12-10`, HEAD `92e1747`. The owner's current recovery request authorizes bounded compilation, tests and minimal defect correction; it supersedes historical documentation-only/checkpoint-only stop text for this session. No master implementation Goal was created or resumed. No commits, pushes, installs, live backend/media access or system configuration changes.

## Recovered state and integrity

- HEAD is the crash-preservation checkpoint `92e1747`, following foundation checkpoint `35f8359` and discovery records `2a81b18`. Reflog shows the recovery branch checkout and checkpoint commit; no later implementation commit. Local tracking status reports no ahead/behind difference; remote was not contacted this session.
- At entry: no staged or untracked files; only pre-existing `.idea/misc.xml` modified. Original checkout remains on main at `0af856a`; existing rewrite branch remains at `35f8359`. No changes were made there.
- Both worktree/common Git directories have no operation or lock markers. `git fsck --full` succeeds with two dangling trees, no corrupt/missing objects. Trees `0dc6c7e…` and `3fd728f…` each differ from earlier documented checkpoints only by `.idea/vcs.xml`; no unique implementation was found there. They remain intact.
- All 41 paths changed by the crash checkpoint exist and decode as nonempty UTF-8 without NULs, replacement characters or conflict markers. `git diff --check` passes. Compilation/task graph and regression checks below found no malformed/truncated source, invalid module references or damaged generated artifacts requiring cache deletion. This cannot prove unwritten edits survived or power-loss completeness of every file.
- Inspection was bounded to checkpoint diffs, recent engineering records, current foundation configuration and interrupted Android adapter/service/input/lifecycle code. This was not a complete historical architecture/security audit. No new platform leakage or serialization mismatch was established; deterministic suites exercise queue/account/storage and ownership boundaries, not every device contract.
- Source confirms encoded-block verification, pooled payload ownership, HTTP candidate racing/cursor/handoff, intent/resource fencing, original-audio lease resolver, queue traversal and atomic paused local restoration. Android service/session/controller work exists beyond the last historical queue report. Desktop product entry point remains a foundation screen; experimental native tests do not make it a product player.

## Freeze diagnostics: facts and interpretation

Previous boot `b0bc6ec79a254a27b0266178e76db89a` ended December 10 00:53:19 +06; current boot began 00:54:03 +06. Journal timestamps in this record use the host's literal +06 offset.

Confirmed evidence:

- Previous kernel logs contain NVIDIA `NV_ERR_NO_MEMORY` allocation failures at December 9 23:23:51, 23:24:17 and 23:25:31 +06. Loaded NVIDIA open kernel driver: 620.73.04. These do not identify whether host RAM, GPU allocation or another driver resource failed.
- IntelliJ `idea.log` records UI freezes of 48,133 ms, 961,983 ms, 9,598 ms and 8,886 ms near 00:34–00:51. Inspected freeze dumps show the AWT event thread in native `sun.java2d.vulkan.VKRenderQueue.flushBuffer`, including a Wayland window commit stack. Local evidence: `~/.cache/JetBrains/IntelliJIdea2026.3/log/threadDumps-freeze-20261210-*` and `idea.log`.
- Latest pre-crash Gradle daemon log `~/.gradle/daemon/9.8.1/daemon-209764.out.log` reports inability to connect to Gradle Test Executors 4 and 5. That is an interrupted/failed test-worker connection, not proof of OOM or its cause.
- No kernel OOM-kill, systemd-oomd kill, kernel lockup/hung-task, GPU Xid/reset or storage I/O error was found in the bounded journal searches. Boot-time NVIDIA warnings, ACPI firmware/resume errors, USB errors and ACPI workqueue warnings exist; their causal connection is unresolved.
- Reboot fsck replayed root and boot filesystem journals, cleared orphaned root inodes and reported the root filesystem clean. Journald renamed/replaced unclean system and user journal files. Thus forced-shutdown effects are confirmed; the paths/content of orphaned inodes were not recoverable from these records. No repair was initiated in this session, and no mounted-filesystem disk check was run.
- No matching JVM crash report in inspected project/JetBrains paths or home-level `java_error*`/`hs_err*`, no `.crash` report in `/var/crash`, and no Kotlin daemon log or `~/.codex/log` directory were found. IntelliJ logs were inspected for memory/fatal errors; no JVM heap-OOM cause was established. Separate Codex execution logs were not available in the inspected log locations; no hidden context or pre-crash measurements were reconstructed. Kernel pstore listing was permission denied.

**Inference:** graphics/rendering involvement is the strongest lead because long observed IDE stalls occur in Vulkan rendering and earlier NVIDIA allocation failures exist. This confirms an IDE stall location, not the root cause of the complete machine freeze. General RAM exhaustion, driver faults, scheduling/resource contention and other causes remain unresolved without crash-time telemetry. No likely host-RAM OOM diagnosis is justified from these logs.

## Resource envelope and safeguards

Preflight: 15,541,628 KiB RAM (about 14.8 GiB), 12 logical CPUs, 4 GiB swap initially unused; about 6.6 GiB available RAM and 382 GiB free root disk. IntelliJ RSS was about 3.85 GiB. No existing Gradle/Kotlin daemon, native harness or Java test worker was found requiring intervention. Other applications were left running.

Gradle used a single worker, no task parallelism, a 1536 MiB heap, two JVM-visible CPUs and in-process Kotlin compilation. Tests retained the existing default single test fork. Heavy commands ran sequentially. No permanent settings changed. A temporary Python supervisor sampled available memory, swap, load and memory/I/O PSI every two seconds, with termination after three samples below 1 GiB available or a ten-minute command limit. Native runner children have 30-second bounds; packaged subprocesses have 35-second bounds; the optional continuity Gradle invocation had a 200-second outer limit.

Across build runs: sampled build Java plus wrapper process-group RSS peaked at **2,698,212 KiB (2.57 GiB)**; available system memory bottomed at **4,244,636 KiB (4.05 GiB)**; system swap peaked at **349,704 KiB (342 MiB)**; sampled one-minute load peaked at 4.63. No safety stop or sustained severe memory PSI was observed. Early discovery/targeted RSS sampling omitted detached daemons; the later regression/corrected sampler includes all `java` processes and is not an allocation profiler. Other active applications affect system-wide observations. The uninstrumented native runner reported up to 166,444 KiB RSS; packaged smoke `/usr/bin/time -v` maximum RSS was 120,820 KiB. Peaks between samples and pre-crash consumption remain unknown.

Use this demonstrated one-worker/1536 MiB/in-process envelope for subsequent autonomous checks while the IDE/browser remain open; retain one native subprocess/test fork and sequential packaging/native workloads. Preserve incremental outputs and monitor MemAvailable, swap-in/out, PSI, CPU and disk rather than adding heaps to every process. This run gives no evidence that a larger Gradle heap or larger swap is necessary. Existing 4 GiB swap was ample here; crash-time adequacy is unknown. Avoid raising IntelliJ's heap merely in response to a native rendering stall. An owner-controlled investigation of the IDE Vulkan/Wayland rendering path is warranted before another long unattended run; no renderer/driver or system changes were applied or prescribed as a proven fix.

## Verification and correction

All Gradle/native execution used a new user/network namespace with only loopback enabled. Gradle used cached dependencies (`--offline`); no dependency download or backend/media request was possible. Initial task discovery failed because the user namespace caused Java to infer `/root` as user.home; explicit GRADLE_USER_HOME and JVM user.home fixed the execution environment without changing project files.

| Verification | Final result |
|---|---|
| Actual `tasks --all` discovery | Passed; foundation tasks inspected |
| Shared desktop deterministic suite | 49 passed, 0 failed/errors/skipped; executed this session |
| Shared Android host suite | 49 passed, 0 failed/errors/skipped; explicitly rerun rather than trusting historical UP-TO-DATE XML |
| Android adapter/controller Robolectric | 5 passed, 0 failed/errors/skipped, including real controller command routing; rerun after correction |
| Desktop app tests | NO-SOURCE: 0 executed; shared desktop suite is the implemented host coverage |
| Shared Android/JVM and desktop app compilation | Incremental task graph passed; unchanged compilation reused verified local outputs |
| Android debug and minified unsigned release APK | Passed after correction; affected compilation/R8/packaging executed |
| Android lintDebug | Initially 2 errors/5 warnings; finally 0 errors/5 warnings |
| Linux application image | Passed, createDistributable executed after correction |
| Native fixture Python tests | 3 passed, 0 failed/skipped |
| ABI/native FFM harness | Matching API 2.5 header/runtime probe passed; 25/25 cycles (5 each local PCM/AAC, callback PCM/AAC, cancellation) passed |
| Shared decoder continuity | Initially 2 failures due to libmpv rejecting non-C numeric locale; `LC_ALL=C` rerun: 2 passed, 0 failed/errors/skipped. PCM 96,000 and AAC 576,512 samples exactly matched uninterrupted reference |
| Packaged runtime headless smoke | Copied image launcher redirected to experimental NativePlayback class: 1 custom AAC playback/seek cycle and 1 loopback socket-cancellation scenario passed. Cancellation read exit 0.521 ms. Uses bundled runtime, external installed libmpv; not GUI/product-entry playback |

Final distinct JUnit/Python coverage: 108 passed, zero final failures/errors/runner-skips, plus 25 native scenario cycles and 2 packaged smoke scenarios. Do not add repeated Android test runs to distinct coverage. Two failed native test executions occurred before the environment correction. Initial lint failure is a task failure, not a test count. Desktop XML was replaced by the later filtered continuity run; the 49-test deterministic result was read before replacement and is recorded here.

Concrete defect: interrupted service integration used deprecated `SessionResult.RESULT_ERROR_PERMISSION_DENIED` and `RESULT_ERROR_BAD_VALUE` aliases rejected by Media3's IntDef lint contract. Replaced just these two uses with `SessionError.ERROR_PERMISSION_DENIED` / `ERROR_BAD_VALUE`, preserving numeric behavior and assertions. This is an existing implementation validation defect, not proven crash damage. No test was weakened; no baseline or lint suppression added. Fifth warning is ExportedService; owner/trusted-controller checks exist, but adversarial controller/background/device acceptance remains open. Other warnings: target API, Gradle version, backup extraction rules, missing icon. No dependency/version change.

Unexecuted categories: Windows/macOS, physical/emulated Android, GUI/audio hardware, process-kill/provider/foreground lifecycle, live backend/media, stress/benchmark suites, root/original application build, Linux .deb (image was the requested recovery packaging check). Their scenario totals are not established by a current device/platform runner; they have zero executions, not fabricated runner-skip counts. No formatter framework exists in this foundation; compiler, existing lint, diff checks and deterministic tests were used. No cache deletion or broad clean rebuild was justified.

## Reproduction and evidence

From `foundation/`, set the following environment and reusable shell function. `unshare` remaps the current user only in the child namespace; the explicit homes keep the existing caches accessible.

```sh
export JAVA_HOME=/home/voidplacer/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2
export GRADLE_USER_HOME=/home/voidplacer/.gradle
export JAVA_TOOL_OPTIONS='-Duser.home=/home/voidplacer -XX:ActiveProcessorCount=2'
export LC_ALL=C
verify() {
  unshare -Urn sh -c 'ip link set lo up; exec "$@"' sh \
    ./gradlew --offline --no-daemon --console=plain --max-workers=1 --no-parallel \
    -Dorg.gradle.java.installations.paths=/usr/lib/jvm/java-25-openjdk-amd64,"$JAVA_HOME" \
    '-Dorg.gradle.jvmargs=-Xmx1536m -XX:ActiveProcessorCount=2 -Dfile.encoding=UTF-8' \
    -Pkotlin.compiler.execution.strategy=in-process "$@"
}
verify tasks --all
verify :androidApp:testDebugUnitTest
verify :shared:desktopTest :shared:testAndroidHostTest --rerun \
  :desktopApp:compileKotlin :desktopApp:test \
  :androidApp:assembleDebug :androidApp:assembleRelease :androidApp:lintDebug \
  :desktopApp:createDistributable
# ABI/fixtures: from repository root, JDK25 bin first in PATH:
unshare -Urn sh -c 'ip link set lo up; export PATH=/usr/lib/jvm/java-25-openjdk-amd64/bin:$PATH; python3 -m unittest discover -s foundation/desktopApp/experiments -v && python3 foundation/desktopApp/experiments/run_native.py'
# Back in foundation; existing synthetic continuity.m4a prerequisite: experiment 02.
verify -PnativeContinuity :shared:desktopTest --tests '*NativeContinuityTest'
```

Commands above consolidate the successful verification; actual session used a targeted run, broader run stopped at lint, corrected Android/host/package/lint run, then native runs. Native-continuity prerequisites and PCM generation remain in experiment 02. Do not rerun unchanged expensive tasks solely because this handoff exists.

Local transient evidence: `/tmp/muify-recovery-verify.py`, `/tmp/muify-recovery-*-resources.json`, `/tmp/muify-recovery-package-smoke.py`, copied smoke image `/tmp/muify-recovery-smoke-mbnh126p/`. Monitor logs `/tmp/codex-monitor-<id>-.log` IDs: discovery `ea9f12fc-06fe-43f7-b736-63d04c01e653`; targeted `736404e3-b7e8-41af-bffe-74eb5b730233`; regression `3e4d556f-2555-4ac0-a601-a7bb8de984c3`; corrected `15771956-d92b-45ca-aae9-6244dfd6d8b0`; native harness `4a9dde99-b7bd-4097-b696-5bf1a9b819a5`; failed locale `549c7254-b412-4105-a5f7-341484965bef`; corrected continuity `361d6837-f766-441c-92b7-3aafbbd785b2`; packaged smoke `0200fd8b-19f5-4416-8a06-7ce68800bd8f`. Ignored test XML/lint/artifacts remain under foundation module build directories. Transient files are not portable evidence; durable outcomes and reproduction are recorded here.

## Handoff

Existing work is recoverable and host-verified with the narrow correction above. This is safe for a controlled owner-authorized continuation, not production/platform acceptance and not a diagnosis that the machine cannot freeze again. No lost Goal runtime, unwritten edit or hidden context was recovered.

Next action after explicit implementation resumption: branch a development worktree from the checkpoint and carry the uncommitted recovery correction/documentation with it without discarding this worktree. First verify Android service/controller trusted-controller rejection, foreground/audio focus/task removal and asynchronous shutdown on a supported device/emulator; host tests do not close those gates. If a device remains unavailable, preserve those gates and continue only separately authorized host-testable work. Periodic position checkpointing and obsolete persisted-document-grant reconciliation remain exact implementation follow-ups, followed by desktop product entry/backend integration. No periodic checkpoint timer currently exists. Backend account restoration, other source paths, queue browser/recommendations, platform parity, representative budgets and native redistribution remain open. Do not repeat completed architecture/native feasibility investigations.

Files intentionally changed: this record, CURRENT_STATE.md, ROADMAP.md, GOAL.md and LocalPlaybackService.kt. Pre-existing `.idea/misc.xml` remains untouched; generated outputs and temporary diagnostic scripts are ignored/outside Git. No staging or automatic commit.
