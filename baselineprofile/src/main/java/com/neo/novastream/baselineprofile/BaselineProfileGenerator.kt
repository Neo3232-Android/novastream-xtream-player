package com.neo.novastream.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Critical user journey for the Baseline/Startup Profile: cold start
 * into the first screen, then a few scrolls (the poster-grid path
 * Mohammed feels most). No account is configured on the generator
 * device, so this profiles startup + first-screen composition, which
 * is exactly what a fresh install/update launch pays. It deliberately
 * asserts nothing about visible text: copy changes must not break
 * profile generation.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startupAndFirstScroll() = baselineProfileRule.collect(
        packageName = "com.neo.novastream",
        includeInStartupProfile = true,
    ) {
        pressHome()
        startActivityAndWait()
        // Infinite ambient animations mean the UI may never report
        // fully idle; bound the wait and ignore the result.
        device.waitForIdle(5_000)
        val width = device.displayWidth
        val height = device.displayHeight
        repeat(3) {
            device.swipe(
                width / 2, (height * 0.75).toInt(),
                width / 2, (height * 0.30).toInt(),
                12,
            )
            device.waitForIdle(2_000)
        }
        repeat(2) {
            device.swipe(
                width / 2, (height * 0.30).toInt(),
                width / 2, (height * 0.75).toInt(),
                12,
            )
            device.waitForIdle(2_000)
        }
        // Horizontal pager/row path (Home rows, Featured) without
        // tapping anything account-dependent.
        repeat(2) {
            device.swipe(
                (width * 0.80).toInt(), height / 2,
                (width * 0.20).toInt(), height / 2,
                12,
            )
            device.waitForIdle(2_000)
        }
        // Warm relaunch: the update/foreground path Mohammed hits
        // most, including snapshot paint and gate checks.
        pressHome()
        startActivityAndWait()
        device.waitForIdle(5_000)
        device.swipe(
            width / 2, (height * 0.75).toInt(),
            width / 2, (height * 0.30).toInt(),
            12,
        )
        device.waitForIdle(2_000)
    }
}
