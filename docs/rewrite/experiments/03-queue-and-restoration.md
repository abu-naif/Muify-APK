# Shared queue and paused local restoration

2026-12-10 (Asia/Dhaka), isolated `rewrite` worktree, HEAD `35f83591a823f2afee76001cf35ffb284e8f46ab`; changes remain uncommitted. Resumed the persisted master objective after confirming branch/worktree and reading the latest native, transport, coordinator, backend and Android checkpoint records. Its implementation authority supersedes historical phase-specific stop instructions. No original application/root build changes, package installation, backend/media access, commit, push or native binary redistribution.

## Implementation and review

`PlaybackCoordinator` now owns an immutable queue snapshot, selected occurrence, traversal order and repeat mode under its existing control mutex. Equal track IDs occupy different indices. Every transition, including repeat-one, gets a fresh playback attempt; stale EOF cannot advance a later occurrence. Automatic EOF uses off/all/one repeat, while explicit navigation ignores repeat-one and preserves pause intent. Jump-to-entry starts that occurrence. Shuffle anchors the selected occurrence and traverses every other occurrence once before wrapping under repeat-all; disabling restores manual order. These mechanics implement the reference controls without defining recommendation insertion or the platform previous/restart threshold. `previousEntry` is explicitly previous-entry navigation, not the complete original Media3 previous policy.

The Android document picker accepts multiple documents and exposes previous/next, shuffle and repeat controls with the selected occurrence count. Retry preserves the queue. The underlying engine continues receiving one selected input at a time. This does not implement gapless queue transitions, a queue browser or native media-session commands.

`PlaybackQueueFile` stores versioned logical track/document identities, account, selected index, position, repeat and exact shuffle traversal. It validates account, version, positions and traversal, permits at most 10,000 entries, bounds input/output at 4 MiB and identity strings at 8,192 characters. These are defensive implementation limits, not agreed product budgets. A failed validation leaves committed data unchanged. Writes force the temporary file and require atomic replacement; no non-atomic fallback. Directory-entry durability across power loss is not established. Explicit clear deletes the snapshot; deletion durability is likewise unverified.

Android uses `noBackupFilesDir`, one coroutine writer on IO, 250 ms coalescing and suppression of unchanged snapshots. Restoration prepares paused and uses a coordinator generation captured before disk access; newer selection, stop or account change fences it. Invalid snapshots produce a visible message and are retained until explicit open/clear. The writer stops before coordinator teardown; the final captured snapshot is written after local resources close. State changes and graceful teardown checkpoint position. There is no periodic progress checkpoint yet: abrupt process death can lose progress since the last state-triggered write. A failed final write leaves the last atomic snapshot; no screen remains to display that failure.

The picker requests persistent read permission where the document provider offers it. Revoked/session-only document access fails visibly during preparation. Reconciliation/release of obsolete persisted grants and actual provider/process-death behavior remain Android follow-ups. No backend credentials, expiring lease or encoded source URL is serialized by this local path. This is a local-document snapshot, not a finished account/backend restoration implementation.

Review corrections: replacing an already shuffled queue now anchors the newly selected occurrence; teardown cannot let the persistence observer overwrite the saved queue with shutdown's empty state; local resource shutdown precedes the final disk write; corrupt-file explicit clear bypasses unchanged-null suppression; failed writes remain eligible for a later state-triggered retry. These corrections are reflected in the final source.

## Verification

Queue/restoration verification passed 45 desktop and 45 Android host tests (90 executions), with zero failures/errors/skips. Android debug/minified unsigned release APKs, lint (zero errors/four existing warnings) and the Linux image succeeded in 1m35s (141 tasks:44 executed,97 up-to-date). A subsequent focused cleanup correction and its final regression are recorded below. No emulator/device attempt was repeated: the prior bounded boot failure remains the checkpoint. No physical audio, process-kill, document-provider, service lifecycle or Windows/macOS runtime result is claimed.

New deterministic host scenarios cover duplicate occurrences and stale EOF, repeat-one versus explicit next and repeat-all wrap, shuffle traversal and replacement, paused navigation/latest seek, clear fencing, mixed-account rejection, exact paused restoration and delayed restoration after stop/selection/account change. File fixtures cover atomic replacement/clear, duplicate identities and shuffle order, corrupt/future schema preservation, wrong-account/invalid data rejection and oversized input. These are logical/control and file-system oracles, separate from the existing Linux decoder sample-continuity evidence.

Reproduction from `foundation/`:

```sh
JAVA_HOME=/home/voidplacer/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 \
./gradlew --offline --no-daemon --console=plain \
  -Dorg.gradle.java.installations.paths=/usr/lib/jvm/java-25-openjdk-amd64,/home/voidplacer/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 \
  :shared:desktopTest :shared:testAndroidHostTest \
  :androidApp:assembleDebug :androidApp:assembleRelease :androidApp:lintDebug \
  :desktopApp:createDistributable
```

Next dependency-ready work is Android media-session/service ownership or the desktop playback entry point. Integrate queue browser and recommendation fencing, periodic crash checkpoints and account/backend restoration without weakening latest-intent ordering. Cross-platform runtime, backend guarantees, representative resource measurements and licensing remain master completion gates. The master goal remains active; this checkpoint is not production readiness.

## Cleanup-failure follow-up

Review of the new queue transition path found that an IOException from the old input's close could escape before the next preparation job was assigned, leaving the published entry in Preparing indefinitely. Engine stop still needed to run, and the original attempt still owed lease cleanup. The coordinator now attempts both input close and engine stop, always cancels the original attempt, and exposes a terminal cleanup-failed state. It refuses further preparations in that coordinator because resource quiescence could not be established. The Android UI asks for an application restart. No automatic retry or claim of successful cleanup is made. A late, never-installed input close failure likewise stops the current input and fences further preparation; it cannot publish the old track. The original lease-release path still runs.

Three added deterministic scenarios inject installed input-close failure, engine-stop failure and late uninstalled input-close failure, checking closure attempts, lease release, current-track identity and refusal of new preparation. Unchecked programming errors are not reclassified as ordinary IO failures. Restart recovery and native/device failure injection remain unverified.

Final cleanup regression: **48 desktop + 48 Android host tests, 96 executions, zero failures/errors/skips**. Android debug and minified unsigned release assembly, Linux app image and lint (zero errors/four existing warnings) all passed in 1m29s, 141 tasks (46 executed,95 up-to-date). Test XML and build artifacts are under ignored `foundation/**/build/`; transient command log `/tmp/codex-monitor-80a216dc-c273-4e12-9cb8-a658ee8cc903-.log`. This final run follows all source corrections described here. Earlier successful runs are not added to the final count. Existing Gradle deprecation warnings remain. Original app/root build and unrelated IDE changes were preserved; no staging or commit occurred.
