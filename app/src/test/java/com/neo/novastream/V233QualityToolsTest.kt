package com.neo.novastream

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Quality-tools gates (v1.2.233): Roborazzi screenshot diff,
 * Dependency Guard, APK size analyzer and K-Gene mutation
 * testing stay wired the way Mohammed approved -- report-only
 * first where false failures are a risk, K-Gene manual-only
 * (never per build, never scheduled into private minutes),
 * and none of them in the production code path.
 */
class V233QualityToolsTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(8) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile &&
                File(current, "app/build.gradle.kts").isFile
            ) {
                return current
            }
            dir = current.parentFile
        }
        fail("repo root not found from ${System.getProperty("user.dir")}")
        error("unreachable")
    }

    private fun read(relative: String): String =
        File(repoRoot(), relative).readText()

    @Test fun roborazziScreenshotDiffStaysEnforcedInCi() {
        val workflow = read(".github/workflows/android.yml")
        assertTrue(workflow.contains(":ui:verifyRoborazziDebug"))
        assertTrue(
            File(repoRoot(), "ui/src/test/snapshots").isDirectory,
        )
    }

    @Test fun dependencyGuardCoversReleaseRuntimeClasspath() {
        val appBuild = read("app/build.gradle.kts")
        assertTrue(appBuild.contains("dependencyGuard"))
        assertTrue(appBuild.contains("releaseRuntimeClasspath"))
        val workflow = read(".github/workflows/android.yml")
        assertTrue(workflow.contains(":app:dependencyGuard"))
        assertTrue(workflow.contains("dependencyGuardBaseline"))
    }

    @Test fun apkSizeAnalyzerIsReportOnly() {
        val workflow = read(".github/workflows/android.yml")
        assertTrue(workflow.contains("apk-size-report.py"))
        assertTrue(workflow.contains("apk-size-baseline.json"))
        assertTrue(
            File(
                repoRoot(),
                ".github/scripts/apk-size-report.py",
            ).isFile,
        )
        assertTrue(
            File(repoRoot(), "config/apk-size-baseline.json").isFile,
        )
    }

    @Test fun kgeneIsManualOnlyAndInertByDefault() {
        val mutation = read(".github/workflows/mutation.yml")
        assertTrue(mutation.contains("workflow_dispatch"))
        // A schedule would run while the repo is private and
        // burn private Actions minutes.
        assertFalse(mutation.contains("schedule:"))
        assertTrue(mutation.contains("-Pkgene"))
        // The main CI must never run mutation testing per build.
        val workflow = read(".github/workflows/android.yml")
        assertFalse(workflow.contains("kgeneRun"))
    }
}
