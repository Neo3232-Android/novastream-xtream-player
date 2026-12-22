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
    // api: @Serializable models and their generated serializers are
    // the public surface every consumer compiles against.
    api(libs.kotlinx.serialization.json)
    // Models carry @Immutable for Compose stability. This stays
    // api (audit E, deliberately): the annotation is on the
    // public model classes, and :feature:sync compiles against
    // those models without declaring Compose itself, so demoting
    // it is not proven compile-safe for that consumer.
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
}
