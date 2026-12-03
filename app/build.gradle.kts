import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// ---------------------------------------------------------------------------------------------
// Package name. Provisional until the owner confirms the permanent one (docs/release.md):
// com.example.* cannot be uploaded to Google Play, so nothing provisional reaches the store.
val appId: String = providers.gradleProperty("ark.applicationId").get().trim()
val snapshotBaseUrl: String = providers.gradleProperty("ark.snapshotBaseUrl").orNull?.trim().orEmpty()
// Public web pages for the parent area (privacy policy, support). Empty = not published yet; the app
// then shows its in-app privacy summary only and no link.
val privacyUrl: String = providers.gradleProperty("ark.privacyUrl").orNull?.trim().orEmpty()
val supportUrl: String = providers.gradleProperty("ark.supportUrl").orNull?.trim().orEmpty()
for ((name, value) in listOf("ark.privacyUrl" to privacyUrl, "ark.supportUrl" to supportUrl)) {
    require(value.isEmpty() || value.startsWith("https://")) { "$name must be an https:// address or empty: $value" }
}
require(snapshotBaseUrl.isEmpty() || snapshotBaseUrl.startsWith("https://")) {
    "ark.snapshotBaseUrl must be an https:// address (or empty for demo data only): $snapshotBaseUrl"
}

// ---------------------------------------------------------------------------------------------
// Release signing, the same scheme as the owner's other apps. The key and its passwords stay
// outside this repository; the build finds them, first match wins, through
//   1. ARK_SPACE_TRACE_SIGNING (environment) or arkSpaceTraceSigning (Gradle property, e.g. in
//      ~/.gradle/gradle.properties): the path of a properties file kept next to the key;
//   2. keystore.properties in this folder (git refuses it);
//   3. ARK_SPACE_TRACE_STORE_FILE, _STORE_PASSWORD, _KEY_ALIAS, _KEY_PASSWORD (CI secrets).
// A relative storeFile in a properties file is read from that file's folder. With none of these the
// release build is left unsigned; with -PrequireSigning (tools/release.sh, CI release) it stops.
val requireSigning = project.hasProperty("requireSigning")
val signingFile: File? =
    listOf(System.getenv("ARK_SPACE_TRACE_SIGNING"), providers.gradleProperty("arkSpaceTraceSigning").orNull)
        .firstOrNull { !it.isNullOrBlank() }?.trim()
        ?.let { rootProject.file(it.replaceFirst(Regex("^~(?=/|$)"), System.getProperty("user.home"))) }
        ?: rootProject.file("keystore.properties").takeIf { it.exists() }
if (signingFile != null && !signingFile.isFile) {
    val problem = "The signing file $signingFile (ARK_SPACE_TRACE_SIGNING / arkSpaceTraceSigning) is not there."
    if (requireSigning) throw GradleException(problem)
    logger.warn("w: $problem The release build is left unsigned.")
}
val signingProps = Properties().apply {
    if (signingFile?.isFile == true) signingFile.inputStream().use { load(it) }
}
fun signing(name: String): String? {
    val env = "ARK_SPACE_TRACE_" + name.replace(Regex("([A-Z])"), "_$1").uppercase()
    return (signingProps.getProperty(name) ?: System.getenv(env))?.takeIf { it.isNotBlank() }
}
val uploadKey: File? = signingProps.getProperty("storeFile")?.takeIf { it.isNotBlank() }
    ?.let { File(it).takeIf(File::isAbsolute) ?: File(signingFile!!.parentFile, it) }
    ?: signing("storeFile")?.let { rootProject.file(it) }
if (requireSigning && uploadKey == null) {
    throw GradleException(
        "No signing set up: no arkSpaceTraceSigning, no keystore.properties, no ARK_SPACE_TRACE_STORE_FILE. " +
            "See docs/release.md, \"Before the first upload\"."
    )
}
if (requireSigning && appId.startsWith("com.example.")) {
    throw GradleException(
        "ark.applicationId is still the provisional $appId. Set the permanent package name first " +
            "(docs/release.md, \"Before the first upload\")."
    )
}

// Version: versionCode / versionName may be given by the release operation (-Park.versionCode=...).
val arkVersionCode = providers.gradleProperty("ark.versionCode").orNull?.toInt() ?: 1
val arkVersionName = providers.gradleProperty("ark.versionName").orNull ?: "0.1.0"

android {
    namespace = "ark.spacetrace.app"
    // compileSdk only decides which APIs the code can see; the current AndroidX libraries need
    // API 37.1 or newer (AAR metadata). Behaviour is set by targetSdk below.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = appId
        // API 26 (Android 8.0): java.time, adaptive icons and TextToSpeech range callbacks are
        // built in; every library below supports it (Room/CameraX need 23). docs/architecture.md.
        minSdk = 26
        // Google Play requires API 36 for new apps and updates since 2026-08-31 (checked 2026-12-02).
        targetSdk = 36
        versionCode = arkVersionCode
        versionName = arkVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SNAPSHOT_BASE_URL", "\"$snapshotBaseUrl\"")
        buildConfigField("String", "PRIVACY_URL", "\"$privacyUrl\"")
        buildConfigField("String", "SUPPORT_URL", "\"$supportUrl\"")
    }

    signingConfigs {
        create("upload") {
            storeFile = uploadKey
            storePassword = signing("storePassword")
            keyAlias = signing("keyAlias")
            keyPassword = signing("keyPassword")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (uploadKey != null) signingConfigs.getByName("upload") else null
        }
        // Local performance and behaviour checks only: the release code path (R8, not debuggable)
        // signed with the local debug key under its own package suffix, so it installs beside the
        // debug build. Never uploaded: the release operation builds `bundleRelease` only.
        create("staging") {
            initWith(getByName("release"))
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        // English ships first; translations are added only after human review.
        localeFilters += listOf("en")
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version", "DebugProbesKt.bin")
    }
    sourceSets {
        // Curriculum, glossary and demo data are authored at the repository root (content/) and
        // validated by :learning's tests; the app reads the very same files as assets.
        getByName("main").assets.directories += listOf(rootProject.file("content").path)
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = true
        // Versions are raised on purpose, one tested step at a time (docs/release.md).
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
        // targetSdk stays at 36 on purpose while compileSdk is 37.2 (libraries need it): Play
        // requires 36, and 37's behaviour changes get their own tested step (docs/progress.md).
        disable += "OldTargetApi"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":orbit-core"))
    implementation(project(":catalog"))
    implementation(project(":pose"))
    implementation(project(":sky"))
    implementation(project(":learning"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.espresso)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.androidx.room.testing)
}
