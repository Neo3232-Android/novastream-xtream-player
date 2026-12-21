plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

// Pure model/settings module (audit modularize/DI batch): models,
// viewer profiles and the settings registry only. No UI, player or
// network code may enter here, so model changes compile/test fast
// and cannot drag screens with them.
android {
    namespace = "com.neo.novastream.core"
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
    api(libs.kotlinx.serialization.json)
    // Models carry @Immutable for Compose stability; annotation only.
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
}
