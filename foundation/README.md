# Muify KMP foundation (Phase 2.1 experiment)

Open this directory as a separate Gradle build. It contains exactly `androidApp`, `shared` and `desktopApp`. The repository root remains the unchanged original Android build; its `app/` module is not configured or executed by this build.

The Android entry point opens local audio documents with Media3 and the shared playback coordinator. It supports multiple documents, queue navigation, shuffle/repeat and paused queue restoration. Queue files live in app-private backup-excluded storage; disk operations run off the UI thread. The desktop entry point remains a foundation smoke screen. Neither entry point uses backend credentials. The older FoundationStateFile helper remains an isolated experiment. Android NIO compatibility relies on core-library NIO desugaring; host tests do not verify an API24 device. Android playback, process-death restoration and background media-session ownership remain runtime/integration gates.

Required: JDK17 for Gradle/shared/Android; JDK25 for desktop; Android SDK37.2 and build-tools36.0.0. Set `sdk.dir` in ignored `local.properties` or `ANDROID_HOME`. Point Gradle at both installed JDKs; no Foojay auto-install is configured. Desktop packaging uses the installed JDK25 vendor; tested with Ubuntu OpenJDK, not a downloaded Temurin runtime.

From this directory (substitute your own JDK paths):

```sh
export JAVA_HOME=/path/to/jdk17
./gradlew --no-daemon --console=plain \
  -Dorg.gradle.java.installations.paths=/path/to/jdk17,/path/to/jdk25 \
  tasks --all
./gradlew --no-daemon --console=plain \
  -Dorg.gradle.java.installations.paths=/path/to/jdk17,/path/to/jdk25 \
  :shared:desktopTest :shared:testAndroidHostTest \
  :androidApp:assembleDebug :androidApp:assembleRelease :androidApp:lintDebug \
  :desktopApp:compileKotlin :desktopApp:createDistributable :desktopApp:packageDeb
```

Ordinary retrieval uses Google Maven, Maven Central and the Gradle Plugin Portal. The checksum-pinned wrapper downloads Gradle separately even when `--offline` is supplied. AGP can retrieve missing SDK platforms when SDK licenses have previously been accepted; a Java system property named `com.android.tools.sdkDownload` did not prevent that in this experiment. Pre-provision dependencies/SDKs and use external network isolation for a strictly offline reproduction.

Android application ID `org.muify.foundation` avoids collision with the original app; targetSDK35 retains the existing behavior level pending migration verification. Release APK is minified/resource-shrunk and unsigned. Linux `.deb` is an experimental host-specific package, not a portable or approved distribution. No install/launch/signing/publishing step is part of the command above. Full evidence and limitations: [experiment report](../docs/rewrite/experiments/01-kmp-foundation.md).

The experimental Linux libmpv 0.41/JDK25 FFM harness and synthetic fixtures live in `desktopApp/experiments/`. Its ABI, cancellation, decoder continuity and resource observations are in [experiment02](../docs/rewrite/experiments/02-desktop-playback.md); no native binary is bundled. Queue implementation and restoration evidence: [experiment03](../docs/rewrite/experiments/03-queue-and-restoration.md). Run the independent fixture tests with `python3 -m unittest discover -s desktopApp/experiments -v`. Native tests are opt-in and require the verified local runtime and generated fixtures; ordinary host tests need neither.
