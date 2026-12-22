plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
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
    api(project(":data"))
    api(libs.kotlinx.coroutines.android)
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.ui.graphics)
    api(libs.compose.ui.tooling.preview)
    api(libs.compose.material3)
    api(libs.compose.material.icons.extended)
    api(libs.coil.compose)
    api(libs.coil.network.okhttp)
    testImplementation(libs.junit)
}
