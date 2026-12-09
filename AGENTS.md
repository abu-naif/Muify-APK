# Muify rewrite engineering context

- Read `docs/rewrite/PROJECT.md`, `CURRENT_STATE.md`, and `ROADMAP.md` before rewrite work; detailed evidence lives in `docs/rewrite/audit/`.
- This is a complete Kotlin Multiplatform rewrite for Android, Windows, macOS and Linux. Existing behavior is the reference; existing architecture is subject to review.
- Preserve user-visible functionality unless the owner approves a change. Prefer platform-appropriate native experiences, stable technology and simple, lightweight implementations.
- Treat correctness, reliability, performance and resource efficiency as requirements. Avoid unnecessary CPU, allocations, copying, I/O, network work and contention; do not pursue sharing at the expense of platform integration or performance.
- Separate verified facts, inferences, proposals and approved decisions. Significant architecture/technology choices require project-owner approval; do not finalize interfaces, modules or engines through documentation alone.
- Critically review choices using evidence, with bounded investigations and review loops. Record failures, unverified assumptions, limitations and next actions honestly.
- Work only in the isolated rewrite branch/worktree. Never modify the original checkout, commit to upstream, force-push or merge without explicit approval. Preserve existing changes and instructions; do not stage unrelated IDE metadata.
- Never publish secrets, signing material, credentials or private backend addresses in reports.
- Respect session-specific constraints. Phase 0.2 is documentation only: no application changes, builds, tests, dependency upgrades, runtime execution or live backend/media access; no automatic commits or pushes.
