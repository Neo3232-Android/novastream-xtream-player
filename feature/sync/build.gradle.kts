plugins {
    alias(libs.plugins.android.library)
}

// Streamora Sync feature (feature-modules batch): SyncViewModel
// and its BridgeUiState, extracted from AppViewModel earlier and
// now in their own module. The Settings sync card stays in :app
// with the rest of Settings (it takes AppViewModel + SettingsRefs).
android {
    namespace = "com.neo.novastream.feature.sync"
    compileSdk = 37
    compileSdkMinor = 1
    defaultConfig {
        minSdk = 26
    }
    compileOptions {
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
    api(project(":data"))
    api(libs.kotlinx.coroutines.android)
}
