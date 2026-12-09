import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}
kotlin {
    jvmToolchain(25)
    compilerOptions { jvmTarget.set(JvmTarget.JVM_25) }
}
dependencies {
    implementation(project(":shared"))
    implementation("org.jetbrains.compose.ui:ui:1.13.0")
}
compose.desktop {
    application {
        mainClass = "org.muify.foundation.desktop.MainKt"
        // Skiko uses JNI; make native access explicit on JDK25. No FFM bindings here.
        jvmArgs += "--enable-native-access=ALL-UNNAMED"
        javaHome = javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(25))
        }.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "muify-foundation"
            packageVersion = "0.1.0"
            modules("java.desktop", "java.logging", "jdk.unsupported")
        }
    }
}
