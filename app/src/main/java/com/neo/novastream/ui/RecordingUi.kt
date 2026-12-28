package com.neo.novastream.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neo.novastream.data.ConnectionBudget
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.RecordingJob
import com.neo.novastream.data.RecordingJobState
import com.neo.novastream.data.RecordingRule
import com.neo.novastream.data.Store
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Recordings screen (audit P2 integration): scheduled rules,
 * capture jobs and finished recordings in the exact existing
 * design (GlassCard rows, GlassButton/GradientButton pills,
 * IconTile). Recordings are device-local and never synced.
 * Preview owed: Mohammed has not seen this screen yet.
 */
// One screen, every recordings state; splitting the
// composition risks changing the approved layout.
@Composable
@Suppress("CyclomaticComplexMethod", "LongMethod", "FunctionNaming")
fun RecordingsScreen(
    vm: AppViewModel,
    state: UiState,
    onBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onOpenGuide: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) {
        Store(context.applicationContext)
    }
    val rules by store.recordingRules
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val jobs by store.recordingJobs
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val hasEpg = ConnectionBudget.hasEpgData(state.catalog)
    val profileRules = rules.filter {
        it.profileId == state.activeProfileId
    }
    val ruleIds = profileRules.map { it.id }.toSet()
    val profileJobs = jobs.filter {
        it.occurrence.ruleId in ruleIds
    }.sortedByDescending { it.occurrence.programStartEpochSec }

    LaunchedEffect(state.activeProfileId) {
        // Join a due capture / re-arm alarms on open.
        runCatching { RecordingEngine.scheduleAll(context) }
    }

    val usedBytes = remember(profileJobs) {
        profileJobs.sumOf { job ->
            RecordingEngine.fileFor(context, job)?.length()
                ?: job.sizeBytes
        }
    }
    val freeBytes = remember(profileJobs) {
        RecordingEngine.usableBytes(context)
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
                L10n.t("Recordings"),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Filled.FiberManualRecord,
                contentDescription = null,
                tint = NovaColors.LiveRed,
                modifier = Modifier.size(22.dp),
            )
        }
        if (profileRules.isEmpty() && profileJobs.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.weight(1f),
                ) {
                    EmptyState(
                        L10n.t(
                            if (hasEpg) {
                                "No recordings yet. Open the TV " +
                                    "Guide and tap Record on a " +
                                    "programme."
                            } else {
                                "No recordings yet. This " +
                                    "provider has no programme " +
                                    "guide, so recordings " +
                                    "can't be scheduled."
                            },
                        ),
                        icon = Icons.Filled.FiberManualRecord,
                    )
                }
                if (hasEpg) {
                    GradientButton(
                        text = "TV Guide",
                        onClick = onOpenGuide,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            return@Column
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(contentType = { "recStorage" }) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                ) {
                    Column(
                        verticalArrangement =
                            Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            L10n.t("Storage"),
                            style = MaterialTheme.typography
                                .titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "${formatRecordingBytes(usedBytes)} " +
                                L10n.t("recorded") +
                                if (freeBytes >= 0) {
                                    " · " +
                                        formatRecordingBytes(
                                            freeBytes,
                                        ) + " " + L10n.t("free")
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography
                                .bodyMedium,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(10.dp),
                        ) {
                            GlassButton(
                                text = "Clean up older than 30 days",
                                small = true,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        val removed =
                                            RecordingEngine
                                                .cleanupOld(context)
                                        NovaToast.makeText(
                                            context,
                                            if (removed > 0) {
                                                "Removed $removed " +
                                                    "old recording" +
                                                    if (removed == 1) {
                                                        ""
                                                    } else {
                                                        "s"
                                                    }
                                            } else {
                                                "Nothing to clean up"
                                            },
                                            NovaToast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                            )
                            if (hasEpg) {
                                GlassButton(
                                    text = "TV Guide",
                                    small = true,
                                    modifier = Modifier.weight(0.7f),
                                    onClick = onOpenGuide,
                                )
                            }
                        }
                    }
                }
            }
            if (profileRules.isNotEmpty()) {
                item(contentType = { "recRulesHeader" }) {
                    SectionHeader(
                        L10n.t("Scheduled"),
                        topPadding = 6.dp,
                        horizontalPadding = 0.dp,
                    )
                }
                items(
                    profileRules, key = { "rule_" + it.id },
                    contentType = { "recRule" },
                ) { rule ->
                    RecordingRuleCard(
                        rule = rule,
                        onCancel = {
                            scope.launch {
                                RecordingEngine.cancelRule(
                                    context, rule.id,
                                )
                                NovaToast.makeText(
                                    context,
                                    "Recording cancelled",
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    )
                }
            }
            if (profileJobs.isNotEmpty()) {
                item(contentType = { "recJobsHeader" }) {
                    SectionHeader(
                        L10n.t("Recordings"),
                        topPadding = 6.dp,
                        horizontalPadding = 0.dp,
                    )
                }
                items(
                    profileJobs, key = { "job_" + it.id },
                    contentType = { "recJob" },
                ) { job ->
                    RecordingJobCard(
                        job = job,
                        fileBytes = RecordingEngine
                            .fileFor(context, job)?.length()
                            ?: job.sizeBytes,
                        onPlay = {
                            val file = RecordingEngine
                                .fileFor(context, job)
                            if (file != null && file.exists()) {
                                onPlay(
                                    PlayRequest(
                                        title =
                                            job.occurrence.title,
                                        url = file.toURI()
                                            .toString(),
                                        type = ContentType.LIVE,
                                        itemId =
                                            job.occurrence
                                                .channelId,
                                    ),
                                )
                            }
                        },
                        onStop = {
                            RecordingEngine.stopCapture(
                                context, job.id,
                            )
                        },
                        onDelete = {
                            scope.launch {
                                RecordingEngine.deleteJob(
                                    context, job.id,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordingRuleCard(
    rule: RecordingRule,
    onCancel: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(
                Icons.Filled.FiberManualRecord, size = 44.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    rule.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${rule.channelName} · " +
                        recordingWhenLabel(rule),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme
                        .onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            GlassButton(
                text = "Cancel", small = true, compact = true,
                onClick = onCancel,
            )
        }
    }
}

@Composable
private fun RecordingJobCard(
    job: RecordingJob,
    fileBytes: Long,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit,
) {
    val playable = fileBytes > 0 &&
        job.state != RecordingJobState.SCHEDULED
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        onClick = if (playable) onPlay else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(
                if (job.state == RecordingJobState.RECORDING) {
                    Icons.Filled.FiberManualRecord
                } else {
                    Icons.Filled.PlayArrow
                },
                size = 44.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    job.occurrence.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    recordingJobLabel(job, fileBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (
                        job.state == RecordingJobState.FAILED
                    ) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (job.state == RecordingJobState.RECORDING) {
                IconButton(
                    onClick = onStop,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Filled.Stop,
                        contentDescription =
                            L10n.t("Stop recording"),
                    )
                }
            }
            if (job.state != RecordingJobState.SCHEDULED) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription =
                            L10n.t("Delete recording"),
                    )
                }
            }
        }
    }
}

internal fun formatRecordingBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 ->
        "${bytes / (1024 * 1024)} MB"
    else -> String.format(
        Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024),
    )
}

private fun recordingWhenLabel(rule: RecordingRule): String {
    val time = formatEpochTime(rule.startEpochSec)
    if (!rule.isWeekly) {
        return "${formatEpochDate(rule.startEpochSec)} $time"
    }
    val days = DayOfWeek.entries.filter { day ->
        rule.weeklyDaysMask and RecordingRule.dayBit(day) != 0
    }.joinToString(", ") {
        it.getDisplayName(TextStyle.SHORT, L10n.locale())
    }
    return "Weekly · $days $time"
}

private fun recordingJobLabel(
    job: RecordingJob,
    fileBytes: Long,
): String {
    val whenText = "${formatEpochDate(
        job.occurrence.programStartEpochSec,
    )} ${formatEpochTime(job.occurrence.programStartEpochSec)}"
    return when (job.state) {
        RecordingJobState.SCHEDULED -> "$whenText · Scheduled"
        RecordingJobState.RECORDING ->
            "Recording now · ${formatRecordingBytes(fileBytes)}"
        RecordingJobState.COMPLETED ->
            "$whenText · ${formatRecordingBytes(fileBytes)}" +
                if (job.failureReason.isNotBlank()) {
                    " · ${job.failureReason}"
                } else {
                    ""
                }
        RecordingJobState.FAILED ->
            job.failureReason.ifBlank { "$whenText · Failed" }
        RecordingJobState.CANCELLED ->
            "$whenText · Cancelled" +
                if (fileBytes > 0) {
                    " · ${formatRecordingBytes(fileBytes)}"
                } else {
                    ""
                }
    }
}
