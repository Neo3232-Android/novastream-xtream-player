package com.neo.novastream.ui

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.neo.novastream.data.ConnectionBudget
import com.neo.novastream.data.CredentialRedirect
import com.neo.novastream.data.Crypto
import com.neo.novastream.data.PerformanceEngine
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.RecordingJob
import com.neo.novastream.data.RecordingJobState
import com.neo.novastream.data.RecordingOccurrence
import com.neo.novastream.data.RecordingHeaders
import com.neo.novastream.data.RecordingPlanner
import com.neo.novastream.data.RecordingRule
import com.neo.novastream.data.Store
import com.neo.novastream.data.StreamFormat
import com.neo.novastream.data.XtreamApi
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Live recording scheduler + capture (audit P2 integration).
 *
 * Rules/jobs persist in Store (device-local, never synced).
 * The stream URL is resolved inside the capture service from
 * the stored profile + catalog cache at capture time — it is
 * never put in an alarm/service intent, never persisted in a
 * rule/job, and never logged. Stalker links come from
 * create_link at capture time, like playback.
 *
 * Container, not quality: Xtream captures use the .ts form of
 * the same live stream (the panel serves the same bitrate;
 * .m3u8 is only a playlist wrapper). No variant/quality is
 * ever picked automatically — an HLS master playlist is
 * refused with a visible reason instead of choosing a rung.
 *
 * Scheduling uses AlarmManager.setAlarmClock (no exact-alarm
 * permission declared; the next recording shows as the system
 * alarm). If the foreground start is refused, a notification
 * asks the user to open Streamora and the due job starts on
 * next launch / Recordings open via [scheduleAll].
 */
private const val CONNECTION_WAIT_MARGIN_MS = 5_000L

object RecordingEngine {


    const val ACTION_START = "com.neo.novastream.action.RECORD_START"
    const val ACTION_STOP = "com.neo.novastream.action.RECORD_STOP"
    const val EXTRA_JOB_ID = "jobId"

    fun recordingsDir(context: Context): File =
        File(context.filesDir, "recordings").apply { mkdirs() }

    fun fileFor(context: Context, job: RecordingJob): File? =
        job.fileName.takeIf { it.isNotBlank() }
            ?.let { File(recordingsDir(context), it) }

    fun usableBytes(context: Context): Long = runCatching {
        StatFs(recordingsDir(context).absolutePath).availableBytes
    }.getOrDefault(-1L)

    fun jobIdFor(ruleId: String, programStartEpochSec: Long): String =
        "$ruleId@$programStartEpochSec"

    fun ruleIdFor(
        profileId: String,
        channelId: String,
        programStartEpochSec: Long,
    ): String = "rec:$profileId:$channelId:$programStartEpochSec"

    /**
     * Save [rule] and its next job after a planner check against
     * existing scheduled/recording jobs, the provider connection
     * budget and free space. Returns a user-visible refusal
     * reason, or null when scheduled (capture may already have
     * started for an in-progress programme).
     */
    suspend fun scheduleRule(
        context: Context,
        rule: RecordingRule,
        maxConcurrent: Int = 1,
    ): String? {
        ConnectionBudget.setProviderLimit(maxConcurrent)
        val store = Store(context.applicationContext)
        val nowSec = System.currentTimeMillis() / 1000
        val occurrence = RecordingPlanner.nextOccurrences(
            rule, fromEpochSec = nowSec, count = 1,
        ).firstOrNull()
            ?: return "That programme has already finished."
        val jobs = store.recordingJobs.first()
        val others = jobs.filter {
            it.state == RecordingJobState.SCHEDULED ||
                it.state == RecordingJobState.RECORDING
        }.filterNot { it.occurrence.ruleId == rule.id }
            .map { it.occurrence }
        val plan = RecordingPlanner.plan(
            others + occurrence,
            nowEpochSec = nowSec,
            maxConcurrent = maxConcurrent.coerceAtLeast(1),
            usableBytes = usableBytes(context),
        )
        val rejected = plan.rejected.firstOrNull {
            it.first.ruleId == rule.id &&
                it.first.programStartEpochSec ==
                occurrence.programStartEpochSec
        }
        if (rejected != null) {
            return when (rejected.second) {
                RecordingPlanner.ConflictReason
                    .TOO_MANY_CONCURRENT ->
                    "Another recording already uses your " +
                        "connection at that time."
                RecordingPlanner.ConflictReason
                    .NOT_ENOUGH_STORAGE ->
                    "Not enough free space for this recording."
                RecordingPlanner.ConflictReason.IN_PAST ->
                    "That programme has already finished."
            }
        }
        val rules = store.recordingRules.first()
            .filterNot { it.id == rule.id } + rule
        store.saveRecordingRules(rules)
        ensureJobAndArm(context, store, rule, occurrence)
        return null
    }

