package com.neo.novastream

import android.app.PictureInPictureParams
import android.os.Bundle
import android.util.Rational
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.neo.novastream.player.PlayerHolder
import com.neo.novastream.ui.AppViewModel
import com.neo.novastream.ui.NovaApp

@androidx.media3.common.util.UnstableApi
class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Defensive: edge-to-edge must never take the app down at startup.
        runCatching { enableEdgeToEdge() }
        setContent {
            val vm: AppViewModel = viewModel()
            NovaApp(vm)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (PlayerHolder.autoPipEnabled && PlayerHolder.isPlaying &&
            !isInPictureInPictureMode
        ) {
            runCatching {
                enterPictureInPictureMode(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .build()
                )
            }
        }
    }
}
