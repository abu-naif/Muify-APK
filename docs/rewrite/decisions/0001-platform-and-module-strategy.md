# 0001 — Platform and module strategy

**Status: APPROVED FOR BOUNDED EXPERIMENT on2026-12-09.** Original proposal2026-12-08; foundation implemented, production architecture not finalized. Context and functional ownership: [architecture](../ARCHITECTURE.md). Exact versions: [0002](0002-toolchain-and-dependencies.md).

## Recommendation and evidence

Kotlin Multiplatform with Android plus one `jvm("desktop")` target; Compose Multiplatform presentation adapted to platform input, window size and conventions. Android and desktop have separate executable entry points. This retains JVM libraries for every current target and avoids native compiler/cinterop/GC variants merely to obtain desktop binaries. A desktop JVM target is not a portable native binary: Skiko, audio engine, runtime image and installers remain OS/architecture specific.

Use `com.android.kotlin.multiplatform.library` with `org.jetbrains.kotlin.multiplatform` for shared code. The [official Android plugin](https://developer.android.com/kotlin/multiplatform/plugin) provides one Android library target, opt-in host/device tests and Android resource support. It does not replace the application plugin or provide application build types/flavors. Keep manifest, signing, minification and benchmark application variants in androidApp. Kotlin 2.5 [deprecates legacy Android-target integration](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html); do not put com.android.application/library into the KMP shared module.

## Exact initial hierarchy

```text
:androidApp (Android application; built-in Kotlin; depends on :shared)
  src/main/{kotlin,res,AndroidManifest.xml}
  src/test/kotlin, src/androidTest/kotlin
:desktopApp (Kotlin JVM application; Compose packaging; depends on :shared)
  src/main/kotlin (main, window/session owner, desktop engine/FFM, OS adapters)
  src/test/kotlin
:shared (KMP Android library + JVM desktop target; Compose)
  commonMain (models, state, verification rules, orchestration, shared screens)
  commonTest (pure deterministic contracts)
  jvmSharedMain -> commonMain (OkHttp, files, shared JVM implementations)
    androidMain -> jvmSharedMain (Media3 adapter, Android bridge)
    desktopMain -> jvmSharedMain (desktop-neutral JVM wiring)
  jvmSharedTest -> commonTest (loopback transport/files fixtures)
    androidHostTest -> jvmSharedTest
    desktopTest -> jvmSharedTest
  androidDeviceTest -> commonTest (opt-in Android integration tests)
```

Arrows mean `dependsOn`; apps never depend on each other and shared never depends on apps. The intermediate source set is justified now by identical OkHttp streaming/cancellation and atomic-file implementations used on Android/JVM. It is not another Gradle module. Use an explicit hierarchy template, preserving common and Android test trees; prove actual Android/JVM intermediate compilation and dependency visibility before adopting this layout. Keep FFM out of shared JVM code: Android lacks desktop FFM APIs. Small injected engine/platform contracts avoid expect/actual proliferation. Platform constructors are wired manually in the app entry points; no DI framework or convention-plugin project initially. Packages, rather than more modules, separate feature, playback, transport and storage ownership.

## Alternatives and costs

| Alternative | Benefit | Reason not initial choice / reconsider trigger |
|---|---|---|
| Two plain JVM libraries/apps without KMP | Simplest all-JVM build, direct Java access | Loses common-code API discipline and Compose KMP ecosystem alignment; credible fallback if new Android KMP plugin/intermediate source set blocks basic compilation |
| Shared logic, separate Android Compose and desktop native UI | Strongest native widget/accessibility integration | Four UI implementations multiply feature and interaction parity effort; reconsider specific surfaces if Compose accessibility/input fails native acceptance |
| Kotlin/Native desktop targets | Direct C interop, no bundled JVM | More target binaries, different concurrency/interop/tooling and loss of JVM networking reuse; no measured startup/memory benefit here justifies it |
| Flutter/Electron | Mature shared UI ecosystems | Language/runtime migration or browser runtime plus separate media bridges; no demonstrated advantage for this Kotlin/JVM codebase |
| Many feature/domain/data modules | Stronger build boundaries at scale | Unmeasured build benefit, premature interfaces and configuration overhead for one application |

Compose is rendered UI, not platform-native widgets. Shared composables do not imply identical layouts. Android uses system back, insets, touch, permissions, media session and foreground service. Desktop uses keyboard navigation/shortcuts, focus, menus, resizable panes, pointer/context actions, native file dialogs and accessibility semantics. Validate screen readers and reduced-motion behavior on each OS; platform code is justified where the shared framework falls short.

JVM JIT/GC and Skia incur startup, heap and packaged runtime costs; KMP itself is a compilation organization, not another runtime. Avoid duplicate models, image decodes and high-frequency UI progress emissions. Measure startup/GC/working set before enabling AppCDS/AOT optimizations. Compose packages via jpackage; [cross-compilation of installers is unsupported](https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html). Linux can validate Linux only; Windows/macOS require their own runners, ABI assets, signing/notarization and device tests. Initial platform support floor and CPU architectures require owner approval; current [Compose support table](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html) restricts desktop to supported 64-bit systems and lists macOS 13 arm64, so Intel Mac support must not be promised.

## Phase2.1 validation note — 2026-12-09

Three modules implemented in the separate foundation/ build, preserving original root build and app/. New Android KMP library plugin and desktop JVM target compile. Initial custom hierarchy matcher omitted Android JVM intermediate membership; corrected to explicit getByName/create/dependsOn edges with default template disabled. Both common and JVM file tests now execute on Android host and desktop. This replaces the proposed hierarchy-template mechanism, preserving approved source-set responsibilities. No device/Windows/macOS runtime/native integration verified. See [experiment01](../experiments/01-kmp-foundation.md) for commands, counts, artifacts, corrections and limits. Phase2.1 is complete; no automatic Phase2.2 work.
