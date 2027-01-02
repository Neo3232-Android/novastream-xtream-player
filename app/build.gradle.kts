plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.dependency.guard)
    alias(libs.plugins.kgene)
}

// ONE stable signing key for every shipped APK. CI decodes it from
// GitHub Actions secrets (STREAMORA_KEYSTORE_BASE64 etc.) and passes
// the path/passwords via environment variables. Without this, each
// CI runner generated a fresh debug keystore and Android refused
// updates as "package appears to be invalid" (signature mismatch).
// Only the release build type may use this key: debug and the
// generation-only nonMinifiedRelease variant always use the default
// debug key, even when these variables are present in the
// environment, so a debug/instrumented/baseline-profile APK can
// never be mistaken for (or installed as) a production build.
val streamoraKeystorePath: String? = System.getenv("STREAMORA_KEYSTORE_PATH")
val streamoraKeystorePassword: String? = System.getenv("STREAMORA_KEYSTORE_PASSWORD")
val streamoraKeyAlias: String = System.getenv("STREAMORA_KEY_ALIAS") ?: "streamora"
val streamoraKeyPassword: String? = System.getenv("STREAMORA_KEY_PASSWORD")
val streamoraKeystoreFile = streamoraKeystorePath
    ?.takeIf { it.isNotBlank() }
    ?.let { file(it) }

