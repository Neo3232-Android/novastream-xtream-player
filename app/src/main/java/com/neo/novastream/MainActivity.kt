package com.neo.novastream

import android.app.PictureInPictureParams
import android.os.Bundle
import android.util.Rational
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.compose.viewModel
import com.neo.novastream.data.AppLog
import com.neo.novastream.data.CacheBudget
import com.neo.novastream.data.Diagnostics
import com.neo.novastream.data.TraceCapture
import com.neo.novastream.data.MemoryScaling
import com.neo.novastream.data.PlaybackTuning
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.DeepLink
import com.neo.novastream.player.CastSupport
import com.neo.novastream.player.PlayerHolder
import com.neo.novastream.ui.AppViewModel
import com.neo.novastream.ui.checkForUpdatesOnForeground
import com.neo.novastream.ui.NovaApp
import com.neo.novastream.ui.NovaToastHost
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import coil3.EventListener
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.neo.novastream.data.PosterLoads
import com.neo.novastream.data.DataUiBridge
import com.neo.novastream.data.UiData
import okhttp3.Interceptor
import com.google.android.gms.cast.framework.CastContext
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

@androidx.media3.common.util.UnstableApi
class MainActivity : AppCompatActivity() {

    // Same activity-scoped instance Compose uses via viewModel().
    private val vm: AppViewModel by viewModels()

    // Cold-init staging (v1.2.227 audit B): Cast discovery and
    // the updater check used to run before/with the first
    // frame, competing with cold composition + first scroll.
    // Both now wait for first-frame + main-thread idle, with a
    // bounded fallback so a long fling cannot starve them.
    private var castInitDone = false
    private var updateCheckForwardedAtMs = 0L

    // Approved diagnostics report: frame durations are sampled
    // off-main and stored only while Mohammed's opt-in is on.
    private var frameMetricsThread: android.os.HandlerThread? = null

    // JankStats (v1.2.381): per-frame jank attribution with
    // screen/scrolling state tags, counters only in
    // PerformanceEngine diagnostics. No content is recorded
    // and nothing leaves the phone; the listener only
    // increments atomics so it cannot add frame cost.
    private var jankStats:
        androidx.metrics.performance.JankStats? = null
    @Volatile private var createdAtMs = 0L
    private val frameMetricsListener =
        android.view.Window.OnFrameMetricsAvailableListener {
                _, frameMetrics, _ ->
            if (Diagnostics.enabled || TraceCapture.isActive()) {
                fun phase(metric: Int): Long =
                    frameMetrics.getMetric(metric) / 1_000_000L
                // Phase breakdown + startup separation
                // (v1.2.386): TOTAL alone disagreed with
                // JankStats 539-vs-6 janky and could not
                // name the slow pipeline phase. Computed
                // once and shared with the exact-action
                // trace so measuring adds no duplicate work.
                val totalMs = phase(
                    android.view.FrameMetrics.TOTAL_DURATION,
                )
                val startup = createdAtMs > 0L &&
                    System.currentTimeMillis() -
                    createdAtMs < 3_000L
                val phasesMs = mapOf(
                    "input" to phase(
                        android.view.FrameMetrics
                            .INPUT_HANDLING_DURATION,
                    ),
                    "anim" to phase(
                        android.view.FrameMetrics
                            .ANIMATION_DURATION,
                    ),
                    "layout" to phase(
                        android.view.FrameMetrics
                            .LAYOUT_MEASURE_DURATION,
                    ),
                    "draw" to phase(
                        android.view.FrameMetrics
                            .DRAW_DURATION,
                    ),
                    "sync" to phase(
                        android.view.FrameMetrics
                            .SYNC_DURATION,
                    ),
                    "issue" to phase(
                        android.view.FrameMetrics
                            .COMMAND_ISSUE_DURATION,
                    ),
                    "swap" to phase(
                        android.view.FrameMetrics
                            .SWAP_BUFFERS_DURATION,
                    ),
                    "gpu" to phase(
                        android.view.FrameMetrics
                            .GPU_DURATION,
                    ),
                    "unknown" to phase(
                        android.view.FrameMetrics
                            .UNKNOWN_DELAY_DURATION,
                    ),
                )
                Diagnostics.recordFrame(
                    durationMs = totalMs,
                    startup = startup,
                    phasesMs = phasesMs,
                )
                TraceCapture.recordFrame(
                    totalMs = totalMs,
                    startup = startup,
                    phasesMs = phasesMs,
                )
            }
        }

