# Recovered master objective and continuation

## Available context

The goal API returned `goal: null` during crash recovery on 2026-12-10. No pre-crash active Goal identifier, exact objective text, token budget, hidden conversation or runtime continuation state was available. None has been reconstructed or invented. Earlier CURRENT_STATE and experiment 03 say a persisted master objective was active in the resumed thread; that historical statement is not proof that its runtime state survived.

The objective supported by PROJECT.md and the roadmap is a complete Kotlin Multiplatform rewrite for Android, Windows, macOS and Linux, preserving existing user-visible functionality while prioritizing native integration, correctness, reliability, performance and resource efficiency. Significant architecture/technology choices require owner approval. Bounded experimental approvals recorded in the project documents do not imply production acceptance.

## Current recovery instruction — 2026-12-10

The owner's subsequent post-crash request authorized bounded diagnostics, regression verification and the smallest justified defect fixes. That recovery is complete; see [audit/05](audit/05-post-crash-recovery.md) and the leading CURRENT_STATE section for actual results, limits, resource settings and next task. No implementation Goal was created/resumed, no runtime Goal context was recovered, and no new commit/push is authorized. Preserve the uncommitted recovery patch when creating a future development worktree. Stop after recovery verification; wait for explicit implementation resumption.

## Previous checkpoint-only instruction (historical)

The owner requested only a recoverable Git checkpoint after an unexpected system crash, pushed to a separate GitHub branch and verified by matching local/remote hashes. Stop after recovery verification. Do not automatically create/resume an implementation Goal. The checkpoint branch is `rewrite-recovery-checkpoint-2026-12-10`: the requested slash form conflicts with the existing `rewrite` ref namespace.

## Continuation handoff

Read AGENTS.md and docs/rewrite/PROJECT.md, CURRENT_STATE.md (recovery section first), ROADMAP.md, and experiments/02-desktop-playback.md and 03-queue-and-restoration.md. The actual source includes unfinished Android service/controller work beyond the prior queue/restoration report. Historical successful tests do not validate every later edit. Preserve all unfinished implementation while reviewing it; no build/test was run for this checkpoint.

Recommended next implementation sequence, once the owner resumes development: create a development branch/worktree from the checkpoint; configure ignored local SDK/JDK paths; review Android session/service ownership and the five adapter test methods; run focused foundation host/build/lint verification; verify device/background and crash-restoration behavior; address periodic position checkpointing and document-grant reconciliation; then continue the roadmap. Exact toolchain and verification targets are in README and CURRENT_STATE. Do not infer unavailable master-goal instructions or bypass outstanding approval/acceptance gates.

Original app/root build, main and the existing rewrite branch must remain untouched. Never force-push, reset history, discard recoverable work or merge without explicit approval. Keep credentials, private service addresses, SDK paths, IDE state, caches, generated binaries and crash artifacts out of new commits. Recovery push authorization does not authorize future implementation pushes or merges.
