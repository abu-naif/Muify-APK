# Incremental roadmap and gates

| Phase | Status | Acceptance gate |
|---|---|---|
| 0.1 Reconnaissance | Prior investigation reported; essential facts reconstructed | Baseline and coverage limits persisted in audit/00 |
| 0.2 Playback audit/context | Documentation complete; runtime verification outstanding | Active flow and risks source-linked, unknowns explicit, no implementation decisions implied |
| 0.3 Playback behavioral specification | Documentation draft complete; owner review pending | Twenty scenarios (12 P0, 8 P1), invariants, measurements and capability needs recorded in specifications/playback.md; proposed behavior requires owner review |
| 0.4 Backend contract audit | Client-side documentation complete; server confirmation pending | audit/02-backend.md records 35 explicit operations plus dynamic artwork family; server identity/range/lease/auth/idempotency guarantees remain unverified |
| 0.5 Feature inventory and security/licensing review | Static documentation complete; owner review/verification pending | specifications/feature-parity.md: 27 production + 2 incomplete + 2 experimental; audit/03-security-licensing.md: account/backup/offline and rights/distribution gates; proposals not approved |
| 0.6 Original application build verification and performance baseline | Controlled investigation/report complete; build and runtime gates open | audit/04-build-verification.md and benchmarks/baseline.md: offline task/metadata resolution succeeded; missing AAPT2 blocked all requested variants/tests; no artifacts or runtime measurements; bounded dependency recovery follow-up |
| 1.0 Architecture and technology selection proposal | Direction approved for bounded experiment on2026-12-09; conditional choices remain | ARCHITECTURE.md + decisions0001–0003: exact candidate matrix, three-module hierarchy, transport/storage/engine alternatives and evidence gaps; no compiled matrix or accepted decisions |
| 2.1 KMP foundation | Implemented and compile/test/package verified on Linux | experiments/01-kmp-foundation.md: separate3-module build,8/8 host test executions pass, Android debug/minified unsigned APK and Linux image/.deb; Java17/25 separation verified; original app preserved; runtime UI/device/other OS unverified |
| 2.2 Further runtime/native proof of concept | Not started; requires new owner instruction | Scope separately: runtime shell/device validation and/or supplied-byte desktop decode/seek/continuation/cancellation/cleanup/resource experiment; libmpv/FFM still candidates, GStreamer fallback; no automatic continuation |
| 1 Minimal vertical slice | Not started | Approved scope and technology; one track plays with controls, bounded resources and reliable teardown on target platforms |
| 2 Queue/source/cache behavior | Not started | Behavioral parity for queue, resolution, seek, restoration, cancellation and offline policy; deterministic checks and resource evidence |
| 3 Product integration | Not started | Catalog/account/recommendation/UI parity and native system integration, with explicit approved deviations |
| 4 Hardening and acceptance | Not started | Platform acceptance, failure/recovery and performance measurements meet agreed budgets |
| 5 Review and integration | Not started | Technical review and acceptance complete; owner explicitly authorizes merge/publish actions |

Phases are review gates, not approved module boundaries or a commitment to particular engines. The bounded foundation is implemented under foundation/; no production KMP feature or native playback implementation exists.
