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

// Audit2 #47: exported Room schemas land in data/schemas and are
// diff-checked in CI once committed; a silent schema change can
// no longer ship without review.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // api only where the type is in a public signature consumers
    // compile against (audit E): :core models everywhere,
    // Json/JsonObject (BridgeCrypto/BridgeSync), Flow/StateFlow
    // (repository interfaces) and PagingData
    // (CatalogRepository.orderedPagingFlow). Everything else is an
    // implementation detail of this module -- Room/DataStore/SQLite
    // persistence, OkHttp, Media3 caches, notifications -- and
    // consumers that use those libraries declare them themselves
    // (:app and :feature:player both do). In particular there is
    // deliberately no media3-exoplayer here: :data imports only
    // media3 common/datasource/database, never the player.
    api(project(":core"))
    api(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.android)
    api(libs.androidx.paging.runtime)
    implementation(libs.okhttp)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room3.runtime)
    // room3-paging dropped (integration K): the dead DAO
    // PagingSource queries are gone (audit J); the UI pages
    // via OrderedCatalogPagingSource + itemsByIds, which
    // needs only paging-runtime (api above) + room3-runtime.
    implementation(libs.androidx.sqlite.framework)
    ksp(libs.androidx.room3.compiler)
    implementation(libs.media3.common)
    implementation(libs.media3.datasource)
    implementation(libs.media3.database)
    implementation(libs.media3.datasource.okhttp)
    // Poster/rating state holders use Compose snapshot state;
    // consumers read them from Compose code that already carries
    // the Compose runtime.
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime)
}