    /**
     * Re-arm every enabled rule (app launch, boot, Recordings
     * open, after a capture finishes so weekly rules roll to
     * their next occurrence). Due jobs start capturing now.
     */
    // Re-arm pass over every job/rule state; branches are
    // the state machine, kept in one ordered pass.
    @Suppress("CyclomaticComplexMethod")
    suspend fun scheduleAll(context: Context) {
        // Recording lane diagnostics (v1.2.381): observe-only
        // admission. The result never gates or delays arming
        // an exact alarm; it only feeds lane counters/breaker
        // so a sick re-arm pass is visible in diagnostics.
        PerformanceEngine.noteAdmission(
            PerformanceEngine.Lane.RECORDING,
        )
        val app = context.applicationContext
        val store = Store(app)
        val nowSec = System.currentTimeMillis() / 1000
        // A job left RECORDING by a killed process: past its
        // window it is failed honestly (partial file stays
        // playable); still inside its window it is requeued
        // and capture resumes into the same file (audit
        // slice 5). A job actually capturing in this process
        // is never touched.
        val jobs = store.recordingJobs.first()
        val activeIds = RecordingCaptureService.activeJobIds
        val stale = jobs.filter {
            it.state == RecordingJobState.RECORDING &&
                it.id !in activeIds &&
                it.occurrence.captureEndEpochSec <= nowSec
        }
        val resumable = jobs.filter {
            it.state == RecordingJobState.RECORDING &&
                it.id !in activeIds &&
                it.occurrence.captureEndEpochSec > nowSec
        }
        if (stale.isNotEmpty() || resumable.isNotEmpty()) {
            store.saveRecordingJobs(
                jobs.map { job ->
                    when {
                        job in stale -> job.copy(
                            state = RecordingJobState.FAILED,
                            failureReason =
                                "Recording was interrupted.",
                            sizeBytes = fileFor(app, job)
                                ?.length() ?: job.sizeBytes,
                            updatedAtMs =
                                System.currentTimeMillis(),
                        )
                        job in resumable -> job.requeueAfterKill(
                            System.currentTimeMillis(),
                        )
                        else -> job
                    }
                },
            )
        }
        for (rule in store.recordingRules.first()) {
            if (!rule.enabled) continue
            val occurrence = RecordingPlanner.nextOccurrences(
                rule, fromEpochSec = nowSec, count = 1,
            ).firstOrNull() ?: continue
            ensureJobAndArm(app, store, rule, occurrence)
        }
        PerformanceEngine.noteOutcome(
            PerformanceEngine.Lane.RECORDING, success = true,
        )
    }

    private suspend fun ensureJobAndArm(
        context: Context,
        store: Store,
        rule: RecordingRule,
        occurrence: RecordingOccurrence,
    ) {
        val jobId = jobIdFor(rule.id, occurrence.programStartEpochSec)
        val jobs = store.recordingJobs.first()
        val existing = jobs.firstOrNull { it.id == jobId }
        val job = existing ?: RecordingJob(
            id = jobId,
            occurrence = occurrence,
            fileName = RecordingPlanner.fileNameFor(occurrence),
            updatedAtMs = System.currentTimeMillis(),
        ).also { created ->
            store.saveRecordingJobs(jobs + created)
        }
        if (job.state != RecordingJobState.SCHEDULED) return
        val nowSec = System.currentTimeMillis() / 1000
        if (occurrence.captureStartEpochSec <= nowSec) {
            startCapture(context, job.id)
        } else {
            armAlarm(context, job)
        }
    }

