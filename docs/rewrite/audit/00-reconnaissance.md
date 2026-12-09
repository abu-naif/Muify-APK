# Essential reconstructed reconnaissance

Inspected revision: `0af856ac936802572433a9336052a72e4e547246` (2026-12-08). The previous full reconnaissance report was not available in this conversation or under `docs/`; only the owner's summary was available. This reconstruction is deliberately incomplete.

- `settings.gradle.kts` includes only `:app`; `app/build.gradle.kts` applies Android application and Compose plugins, JVM 17, minimum API 24 and target/compile API 35. No KMP targets were observed.
- `app/src/main/AndroidManifest.xml` declares a non-exported `MediaSessionService`, media-playback foreground-service permission/type, Internet and wake-lock permissions.
- Main sources include Compose screens/view models, `HomeRepository`, Media3 playback, custom hybrid byte delivery, NewPipe resolution and recommendation management. Build variants include experimental phone-only and benchmark configurations.
- Backend APIs are consumed through OkHttp; no backend runtime was inspected. FastAPI and approximately 11,100 main Kotlin lines are owner-supplied prior findings, not recounted/independently verified here.
- Existing docs include `NATIVE_AUDIO.md`, `NAVIGATION.md`, and `UI.md`; they are contextual artifacts, not proof of the active call graph.
- Playback unit fixtures and Android instrumented tests exist; no test/build was run. Dependencies include Media3, NewPipeExtractor, Compose, OkHttp and JSON serialization (`app/build.gradle.kts`).

Isolation: rewrite checkout on `rewrite`, original checkout on `main`, both at the inspected commit. Pre-existing IDE changes were present and preserved. No AGENTS.md was found under the canvas parent tree before this session. Broader repository history, backend contracts, full feature inventory, build reproducibility and desktop viability remain outside this reconstruction.
