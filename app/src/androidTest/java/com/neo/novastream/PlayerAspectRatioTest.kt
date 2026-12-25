package com.neo.novastream

import android.view.View
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neo.novastream.player.applyAspectMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * Regression test for "aspect ratio doesn't change the picture"
 * (Mohammed, v1.2.249). Measures the REAL PlayerView content
 * frame after applyAspectMode -- the exact helper the player
 * tap path now calls via a keyed effect -- and asserts Fit,
 * Fill and Zoom produce different measured bounds for
 * representative video shapes in landscape and portrait
 * containers. Before the fix the mode was only written inside
 * the AndroidView update lambda, which no state read guaranteed
 * would re-run (paused playback never applied it), and the
 * content-frame aspect was never set explicitly.
 */
@RunWith(AndroidJUnit4::class)
class PlayerAspectRatioTest {

    private fun measuredBounds(
        containerWidth: Int,
        containerHeight: Int,
        videoAspect: Float,
    ): Map<Int, Pair<Int, Int>> {
        val result = mutableMapOf<Int, Pair<Int, Int>>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val view = PlayerView(activity).apply {
                    useController = false
                }
                for (mode in listOf(0, 3, 4)) {
                    applyAspectMode(view, mode, videoAspect)
                    view.measure(
                        View.MeasureSpec.makeMeasureSpec(
                            containerWidth, View.MeasureSpec.EXACTLY,
                        ),
                        View.MeasureSpec.makeMeasureSpec(
                            containerHeight, View.MeasureSpec.EXACTLY,
                        ),
                    )
                    view.layout(0, 0, containerWidth, containerHeight)
                    val frame = view.findViewById<AspectRatioFrameLayout>(
                        androidx.media3.ui.R.id.exo_content_frame,
                    )
                    result[mode] = frame.measuredWidth to frame.measuredHeight
                }
            }
        }
        return result
    }

    private fun assertBounds(
        actual: Pair<Int, Int>,
        expectedWidth: Int,
        expectedHeight: Int,
    ) {
        assertTrue(
            "width ${actual.first} != $expectedWidth",
            abs(actual.first - expectedWidth) <= 2,
        )
        assertTrue(
            "height ${actual.second} != $expectedHeight",
            abs(actual.second - expectedHeight) <= 2,
        )
    }

    @Test
    fun fitFillZoomMeasureDifferentlyLandscape16x9() {
        val bounds = measuredBounds(2400, 1080, 16f / 9f)
        assertBounds(bounds.getValue(0), 1920, 1080)
        assertBounds(bounds.getValue(3), 2400, 1080)
        assertBounds(bounds.getValue(4), 2400, 1350)
        assertEquals(3, bounds.values.toSet().size)
    }

    @Test
    fun fitFillZoomMeasureDifferentlyPortrait16x9() {
        val bounds = measuredBounds(1080, 2400, 16f / 9f)
        assertBounds(bounds.getValue(0), 1080, 608)
        assertBounds(bounds.getValue(3), 1080, 2400)
        assertBounds(bounds.getValue(4), 4267, 2400)
        assertEquals(3, bounds.values.toSet().size)
    }

    @Test
    fun otherVideoShapesMeasureDifferently() {
        // 4:3 in a landscape container.
        val fourThree = measuredBounds(2400, 1080, 4f / 3f)
        assertBounds(fourThree.getValue(0), 1440, 1080)
        assertBounds(fourThree.getValue(3), 2400, 1080)
        assertBounds(fourThree.getValue(4), 2400, 1800)
        // 2.39:1 in a landscape container.
        val scope = measuredBounds(2400, 1080, 2.39f)
        assertBounds(scope.getValue(0), 2400, 1004)
        assertBounds(scope.getValue(3), 2400, 1080)
        assertBounds(scope.getValue(4), 2581, 1080)
        // Portrait video in a landscape container.
        val portrait = measuredBounds(2400, 1080, 9f / 16f)
        assertBounds(portrait.getValue(0), 608, 1080)
        assertBounds(portrait.getValue(3), 2400, 1080)
        assertBounds(portrait.getValue(4), 2400, 4267)
    }
}
