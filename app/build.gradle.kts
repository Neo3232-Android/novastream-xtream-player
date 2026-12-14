plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.neo.novastream"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.neo.novastream"
        minSdk = 26
        targetSdk = 37
        versionCode = 80
        versionName = "1.2.76"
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
        debug {
            isMinifyEnabled = false
            if (!System.getenv("STREAMORA_KEYSTORE_PATH").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("streamora")
            }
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
    implementation(libs.media3.datasource.okhttp)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.okhttp)
    implementation(libs.play.services.cast.framework)
    implementation(libs.androidx.mediarouter)
    implementation(libs.androidx.appcompat)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
}