    fun armAlarm(context: Context, job: RecordingJob) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE)
            as AlarmManager
        val triggerMs = job.occurrence.captureStartEpochSec * 1000L
        val pending = PendingIntent.getBroadcast(
            context,
            job.id.hashCode(),
            Intent(context, RecordingAlarmReceiver::class.java)
                .setAction(ACTION_START)
                .setData(android.net.Uri.parse(
                    "streamora://recording/" +
                        android.net.Uri.encode(job.id),
                ))
                .putExtra(EXTRA_JOB_ID, job.id),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        // Observe-only: the alarm is armed exactly as before
        // (setAlarmClock, fallback setAndAllowWhileIdle);
        // only the outcome is counted. Admission never
        // delays or refuses an exact recording alarm.
        val armed = runCatching {
            val show = PendingIntent.getActivity(
                context,
                job.id.hashCode() + 1,
                Intent().setClassName(
                    context.packageName,
                    "com.neo.novastream.MainActivity",
                ),
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE,
            )
            alarm.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerMs, show),
                pending,
            )
        }.recoverCatching {
            alarm.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, triggerMs, pending,
            )
        }
        PerformanceEngine.noteOutcome(
            PerformanceEngine.Lane.RECORDING,
            success = armed.isSuccess,
        )
    }

    fun cancelAlarm(context: Context, jobId: String) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE)
            as AlarmManager
        val pending = PendingIntent.getBroadcast(
            context,
            jobId.hashCode(),
            Intent(context, RecordingAlarmReceiver::class.java)
                .setAction(ACTION_START)
                .setData(android.net.Uri.parse(
                    "streamora://recording/" +
                        android.net.Uri.encode(jobId),
                ))
                .putExtra(EXTRA_JOB_ID, jobId),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching { alarm.cancel(pending) }
    }

    /** Start the capture FGS for [jobId]; false when Android
     *  refuses a background foreground start. */
    fun startCapture(context: Context, jobId: String): Boolean =
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, RecordingCaptureService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_JOB_ID, jobId),
            )
            true
        }.getOrDefault(false)

    fun stopCapture(context: Context, jobId: String) {
        runCatching {
            context.startService(
                Intent(context, RecordingCaptureService::class.java)
                    .setAction(ACTION_STOP)
                    .putExtra(EXTRA_JOB_ID, jobId),
            )
        }
    }

    suspend fun cancelRule(context: Context, ruleId: String) {
        val app = context.applicationContext
        val store = Store(app)
        val jobs = store.recordingJobs.first()
        jobs.filter {
            it.occurrence.ruleId == ruleId &&
                it.state == RecordingJobState.SCHEDULED
        }.forEach { cancelAlarm(app, it.id) }
        jobs.filter {
            it.occurrence.ruleId == ruleId &&
                it.state == RecordingJobState.RECORDING
        }.forEach { stopCapture(app, it.id) }
        store.saveRecordingRules(
            store.recordingRules.first()
                .filterNot { it.id == ruleId },
        )
        store.saveRecordingJobs(
            jobs.map { job ->
                if (job.occurrence.ruleId == ruleId &&
                    job.state == RecordingJobState.SCHEDULED
                ) {
                    job.transition(
                        RecordingJobState.CANCELLED,
                        System.currentTimeMillis(),
                    )
                } else {
                    job
                }
            },
        )
    }

    /** Delete a finished/cancelled job and its file. */
    suspend fun deleteJob(context: Context, jobId: String) {
        val app = context.applicationContext
        val store = Store(app)
        val jobs = store.recordingJobs.first()
        val job = jobs.firstOrNull { it.id == jobId } ?: return
        if (job.state == RecordingJobState.RECORDING) {
            stopCapture(app, jobId)
        }
        cancelAlarm(app, jobId)
        fileFor(app, job)?.let { runCatching { it.delete() } }
        store.saveRecordingJobs(jobs.filterNot { it.id == jobId })
    }

    /**
     * Manual retention cleanup (Recordings screen button):
     * delete completed recordings older than [keepDays].
     * Never runs automatically — deleting a user's recordings
     * is their tap, not a background surprise.
     */
    suspend fun cleanupOld(
        context: Context,
        keepDays: Int = 30,
    ): Int {
        val app = context.applicationContext
        val store = Store(app)
        val jobs = store.recordingJobs.first()
        val prune = RecordingPlanner.retentionPrune(
            jobs, System.currentTimeMillis(), keepDays = keepDays,
        )
        prune.forEach { job ->
            fileFor(app, job)?.let { runCatching { it.delete() } }
        }
        if (prune.isNotEmpty()) {
            val ids = prune.map { it.id }.toSet()
            store.saveRecordingJobs(
                jobs.filterNot { it.id in ids },
            )
        }
        return prune.size
    }

    // ------------------------------------------------------ HLS parsing

    sealed interface HlsPlaylist {
        /** Master playlist: variants exist and choosing one
         *  would be automatic quality picking — refused. */
        data object Master : HlsPlaylist
        data class Media(
            val segments: List<String>,
            val targetDurationSec: Long,
            val mediaSequence: Long,
            val encrypted: Boolean,
        ) : HlsPlaylist
    }

    /** Parse an HLS playlist; null when it is not a playlist. */
    fun parseHlsPlaylist(text: String, baseUrl: String): HlsPlaylist? {
        val lines = text.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull() != "#EXTM3U") return null
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            return HlsPlaylist.Master
        }
        var target = 6L
        var sequence = 0L
        var encrypted = false
        val segments = mutableListOf<String>()
        for (line in lines) {
            when {
                line.startsWith("#EXT-X-TARGETDURATION:") ->
                    target = line.substringAfter(':')
                        .toLongOrNull() ?: target
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") ->
                    sequence = line.substringAfter(':')
                        .toLongOrNull() ?: sequence
                line.startsWith("#EXT-X-KEY:") &&
                    !line.contains("METHOD=NONE") ->
                    encrypted = true
                line.startsWith("#") -> Unit
                else -> resolveUrl(baseUrl, line)
                    ?.let { segments += it }
            }
        }
        return HlsPlaylist.Media(
            segments = segments,
            targetDurationSec = target.coerceAtLeast(1),
            mediaSequence = sequence,
            encrypted = encrypted,
        )
    }

    private fun resolveUrl(base: String, ref: String): String? =
        runCatching { URI(base).resolve(ref).toString() }
            .getOrNull()
            ?.takeIf {
                it.startsWith("http://") || it.startsWith("https://")
            }
}

