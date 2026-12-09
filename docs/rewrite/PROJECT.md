# Project context

Muify is being completely reengineered in Kotlin Multiplatform for Android, Windows, macOS and Linux. The original Android application's user-visible behavior is the reference, not a mandated architecture. Goals are native platform integration, reliable playback, correctness and resource efficiency. Sharing must justify its cost; avoid speculative abstractions, excessive modules, dependencies and ceremony.

## Verified baseline

At `0af856ac936802572433a9336052a72e4e547246`, the repository has one Android application module, Kotlin/Compose UI, Media3/ExoPlayer, OkHttp, JSON serialization and NewPipeExtractor. A remote backend supplies account, catalog, preparation, stream and recommendation operations; backend implementation and behavior are outside this checkout audit. The project owner's prior reconnaissance identifies that backend as FastAPI; this session has not independently verified its runtime. See [reconnaissance](audit/00-reconnaissance.md) and [playback audit](audit/01-playback.md).

## Constraints and decisions

Preserve functionality unless explicitly approved. Prefer modern stable technology; assess experimental options by concrete benefit and risk. Measure before declaring regressions or choosing optimizations. Significant technology and architecture decisions need owner approval. Documentation proposals are not approved decisions. The three-module KMP/Compose direction and Java17/shared + JDK25/desktop split are approved for bounded experiment; foundation/ implements this separately from the original app. Desktop engine, final interfaces, distribution and production policy remain conditional; no database or DI framework is selected. See experiments/01-kmp-foundation.md.

Work is isolated in `/home/voidplacer/canvas/Muify-APK-rewrite` on `rewrite`; the original checkout is on `main`. Future merge requires technical review and acceptance testing plus explicit approval. Never expose private service addresses or credentials. Repository-wide working rules are in root `AGENTS.md`; progress and acceptance gates are maintained separately.
