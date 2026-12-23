plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.dependency.guard) apply false
    alias(libs.plugins.kgene) apply false
}

// Track E: pin every resolved dependency version (transitives included)
// in per-project gradle.lockfile files. Default lock mode is used until
// the first CI-generated lockfiles are committed (see
// .github/scripts/verify-locks.sh and docs/track-e-ci-perf.md); once
// they are in git, any resolution drift fails the build, and the lock
// mode can be raised to LockMode.STRICT so a missing lockfile also fails.
allprojects {
    dependencyLocking {
        lockAllConfigurations()
    }
}

// Audit E/J static analysis: Android Lint is the enforced gate
// (every module, debug + release, in CI; see the lint blocks in
// each module build file). Detekt is now wired (audit J) in
// every subproject from here, so module build files stay
// untouched: shared config/detekt/detekt.yml on top of the
// default config, one baseline per module under config/detekt/.
// The committed baselines are empty skeletons until the first
// `./gradlew detektBaseline` run generates and a human reviews
// them. CI runs .github/scripts/detekt-ci.sh (integration K):
// bootstrap mode generates + uploads baselines for review,
// then enforces ./gradlew detekt once they are committed.
// See docs/detekt.md.
// Adding the plugin also adds detekt configurations, so the
// per-project gradle.lockfile files must be regenerated
// (--write-locks, see verify-locks.sh) in the same CI run that
// first executes detekt; until then lock verification covers
// the pre-detekt configurations only.
// Coverage is AGP's built-in JaCoCo, opt-in via
// -Pstreamora.coverage=true (see :app debug build type).
subprojects {
    apply(plugin = "dev.detekt")
    extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
        buildUponDefaultConfig = true
        allRules = false
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        baseline = rootProject.file(
            "config/detekt/baseline-" +
                project.path.trim(':').replace(':', '-') + ".xml",
        )
    }
    tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
        jvmTarget.set("17")
        reports {
            html.required.set(true)
            checkstyle.required.set(true)
            sarif.required.set(false)
            markdown.required.set(false)
        }
    }
    tasks.withType<dev.detekt.gradle.DetektCreateBaselineTask>()
        .configureEach {
            jvmTarget.set("17")
        }
}
