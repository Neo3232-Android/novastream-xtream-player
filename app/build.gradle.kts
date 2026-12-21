plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.androidx.baselineprofile)
}

android {
    namespace = "com.neo.novastream"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.neo.novastream"
        minSdk = 26
        targetSdk = 37
        versionCode = 193
        versionName = "1.2.189"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // FFmpeg ships native audio decoders. Keep the ABIs real
        // phones/TV boxes and the x86_64 CI emulator use; dropping
        // dead 32-bit x86 saves ~1.9 MB of universal APK.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    // ONE stable signing key for every shipped APK. CI decodes it from
    // GitHub Actions secrets (STREAMORA_KEYSTORE_BASE64 etc.) and passes
    // the path/passwords via environment variables. Without this, each
    // CI runner generated a fresh debug keystore and Android refused
    // updates as "package appears to be invalid" (signature mismatch).
    // Local builds without the env vars fall back to the default debug
    // key; never ship those.
    signingConfigs {
        create("streamora") {
            val keystorePath = System.getenv("STREAMORA_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("STREAMORA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("STREAMORA_KEY_ALIAS") ?: "streamora"
                keyPassword = System.getenv("STREAMORA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // v1.2.30: ship the RELEASE build. Every prior APK was a
            // debuggable debug build — Compose debug overhead alone
            // causes scroll jank no animation tuning can fix. R8 +
            // resource shrinking + non-debuggable for real 120Hz.
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            if (!System.getenv("STREAMORA_KEYSTORE_PATH").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("streamora")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // Explicit so src/nonMinifiedRelease (Baseline seed
        // activity, generation only) is a real source set; the
        // baselineprofile plugin would create this build type
        // anyway, but only after source sets are evaluated.
        create("nonMinifiedRelease") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = false
        }
        debug {
            isMinifyEnabled = false
            if (!System.getenv("STREAMORA_KEYSTORE_PATH").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("streamora")
            }
        }
    }

    // Generation-only seed activity source set (never in release).
    sourceSets {
        maybeCreate("nonMinifiedRelease").apply {
            java.srcDirs("src/nonMinifiedRelease/java")
            manifest.srcFile("src/nonMinifiedRelease/AndroidManifest.xml")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Track E: Baseline Profile. Generation is deliberately NOT automatic
// during assembleRelease: it needs a device/emulator, would double the
// release build, and must never put the signed updater APK at risk.
// Generate explicitly (./gradlew :app:generateBaselineProfile, or the
// manual baseline-profile workflow), review the diff, and commit
// src/main/generated/baselineProfiles/. Until the first generated
// profile is committed, release builds still ship the library profiles
// (Compose etc.) merged by AGP and installed by ProfileInstaller.
baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
    automaticGenerationDuringBuild = false
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.biometric)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    // LGPL FFmpeg audio fallback (AC-3/E-AC-3/DTS/TrueHD/etc.)
    // for copies the phone's MediaCodec cannot decode. Renderer
    // mode ON keeps MediaCodec first; see PlayerScreen + About
    // licenses/source notice.
    implementation(libs.media3.ffmpeg.decoder)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.okhttp)
    implementation(libs.play.services.cast.framework)
    implementation(libs.androidx.mediarouter)
    implementation(libs.androidx.appcompat)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    // Installs the bundled Baseline Profile on first launch for
    // sideloaded/updater installs (no Play cloud profile delivery).
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
}

// The baselineprofile plugin clones the release variant as
// nonMinifiedRelease; attach the generation-only seed sources to
// that variant explicitly (build-type source sets alone were not
// picked up, so the seed activity was missing from the APK).
androidComponents {
    onVariants(selector().withBuildType("nonMinifiedRelease")) { variant ->
        variant.sources.java?.addStaticSourceDirectory(
            "src/nonMinifiedRelease/java",
        )
        variant.sources.kotlin?.addStaticSourceDirectory(
            "src/nonMinifiedRelease/java",
        )
        variant.sources.manifests.addStaticManifestFile(
            "src/nonMinifiedRelease/AndroidManifest.xml",
        )
    }
}
