package com.neo.novastream.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.neo.novastream.ui.AnimationPrefs

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerChannelDrawerAndCatchup(refs: PlayerRefs) {
    // Channel drawer (Batch B): slides over the live player;
    // selecting replaces the current request (max-1 safe).
    AnimatedVisibility(
        visible = refs.showChannelDrawer,
        enter = fadeIn(AnimationPrefs.springSpec()) +
            slideInHorizontally(AnimationPrefs.springSpec()) { -it },
        exit = fadeOut(AnimationPrefs.springSpec()) +
            slideOutHorizontally(AnimationPrefs.springSpec()) { -it },
    ) {
        ChannelDrawerPanel(
            channels = refs.liveChannels,
            categories = refs.liveCategories,
            currentChannelId = refs.request.itemId,
            favoriteIds = refs.favoriteLiveIds,
            recentIds = refs.recentLiveIds,
            onFetchEpg = refs.onFetchEpg,
            onSelect = { channel ->
                refs.showChannelDrawer = false
                if (channel.id != refs.request.itemId ||
                    refs.request.isCatchup
                ) {
                    refs.markPendingCastNav()
                    refs.onSelectChannel(channel)
                }
            },
            onToggleFavorite = refs.onToggleFavoriteChannel,
            onCatchup = { channel ->
                refs.showChannelDrawer = false
                refs.catchupChannel = channel
            },
            onDismiss = { refs.showChannelDrawer = false },
        )
    }

    // Catch-up browser (Batch B).
    refs.catchupChannel?.let { channel ->
        CatchupSheet(
            channel = channel,
            programs = refs.catchupPrograms,
            isCurrentCatchup = refs.request.isCatchup &&
                refs.request.itemId == channel.id,
            onPlayProgram = { program ->
                refs.markPendingCastNav()
                if (refs.onCatchupProgram(channel, program)) {
                    refs.catchupChannel = null
                } else {
                    refs.gestureHint =
                        "That programme isn't available in catch-up"
                }
            },
            onStartOver = {
                if (refs.onStartOver(
                        channel, refs.catchupPrograms.orEmpty(),
                    )
                ) {
                    refs.catchupChannel = null
                } else {
                    refs.gestureHint =
                        "Start Over isn't available on this channel"
                }
            },
            onGoLive = {
                if (refs.onGoLive()) {
                    refs.catchupChannel = null
                } else {
                    refs.gestureHint =
                        "Couldn't go live — channel not in the catalog"
                }
            },
            onDismiss = { refs.catchupChannel = null },
        )
    }
}
