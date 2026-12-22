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
    // :app, which declares :ui/:data/Compose/coroutines itself.
    // A feature module must not become a transitive-dependency
    // shortcut for the app.
    implementation(project(":ui"))
    implementation(project(":data"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
}
