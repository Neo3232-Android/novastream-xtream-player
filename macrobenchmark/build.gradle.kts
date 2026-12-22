plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

// Macrobenchmark producer (v1.2.214). Test-only module, never
// packaged into the shipped APK, mirroring :baselineprofile so
// it gets the same benchmarkRelease / nonMinifiedRelease
// variants the baseline-profile plugin creates on :app:
//  - benchmarkRelease: minified, profileable target for real
//    numbers on Mohammed's GT 6 (logged-in catalog required).
//  - nonMinifiedRelease: carries the BaselineSeedActivity, so
//    scroll/panel journeys can run seeded with no account;
//    frame numbers from this variant are a smoke signal only,
//    never a performance verdict.
// CI only assembles this module (manual macrobenchmark
// workflow); it never requires a device in normal CI, and
// emulator numbers are not meaningful. Real startup/scroll
// numbers need the GT 6:
//   ./gradlew :macrobenchmark:connectedBenchmarkReleaseAndroidTest
android {
    namespace = "com.neo.novastream.macrobenchmark"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        // Macrobenchmark frame timing needs a modern device;
        // 28 matches :baselineprofile and every target device
        // (GT 6, API 35 emulator for compile/smoke only).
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
                create("pixel6Api35") {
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