/** Boot entry (exported, system broadcasts only): re-arm rules. */
class RecordingBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                RecordingEngine.scheduleAll(app)
            } catch (_: Exception) {
                // Next app launch re-arms again.
            } finally {
                pending.finish()
            }
        }
    }
}

/** Alarm entry (NOT exported): start a due capture. Audit1 #8. */
class RecordingAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            RecordingEngine.ACTION_START -> {
                val jobId = intent.getStringExtra(
                    RecordingEngine.EXTRA_JOB_ID,
                ).orEmpty()
                if (jobId.isBlank()) return
                if (!RecordingEngine.startCapture(app, jobId)) {
                    // Background FGS refused: tell the user, the
                    // job stays SCHEDULED and scheduleAll starts
                    // it (joining in progress) on next open.
                    // Seed L10n from the stored in-app language
                    // first (audit #39): this process may have
                    // started for the alarm alone.
                    val pending = goAsync()
                    CoroutineScope(
                        SupervisorJob() + Dispatchers.IO,
                    ).launch {
                        try {
                            runCatching {
                                L10n.seedFromAppLanguage(
                                    Store(app).settings.first()
                                        .appLanguage,
                                )
                            }
                            RecordingNotifications
                                .postStartRefused(app)
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
        }
    }
}

object RecordingNotifications {
    private const val CHANNEL = "recordings"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE,
        ) as NotificationManager
        // Re-create every time: same id updates the NAME to
        // the current app language (importance is kept by
        // the system after first creation), so the channel
        // never stays frozen in the first-run language.
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL, L10n.t("Recordings"),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    fun recording(
        context: Context,
        job: RecordingJob,
        sizeBytes: Long,
    ): Notification {
        ensureChannel(context)
        val stop = PendingIntent.getService(
            context,
            job.id.hashCode() + 2,
            Intent(context, RecordingCaptureService::class.java)
                .setAction(RecordingEngine.ACTION_STOP)
                .setData(android.net.Uri.parse(
                    "streamora://recording-stop/" +
                        android.net.Uri.encode(job.id),
                ))
                .putExtra(RecordingEngine.EXTRA_JOB_ID, job.id),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(L10n.t("Recording ${job.occurrence.title}"))
            .setContentText(
                L10n.t("${sizeBytes / (1024 * 1024)} MB recorded"),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                android.R.drawable.ic_media_pause, L10n.t("Stop"), stop,
            )
            .build()
    }

    fun postStartRefused(context: Context) {
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            7101,
            Intent().setClassName(
                context.packageName,
                "com.neo.novastream.MainActivity",
            ).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(
            context, CHANNEL,
        )
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(L10n.t("Recording ready to start"))
            .setContentText(
                L10n.t("Open Streamora to start the scheduled recording."),
            )
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching {
            (context.getSystemService(
                Context.NOTIFICATION_SERVICE,
            ) as NotificationManager).notify(7101, notification)
        }
    }
}

/**
 * Foreground capture service (dataSync). One job per start;
 * concurrent jobs share the service and the last finisher
 * leaves foreground. The stream URL exists only in memory
 * here, resolved from Store at capture time.
 */
class RecordingCaptureService : Service() {

