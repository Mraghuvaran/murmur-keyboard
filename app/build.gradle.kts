import java.util.Properties
import org.gradle.api.GradleException

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// ---------------------------------------------------------------------------
// Release signing policy
// ---------------------------------------------------------------------------
// Signing credentials come from local.properties (never committed) or from the
// environment (CI): MURMUR_STORE_FILE, MURMUR_STORE_PASSWORD, MURMUR_KEY_ALIAS,
// MURMUR_KEY_PASSWORD.
//
// A release build without a keystore used to fall through to an unsigned APK
// (app-release-unsigned.apk), which cannot be installed on a device and cannot
// be uploaded to Google Play. Release tasks now fail fast unless either a
// keystore is configured or the caller explicitly opts in to an unsigned build
// with -PallowUnsignedRelease=true (local smoke builds only; CI never passes it).
val allowUnsignedRelease =
    (project.findProperty("allowUnsignedRelease") as String?)?.toBooleanStrictOrNull() ?: false

fun isReleaseBuildTask(task: String): Boolean {
    val name = task.substringAfterLast(':').lowercase()
    // `build` and `assemble` are lifecycle tasks that assemble every variant,
    // release included.
    return name.contains("release") || name == "build" || name == "assemble"
}

val releaseBuildRequested = gradle.startParameter.taskNames.any(::isReleaseBuildTask)

// ---------------------------------------------------------------------------
// Release ABI splits
// ---------------------------------------------------------------------------
// The sideload release APK is split per ABI (arm64-v8a, armeabi-v7a, x86_64);
// the AAB is unaffected because Play generates per-device splits from it. The
// legacy `splits` DSL is global, so it is enabled only when a release build is
// requested and no debug assemble/install/package task is part of the same
// invocation. That keeps `./gradlew assembleDebug` (and the emulator
// instrumentation job) on one universal APK. Run `./gradlew assembleDebug` and
// `./gradlew assembleRelease` as separate invocations to get both a universal
// debug APK and per-ABI release APKs. Override with -PmurmurAbiSplits=true|false.
val debugApkTaskRequested = gradle.startParameter.taskNames.any { task ->
    val name = task.substringAfterLast(':').lowercase()
    name.contains("debug") &&
        (name.contains("assemble") || name.contains("install") || name.contains("package") ||
            name == "connecteddebugandroidtest")
}
val abiSplitsProperty = (project.findProperty("murmurAbiSplits") as String?)?.toBooleanStrictOrNull()
val abiSplitsEnabled = abiSplitsProperty ?: (releaseBuildRequested && !debugApkTaskRequested)

// Declared once so the BOM version cannot drift between the app and androidTest
// dependency blocks (it used to be written twice).
val composeBomVersion = "2025.01.00"

android {
    namespace = "app.murmur.voice"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.murmur.voice"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "1.0.9"
        ndkVersion = "28.2.13676358"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // AGP rejects ndk.abiFilters together with splits.abi filters, so the
        // universal-build ABI filter applies only when ABI splits are disabled
        // (debug builds, bundle builds, `build`/`assemble`). Split builds get
        // their ABI list from the `splits` block below.
        if (!abiSplitsEnabled) {
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        }
    }

    val localProperties = Properties().apply {
        val file = rootProject.file("local.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }
    fun releaseProperty(name: String): String? =
        localProperties.getProperty(name) ?: System.getenv(name)

    val releaseStoreFile = releaseProperty("MURMUR_STORE_FILE")
    signingConfigs {
        if (!releaseStoreFile.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseProperty("MURMUR_STORE_PASSWORD")
                keyAlias = releaseProperty("MURMUR_KEY_ALIAS")
                keyPassword = releaseProperty("MURMUR_KEY_PASSWORD")
            }
        }
    }

    val releaseSigningConfig = signingConfigs.findByName("release")
    if (releaseBuildRequested && releaseSigningConfig == null && !allowUnsignedRelease) {
        throw GradleException(
            "Release signing is not configured. Provide MURMUR_STORE_FILE, MURMUR_STORE_PASSWORD, " +
                "MURMUR_KEY_ALIAS and MURMUR_KEY_PASSWORD in local.properties or the environment " +
                "(see RELEASE_CHECKLIST.md). To build an explicitly unsigned release artifact for " +
                "local inspection, pass -PallowUnsignedRelease=true. Unsigned release artifacts " +
                "cannot be installed on a device or uploaded to Google Play and are never published " +
                "by CI."
        )
    }

    splits {
        abi {
            isEnable = abiSplitsEnabled
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Never assign a null signingConfig: an unconfigured release is a
            // build error (above), not a silently unsigned artifact.
            if (releaseSigningConfig != null) {
                signingConfig = releaseSigningConfig
            }
        }
        debug { applicationIdSuffix = ".debug" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}") }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.customview:customview:1.2.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation(platform("androidx.compose:compose-bom:$composeBomVersion"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:$composeBomVersion"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
