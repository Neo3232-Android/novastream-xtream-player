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
    // Audit E: lint is a gate in every module (CI runs
    // lintDebug+lintRelease per module), not just :app. Errors
    // fail; warnings stay warnings until the existing backlog is
    // triaged -- flipping warningsAsErrors blind would turn CI
    // red on pre-existing findings nobody has reviewed.
    lint {
        abortOnError = true
        checkDependencies = false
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
    // implementation throughout (audit E): the only consumer is
    // :app, which declares :ui/:data/Compose/coroutines/Media3/
    // OkHttp/Cast/mediarouter/appcompat itself. The player must
    // not leak its whole playback stack into every consumer.
    implementation(project(":ui"))
    implementation(project(":data"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ffmpeg.decoder)
    implementation(libs.okhttp)
    implementation(libs.play.services.cast.framework)
    implementation(libs.androidx.mediarouter)
    implementation(libs.androidx.appcompat)
}