    private fun runWhenIdle(
        fallbackMs: Long,
        minDelayMs: Long = 0L,
        block: () -> Unit,
    ) {
        var ran = false
        fun runOnce() {
            if (!ran) {
                ran = true
                block()
            }
        }
        // Cold-start staging (v1.2.406): a Looper idle moment
        // can occur between the first frames, so idle alone
        // let Cast init + updater check land in the reopen
        // herd. minDelayMs holds them past the startup
        // settle window first; the idle/fallback shape and
        // the work itself are unchanged.
        window.decorView.postDelayed({
            android.os.Looper.myQueue().addIdleHandler {
                runOnce()
                false
            }
            window.decorView.postDelayed({ runOnce() }, fallbackMs)
        }, minDelayMs)
    }

    private fun initCastDeferred() {
        if (castInitDone) return
        castInitDone = true
        // Chromecast discovery/session resume (v1.2.63). Async
        // init; missing Play services module must never crash.
        // Shared executor + applicationContext: a fresh executor
        // per activity creation leaked a thread each time, and
        // the singleton must never retain this activity.
        // CastSupport reads are nullable-safe before this lands.
        runCatching {
            CastContext.getSharedInstance(
                applicationContext, CastSupport.executor,
            )
        }
    }

    private fun memoryClassMb(context: android.content.Context): Int =
        runCatching {
            val am = context.getSystemService(android.app.ActivityManager::class.java)
            if (am.isLowRamDevice) minOf(am.memoryClass, 192) else am.largeMemoryClass
        }.getOrDefault(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Phase 3 environment feedback (event-driven, no
        // polling): thermal status + battery saver feed
        // the Performance Engine budgets.
        runCatching {
            val pm = getSystemService(
                android.os.PowerManager::class.java,
            )
            com.neo.novastream.data.PerformanceEngine
                .noteEnvironment(
                    batterySaver = pm.isPowerSaveMode,
                )
            if (android.os.Build.VERSION.SDK_INT >=
                android.os.Build.VERSION_CODES.Q
            ) {
                pm.addThermalStatusListener { status ->
                    com.neo.novastream.data.PerformanceEngine
                        .noteEnvironment(
                            thermalSevere = status >=
                                android.os.PowerManager
                                    .THERMAL_STATUS_SEVERE,
                        )
                }
            }
        }
        createdAtMs = System.currentTimeMillis()
        // Startup settle runs from launch, not epoch
        // (v1.2.406 reopen herd): background lanes wait out
        // the first frames instead of releasing into them.
        com.neo.novastream.data.BackgroundWorkGate
            .noteProcessStart(createdAtMs)
        // Gated logging: debug builds only, URLs redacted.
        // :ui reads data singletons through the :core bridge
        // (integration K); install before first composition.
        UiData.bridge = DataUiBridge
        // Eagerly initialize every ShardedSnapshotMap owner on
        // main before first composition (v1.2.385 crash:
        // HeroCarousel read ImdbRatings.resolved in a pager
        // subcomposition whose snapshot predated the shard
        // state records, throwing "Reading a state that was
        // created after the snapshot was taken"). Creating
        // the 512-shard maps here guarantees their records
        // predate every composition snapshot. Sharded reads
        // also retry in a fresh snapshot as a second guard.
        arrayOf(
            com.neo.novastream.data.ImdbRatings.resolved,
            com.neo.novastream.data.TmdbRatings.resolved,
            com.neo.novastream.data.ChannelLogos.resolved,
            com.neo.novastream.data.TitleCardColors.resolved,
            com.neo.novastream.data.ArtRecordSnapshot.records,
        )
        // Canonical Art Record batch 2/6: publish persisted
        // records to the UI snapshot before Home paints.
        com.neo.novastream.data.ArtRecordResolver.preload(this)
        AppLog.init(this)
        // Diagnostics.init once in NovaApplication (120Hz:
        // duplicate did package IPC + reset enabled).
        runCatching {
            val thread = android.os.HandlerThread(
                "streamora-frame-metrics",
            ).apply { start() }
            frameMetricsThread = thread
            window.addOnFrameMetricsAvailableListener(
                frameMetricsListener,
                android.os.Handler(thread.looper),
            )
        }
        PlaybackTuning.memoryClassMb = memoryClassMb(this)
        // Launcher shortcut / notification deep link (Batch D).
        vm.onDeepLink(DeepLink.fromIntent(intent))
        // Defensive: edge-to-edge must never take the app down at startup.
        runCatching { enableEdgeToEdge() }
        // 120Hz vote before first frame: applying after
        // NovaApp composed ran splash/first scroll at the
        // system vote, then switched mode mid-composition.
        com.neo.novastream.ui.RefreshRate.apply(
            this,
            com.neo.novastream.ui.RefreshRate.savedOption(this),
        )
        runCatching {
            val stats = androidx.metrics.performance.JankStats
                .createAndTrack(window) { frameData ->
                    com.neo.novastream.data.PerformanceEngine
                        .noteJankFrame(
                            isJank = frameData.isJank,
                            states = frameData.states.associate {
                                it.key to it.value
                            },
                        )
                    TraceCapture.noteJankFrame(
                        isJank = frameData.isJank,
                        scrolling = frameData.states.any {
                            it.key == "scrolling" &&
                                it.value == "true"
                        },
                    )
                }
            stats.isTrackingEnabled = true
            jankStats = stats
            // State tags live on the window hierarchy holder
            // (metrics-performance 1.0.0 API).
            val stateHolder = androidx.metrics.performance
                .PerformanceMetricsState
                .getHolderForHierarchy(window.decorView)
            com.neo.novastream.data.PerformanceEngine
                .jankStateSink = { key, value ->
                    stateHolder.state?.putState(key, value)
                }
        }
        setContent {
            val vm: AppViewModel = viewModel()
            Box(modifier = Modifier.fillMaxSize()) {
                NovaApp(vm)
                // Premium toast overlay above every screen (v1.2.106).
                NovaToastHost()
            }
        }
        // After first frame + idle (4s fallback): Cast init
        // must not compete with cold composition/scroll.
        runWhenIdle(fallbackMs = 4_000, minDelayMs = 3_500) {
            initCastDeferred()
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // singleTop: shortcut/notification taps land here.
        vm.onDeepLink(DeepLink.fromIntent(intent))
    }

    override fun onResume() {
        super.onResume()
        runCatching {
            val pm = getSystemService(
                android.os.PowerManager::class.java,
            )
            com.neo.novastream.data.PerformanceEngine
                .noteEnvironment(
                    batterySaver = pm.isPowerSaveMode,
                    lowMemory = false,
                )
        }
        // Auto-pop the update dialog on foreground when a newer
        // version exists (manual check in Settings also remains).
        // Staged (v1.2.227 audit B): first check waits for
        // first-frame/idle instead of landing in the cold-init
        // herd, and rapid resume cycles (dialogs, PiP, split
        // screen) coalesce instead of stacking delayed checks.
        // The dialog state itself lives in the ViewModel, so a
        // coalesced resume never loses a known update.
        val nowMs = System.currentTimeMillis()
        if (nowMs - updateCheckForwardedAtMs >= 30_000L) {
            updateCheckForwardedAtMs = nowMs
            if (castInitDone) {
                vm.checkForUpdatesOnForeground()
            } else {
                runWhenIdle(fallbackMs = 4_000, minDelayMs = 3_500) {
                    vm.checkForUpdatesOnForeground()
                }
            }
        }
        // Kill any stale auto-enter PiP params when browsing: PiP must
        // never trigger outside an actively playing player.
        if (!PlayerHolder.playerActive &&
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
        ) {
            runCatching {
                setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .setAutoEnterEnabled(false)
                        .build()
                )
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Memory pressure defers heavy background lanes;
        // cleared on next resume (trim re-fires if the
        // pressure is still real).
        if (level >=
            android.content.ComponentCallbacks2
                .TRIM_MEMORY_RUNNING_LOW
        ) {
            com.neo.novastream.data.PerformanceEngine
                .noteEnvironment(lowMemory = true)
        }
    }

    override fun onDestroy() {
        runCatching {
            window.removeOnFrameMetricsAvailableListener(
                frameMetricsListener,
            )
        }
        frameMetricsThread?.quitSafely()
        frameMetricsThread = null
        // Stop JankStats + drop the state sink so it can
        // never retain this activity's window.
        runCatching { jankStats?.isTrackingEnabled = false }
        jankStats = null
        com.neo.novastream.data.PerformanceEngine
            .jankStateSink = null
        super.onDestroy()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (CatalogQuery.shouldAutoPip(
                playerActive = PlayerHolder.playerActive,
                isPlaying = PlayerHolder.isPlaying,
                autoPipEnabled = PlayerHolder.autoPipEnabled,
                alreadyInPip = isInPictureInPictureMode,
            )
        ) {
            runCatching {
                enterPictureInPictureMode(
                    // Params from the player carry aspect ratio +
                    // remote actions (play/pause, ±10s).
                    PlayerHolder.pipParams
                        ?: PictureInPictureParams.Builder()
                            .setAspectRatio(Rational(16, 9))
                            .build()
                )
            }
        } else if (android.os.Build.VERSION.SDK_INT >=
            android.os.Build.VERSION_CODES.S
        ) {
            runCatching {
                setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .setAutoEnterEnabled(false)
                        .build()
                )
            }
        }
    }
}
