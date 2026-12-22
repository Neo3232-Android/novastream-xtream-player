plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

// Player feature (feature-modules batch): the whole player package
// (screen, overlays, sheets, cast/DLNA, background audio, recovery)
// moved verbatim from :app, package unchanged
// (com.neo.novastream.player). Depends on :ui (design system +
// shared strings via com.neo.novastream.ui.R) and :data; :app's
// Screens host it. Manifest service entries stay in :app, which
// owns the merged manifest.
android {
    namespace = "com.neo.novastream.feature.player"
    compileSdk = 37
    compileSdkMinor = 1
    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":ui"))
    api(project(":data"))
    api(libs.kotlinx.coroutines.android)
    api(libs.androidx.core.ktx)
    api(libs.androidx.activity.compose)
    api(libs.androidx.lifecycle.runtime.compose)
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.ui.graphics)
    api(libs.compose.material3)
    api(libs.compose.material.icons.extended)
    api(libs.media3.exoplayer)
    api(libs.media3.exoplayer.hls)
    api(libs.media3.exoplayer.dash)
    api(libs.media3.ui)
    api(libs.media3.session)
    api(libs.media3.datasource.okhttp)
    api(libs.media3.ffmpeg.decoder)
    api(libs.okhttp)
    api(libs.play.services.cast.framework)
    api(libs.androidx.mediarouter)
    api(libs.androidx.appcompat)
}
