import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val metadataEndpoint = providers.gradleProperty("muify.nativeAudioMetadataUrl").orElse("").get()
val requestedResolver = providers.gradleProperty("muify.audioResolverMode")
    .orElse(if (metadataEndpoint.isBlank()) "SERVER_RESOLVED" else "NATIVE_METADATA").get()
require(requestedResolver in setOf("SERVER_RESOLVED", "NATIVE_METADATA", "NATIVE_DIRECT")) {
    "Invalid muify.audioResolverMode"
}

fun configString(value: String) = groovy.json.JsonOutput.toJson(value)

fun publicDirectConfiguration(): String {
    fun property(name: String) = providers.gradleProperty("muify.nativeDirect$name").orNull.orEmpty()
    val endpoint = property("Endpoint")
    val uri = runCatching { URI(endpoint) }.getOrNull()
    val name = property("ClientName")
    val version = property("ClientVersion")
    val language = property("Language")
    val region = property("Region")
    val nameHeader = property("ClientNameHeader")
    val versionHeader = property("ClientVersionHeader")
    val domains = property("CdnDomains").split(',').map(String::trim).filter(String::isNotEmpty)
    val domain = Regex("[a-z0-9]+(?:[.-][a-z0-9]+)+")
    val versionPattern = Regex("[0-9]+(?:\\.[0-9]+){0,7}")
    if (uri?.scheme != "https" || uri.host.isNullOrEmpty() || uri.rawUserInfo != null ||
        uri.rawQuery != null || uri.rawFragment != null || endpoint.length > 512 ||
        !name.matches(Regex("[A-Z][A-Z0-9_]{0,31}")) || !version.matches(versionPattern) ||
        domains.size !in 1..8 || domains.any { it.length > 253 || !it.matches(domain) } ||
        (language.isNotEmpty() && !language.matches(Regex("[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,2}"))) ||
        (region.isNotEmpty() && !region.matches(Regex("[A-Z]{2}"))) ||
        (nameHeader.isNotEmpty() && !nameHeader.matches(Regex("[0-9]{1,5}"))) ||
        (versionHeader.isNotEmpty() && !versionHeader.matches(versionPattern))
    ) return ""
    val client = mutableMapOf("clientName" to name, "clientVersion" to version)
    if (language.isNotEmpty()) client["hl"] = language
    if (region.isNotEmpty()) client["gl"] = region
    val headers = mutableMapOf<String, String>()
    if (nameHeader.isNotEmpty()) headers["X-YouTube-Client-Name"] = nameHeader
    if (versionHeader.isNotEmpty()) headers["X-YouTube-Client-Version"] = versionHeader
    return groovy.json.JsonOutput.toJson(mapOf(
        "endpoint" to endpoint, "context" to mapOf("client" to client),
        "domains" to domains, "headers" to headers
    ))
}

android {
    namespace = "com.example.muify"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.muify"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "NATIVE_AUDIO_METADATA_URL", configString(metadataEndpoint))
        buildConfigField("String", "AUDIO_RESOLVER_MODE",
            configString(if (requestedResolver == "NATIVE_DIRECT") "SERVER_RESOLVED" else requestedResolver))
        buildConfigField("boolean", "NATIVE_DIRECT_ENABLED", "false")
        buildConfigField("String", "NATIVE_DIRECT_CONFIGURATION", configString(""))
        buildConfigField("boolean", "PLAYER_TERMINAL_MODE", "false")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testProguardFiles("proguard-test.pro")
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("phoneOnly") {
            initWith(getByName("release"))
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".phoneonly"
            matchingFallbacks += "release"
            buildConfigField("boolean", "PLAYER_TERMINAL_MODE", "true")
            buildConfigField("String", "NATIVE_DIRECT_CONFIGURATION", configString(publicDirectConfiguration()))
        }
        create("benchmark") {
            initWith(getByName("release"))
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".benchmark"
            matchingFallbacks += "release"
            val directEnabled = requestedResolver == "NATIVE_DIRECT" &&
                providers.gradleProperty("muify.nativeDirectEnabled").orNull == "true"
            buildConfigField("String", "AUDIO_RESOLVER_MODE", configString(requestedResolver))
            buildConfigField("boolean", "NATIVE_DIRECT_ENABLED", directEnabled.toString())
            buildConfigField("String", "NATIVE_DIRECT_CONFIGURATION",
                configString(if (directEnabled) publicDirectConfiguration() else ""))
        }
    }
    testBuildType = providers.gradleProperty("muify.testBuildType").getOrElse("debug")
    sourceSets.getByName("phoneOnly").manifest.srcFile("src/experiment/AndroidManifest.xml")
    sourceSets.getByName("androidTest").assets.srcDir("src/test/resources/native-audio")

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    implementation("androidx.compose.material:material-icons-extended")
    implementation(libs.okhttp)
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation(libs.coil.compose)
    implementation(libs.serialization.json)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("io.github.kyant0:backdrop:1.0.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation("androidx.test:runner:1.5.2")
}
