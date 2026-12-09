# Muify KMP foundation (Phase 2.1 experiment)

Open this directory as a separate Gradle build. It contains exactly `androidApp`, `shared` and `desktopApp`. The repository root remains the unchanged original Android build; its `app/` module is not configured or executed by this build.

The screen is a local, disposable UI smoke surface. It makes no requests, plays no audio and uses no credentials. The JVM intermediate source set contains a small single-writer atomic snapshot experiment and tests; the screen does not perform disk I/O. No production persistence contract is established by this helper. It reports malformed JSON and unsupported atomic moves, does not promise power-loss durability, and must not be used from the UI thread. Android NIO compatibility relies on the app's core-library NIO desugaring; host tests do not verify an API24 device.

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
