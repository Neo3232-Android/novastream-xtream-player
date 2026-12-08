package com.neo.novastream.ui

import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.StreamItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Dedicated full-screen catalog loading: Live TV → Movies → Series. */
@Composable
fun CatalogLoadingScreen(vm: AppViewModel, state: UiState) {
    val pulse = rememberInfiniteTransition(label = "logoPulse")
    val scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "logoScale",
    )
    val steps = listOf(
        Triple("live", "Live TV", state.loadedLiveCount),
        Triple("vod", "Movies", state.loadedVodCount),
        Triple("series", "Series", state.loadedSeriesCount),
    )
    val doneCount = steps.count { it.third >= 0 }
    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop(modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
                NovaLogo(size = 96.dp)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "Loading your catalog",
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                state.activeProfile?.name ?: "",
                color = Color.White.copy(alpha = 0.75f),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(32.dp))
            steps.forEach { (key, label, count) ->
                val done = count >= 0
                val active = state.loadStep == key ||
                    (key == "live" && state.loadStep == "account")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when {
                        done -> Icon(
                            Icons.Filled.CheckCircle, null,
                            tint = Color(0xFF34D399), modifier = Modifier.size(28.dp),
                        )
                        active -> CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            color = NovaColors.Magenta,
                            strokeWidth = 3.dp,
                        )
                        else -> Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.15f))
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    Text(
                        label,
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        when {
                            done -> String.format(Locale.US, "%,d", count) +
                                if (key == "live") " channels" else ""
                            active -> "Loading…"
                            else -> "Waiting"
                        },
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            LinearProgressIndicator(
                progress = { doneCount / 3f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50)),
                color = NovaColors.Magenta,
                trackColor = Color.White.copy(alpha = 0.15f),
            )
            Spacer(Modifier.height(28.dp))
            GlassButton(text = "Cancel", onClick = { vm.cancelRefresh() })
            Text(
                "Cancelling keeps your current catalog.",
                color = Color.White.copy(alpha = 0.65f),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

@Composable
private fun OverlayHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** My List (watchlist) — separate from favorites. */

/**
 * Actor/director page: photo header + their titles on this server, from
 * the persisted cast index plus catalog items whose known metadata names
 * them. No mass per-title server requests.
 */
@Composable
fun ActorScreen(
    vm: AppViewModel,
    state: UiState,
    person: CastMember,
    onBack: () -> Unit,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
) {
    var query by remember(person.name) { mutableStateOf("") }
    var visibleCount by remember(person.name) { mutableIntStateOf(90) }
    val catalog = state.catalog
    val hideAdult = adultHidden(state)
    val titles by produceState<List<StreamItem>?>(
        initialValue = null, person.name, catalog, state.castIndex, hideAdult,
    ) {
        value = withContext(Dispatchers.Default) {
            val pool = if (catalog == null) emptyList()
            else catalog.vod + catalog.series
            CatalogQuery.actorTitles(
                index = state.castIndex,
                profileId = state.activeProfileId,
                personName = person.name,
                catalogItems = pool,
                hideAdult = hideAdult,
            )
        }
    }
    val knownPhoto = person.photoUrl.ifBlank {
        state.castIndex.firstOrNull {
            it.personKey == CatalogQuery.personKey(person.name) && it.photoUrl.isNotBlank()
        }?.photoUrl.orEmpty()
    }
    val allTitles = titles.orEmpty()
    val filtered = if (query.isBlank()) allTitles
    else allTitles.filter { it.name.contains(query.trim(), ignoreCase = true) }

    Column(modifier = Modifier.fillMaxSize()) {
        OverlayHeader(person.name, onBack)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PersonAvatar(name = person.name, photoUrl = knownPhoto, size = 116.dp)
            Spacer(Modifier.height(12.dp))
            Text(
                person.name,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (person.character.isNotBlank()) {
                Text(
                    "as ${person.character}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    titles == null -> "Finding titles on your server…"
                    allTitles.size == 1 -> "1 title on your server"
                    else -> "${allTitles.size} titles on your server"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (titles != null && allTitles.size <= 1) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "More titles will appear here as you open titles featuring " +
                        "${person.name} on your server.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        if (allTitles.size > 1) {
            NovaSearchField(
                value = query,
                onValueChange = { query = it; visibleCount = 90 },
                placeholder = "Search ${person.name}'s titles",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(12.dp))
        }
        when {
            titles == null -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(color = NovaColors.Magenta) }
            filtered.isEmpty() -> EmptyState(
                if (query.isBlank()) "No titles found for ${person.name} yet."
                else "No titles match \"$query\".",
                Icons.Filled.Movie,
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(state.settings.gridColumns.coerceIn(2, 5)),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(
                    filtered.take(visibleCount),
                    key = { "actor_${it.type}_${it.id}" },
                ) { item ->
                    ItemGridCard(
                        item = item,
                        isFavorite = "${item.type}_${item.id}" in state.favoriteKeys,
                        onClick = { onOpenItem(item, filtered) },
                        onToggleFavorite = { vm.toggleFavorite(item) },
                        watched = "${item.type}_${item.id}" in state.watchedKeys,
                    )
                }
                if (filtered.size > visibleCount) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        GlassButton(
                            text = "Show more (${filtered.size - visibleCount} left)",
                            onClick = { visibleCount += 90 },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MyListScreen(
    vm: AppViewModel,
    state: UiState,
    onBack: () -> Unit,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
) {
    val items = state.watchlist.filter { it.profileId == state.activeProfileId }
    Column(modifier = Modifier.fillMaxSize()) {
        OverlayHeader("My List", onBack)
        if (items.isEmpty()) {
            EmptyState("Your list is empty. Tap the bookmark on any title to add it.")
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(state.settings.gridColumns.coerceIn(2, 6)),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(items, key = { "${it.type}_${it.itemId}" }) { entry ->
                val streamItem = state.itemIndex["${entry.type}_${entry.itemId}"]
                    ?: StreamItem(
                        id = entry.itemId, name = entry.name, icon = entry.icon,
                        type = entry.type, ext = entry.ext, directUrl = entry.directUrl,
                    )
                ItemGridCard(
                    item = streamItem,
                    isFavorite = "${entry.type}_${entry.itemId}" in state.favoriteKeys,
                    onClick = { onOpenItem(streamItem, emptyList()) },
                    onToggleFavorite = { vm.toggleFavorite(streamItem) },
                    watched = "${entry.type}_${entry.itemId}" in state.watchedKeys,
                )
            }
        }
    }
}

/** TV guide: EPG timeline for favorite live channels. */
@Composable
fun TvGuideScreen(
    vm: AppViewModel,
    state: UiState,
    onBack: () -> Unit,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
) {
    val context = LocalContext.current
    val channels = remember(state.favorites, state.activeProfileId, state.itemIndex) {
        state.favorites
            .filter { it.profileId == state.activeProfileId && it.type == ContentType.LIVE }
            .mapNotNull { state.itemIndex["${it.type}_${it.itemId}"] }
            .take(30)
    }
    val guide by produceState<Map<String, List<EpgProgram>>>(
        initialValue = emptyMap(), channels,
    ) {
        val result = mutableMapOf<String, List<EpgProgram>>()
        for (channel in channels) {
            result[channel.id] = vm.fetchShortEpg(channel.id)
            value = result.toMap()
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        OverlayHeader("TV Guide", onBack)
        if (channels.isEmpty()) {
            EmptyState("Favorite some live channels and their programme guide will appear here.")
            return@Column
        }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(channels, key = { it.id }) { channel ->
                val programs = guide[channel.id]
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    onClick = { onOpenItem(channel, channels) },
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PosterImage(
                                url = channel.icon, type = ContentType.LIVE,
                                title = channel.name, fitLogo = true,
                                modifier = Modifier
                                    .size(width = 72.dp, height = 44.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                channel.name,
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        when {
                            programs == null -> Text(
                                "Loading guide…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            programs.isEmpty() -> Text(
                                "No guide data for this channel.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            else -> programs.take(3).forEach { program ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 3.dp),
                                ) {
                                    Text(
                                        "${formatEpochTime(program.start)}–${formatEpochTime(program.end)}",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        program.title,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (program.start > System.currentTimeMillis() / 1000) {
                                        IconButton(
                                            onClick = {
                                                val ok = vm.addReminder(channel, program)
                                                Toast.makeText(
                                                    context,
                                                    if (ok) "Reminder set for ${program.title}"
                                                    else "Too late for a reminder",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Icon(
                                                Icons.Filled.Notifications,
                                                contentDescription = "Remind me",
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** App lock gate: PIN, plus biometric when the device offers it. */
@Composable
fun AppLockScreen(vm: AppViewModel, onUnlocked: () -> Unit) {
    val context = LocalContext.current
    var showPin by remember { mutableStateOf(false) }
    val biometricAvailable = remember {
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }
    fun promptBiometric() {
        val activity = context as? FragmentActivity ?: return
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult,
                ) {
                    onUnlocked()
                }
            },
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock NovaStream")
                .setNegativeButtonText("Use PIN")
                .build()
        )
    }
    LaunchedEffect(Unit) {
        if (biometricAvailable) promptBiometric()
    }
    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop(modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            NovaLogo(size = 88.dp)
            Spacer(Modifier.height(20.dp))
            Icon(
                Icons.Filled.Lock, null,
                tint = Color.White, modifier = Modifier.size(30.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "NovaStream is locked",
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(28.dp))
            GradientButton(text = "Enter PIN", onClick = { showPin = true })
            if (biometricAvailable) {
                Spacer(Modifier.height(14.dp))
                GlassButton(
                    text = "Use fingerprint / face",
                    icon = Icons.Filled.Fingerprint,
                    onClick = { promptBiometric() },
                )
            }
        }
    }
    if (showPin) {
        PinDialog(
            title = "Enter app PIN",
            onDismiss = { showPin = false },
            onSubmit = { pin ->
                val ok = vm.tryAppLock(pin)
                if (ok) {
                    showPin = false
                    onUnlocked()
                }
                ok
            },
        )
    }
}

/** Create / rename / delete favorite groups; optionally assign [item]. */
@Composable
fun FavGroupsDialog(
    vm: AppViewModel,
    state: UiState,
    item: StreamItem?,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    var renamingId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    val groups = state.favGroups.filter { it.profileId == state.activeProfileId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (item != null) "Add to group" else "Favorite groups") },
        text = {
            Column {
                if (groups.isEmpty()) {
                    Text("No groups yet. Create one below.")
                }
                groups.forEach { group ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (renamingId == group.id) {
                            OutlinedTextField(
                                value = renameText,
                                onValueChange = { renameText = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                vm.renameFavGroup(group.id, renameText)
                                renamingId = null
                            }) { Text("Save") }
                        } else {
                            val inGroup = item != null &&
                                "${item.type}_${item.id}" in group.itemKeys
                            Text(
                                group.name + " (${group.itemKeys.size})" +
                                    if (inGroup) "  ✓" else "",
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(enabled = item != null) {
                                        if (item != null) vm.toggleItemInGroup(group.id, item)
                                    }
                                    .padding(vertical = 8.dp),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            IconButton(onClick = {
                                renamingId = group.id
                                renameText = group.name
                            }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Rename group")
                            }
                            IconButton(onClick = { vm.deleteFavGroup(group.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete group")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("New group name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            vm.createFavGroup(newName)
                            newName = ""
                        },
                        enabled = newName.isNotBlank(),
                    ) { Text("Create") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

fun sectionIcon(type: ContentType): ImageVector = when (type) {
    ContentType.LIVE -> Icons.Filled.LiveTv
    ContentType.VOD -> Icons.Filled.Movie
    ContentType.SERIES -> Icons.Filled.Tv
}

/** Kids mode: only favorites, exit behind the parental PIN. */
@Composable
fun KidsScreen(
    vm: AppViewModel,
    state: UiState,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onPlay: (com.neo.novastream.data.PlayRequest) -> Unit,
    onExitKids: () -> Unit,
) {
    var showPin by remember { mutableStateOf(false) }
    val favorites = state.favorites.filter { it.profileId == state.activeProfileId }
    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop(modifier = Modifier.fillMaxSize())
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NovaLogo(size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    "Kids",
                    color = Color.White,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f),
                )
                GlassButton(text = "Exit kids mode", onClick = { showPin = true })
            }
            if (favorites.isEmpty()) {
                EmptyState("No favorites yet. A grown-up can add favorites, then they will show here.")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(favorites, key = { "${it.type}_${it.itemId}" }) { fav ->
                        val streamItem = state.itemIndex["${fav.type}_${fav.itemId}"]
                            ?: StreamItem(
                                id = fav.itemId, name = fav.name, icon = fav.icon,
                                type = fav.type, ext = fav.ext, directUrl = fav.directUrl,
                            )
                        ItemGridCard(
                            item = streamItem,
                            isFavorite = true,
                            onClick = {
                                if (streamItem.type == ContentType.SERIES) {
                                    onOpenItem(streamItem, emptyList())
                                } else {
                                    onPlay(vm.playRequestFor(streamItem, emptyList()))
                                }
                            },
                            onToggleFavorite = { },
                        )
                    }
                }
            }
        }
    }
    if (showPin) {
        PinDialog(
            title = "Enter parental PIN to exit kids mode",
            onDismiss = { showPin = false },
            onSubmit = { pin ->
                val ok = vm.tryUnlockAdult(pin)
                if (ok) {
                    showPin = false
                    onExitKids()
                }
                ok
            },
        )
    }
}
