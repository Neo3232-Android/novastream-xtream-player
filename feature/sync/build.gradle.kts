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
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // implementation throughout (audit E): the only consumer is
    // :app, which declares :data and coroutines itself.
    implementation(project(":data"))
    implementation(libs.kotlinx.coroutines.android)
}
