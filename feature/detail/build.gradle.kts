plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

// Detail feature (feature-modules batch): detail helpers (hero,
// cast/episode presentation, import caps) and the metadata
// prefetch queue. ItemDetailScreen/DetailEpisodesProfiles stay in
// :app for now: they take AppViewModel/UiState directly.
android {
    namespace = "com.neo.novastream.feature.detail"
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
    // :app, which declares :ui/:data/Compose/coroutines/activity/
    // lifecycle itself.
    implementation(project(":ui"))
    implementation(project(":data"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
}