android {
    namespace = "com.neo.novastream"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.neo.novastream"
        minSdk = 26
        targetSdk = 37
        versionCode = 424
        versionName = "1.2.408"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Audit2 #48: the app ships English + Arabic only
        // (locales_config.xml); without this, ~80 library locales
        // are packaged. Keep in sync with locales_config.xml.
        resourceConfigurations += listOf("en", "ar")
        // FFmpeg ships native audio decoders. Keep the ABIs real
        // phones/TV boxes and the x86_64 CI emulator use; dropping
        // dead 32-bit x86 saves ~1.9 MB of universal APK.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    signingConfigs {
        create("streamora") {
            if (streamoraKeystoreFile != null) {
                storeFile = streamoraKeystoreFile
                storePassword = streamoraKeystorePassword
                keyAlias = streamoraKeyAlias
                keyPassword = streamoraKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // v1.2.30: ship the RELEASE build. Every prior APK was a
            // debuggable debug build — Compose debug overhead alone
            // causes scroll jank no animation tuning can fix. R8 +
            // resource shrinking + non-debuggable for real 120Hz.
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            // No silent fallback: without the keystore env vars this
            // stays unsigned and the task-graph guard below fails any
            // release packaging task before it can produce an APK.
            if (streamoraKeystoreFile != null) {
                signingConfig = signingConfigs.getByName("streamora")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // Explicit so src/nonMinifiedRelease (Baseline seed
        // activity, generation only) is a real source set; the
        // baselineprofile plugin would create this build type
        // anyway, but only after source sets are evaluated.
        create("nonMinifiedRelease") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = false
            // initWith(release) would inherit the production signing
            // config; this generation-only variant must never carry
            // the production key. Debug key only, like debug.
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
            // Audit E coverage: JaCoCo unit-test coverage is opt-in
            // (-Pstreamora.coverage=true, CI report step on push /
            // manual runs only) so the normal unit-test gate never
            // pays the instrumentation overhead or timing noise.
            // Report-only: no threshold until a baseline exists.
            enableUnitTestCoverage =
                providers.gradleProperty("streamora.coverage")
                    .map { it.toBoolean() }
                    .orElse(false)
                    .get()
            // Always the default debug key, even when the production
            // keystore env vars are present: debug/instrumented APKs
            // must never be signed with the production key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // Generation-only seed activity source set (never in release).
    sourceSets {
        maybeCreate("nonMinifiedRelease").apply {
            java.srcDirs("src/nonMinifiedRelease/java")
            manifest.srcFile("src/nonMinifiedRelease/AndroidManifest.xml")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Audit E: lint is a gate in every module. CI lints each
    // module explicitly (debug + release), so :app does not also
    // lint its dependencies (checkDependencies stays off to avoid
    // double-reporting the same library findings). Errors fail;
    // warnings stay warnings until the existing backlog is
    // triaged.
    lint {
        abortOnError = true
        checkDependencies = false
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// CI speed/failure fix (Mohammed, 2026-12-25): source-text
// guard tests (dead L10n keys, structure scans) are warnings,
// never build blockers -- they failed whole builds and emailed
// him for noise that is not an app bug. Blocking CI runs real
// unit tests (-Pstreamora.blockingTests=true excludes guards);
// the guard run (-Pstreamora.guardTestsOnly=true) is
// continue-on-error in the workflow. Local runs unchanged.
val guardTestClasses = listOf(
    "com.neo.novastream.NavSmoothnessTest",
    "com.neo.novastream.StructuralPlayerHostCastGateTest",
    "com.neo.novastream.V197BatchTest",
    "com.neo.novastream.V204InstantSeekTest",
    "com.neo.novastream.V217ScrollSmoothnessTest",
    "com.neo.novastream.V218ScrollFrameTest",
    "com.neo.novastream.V219ZeroStutterTest",
    "com.neo.novastream.V220WholeCardMotionTest",
    "com.neo.novastream.V221ColdScrollTest",
    "com.neo.novastream.V222SliceIdentityTest",
    "com.neo.novastream.V227AuditDTest",
    "com.neo.novastream.V227AuditETest",
    "com.neo.novastream.V227AuditITest",
    "com.neo.novastream.V227AuditJTest",
    "com.neo.novastream.V227AuditKTest",
    "com.neo.novastream.V228AnimationV2ExactTest",
    "com.neo.novastream.V229Slice89Test",
    "com.neo.novastream.V230InstallerSessionTest",
    "com.neo.novastream.V231InstantPlayerTest",
    "com.neo.novastream.V231VisibleEntryAnimationTest",
    "com.neo.novastream.V233QualityToolsTest",
    "com.neo.novastream.V234InstallerFixTest",
    "com.neo.novastream.V239ClassicInstallerTest",
)
tasks.withType<Test>().configureEach {
    val blocking = providers.gradleProperty(
        "streamora.blockingTests",
    ).orNull == "true"
    val guardsOnly = providers.gradleProperty(
        "streamora.guardTestsOnly",
    ).orNull == "true"
    if (blocking || guardsOnly) {
        filter {
            if (guardsOnly) {
                guardTestClasses.forEach { includeTestsMatching(it) }
            } else {
                guardTestClasses.forEach { excludeTestsMatching(it) }
            }
            isFailOnNoMatchingTests = false
        }
    }
}

// Release packaging fails closed without the stable signing keystore,
// in CI and locally alike: an unsigned or debug-signed "release" APK
// must never be produced by accident (it cannot update over the
// shipped app and must never reach the updater). The check runs when
// the task graph is ready, before any task executes, and only for
// tasks that actually package/install the release variant, so local
// debug builds (assembleDebug), unit tests, lint (including
// lintRelease/testReleaseUnitTest on pull requests without secrets),
// and Baseline Profile generation (nonMinifiedRelease, debug-signed)
// all keep working without the keystore.
val appProject = project
gradle.taskGraph.whenReady {
    val releasePackagingTasks = setOf(
        "assembleRelease",
        "bundleRelease",
        "packageRelease",
        "installRelease",
        "signReleaseBundle",
    )
    val requested = allTasks.filter {
        it.project == appProject && it.name in releasePackagingTasks
    }
    if (requested.isNotEmpty()) {
        val missing = mutableListOf<String>()
        if (streamoraKeystoreFile == null) {
            missing += "STREAMORA_KEYSTORE_PATH (not set)"
        } else if (!streamoraKeystoreFile.isFile) {
            missing += "STREAMORA_KEYSTORE_PATH (file not found: ${streamoraKeystoreFile.path})"
        }
        if (streamoraKeystorePassword.isNullOrBlank()) {
            missing += "STREAMORA_KEYSTORE_PASSWORD"
        }
        if (streamoraKeyPassword.isNullOrBlank()) {
            missing += "STREAMORA_KEY_PASSWORD"
        }
        if (missing.isNotEmpty()) {
            throw org.gradle.api.GradleException(
                "Refusing to package a release build without the stable " +
                    "Streamora signing keystore; missing/invalid: " +
                    missing.joinToString(", ") +
                    ". Set the STREAMORA_KEYSTORE_* environment variables " +
                    "(CI decodes them from secrets), or build the debug " +
                    "variant instead (assembleDebug needs no keystore)."
            )
        }
    }
}

// Track E: Baseline Profile. Generation is deliberately NOT automatic
// during assembleRelease: it needs a device/emulator, would double the
// release build, and must never put the signed updater APK at risk.
// Generate explicitly (./gradlew :app:generateBaselineProfile, or the
// manual baseline-profile workflow), review the diff, and commit
// src/main/generated/baselineProfiles/. Until the first generated
// profile is committed, release builds still ship the library profiles
// (Compose etc.) merged by AGP and installed by ProfileInstaller.
baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
    automaticGenerationDuringBuild = false
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":data"))
    implementation(project(":ui"))
    implementation(project(":feature:catalog"))
    implementation(project(":feature:detail"))
    implementation(project(":feature:player"))
    implementation(project(":feature:sync"))
    // No Room/SQLite/DataStore here (audit E): persistence is a
    // :data implementation detail behind Store/repositories, and
    // nothing in :app (main, test or androidTest) imports those
    // libraries. Paging stays: the browse grid consumes
    // PagingData/LazyPagingItems directly.
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.biometric)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    debugImplementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    // LGPL FFmpeg audio fallback (AC-3/E-AC-3/DTS/TrueHD/etc.)
    // for copies the phone's MediaCodec cannot decode. Renderer
    // mode ON keeps MediaCodec first; see PlayerScreen + About
    // licenses/source notice.
    implementation(libs.media3.ffmpeg.decoder)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.okhttp)
    implementation(libs.play.services.cast.framework)
    implementation(libs.androidx.mediarouter)
    implementation(libs.androidx.appcompat)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    // Installs the bundled Baseline Profile on first launch for
    // sideloaded/updater installs (no Play cloud profile delivery).
    implementation(libs.androidx.profileinstaller)
    // JankStats frame/jank diagnostics with state tags
    // (v1.2.381); counters only, nothing leaves the phone.
    implementation(libs.androidx.metrics.performance)
    baselineProfile(project(":baselineprofile"))

    testImplementation(libs.junit)
    testImplementation(libs.junit.vintage.engine)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    // Compose UI tests for regressed flows (v1.2.214): versions come
    // from the Compose BOM above, so they can never drift from the
    // shipped Compose runtime. ui-test-manifest provides the blank
    // ComponentActivity createComposeRule() hosts tests in; debug
    // only, never in the release APK.
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

// The baselineprofile plugin clones the release variant as
// nonMinifiedRelease; attach the generation-only seed sources to
// that variant explicitly (build-type source sets alone were not
// picked up, so the seed activity was missing from the APK).
androidComponents {
    onVariants(selector().withBuildType("nonMinifiedRelease")) { variant ->
        variant.sources.java?.addStaticSourceDirectory(
            "src/nonMinifiedRelease/java",
        )
        variant.sources.kotlin?.addStaticSourceDirectory(
            "src/nonMinifiedRelease/java",
        )
        variant.sources.manifests.addStaticManifestFile(
            "src/nonMinifiedRelease/AndroidManifest.xml",
        )
    }
}

// Dependency Guard (quality-tools batch): baseline of everything in
// the production release runtime classpath, committed under
// app/dependencies/. CI bootstraps the baseline, then enforces it; until
// the first baseline is committed, then enforces it: an unexpected
// dependency/version change fails until a human re-baselines with
// :app:dependencyGuardBaseline and reviews the diff. Test-only and
// build-classpath changes stay covered by the Gradle lockfiles.
dependencyGuard {
    configuration("releaseRuntimeClasspath")
}

// K-Gene mutation testing (quality-tools batch): inert unless run
// with -Pkgene, so normal builds/releases are never mutated. Run
// occasionally via the manual mutation workflow, never per build:
//   ./gradlew :app:kgeneRun -Pkgene

// Audit combined batch: Compose compiler stability/metrics
// reports are report-only build outputs (never shipped, never
// a gate) so unstable card parameters can be found from data
// instead of guessing at recomposition.
composeCompiler {
    reportsDestination = layout.buildDirectory.dir("compose_compiler")
    metricsDestination = layout.buildDirectory.dir("compose_compiler")
}
