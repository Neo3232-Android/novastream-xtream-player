package com.neo.novastream

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neo.novastream.player.playerCenterControls
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression test for the landscape half-cut center transport
 * row (reported three times, fixed v1.2.160).
 *
 * Root cause was Modifier.offset AFTER an alpha graphicsLayer:
 * offset shifts content inside the measured bounds while the
 * alpha layer wraps the un-offset bounds and clips to them, so
 * during every controls fade (alpha < 1) the landscape -36dp
 * shift sliced exactly the top half off the 72dp play button.
 *
 * This renders the REAL playerCenterControls modifier at
 * mid-fade alpha in a landscape box, draws it to a bitmap on
 * the emulator, and asserts pixels in the TOP half of the
 * button are actually drawn (the old pattern left them black).
 */
@RunWith(AndroidJUnit4::class)
class PlayerCenterControlsClipTest {

    @Test
    fun centerRowTopHalfDrawnMidFadeLandscape() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var bitmap: Bitmap? = null
            var composeViewRef: ComposeView? = null
            scenario.onActivity { activity ->
                val width = 1600
                val height = 800
                val composeView = ComposeView(activity)
                // Attached under the activity decor below, so
                // lifecycle/saved-state owners are inherited.
                composeView.setContent {
                    Box(
                        modifier = Modifier
                            .size(width = 800.dp, height = 400.dp)
                            .background(Color.Black),
                    ) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .playerCenterControls(
                                    landscape = true,
                                    alpha = 0.5f,
                                ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(Color.Magenta),
                            )
                        }
                    }
                }
                // Attach so composition actually runs, then
                // draw offscreen at exact landscape bounds.
                (activity.window.decorView as android.view.ViewGroup)
                    .addView(
                        composeView,
                        android.view.ViewGroup.LayoutParams(width, height),
                    )
                composeViewRef = composeView
            }
            Thread.sleep(750)
            scenario.onActivity {
                val composeView = composeViewRef
                    ?: error("compose view missing")
                val width = 1600
                val height = 800
                composeView.measure(
                    View.MeasureSpec.makeMeasureSpec(
                        width, View.MeasureSpec.EXACTLY,
                    ),
                    View.MeasureSpec.makeMeasureSpec(
                        height, View.MeasureSpec.EXACTLY,
                    ),
                )
                composeView.layout(0, 0, width, height)
                val bmp = Bitmap.createBitmap(
                    width, height, Bitmap.Config.ARGB_8888,
                )
                composeView.draw(Canvas(bmp))
                bitmap = bmp
            }
            val bmp = bitmap ?: error("bitmap not rendered")
            // Density-independent probe: scan the vertical
            // centre column for magenta-ish pixels (alpha 0.5
            // over black). The button centre sits above the
            // box centre (landscape shift); its top half is
            // the region the old offset-after-layer pattern
            // clipped away. Require drawn pixels well above
            // the button centre, not just below it.
            val cx = bmp.width / 2
            var firstDrawn = -1
            var lastDrawn = -1
            for (y in 0 until bmp.height) {
                val p = bmp.getPixel(cx, y)
                val r = android.graphics.Color.red(p)
                val b = android.graphics.Color.blue(p)
                if (r > 40 && b > 40) {
                    if (firstDrawn < 0) firstDrawn = y
                    lastDrawn = y
                }
            }
            assertTrue("button not drawn at all", firstDrawn >= 0)
            val drawnHeight = lastDrawn - firstDrawn
            val centreY = (firstDrawn + lastDrawn) / 2
            assertTrue(
                "button drawn height $drawnHeight too small " +
                    "(top half clipped?) first=$firstDrawn " +
                    "last=$lastDrawn",
                // Emulator density makes the 72dp button ~93px
                // tall here; the old clip halved it (~46px).
                // /12 (66px) separates whole from half-cut
                // with margin on both sides.
                drawnHeight > bmp.height / 12,
            )
            assertTrue(
                "button centre $centreY should sit above box " +
                    "centre ${bmp.height / 2} (landscape shift)",
                centreY < bmp.height / 2,
            )
            // Explicit top-half probe: a quarter of the drawn
            // height below the top edge must be magenta. With
            // the old clip this row was pure black.
            val probeY = firstDrawn + drawnHeight / 4
            val probe = bmp.getPixel(cx, probeY)
            assertTrue(
                "top half of center button clipped at y=$probeY",
                android.graphics.Color.red(probe) > 40,
            )
        }
    }
}