    private val scopeJob = SupervisorJob()
    private val scope = CoroutineScope(scopeJob + Dispatchers.IO)
    private val active = HashMap<String, Job>()
    private val lock = Any()
    private var latestStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val jobId = intent?.getStringExtra(
            RecordingEngine.EXTRA_JOB_ID,
        ).orEmpty()
        if (intent?.action == RecordingEngine.ACTION_STOP) {
            synchronized(lock) { active[jobId]?.cancel() }
            if (synchronized(lock) { active.isEmpty() }) {
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        synchronized(lock) { latestStartId = startId }
        // Audit2 #7: satisfy the FGS contract immediately, before
        // any async job/rule check can early-return. Capture
        // replaces this notification (same id) with the real one.
        runCatching {
            startForegroundCompat(
                NOTIF_ID,
                RecordingNotifications.recording(
                    this,
                    RecordingJob(
                        id = jobId.ifBlank { "none" },
                        occurrence = RecordingOccurrence(
                            "", "", "Recording", 0, 0, 0, 0,
                        ),
                    ),
                    0,
                ),
            )
        }
        if (jobId.isBlank() ||
            synchronized(lock) { active.containsKey(jobId) }
        ) {
            if (synchronized(lock) { active.isEmpty() }) {
                // Satisfy the FGS contract, then stop.
                runCatching {
                    startForegroundCompat(
                        NOTIF_ID,
                        RecordingNotifications.recording(
                            this,
                            RecordingJob(
                                id = "none",
                                occurrence = RecordingOccurrence(
                                    "", "", "Recording",
                                    0, 0, 0, 0,
                                ),
                            ),
                            0,
                        ),
                    )
                }
                runCatching {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        // LAZY + register before start: a fast-failing capture
        // must not finish before it is in the active map.
        lateinit var job: Job
        job = scope.launch(
            start = kotlinx.coroutines.CoroutineStart.LAZY,
        ) {
            try {
                capture(jobId)
            } finally {
                val last = synchronized(lock) {
                    active.remove(jobId)
                    registerActive(active.keys.toSet())
                    active.isEmpty()
                }
                if (last) {
                    runCatching {
                        stopForeground(STOP_FOREGROUND_DETACH)
                    }
                    stopSelf(latestStartId)
                }
            }
        }
        synchronized(lock) {
            active[jobId] = job
            registerActive(active.keys.toSet())
        }
        if (!job.start()) {
            synchronized(lock) {
                active.remove(jobId)
                registerActive(active.keys.toSet())
            }
        }
        return START_NOT_STICKY
    }

    /** Audit2 #7: dataSync FGS time budget exhausted. Cancel
     *  captures (their NonCancellable finalization persists the
     *  outcome) instead of being killed mid-write. */
    @androidx.annotation.RequiresApi(35)
    override fun onTimeout(startId: Int, fgsType: Int) {
        synchronized(lock) { active.values.toList() }
            .forEach { it.cancel() }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    override fun onDestroy() {
        scopeJob.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(
        id: Int,
        notification: Notification,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                id, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(id, notification)
        }
    }

    private suspend fun updateJob(
        store: Store,
        jobId: String,
        transform: (RecordingJob) -> RecordingJob,
    ): RecordingJob? {
        val jobs = store.recordingJobs.first()
        val current = jobs.firstOrNull { it.id == jobId }
            ?: return null
        val updated = transform(current)
        store.saveRecordingJobs(
            jobs.map { if (it.id == jobId) updated else it },
        )
        return updated
    }

    private suspend fun capture(jobId: String) {
        val store = Store(applicationContext)
        // Audit #39: notification language = in-app language,
        // seeded before the foreground notification is built
        // (alarm/boot process start knows only system locale).
        // The Recording template then bidi-isolates the title.
        runCatching {
            L10n.seedFromAppLanguage(
                store.settings.first().appLanguage,
            )
        }
        val job = store.recordingJobs.first()
            .firstOrNull { it.id == jobId } ?: return
        if (job.state != RecordingJobState.SCHEDULED) return
        // Audit1 #8: never capture early (forged/stale alarm)
        // or after the window. Early: re-arm. Late: fail.
        val nowSec = System.currentTimeMillis() / 1000
        if (nowSec < job.occurrence.captureStartEpochSec - 60) {
            RecordingEngine.armAlarm(applicationContext, job)
            return
        }
        if (nowSec >= job.occurrence.captureEndEpochSec) {
            updateJob(store, jobId) {
                it.transition(
                    RecordingJobState.FAILED,
                    System.currentTimeMillis(),
                    failureReason = "Recording window was missed.",
                )
            }
            runCatching {
                RecordingEngine.scheduleAll(applicationContext)
            }
            return
        }
        val rule = store.recordingRules.first()
            .firstOrNull { it.id == job.occurrence.ruleId }
        if (rule == null || !rule.enabled) {
            updateJob(store, jobId) {
                it.transition(
                    RecordingJobState.CANCELLED,
                    System.currentTimeMillis(),
                )
            }
            return
        }
        val file = RecordingEngine.fileFor(this, job)
            ?: File(
                RecordingEngine.recordingsDir(this),
                RecordingPlanner.fileNameFor(job.occurrence),
            )
        runCatching {
            startForegroundCompat(
                NOTIF_ID,
                RecordingNotifications.recording(this, job, 0),
            )
        }
        updateJob(store, jobId) {
            it.copy(fileName = file.name).transition(
                RecordingJobState.RECORDING,
                System.currentTimeMillis(),
            )
        }
        var failure: String? = null
        var cancelled = false
        // One connection budget (audit slices 4-5): register
        // intent first so downloads yield, then wait inside
        // the capture window for playback/cast/multi-view to
        // free the slot instead of stealing it. If the window
        // passes, the job fails with the conflict reason
        // visible instead of silently double-connecting.
        ConnectionBudget.setProviderLimit(
            store.loadCatalogCache(rule.profileId)
                ?.account?.maxConnections,
        )
        val lease = ConnectionBudget.acquire(
            ConnectionBudget.Use.RECORDING,
        )
        try {
            val deadlineMs =
                job.occurrence.captureEndEpochSec * 1000L
            while (ConnectionBudget.recordingBlockReasonNow() !=
                null &&
                System.currentTimeMillis() < deadlineMs - CONNECTION_WAIT_MARGIN_MS
            ) {
                delay(2_000L)
            }
            if (ConnectionBudget.recordingBlockReasonNow() !=
                null
            ) {
                throw RecordingFailure(
                    "Another stream used your connection " +
                        "for this recording's whole window.",
                )
            }
            val (url, headers) = resolveStream(store, rule)
            val capBytes = RecordingPlanner.captureByteCap(
                RecordingEngine.usableBytes(this),
                if (file.exists()) file.length() else 0L,
            )
            captureStream(url, headers, file, job, capBytes)
        } catch (e: CancellationException) {
            cancelled = true
        } catch (e: RecordingFailure) {
            failure = e.message
        } catch (_: Exception) {
            // Generic on purpose: exception text can carry the
            // credential-bearing stream URL.
            failure = "Recording failed. Check the connection " +
                "and try again."
        }
        lease.close()
        val size = if (file.exists()) file.length() else 0L
        // Audit2 #7: a cancelled capture must still persist its
        // final state and roll weekly rules forward.
        withContext(NonCancellable) {
        updateJob(store, jobId) { current ->
            val now = System.currentTimeMillis()
            when {
                cancelled -> current.copy(sizeBytes = size)
                    .transition(RecordingJobState.CANCELLED, now)
                failure != null && size == 0L ->
                    current.copy(sizeBytes = size).transition(
                        RecordingJobState.FAILED, now,
                        failureReason = failure,
                    )
                // Partial capture with bytes is a usable
                // recording; keep the reason visible.
                failure != null -> current.copy(
                    sizeBytes = size, failureReason = failure,
                ).transition(RecordingJobState.COMPLETED, now)
                else -> current.copy(sizeBytes = size)
                    .transition(RecordingJobState.COMPLETED, now)
            }
        }
        // Weekly rules roll to their next occurrence.
        runCatching {
            RecordingEngine.scheduleAll(applicationContext)
        }
        }
    }

    private class RecordingFailure(message: String) :
        Exception(message)

    /** Resolve the live URL + headers from Store. In-memory only. */
    private suspend fun resolveStream(
        store: Store,
        rule: RecordingRule,
    ): Pair<String, Map<String, String>> {
        val profile = store.profiles.first()
            .firstOrNull { it.id == rule.profileId }
            ?: throw RecordingFailure(
                "The recording's profile no longer exists.",
            )
        val settings = store.settings.first()
        val catalog = store.loadCatalogCache(profile.id)
        val channel = catalog?.live
            ?.firstOrNull { it.id == rule.channelId }
            ?: throw RecordingFailure(
                "The channel is no longer in the catalog. " +
                    "Refresh the catalog and try again.",
            )
        val headers = LinkedHashMap(channel.httpHeaders)
        if (headers.keys.none {
                it.equals("User-Agent", ignoreCase = true)
            }
        ) {
            headers["User-Agent"] = settings.effectiveUserAgent()
        }
        val url = when (profile.type) {
            ProfileType.STALKER -> {
                headers.putAll(
                    StalkerIntegration.clientFor(profile)
                        .playHeaders(),
                )
                StalkerIntegration.resolveUrl(profile, channel)
            }
            ProfileType.M3U -> channel.directUrl
            ProfileType.XTREAM -> if (
                channel.directUrl.isNotBlank()
            ) {
                channel.directUrl
            } else {
                // Same stream, .ts container (see class doc):
                // no quality/variant is chosen here.
                XtreamApi.liveUrl(
                    profile,
                    Crypto.decrypt(profile.passwordEnc),
                    channel.id,
                    StreamFormat.TS,
                )
            }
        }
        if (url.isBlank()) {
            throw RecordingFailure(
                "Could not resolve the channel stream.",
            )
        }
        return url to headers
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .addInterceptor(CredentialRedirect.interceptor())
        .build()

    private fun request(
        url: String,
        headers: Map<String, String>,
        originUrl: String = url,
    ): Request {
        val builder = Request.Builder().url(url)
        // P3: sensitive provider headers never follow segments
        // to a different (CDN) host.
        RecordingHeaders.forRequest(url, originUrl, headers)
            .forEach { (name, value) ->
                runCatching { builder.header(name, value) }
            }
        return builder.build()
    }

    private suspend fun captureStream(
        url: String,
        headers: Map<String, String>,
        file: File,
        job: RecordingJob,
        capBytes: Long = Long.MAX_VALUE,
    ) = withContext(Dispatchers.IO) {
        val deadlineMs = job.occurrence.captureEndEpochSec * 1000L
        val initialBytes =
            if (file.exists()) file.length() else 0L
        FileOutputStream(file, true).use { out ->
            // Probe once: HLS playlist or raw TS?
            val probe = http.newCall(request(url, headers))
                .execute()
            if (!probe.isSuccessful) {
                probe.close()
                throw RecordingFailure(
                    "The channel stream refused the recording.",
                )
            }
            val contentType = probe.header("Content-Type")
                .orEmpty().lowercase()
            val looksHls = "mpegurl" in contentType ||
                url.substringBefore('?').endsWith(
                    ".m3u8", ignoreCase = true,
                )
            if (looksHls) {
                val text = com.neo.novastream.data.BoundedBody
                    .readString(
                        probe.body,
                        com.neo.novastream.data.BoundedBody
                            .METADATA_BYTES,
                    ).orEmpty()
                probe.close()
                captureHls(
                    url, text, headers, out, deadlineMs, job,
                    capBytes, initialBytes,
                )
            } else {
                var baseBytes = initialBytes + copyTs(
                    probe, out, deadlineMs, job,
                    capBytes, initialBytes,
                )
                // Reconnect a dropped TS stream until the
                // capture window ends (bounded).
                var retries = 0
                while (isActive &&
                    System.currentTimeMillis() < deadlineMs - 5_000 &&
                    retries < 5
                ) {
                    retries++
                    delay(2_000L * retries)
                    val again = runCatching {
                        http.newCall(request(url, headers)).execute()
                    }.getOrNull() ?: continue
                    if (!again.isSuccessful) {
                        again.close()
                        continue
                    }
                    baseBytes += copyTs(
                        again, out, deadlineMs, job,
                        capBytes, baseBytes,
                    )
                }
            }
            out.flush()
        }
    }

    private suspend fun copyTs(
        response: okhttp3.Response,
        out: FileOutputStream,
        deadlineMs: Long,
        job: RecordingJob,
        capBytes: Long = Long.MAX_VALUE,
        initialBytes: Long = 0L,
    ): Long {
        var writtenTotal = 0L
        response.use { reply ->
            val input = reply.body?.byteStream()
                ?: throw RecordingFailure(
                    "The channel stream sent no data.",
                )
            val buffer = ByteArray(64 * 1024)
            var written = 0L
            var lastNotify = 0L
            while (System.currentTimeMillis() < deadlineMs) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                written += read
                writtenTotal = written
                if (RecordingPlanner.diskCapReached(
                        initialBytes + written, capBytes,
                    )
                ) {
                    throw RecordingFailure(
                        "Recording stopped — storage limit " +
                            "reached. The part recorded so " +
                            "far is saved.",
                    )
                }
                val now = System.currentTimeMillis()
                if (now - lastNotify > 10_000) {
                    lastNotify = now
                    notifyProgress(job, written)
                }
            }
        }
        return writtenTotal
    }

    private suspend fun captureHls(
        playlistUrl: String,
        firstText: String,
        headers: Map<String, String>,
        out: FileOutputStream,
        deadlineMs: Long,
        job: RecordingJob,
        capBytes: Long = Long.MAX_VALUE,
        initialBytes: Long = 0L,
    ) {
        var text = firstText
        // P3: bounded seen-set (long recordings grew it forever);
        // eldest sequences prune first, they never reappear.
        val seen = LinkedHashSet<String>()
        var written = 0L
        while (System.currentTimeMillis() < deadlineMs) {
            when (val playlist = RecordingEngine.parseHlsPlaylist(
                text, playlistUrl,
            )) {
                null -> throw RecordingFailure(
                    "The channel stream was not a playable " +
                        "playlist.",
                )
                RecordingEngine.HlsPlaylist.Master ->
                    throw RecordingFailure(
                        "This channel offers several qualities " +
                            "and recording will not choose one " +
                            "for you. Set the stream format to " +
                            "TS and record again.",
                    )
                is RecordingEngine.HlsPlaylist.Media -> {
                    if (playlist.encrypted) {
                        throw RecordingFailure(
                            "This channel's stream is encrypted " +
                                "and cannot be recorded.",
                        )
                    }
                    playlist.segments.forEachIndexed { index, seg ->
                        val key =
                            "${playlist.mediaSequence + index}|$seg"
                        if (!seen.add(key)) return@forEachIndexed
                        if (seen.size > 2_000) {
                            val iterator = seen.iterator()
                            repeat(500) {
                                if (iterator.hasNext()) {
                                    iterator.next()
                                    iterator.remove()
                                }
                            }
                        }
                        if (System.currentTimeMillis() >=
                            deadlineMs
                        ) {
                            return@forEachIndexed
                        }
                        http.newCall(
                            request(seg, headers, playlistUrl),
                        ).execute().use { reply ->
                                if (!reply.isSuccessful) {
                                    throw RecordingFailure(
                                        "A stream segment " +
                                            "failed to download.",
                                    )
                                }
                                // P3: stream the segment with the
                                // disk cap checked per chunk;
                                // body.bytes() buffered unbounded.
                                val input = reply.body?.byteStream()
                                if (input != null) {
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        out.write(buffer, 0, read)
                                        written += read
                                        if (RecordingPlanner
                                                .diskCapReached(
                                                    initialBytes +
                                                        written,
                                                    capBytes,
                                                )
                                        ) {
                                            throw RecordingFailure(
                                                "Recording stopped — " +
                                                    "storage limit " +
                                                    "reached. The part " +
                                                    "recorded so far is " +
                                                    "saved.",
                                            )
                                        }
                                    }
                                }
                                if (RecordingPlanner
                                        .diskCapReached(
                                            initialBytes + written,
                                            capBytes,
                                        )
                                ) {
                                    throw RecordingFailure(
                                        "Recording stopped — " +
                                            "storage limit " +
                                            "reached. The part " +
                                            "recorded so far is " +
                                            "saved.",
                                    )
                                }
                            }
                    }
                    out.flush()
                    notifyProgress(job, written)
                    val waitMs = (playlist.targetDurationSec *
                        500).coerceIn(1_000, 5_000)
                    delay(waitMs)
                }
            }
            if (System.currentTimeMillis() >= deadlineMs) break
            text = http.newCall(request(playlistUrl, headers))
                .execute().use { reply ->
                    if (!reply.isSuccessful) {
                        throw RecordingFailure(
                            "The channel playlist stopped " +
                                "responding.",
                        )
                    }
                    com.neo.novastream.data.BoundedBody.readString(
                        reply.body,
                        com.neo.novastream.data.BoundedBody
                            .METADATA_BYTES,
                    ).orEmpty()
                }
        }
    }

    private fun notifyProgress(job: RecordingJob, sizeBytes: Long) {
        runCatching {
            (getSystemService(Context.NOTIFICATION_SERVICE)
                as NotificationManager).notify(
                NOTIF_ID,
                RecordingNotifications.recording(
                    this, job, sizeBytes,
                ),
            )
        }
    }

    companion object {
        private const val NOTIF_ID = 7100

        /** Jobs capturing in THIS process; scheduleAll uses it
         *  to tell a live capture from a kill leftover. */
        @Volatile
        var activeJobIds: Set<String> = emptySet()
            private set

        internal fun registerActive(ids: Set<String>) {
            activeJobIds = ids
        }
    }
}
