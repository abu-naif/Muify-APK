import org.jetbrains.kotlin.gradle.dsl.JvmTarget

val nativeContinuity = providers.gradleProperty("nativeContinuity").isPresent

plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose")
    id("com.android.kotlin.multiplatform.library")
}

kotlin {
    jvmToolchain(17)
    android {
        namespace = "org.muify.foundation.shared"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 24
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        withHostTestBuilder {}.configure {}
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    // Explicit edges include the new Android library target and its host-test tree.
    sourceSets {
        val commonMain = getByName("commonMain") {
            dependencies {
                implementation("org.jetbrains.compose.runtime:runtime:1.13.0")
                implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
                implementation("org.jetbrains.compose.material3:material3:1.13.0")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
            }
        }
        val commonTest = getByName("commonTest") {
            dependencies { implementation(kotlin("test")) }
        }
        val jvmSharedMain = create("jvmSharedMain") {
            dependsOn(commonMain)
            dependencies { implementation("com.squareup.okhttp3:okhttp:5.5.1") }
        }
        val jvmSharedTest = create("jvmSharedTest") {
            dependsOn(commonTest)
            dependencies { implementation(kotlin("test-junit")) }
        }
        named("androidMain") { dependsOn(jvmSharedMain) }
        named("desktopMain") { dependsOn(jvmSharedMain) }
        named("androidHostTest") { dependsOn(jvmSharedTest) }
        named("desktopTest") {
            dependsOn(jvmSharedTest)
            if (nativeContinuity) kotlin.srcDir("../desktopApp/experiments/continuity")
        }
    }
}

if (nativeContinuity) {
    tasks.named<Test>("desktopTest") {
        javaLauncher.set(javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(25))
        })
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        val fixtures = rootProject.layout.projectDirectory.dir("desktopApp/build/native-experiment")
        inputs.files(fixtures.file("NativePlayback.class"), fixtures.file("fixture.wav"), fixtures.file("continuity.m4a"))
        systemProperty("muify.nativeFixtures", fixtures.asFile.absolutePath)
    }
}
