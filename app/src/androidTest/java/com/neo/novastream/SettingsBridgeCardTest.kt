package com.neo.novastream

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neo.novastream.ui.AppViewModel
import com.neo.novastream.ui.SyncBridgeCard
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression test for the v1.2.191 Settings crash: SyncBridgeCard
 * used IntrinsicSize.Min, forcing intrinsic measurement through
 * GradientButton(fitText=true) / BoxWithConstraints, which cannot
 * answer intrinsic queries. Rendering the real expanded group as a
 * LazyColumn item (the Settings navigation path) must compose,
 * measure and draw without crashing.
 */
@RunWith(AndroidJUnit4::class)
class SettingsBridgeCardTest {

    @Test
    fun bridgeCardRendersInsideSettingsLazyColumn() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var composeViewRef: ComposeView? = null
            scenario.onActivity { activity ->
                val app = ApplicationProvider
                    .getApplicationContext<Application>()
                val vm = AppViewModel(app)
                val composeView = ComposeView(activity)
                composeView.setContent {
                    MaterialTheme {
                        LazyColumn {
                            item(key = "sync") {
                                SyncBridgeCard(vm = vm, expanded = true, onToggle = {}, onDebugExport = {})
                            }
                        }
                    }
                }
                (activity.window.decorView as ViewGroup).addView(
                    composeView,
                    ViewGroup.LayoutParams(1080, 2400),
                )
                composeViewRef = composeView
            }
            Thread.sleep(1_000)
            var drawnHeight = 0
            scenario.onActivity {
                val composeView = composeViewRef
                    ?: error("compose view missing")
                composeView.measure(
                    View.MeasureSpec.makeMeasureSpec(
                        1080, View.MeasureSpec.EXACTLY,
                    ),
                    View.MeasureSpec.makeMeasureSpec(
                        2400, View.MeasureSpec.EXACTLY,
                    ),
                )
                composeView.layout(0, 0, 1080, 2400)
                val bmp = Bitmap.createBitmap(
                    1080, 2400, Bitmap.Config.ARGB_8888,
                )
                composeView.draw(Canvas(bmp))
                drawnHeight = composeView.height
            }
            assertTrue("Settings Bridge card did not draw", drawnHeight > 0)
        }
    }
}
