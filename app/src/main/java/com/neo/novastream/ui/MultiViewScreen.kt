package com.neo.novastream.ui

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ConnectionBudget
import com.neo.novastream.data.MultiViewLayout
import com.neo.novastream.data.MultiViewPolicy
import com.neo.novastream.data.MultiViewState
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.Store
import com.neo.novastream.data.StreamItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Multi-view (split-screen live) wiring (audit P2 integration).
 *
 * State is the pure [MultiViewState] machine, persisted per
 * profile in Store; this screen owns one ExoPlayer per occupied
 * slot and applies [MultiViewState.gainFor] so exactly one slot
 * is audible. Layout options are capped by [MultiViewPolicy]
 * (device RAM + provider connection limit) — a 1-connection
 * account never gets a second decoder silently stealing the
 * connection. No quality/version is picked here: each slot
 * plays the exact URL [AppViewModel.playRequestFor] builds
 * (user's stream format), Stalker slots resolve create_link.
 *
 * Exact existing design: GlassCard/NovaChip/GlassButton,
 * PosterImage channel rows, NovaDialog picker. Animation v2
 * untouched (no entrance/bounce added to video surfaces).
 * Preview owed: Mohammed has not seen this screen yet.
 */

/** Put [channelId] into exactly [index], using only the state
 *  machine's transitions (open fills/replaces, swap moves). */
internal fun multiViewAssignSlot(
    state: MultiViewState,
    index: Int,
    channelId: String,
    audioFollowsFocus: Boolean = true,
): MultiViewState {
    val normalized = state.normalized()
    if (index !in normalized.slotChannelIds.indices) {
        return normalized.open(channelId, audioFollowsFocus)
    }
    val existing = normalized.indexOf(channelId)
    if (existing == index) {
        return normalized.focus(index, audioFollowsFocus)
    }
    if (existing >= 0) {
        return normalized.swap(existing, index)
            .focus(index, audioFollowsFocus)
    }
    // Free the target slot first so open() lands in it instead
    // of replacing the focused slot elsewhere.
    val cleared = if (normalized.slotChannelIds[index] != null) {
        normalized.close(index)
    } else {
        normalized
    }
    val opened = cleared.open(channelId, audioFollowsFocus)
    val landed = opened.indexOf(channelId)
    return if (landed >= 0 && landed != index) {
        opened.swap(landed, index).focus(index, audioFollowsFocus)
    } else {
        opened
    }
}

/** Layouts this device/account may actually run. */
internal fun multiViewLayoutOptions(
    maxSlots: Int,
): List<MultiViewLayout> =
    MultiViewLayout.entries.filter { it.slots <= maxSlots }
        .ifEmpty { listOf(MultiViewLayout.SINGLE) }

@UnstableApi
@Composable
fun MultiViewScreen(
    vm: AppViewModel,
    state: UiState,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { Store(context.applicationContext) }
    val profileId = state.activeProfileId
    val channels = remember(
        state.catalog?.fetchedAt, profileId,
        state.settings.parentalEnabled, state.adultUnlocked,
        state.hiddenCategories,
    ) { vm.visibleLiveChannels() }
    val channelById = remember(channels) {
        channels.associateBy { it.id }
    }
    val maxSlots = remember(
        state.catalog?.account?.maxConnections,
        state.homeAccount?.maxConnections,
    ) {
        val activityManager = context.getSystemService(
            Context.ACTIVITY_SERVICE,
        ) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memory)
        val uiMode = context.getSystemService(
            Context.UI_MODE_SERVICE,
        ) as UiModeManager
        ConnectionBudget.setProviderLimit(
            state.catalog?.account?.maxConnections
                ?: state.homeAccount?.maxConnections,
        )
        // One connection budget: slots also capped by what
        // playback/downloads/recording leave free right now.
        minOf(
            MultiViewPolicy.maxSlots(
                totalRamMb = memory.totalMem / (1024 * 1024),
                providerMaxConnections =
                    state.catalog?.account?.maxConnections
                        ?: state.homeAccount?.maxConnections ?: 0,
                isTv = uiMode.currentModeType ==
                    Configuration.UI_MODE_TYPE_TELEVISION,
            ),
            ConnectionBudget.remainingNow(
                ConnectionBudget.Use.MULTIVIEW,
            ).coerceAtLeast(1),
        )
    }

    var multiState by remember(profileId) {
        mutableStateOf<MultiViewState?>(null)
    }
    var audioFollowsFocus by remember(profileId) {
        mutableStateOf(true)
    }
    // Ordered saves (audit2 #40): rapid slot edits used
    // to race independent DataStore writes, so an older
    // state could land last and resurrect on next open.
    val saveMutex = remember {
        kotlinx.coroutines.sync.Mutex()
    }
    fun update(next: MultiViewState) {
        val normalized = next.normalized()
        multiState = normalized
        scope.launch {
            saveMutex.lock()
            try {
                store.saveMultiViewState(profileId, normalized)
            } finally {
                saveMutex.unlock()
            }
        }
    }

    // Load ONCE per profile (audit2 #40): keying this on
    // maxSlots reloaded the saved state whenever the
    // account limit resolved, overwriting edits made in
    // the meantime.
    LaunchedEffect(profileId) {
        val saved = store.multiViewStates.first()[profileId]
        audioFollowsFocus =
            store.multiViewAudioFollow.first()[profileId] ?: true
        multiState = (saved ?: MultiViewState.empty())
            .let { loaded ->
                if (loaded.layout.slots > maxSlots) {
                    loaded.withLayout(
                        MultiViewLayout.forMaxSlots(maxSlots),
                    )
                } else {
                    loaded.normalized()
                }
            }
    }
    // If the limit later shrinks below the open layout,
    // cap the layout in place — slots/focus preserved,
    // no reload, and NOT saved: a temporary budget dip
    // must not permanently shrink the saved layout.
    LaunchedEffect(maxSlots, multiState?.layout) {
        val currentState = multiState ?: return@LaunchedEffect
        if (currentState.layout.slots > maxSlots) {
            multiState = currentState.withLayout(
                MultiViewLayout.forMaxSlots(maxSlots),
            ).normalized()
        }
    }
    val current = multiState
    // Register occupied slots in the connection budget so
    // downloads/recording yield while multi-view is open.
    androidx.compose.runtime.DisposableEffect(
        current?.occupiedCount,
    ) {
        ConnectionBudget.setCount(
            ConnectionBudget.Use.MULTIVIEW,
            current?.occupiedCount ?: 0,
        )
        onDispose {
            ConnectionBudget.setCount(
                ConnectionBudget.Use.MULTIVIEW, 0,
            )
        }
    }
    var pickerSlot by remember { mutableStateOf<Int?>(null) }
    val favoriteIds = remember(state.favorites, profileId) {
        vm.favoriteLiveIds()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 8.dp, end = 20.dp,
                    top = 16.dp, bottom = 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = L10n.t("Back"),
                )
            }
            Text(
                L10n.t("Multi-view"),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Filled.GridView,
                contentDescription = null,
                tint = NovaColors.Magenta,
                modifier = Modifier.size(24.dp),
            )
        }
        if (current == null) {
            LoadingState(L10n.t("Loading…"))
            return@Column
        }
        if (channels.isEmpty()) {
            EmptyState(
                L10n.t(
                    "No live channels are available for " +
                        "multi-view on this profile.",
                ),
                icon = Icons.Filled.LiveTv,
            )
            return@Column
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(
                multiViewLayoutOptions(maxSlots),
                key = { it.name },
            ) { layout ->
                NovaChip(
                    label = when (layout) {
                        MultiViewLayout.SINGLE -> "1 channel"
                        MultiViewLayout.SPLIT_2 -> "2 channels"
                        MultiViewLayout.GRID_4 -> "4 channels"
                    },
                    selected = current.layout == layout,
                    onClick = { update(current.withLayout(layout)) },
                )
            }
            item {
                NovaChip(
                    label = "Audio follows focus",
                    selected = audioFollowsFocus,
                    onClick = {
                        audioFollowsFocus = !audioFollowsFocus
                        val follow = audioFollowsFocus
                        scope.launch {
                            saveMutex.lock()
                            try {
                                store.saveMultiViewAudioFollow(
                                    profileId, follow,
                                )
                            } finally {
                                saveMutex.unlock()
                            }
                        }
                    },
                )
            }
        }
        if (maxSlots < 2) {
            Text(
                L10n.t(
                    "Your account/device allows one live " +
                        "connection, so multi-view stays on " +
                        "one channel.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = 20.dp, vertical = 8.dp,
                ),
            )
        }
        Spacer(Modifier.height(12.dp))
        val slots = current.slotChannelIds
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val rows = when (current.layout) {
                MultiViewLayout.SINGLE -> listOf(listOf(0))
                MultiViewLayout.SPLIT_2 -> listOf(listOf(0), listOf(1))
                MultiViewLayout.GRID_4 ->
                    listOf(listOf(0, 1), listOf(2, 3))
            }
            rows.forEach { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { index ->
                        val channelId = slots.getOrNull(index)
                        val channel = channelId?.let {
                            channelById[it]
                        }
                        MultiViewSlot(
                            vm = vm,
                            state = state,
                            channel = channel,
                            focused = current.focusedIndex == index,
                            audible = current.audioIndex == index,
                            gain = current.gainFor(index),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                            onTap = {
                                if (channel == null) {
                                    pickerSlot = index
                                } else {
                                    update(
                                        current.focus(
                                            index,
                                            audioFollowsFocus,
                                        ),
                                    )
                                }
                            },
                            onPick = { pickerSlot = index },
                            onClose = {
                                update(current.close(index))
                            },
                            onAudio = {
                                update(current.setAudio(index))
                            },
                            onSwapWithFocused = {
                                val focused = current.focusedIndex
                                if (focused >= 0 && focused != index) {
                                    update(
                                        current.swap(focused, index),
                                    )
                                }
                            },
                            canSwap = current.focusedIndex >= 0 &&
                                current.focusedIndex != index &&
                                channel != null,
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    pickerSlot?.let { slot ->
        MultiViewPicker(
            channels = channels,
            favoriteIds = favoriteIds,
            onDismiss = { pickerSlot = null },
            onPick = { channel ->
                multiState?.let { currentState ->
                    update(
                        multiViewAssignSlot(
                            currentState, slot, channel.id,
                            audioFollowsFocus,
                        ),
                    )
                }
                pickerSlot = null
            },
        )
    }
}

@UnstableApi
@Composable
private fun MultiViewSlot(
    vm: AppViewModel,
    state: UiState,
    channel: StreamItem?,
    focused: Boolean,
    audible: Boolean,
    gain: Float,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
    onPick: () -> Unit,
    onClose: () -> Unit,
    onAudio: () -> Unit,
    onSwapWithFocused: () -> Unit,
    canSwap: Boolean,
) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color.Black)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) {
                    NovaColors.Magenta
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = shape,
            )
            .clickable { onTap() },
    ) {
        if (channel == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                IconTile(Icons.Filled.Add, size = 44.dp)
                Spacer(Modifier.height(10.dp))
                Text(
                    L10n.t("Add channel"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            return@Box
        }
        MultiViewPlayer(
            vm = vm, state = state, channel = channel, gain = gain,
            modifier = Modifier.fillMaxSize(),
        )
        // Slot bar: same glass pill language as the player
        // overlays, centred text, nothing overlapping the video
        // controls (there are none here by design).
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(10.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PosterImage(
                url = channel.icon, type = ContentType.LIVE,
                title = channel.name, fitLogo = true,
                modifier = Modifier
                    .size(width = 44.dp, height = 28.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                channel.name,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onAudio,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    if (audible) {
                        Icons.Filled.VolumeUp
                    } else {
                        Icons.Filled.VolumeOff
                    },
                    contentDescription = L10n.t(
                        if (audible) "Sound on" else "Sound off",
                    ),
                    tint = if (audible) {
                        NovaColors.Cyan
                    } else {
                        Color.White
                    },
                    modifier = Modifier.size(20.dp),
                )
            }
            if (canSwap) {
                IconButton(
                    onClick = onSwapWithFocused,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Filled.SwapHoriz,
                        contentDescription =
                            L10n.t("Swap with focused"),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            IconButton(
                onClick = onPick,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Filled.LiveTv,
                    contentDescription = L10n.t("Change channel"),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = L10n.t("Close channel"),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@UnstableApi
@Composable
private fun MultiViewPlayer(
    vm: AppViewModel,
    state: UiState,
    channel: StreamItem,
    gain: Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val profile = state.activeProfile
    val resolved by produceState<Pair<String, Map<String, String>>?>(
        initialValue = null, channel.id, profile?.id,
    ) {
        value = if (profile?.type == ProfileType.STALKER) {
            runCatching {
                StalkerIntegration.resolveUrl(profile, channel) to
                    StalkerIntegration.clientFor(profile)
                        .playHeaders()
            }.getOrDefault("" to emptyMap())
        } else {
            val request = vm.playRequestFor(channel)
            request.url to request.httpHeaders
        }
    }
    val url = resolved?.first.orEmpty()
    if (url.isBlank()) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (resolved == null) {
                    L10n.t("Loading…")
                } else {
                    L10n.t("This channel could not be loaded.")
                },
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }
    val headers = resolved?.second.orEmpty()
    val player = remember(url, headers) {
        val dataSource = DefaultHttpDataSource.Factory()
            .setUserAgent(
                headers.entries.firstOrNull {
                    it.key.equals("User-Agent", ignoreCase = true)
                }?.value
                    ?: state.settings.effectiveUserAgent(),
            )
            .setDefaultRequestProperties(
                headers.filterKeys {
                    !it.equals("User-Agent", ignoreCase = true)
                },
            )
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context)
                    .setDataSourceFactory(dataSource),
            )
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(url))
                playWhenReady = true
                prepare()
            }
    }
    SideEffect { player.volume = gain }
    // Background (audit2 #40): four slot players kept
    // streaming (and burning connections) while the app
    // was backgrounded. ON_STOP pauses every slot;
    // ON_START resumes — slots are always meant to play
    // while this screen is open. PiP fires neither.
    val lifecycleOwner =
        androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(player, lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver {
                _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP ->
                    player.playWhenReady = false
                androidx.lifecycle.Lifecycle.Event.ON_START ->
                    player.playWhenReady = true
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
            }
        },
        update = { view -> view.player = player },
        modifier = modifier,
    )
}

@Composable
private fun MultiViewPicker(
    channels: List<StreamItem>,
    favoriteIds: Set<String>,
    onDismiss: () -> Unit,
    onPick: (StreamItem) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val ordered = remember(channels, favoriteIds, query) {
        val needle = query.trim().lowercase()
        channels
            .filter {
                needle.isEmpty() ||
                    com.neo.novastream.data.CatalogQuery.nameSortKey(it.name).contains(needle)
            }
            .sortedWith(
                compareByDescending<StreamItem> {
                    it.id in favoriteIds
                }.thenBy { com.neo.novastream.data.CatalogQuery.nameSortKey(it.name) },
            )
            .take(200)
    }
    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.LiveTv,
        title = "Choose channel",
        subtitle = L10n.t("Multi-view"),
        buttons = {
            GlassButton(
                text = "Cancel", onClick = onDismiss,
                modifier = Modifier.weight(1f), compact = true,
            )
        },
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(L10n.t("Search channels")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = novaFieldColors(),
        )
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                ordered, key = { it.id },
                contentType = { "mvChannel" },
            ) { channel ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onPick(channel) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PosterImage(
                        url = channel.icon, type = ContentType.LIVE,
                        title = channel.name, fitLogo = true,
                        modifier = Modifier
                            .size(width = 56.dp, height = 36.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        channel.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
