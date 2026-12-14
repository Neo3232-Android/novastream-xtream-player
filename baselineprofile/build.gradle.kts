plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

// Track E: Baseline Profile producer. This is a test-only module; it is
// never packaged into the shipped APK and cannot affect signing or the
// updater. AGP 9 built-in Kotlin compiles the generator, so no
// kotlin-android plugin is applied here.
android {
    namespace = "com.neo.novastream.baselineprofile"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        // BaselineProfileRule needs API 33+ unrooted (28+ rooted); the
        // managed device below is API 35. minSdk 28 keeps the generator
        // installable on older rooted devices too.
        minSdk = 28
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    targetProjectPath = ":app"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        managedDevices {
            localDevices {
                create<com.android.build.api.dsl.ManagedVirtualDevice>("pixel6Api35") {
                    device = "Pixel 6"
                    apiLevel = 35
                    systemImageSource = "aosp"
                }
            }
        }
    }
}

baselineProfile {
    managedDevices += "pixel6Api35"
    useConnectedDevices = false
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
}
