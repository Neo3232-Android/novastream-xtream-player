plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

// Catalog feature (feature-modules batch): catalog load guard and
// the discovery/filter UI that take plain state + callbacks. The
// browse/search/home screens themselves stay in :app for now: they
// are hosted by Screens.kt and take AppViewModel directly, so
// moving them would need a state/callback refactor, not a move.
android {
    namespace = "com.neo.novastream.feature.catalog"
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
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.ui.graphics)
    api(libs.compose.material3)
    api(libs.compose.material.icons.extended)
}
