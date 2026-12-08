package com.neo.novastream.ui

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.BufferProfile
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.Episode
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.SeriesDetail
import com.neo.novastream.data.StartSection
import com.neo.novastream.data.StreamFormat
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- Detail

@Composable
fun ItemDetailScreen(
    vm: AppViewModel,
    state: UiState,
    item: StreamItem,
    siblings: List<StreamItem>,
    onBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
) {
    val context = LocalContext.current
    var detail by remember(item.id) { mutableStateOf(item) }
    var seriesDetail by remember(item.id) { mutableStateOf<SeriesDetail?>(null) }
    var seriesError by remember(item.id) { mutableStateOf<String?>(null) }
    var loadingDetail by remember(item.id) { mutableStateOf(item.type != ContentType.LIVE) }
    var selectedSeason by remember(item.id) { mutableStateOf<Int?>(null) }
    var shortEpg by remember(item.id) { mutableStateOf<List<EpgProgram>>(emptyList()) }
    var fullEpg by remember(item.id) { mutableStateOf<List<EpgProgram>?>(null) }
    var loadingGuide by remember(item.id) { mutableStateOf(false) }
    val isFavorite = vm.isFavorite(detail)

    LaunchedEffect(item.id) {
        when (item.type) {
            ContentType.VOD -> {
                detail = vm.fetchVodDetail(item)
                loadingDetail = false
            }
            ContentType.SERIES -> {
                vm.fetchSeriesDetail(item)
                    .onSuccess {
                        seriesDetail = it
                        detail = it.item
                        selectedSeason = it.seasons.firstOrNull()
                    }
                    .onFailure { seriesError = it.message ?: "Could not load series" }
                loadingDetail = false
            }
            ContentType.LIVE -> {
                shortEpg = vm.fetchShortEpg(item.id)
            }
        }
    }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Box {
                PosterImage(
                    url = detail.icon,
                    type = detail.type,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.55f),
                                    NovaColors.Ink,
                                )
                            )
                        )
                )
                GlassIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(16.dp),
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                ) {
                    Text(
                        detail.name,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (detail.rating > 0) {
                            Icon(
                                Icons.Filled.Star, null,
                                tint = Color(0xFFFFC107), modifier = Modifier.size(16.dp),
                            )
                            Text(
                                " %.1f  ".format(java.util.Locale.US, CatalogQuery.normalizeRating(detail.rating)),
                                color = Color.White,
                            )
                        }
                        val meta = listOf(
                            detail.releaseDate.take(4),
                            detail.genre,
                            formatDuration(detail.durationSecs),
                        ).filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, color = Color.White.copy(alpha = 0.85f), maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (detail.type != ContentType.SERIES) {
                    GradientButton(
                        text = if (detail.type == ContentType.LIVE) "Watch live" else "Play",
                        onClick = { onPlay(vm.playRequestFor(detail, siblings)) },
                        icon = Icons.Filled.PlayArrow,
                        modifier = Modifier.weight(1f),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.07f))
                        .clickable { vm.toggleFavorite(detail) },
                    contentAlignment = Alignment.Center,
                ) {
                    FavoriteHeart(isFavorite, modifier = Modifier.size(24.dp))
                }
                if (detail.type == ContentType.VOD) {
                    GlassIconButton(
                        icon = Icons.Filled.Download,
                        contentDescription = "Download",
                        onClick = {
                            val ok = vm.download(vm.playRequestFor(detail))
                            Toast.makeText(
                                context,
                                if (ok) "Download started" else "This stream can't be downloaded",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                        tint = MaterialTheme.colorScheme.onSurface,
                        size = 50.dp,
                        iconSize = 24.dp,
                    )
                }
                if (detail.trailer.isNotBlank()) {
                    GlassButton(
                        text = "Trailer",
                        onClick = {
                            val trailerId = detail.trailer.substringAfterLast("v=")
                                .substringAfterLast("/")
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://www.youtube.com/watch?v=$trailerId")
                            )
                            runCatching { context.startActivity(intent) }
                        },
                    )
                }
            }
        }

        if (loadingDetail) {
            item {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Loading details…")
                }
            }
        }

        if (detail.plot.isNotBlank()) {
            item {
                Text(
                    detail.plot,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }
        if (detail.cast.isNotBlank()) {
            item {
                Text(
                    "Cast: ${detail.cast}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
        if (detail.director.isNotBlank()) {
            item {
                Text(
                    "Director: ${detail.director}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }

        // Live EPG
        if (detail.type == ContentType.LIVE) {
            if (shortEpg.isNotEmpty()) {
                item { SectionHeader("Now & next") }
                items(shortEpg.take(4)) { program ->
                    EpgRow(
                        program = program,
                        canCatchup = detail.tvArchive &&
                            program.end < System.currentTimeMillis() / 1000,
                        onCatchup = {
                            vm.catchupRequest(detail, program)?.let(onPlay)
                        },
                    )
                }
            } else {
                item {
                    Text(
                        "No programme guide available for this channel.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            item {
                val scope = rememberCoroutineScope()
                OutlinedButton(
                    onClick = {
                        if (fullEpg == null) {
                            loadingGuide = true
                            scope.launch {
                                fullEpg = vm.fetchFullEpg(detail.id)
                                loadingGuide = false
                            }
                        } else {
                            fullEpg = null
                        }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(if (fullEpg == null) "Full programme guide" else "Hide guide")
                }
                if (loadingGuide) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    )
                }
            }
            fullEpg?.let { guide ->
                if (guide.isEmpty()) {
                    item {
                        Text(
                            "The full guide is empty for this channel.",
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    items(guide) { program ->
                        EpgRow(
                            program = program,
                            canCatchup = detail.tvArchive &&
                                program.end < System.currentTimeMillis() / 1000,
                            onCatchup = {
                                vm.catchupRequest(detail, program)?.let(onPlay)
                            },
                        )
                    }
                }
            }
        }

        // Series seasons & episodes
        if (detail.type == ContentType.SERIES) {
            seriesError?.let { error ->
                item {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            seriesDetail?.let { sd ->
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sd.seasons.forEach { season ->
                            NovaChip(label = "Season $season", selected = selectedSeason == season, onClick = { selectedSeason = season })
                        }
                    }
                }
                val episodes = sd.episodes.filter { it.season == selectedSeason }
                if (episodes.isEmpty() && !loadingDetail) {
                    item {
                        Text(
                            "No episodes found for this season.",
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(episodes, key = { it.id }) { episode ->
                    EpisodeRow(
                        episode = episode,
                        onPlay = {
                            onPlay(vm.playRequestForEpisode(detail, episode, sd.episodes))
                        },
                        onDownload = {
                            val ok = vm.download(
                                vm.playRequestForEpisode(detail, episode, sd.episodes)
                            )
                            Toast.makeText(
                                context,
                                if (ok) "Download started" else "This stream can't be downloaded",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
            }
        }

        item { Spacer(Modifier.height(32.dp)) }
    }
}

@Composable
private fun EpgRow(program: EpgProgram, canCatchup: Boolean, onCatchup: () -> Unit) {
    val now = System.currentTimeMillis() / 1000
    val isNow = program.start <= now && now < program.end
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        cornerRadius = 18.dp,
        onClick = if (canCatchup) onCatchup else null,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${formatEpochTime(program.start)} – ${formatEpochTime(program.end)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isNow) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "ON NOW",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (canCatchup) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Tap to watch catch-up",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(program.title, style = MaterialTheme.typography.bodyLarge)
            if (program.description.isNotBlank()) {
                Text(
                    program.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isNow && program.end > program.start) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = {
                        ((now - program.start).toFloat() /
                            (program.end - program.start).toFloat()).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun EpisodeRow(episode: Episode, onPlay: () -> Unit, onDownload: () -> Unit) {
    GlassCard(
        onClick = onPlay,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PosterImage(
                url = episode.icon,
                type = ContentType.SERIES,
                modifier = Modifier
                    .size(width = 96.dp, height = 56.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${episode.episodeNum}. ${episode.title}",
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOf(
                    formatDuration(episode.durationSecs),
                    episode.releaseDate.take(10),
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (episode.plot.isNotBlank()) {
                    Text(
                        episode.plot,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onDownload) {
                Icon(Icons.Filled.Download, contentDescription = "Download episode")
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(NovaColors.accentGradientDiagonal),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = "Play episode",
                    tint = Color.White,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Profiles

@Composable
fun ProfilesScreen(
    vm: AppViewModel,
    state: UiState,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    var editing by remember { mutableStateOf<Profile?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Profile?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop(modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canGoBack) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
            NovaLogo(size = 52.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "NovaStream",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    "Player only — add your own Xtream Codes account or M3U playlist. " +
                        "No content or servers are included.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(state.profiles, key = { it.id }) { profile ->
                val isActive = profile.id == state.activeProfileId
                GlassCard(
                    onClick = {
                        vm.switchProfile(profile.id)
                        onDone()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    profile.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                if (isActive) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = "Active",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Text(
                                if (profile.type == ProfileType.XTREAM) {
                                    "${profile.server} · ${profile.username}"
                                } else {
                                    "M3U playlist"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = {
                            editing = profile
                            showEditor = true
                        }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit profile")
                        }
                        IconButton(onClick = { confirmDelete = profile }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete profile")
                        }
                    }
                }
            }
            item {
                GradientButton(
                    text = "Add profile",
                    onClick = {
                        editing = null
                        showEditor = true
                    },
                    icon = Icons.Filled.Add,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        }
    }

    if (showEditor) {
        ProfileEditorDialog(
            vm = vm,
            existing = editing,
            onDismiss = { showEditor = false },
            onSaved = {
                showEditor = false
                onDone()
            },
        )
    }

    confirmDelete?.let { profile ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete profile?") },
            text = { Text("\"${profile.name}\" and its saved login will be removed.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteProfile(profile.id)
                    confirmDelete = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ProfileEditorDialog(
    vm: AppViewModel,
    existing: Profile?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var type by remember { mutableStateOf(existing?.type ?: ProfileType.XTREAM) }
    var server by remember { mutableStateOf(existing?.server ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var password by remember {
        mutableStateOf(existing?.let { vm.passwordFor(it) } ?: "")
    }
    var m3uUrl by remember { mutableStateOf(existing?.m3uUrl ?: "") }
    var showPassword by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf<Boolean?>(null) }

    fun buildProfile(): Profile = Profile(
        id = existing?.id ?: vm.newProfileId(),
        name = name.ifBlank { "My profile" },
        type = type,
        server = server.trim(),
        username = username.trim(),
        passwordEnc = existing?.passwordEnc ?: "",
        m3uUrl = m3uUrl.trim(),
    )

    val valid = when (type) {
        ProfileType.XTREAM -> server.isNotBlank() && username.isNotBlank() && password.isNotBlank()
        ProfileType.M3U -> m3uUrl.isNotBlank()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add profile" else "Edit profile") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NovaChip(label = "Xtream Codes", selected = type == ProfileType.XTREAM, onClick = { type = ProfileType.XTREAM })
                    NovaChip(label = "M3U playlist", selected = type == ProfileType.M3U, onClick = { type = ProfileType.M3U })
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (type == ProfileType.XTREAM) {
                    OutlinedTextField(
                        value = server,
                        onValueChange = { server = it },
                        label = { Text("Server (http://host:port)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None
                        else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Filled.VisibilityOff
                                    else Icons.Filled.Visibility,
                                    contentDescription = "Show password",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    OutlinedTextField(
                        value = m3uUrl,
                        onValueChange = { m3uUrl = it },
                        label = { Text("M3U playlist URL") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedButton(
                    onClick = {
                        testing = true
                        testResult = null
                        scope.launch {
                            vm.testProfile(buildProfile(), password)
                                .onSuccess { account ->
                                    testOk = true
                                    testResult = if (account != null) {
                                        "Connected. Status: ${account.status}" +
                                            if (account.expDate > 0) {
                                                ", expires ${formatEpochDate(account.expDate)}"
                                            } else ""
                                    } else {
                                        "Playlist loaded successfully."
                                    }
                                }
                                .onFailure {
                                    testOk = false
                                    testResult = it.message ?: "Connection failed"
                                }
                            testing = false
                        }
                    },
                    enabled = valid && !testing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (testing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Test connection")
                }
                testResult?.let { result ->
                    Text(
                        result,
                        color = if (testOk == true) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    vm.saveProfile(buildProfile(), password, makeActive = true)
                    onSaved()
                },
                enabled = valid,
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

// ---------------------------------------------------------------- Downloads

@Composable
fun DownloadsScreen(vm: AppViewModel, state: UiState) {
    val context = LocalContext.current
    var statuses by remember { mutableStateOf<Map<Long, Pair<Int, Int>>>(emptyMap()) }

    LaunchedEffect(state.downloads) {
        while (true) {
            statuses = withContext(Dispatchers.IO) {
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                state.downloads.associate { entry ->
                    val cursor = dm.query(
                        DownloadManager.Query().setFilterById(entry.downloadId)
                    )
                    var status = -1
                    var progress = 0
                    if (cursor.moveToFirst()) {
                        status = cursor.getInt(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                        )
                        val total = cursor.getLong(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                        )
                        val done = cursor.getLong(
                            cursor.getColumnIndexOrThrow(
                                DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR
                            )
                        )
                        progress = if (total > 0) ((done * 100) / total).toInt() else 0
                    }
                    cursor.close()
                    entry.downloadId to (status to progress)
                }
            }
            delay(1500)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            "Downloads",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp),
        )
        if (state.downloads.isEmpty()) {
            EmptyState(
                "No downloads yet. Use the download button on a movie or episode."
            )
            return@Column
        }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.downloads, key = { it.downloadId }) { entry ->
                val (status, progress) = statuses[entry.downloadId] ?: (-1 to 0)
                GlassCard(
                    onClick = {
                        if (status == DownloadManager.STATUS_SUCCESSFUL) {
                            val dm = context.getSystemService(
                                Context.DOWNLOAD_SERVICE
                            ) as DownloadManager
                            val uri = dm.getUriForDownloadedFile(entry.downloadId)
                            if (uri != null) {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "video/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(intent) }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Icons.Filled.Download, size = 46.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                entry.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                when (status) {
                                    DownloadManager.STATUS_SUCCESSFUL ->
                                        "Downloaded — tap to play"
                                    DownloadManager.STATUS_RUNNING ->
                                        "Downloading… $progress%"
                                    DownloadManager.STATUS_PENDING -> "Waiting…"
                                    DownloadManager.STATUS_PAUSED -> "Paused"
                                    DownloadManager.STATUS_FAILED -> "Failed"
                                    else -> "Unknown status"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (status == DownloadManager.STATUS_RUNNING) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { progress / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        IconButton(onClick = { vm.removeDownload(entry) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete download")
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Settings

@Composable
fun SettingsScreen(vm: AppViewModel, state: UiState, onProfiles: () -> Unit) {
    val context = LocalContext.current
    val settings = state.settings
    var showPinSetup by remember { mutableStateOf(false) }
    var showPinDisable by remember { mutableStateOf(false) }
    var customUa by remember(settings.userAgentCustom) {
        mutableStateOf(settings.userAgentCustom)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(vm.exportBackup().toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Backup exported (no passwords)", Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(context, "Export failed", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.readText().orEmpty()
                vm.importBackup(text)
                    .onSuccess {
                        Toast.makeText(
                            context,
                            "Backup imported. Re-enter profile passwords to use them.",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    .onFailure {
                        Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
                    }
            }.onFailure {
                Toast.makeText(context, "Import failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Text(
                "Settings",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp),
            )
        }

        item { SectionHeader("Profiles") }
        item {
            SettingsRow(
                title = "Manage profiles",
                subtitle = state.activeProfile?.name ?: "No profile",
                onClick = onProfiles,
            )
        }

        item { SectionHeader("Appearance") }
        item {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text("Theme", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        NovaChip(label = mode.name.lowercase()
                                        .replaceFirstChar { c -> c.uppercase() }, selected = settings.themeMode == mode, onClick = { vm.updateSettings { it.copy(themeMode = mode) } })
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Accent color", style = MaterialTheme.typography.bodyLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(vertical = 8.dp),
                ) {
                    AppSettings.ACCENTS.forEach { accent ->
                        val color = when (accent) {
                            "teal" -> Color(0xFF2DD4BF)
                            "violet" -> Color(0xFF8B5CF6)
                            "amber" -> Color(0xFFF59E0B)
                            "rose" -> Color(0xFFEC4899)
                            "green" -> Color(0xFF34D399)
                            else -> Color(0xFF818CF8)
                        }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(color)
                                .clickable {
                                    vm.updateSettings { it.copy(accent = accent) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (settings.accent == accent) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = Color.White,
                                )
                            }
                        }
                    }
                }
                SettingsSwitch(
                    title = "Dynamic color (Material You)",
                    subtitle = "Use colors from your wallpaper",
                    checked = settings.dynamicColor,
                    onChecked = { v -> vm.updateSettings { it.copy(dynamicColor = v) } },
                )
                SettingsSwitch(
                    title = "Bouncy animations",
                    subtitle = "Springy cards, hearts and transitions",
                    checked = settings.bouncyAnimations,
                    onChecked = { v -> vm.updateSettings { it.copy(bouncyAnimations = v) } },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Grid columns: ${settings.gridColumns}",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Slider(
                    value = settings.gridColumns.toFloat(),
                    onValueChange = { v ->
                        vm.updateSettings { it.copy(gridColumns = v.toInt().coerceIn(2, 6)) }
                    },
                    valueRange = 2f..6f,
                    steps = 3,
                )
                Text("Start section", style = MaterialTheme.typography.bodyLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    StartSection.entries.forEach { section ->
                        NovaChip(label = section.name.lowercase()
                                        .replaceFirstChar { c -> c.uppercase() }, selected = settings.startSection == section, onClick = { vm.updateSettings { it.copy(startSection = section) } })
                    }
                }
            }
        }

        item { SectionHeader("Playback") }
        item {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text("Live stream format", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NovaChip(label = "HLS (.m3u8)", selected = settings.streamFormat == StreamFormat.HLS, onClick = { vm.updateSettings { it.copy(streamFormat = StreamFormat.HLS) } })
                    NovaChip(label = "MPEG-TS (.ts)", selected = settings.streamFormat == StreamFormat.TS, onClick = { vm.updateSettings { it.copy(streamFormat = StreamFormat.TS) } })
                }
                Spacer(Modifier.height(12.dp))
                Text("Buffer profile", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BufferProfile.entries.forEach { profile ->
                        NovaChip(label = profile.name.lowercase()
                                        .replaceFirstChar { c -> c.uppercase() }, selected = settings.bufferProfile == profile, onClick = { vm.updateSettings { it.copy(bufferProfile = profile) } })
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("User agent", style = MaterialTheme.typography.bodyLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    AppSettings.UA_PRESETS.forEach { preset ->
                        NovaChip(label = preset, selected = settings.userAgentPreset == preset, onClick = { vm.updateSettings { it.copy(userAgentPreset = preset) } })
                    }
                }
                if (settings.userAgentPreset == "Custom") {
                    OutlinedTextField(
                        value = customUa,
                        onValueChange = { customUa = it },
                        label = { Text("Custom user agent") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = {
                        vm.updateSettings { it.copy(userAgentCustom = customUa) }
                        Toast.makeText(context, "User agent saved", Toast.LENGTH_SHORT).show()
                    }) { Text("Save user agent") }
                }
                SettingsSwitch(
                    title = "Auto picture-in-picture",
                    subtitle = "Shrink to PiP when you leave the app while playing",
                    checked = settings.autoPip,
                    onChecked = { v -> vm.updateSettings { it.copy(autoPip = v) } },
                )
                SettingsSwitch(
                    title = "Keep screen on",
                    subtitle = "Prevent the screen sleeping during playback",
                    checked = settings.keepScreenOn,
                    onChecked = { v -> vm.updateSettings { it.copy(keepScreenOn = v) } },
                )
            }
        }

        item { SectionHeader("Parental control") }
        item {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                if (settings.parentalEnabled) {
                    Text(
                        "Adult categories are hidden behind your PIN.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row {
                        TextButton(onClick = { showPinSetup = true }) {
                            Text("Change PIN")
                        }
                        TextButton(onClick = { showPinDisable = true }) {
                            Text("Turn off")
                        }
                    }
                } else {
                    Text(
                        "Hide adult categories and channels behind a 4-digit PIN.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { showPinSetup = true }) {
                        Text("Set PIN and enable")
                    }
                }
            }
        }

        item { SectionHeader("Data") }
        item {
            Column {
                SettingsRow(
                    title = "Clear catalog cache",
                    subtitle = "Cached catalogs: ${vm.cacheSizeBytes() / 1024} KB",
                    onClick = {
                        vm.clearCache()
                        Toast.makeText(context, "Cache cleared", Toast.LENGTH_SHORT).show()
                    },
                )
                SettingsRow(
                    title = "Clear watch history",
                    subtitle = "${state.history.size} entries",
                    onClick = {
                        vm.clearHistory()
                        Toast.makeText(context, "History cleared", Toast.LENGTH_SHORT).show()
                    },
                )
                SettingsRow(
                    title = "Clear favorites",
                    subtitle = "${state.favorites.size} favorites",
                    onClick = {
                        vm.clearFavorites()
                        Toast.makeText(context, "Favorites cleared", Toast.LENGTH_SHORT).show()
                    },
                )
                SettingsRow(
                    title = "Clear continue watching",
                    subtitle = "${state.continueWatching.size} items",
                    onClick = {
                        vm.clearContinue()
                        Toast.makeText(context, "Cleared", Toast.LENGTH_SHORT).show()
                    },
                )
                SettingsRow(
                    title = "Export backup",
                    subtitle = "Profiles, settings, favorites & history. " +
                        "Passwords are NOT included.",
                    onClick = { exportLauncher.launch("novastream-backup.json") },
                )
                SettingsRow(
                    title = "Import backup",
                    subtitle = "Restore from a NovaStream backup file",
                    onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                )
            }
        }

        item { SectionHeader("About") }
        item {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text("NovaStream 1.0.0", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "An IPTV player for your own Xtream Codes account or M3U playlist. " +
                        "NovaStream includes no content, playlists, servers or credentials — " +
                        "bring your own subscription.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    if (showPinSetup) {
        PinDialog(
            title = "Set parental PIN",
            onDismiss = { showPinSetup = false },
            onSubmit = { pin ->
                vm.setParentalPin(pin)
                showPinSetup = false
                Toast.makeText(context, "Parental control on", Toast.LENGTH_SHORT).show()
                true
            },
        )
    }
    if (showPinDisable) {
        PinDialog(
            title = "Enter PIN to turn off",
            onDismiss = { showPinDisable = false },
            onSubmit = { pin ->
                val ok = vm.tryUnlockAdult(pin)
                if (ok) {
                    vm.disableParental()
                    showPinDisable = false
                }
                ok
            },
        )
    }
}

@Composable
private fun SettingsRow(title: String, subtitle: String, onClick: () -> Unit) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        cornerRadius = 18.dp,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}
