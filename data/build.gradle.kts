plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Data layer (feature-modules batch): every repository, network,
// persistence (Room/DataStore/SQLite caches), download, sync-bridge
// and metadata file that used to live in :app, package unchanged
// (com.neo.novastream.data). Depends only on :core models; it must
// never depend on UI, player or :app (notification intents address
// MainActivity by class name for exactly that reason). Room KSP
// lives here now that the entities/DAOs do.
android {
    namespace = "com.neo.novastream.data"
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
    api(project(":core"))
    api(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.android)
    api(libs.okhttp)
    api(libs.androidx.core.ktx)
    api(libs.androidx.datastore.preferences)
    api(libs.androidx.room3.runtime)
    api(libs.androidx.room3.paging)
    api(libs.androidx.paging.runtime)
    api(libs.androidx.sqlite.framework)
    ksp(libs.androidx.room3.compiler)
    api(libs.media3.common)
    api(libs.media3.datasource)
    api(libs.media3.database)
    api(libs.media3.exoplayer)
    api(libs.media3.datasource.okhttp)
    // Poster/rating state holders use Compose snapshot state.
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
}
