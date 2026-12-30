plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

// Shared design system (feature-modules batch): Theme, Components
// and RefreshRate, package unchanged (com.neo.novastream.ui), plus
// the shared strings and backdrop/monochrome drawables they and the
// feature modules reference through this module's R class. This is
// the foundation every screen/feature builds on; it depends on
// :data/:core only, never on a feature or :app. Theme.kt moved
// byte-for-byte; Animation v2 lives in Components/Theme and is
// untouched by the move.
android {
    namespace = "com.neo.novastream.ui"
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
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // api only for the Compose types in public composable
    // signatures (Modifier/Color/Material3). The ui -> data
    // edge is GONE (integration K): components read ratings/
    // logos/backdrop/gate through the :core UiDataBridge
    // (installed by :app from :data's DataUiBridge), and the
    // pure helpers they need (BoundedLruCache, PosterDecodeSize,
    // PosterMath) live in :core. :ui depends on :core only.
    // Coil, icons, preview and coroutines are likewise
    // internal (:app declares Coil/icons/preview/coroutines
    // itself; features declare icons/coroutines).
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.ui.graphics)
    debugImplementation(libs.compose.ui.tooling.preview)
    api(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

// Screenshot goldens live in source, not build outputs.
roborazzi {
    outputDir.set(file("src/test/snapshots"))
}

// Audit combined batch: report-only stability/metrics (see :app).
composeCompiler {
    reportsDestination = layout.buildDirectory.dir("compose_compiler")
    metricsDestination = layout.buildDirectory.dir("compose_compiler")
}
