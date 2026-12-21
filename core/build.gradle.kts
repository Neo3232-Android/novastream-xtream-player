plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Pure model/settings-registry module (audit modularize/DI batch):
// no Android, Compose UI, player or network code may enter here, so
// model changes compile/test in seconds and cannot drag UI with them.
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
