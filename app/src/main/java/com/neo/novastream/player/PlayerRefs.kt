package com.neo.novastream.player

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.Tracks
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.Category
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.EpisodeSegments
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SubtitleSearch
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherSession

/**
 * Parameter object for the extracted player UI / Watch Together
 * sections (structural split, v1.2.211). Mutable properties are
 * backed by the exact same remembered state objects PlayerScreen
 * owns, so reads/writes, snapshot observation and every visual /
 * playback behaviour are unchanged; vals are a per-recomposition
 * snapshot of the screen parameters and local helpers.
 */
@androidx.media3.common.util.UnstableApi
internal class PlayerRefs(
    private val subtitleDelayMsState: MutableLongState,
    private val useDelayProcessorState: MutableState<Boolean>,
    private val rebuildResumeMsState: MutableLongState,
    private val isPlayingState: MutableState<Boolean>,
    private val isBufferingState: MutableState<Boolean>,
    private val errorTextState: MutableState<String?>,
    private val positionMsState: MutableLongState,
    private val durationMsState: MutableLongState,
    private val showControlsState: MutableState<Boolean>,
    private val controlsShownAtMsState: MutableLongState,
    private val lockedState: MutableState<Boolean>,
    private val inPipState: MutableState<Boolean>,
    private val resizeModeState: MutableIntState,
    private val speedState: MutableFloatState,
    private val showSpeedDialogState: MutableState<Boolean>,
    private val showAudioDialogState: MutableState<Boolean>,
    private val showSubtitleDialogState: MutableState<Boolean>,
    private val showInfoDialogState: MutableState<Boolean>,
    private val tracksState: MutableState<Tracks?>,
    private val gestureHintState: MutableState<String?>,
    private val swipeKindState: MutableState<String?>,
    private val swipeFractionState: MutableFloatState,
    private val swipeActiveState: MutableState<Boolean>,
    private val showMoreDialogState: MutableState<Boolean>,
    private val showKeypadState: MutableState<Boolean>,
    private val showSleepDialogState: MutableState<Boolean>,
    private val showEqDialogState: MutableState<Boolean>,
    private val sleepEndsAtState: MutableLongState,
    private val statsOnState: MutableState<Boolean>,
    private val autoNextCountdownState: MutableIntState,
    private val eqPresetState: MutableState<String>,
    private val dialogueBoostState: MutableState<Boolean>,
    private val sleepAtEpisodeEndState: MutableState<Boolean>,
    private val showQualityDialogState: MutableState<Boolean>,
    private val pinchZoomState: MutableFloatState,
    private val pinchPanXState: MutableFloatState,
    private val pinchPanYState: MutableFloatState,
    private val equalizerState: MutableState<android.media.audiofx.Equalizer?>,
    private val scrubbingState: MutableState<Boolean>,
    private val scrubValueState: MutableFloatState,
    private val bufferedMsState: MutableLongState,
    private val playbackEndedState: MutableState<Boolean>,
    private val aspectToastState: MutableState<Pair<String, String>?>,
    private val audioDelayMsState: MutableLongState,
    private val showAudioDelayDialogState: MutableState<Boolean>,
    private val subtitleSizeSpState: MutableIntState,
    private val subtitleColorNameState: MutableState<String>,
    private val subtitleBackgroundOnState: MutableState<Boolean>,
    private val subtitleBoldOnState: MutableState<Boolean>,
    private val subtitleOutlineOnState: MutableState<Boolean>,
    private val showSubtitleSearchState: MutableState<Boolean>,
    private val subtitleLanguageState: MutableState<String>,
    private val subtitleResultsState: MutableState<List<SubtitleSearch.Result>>,
    private val subtitleStatusState: MutableState<String>,
    private val subtitleBusyState: MutableState<Boolean>,
    private val showWatchTogetherState: MutableState<Boolean>,
    private val activePlaybackUrlState: MutableState<String>,
    private val recoveryAttemptState: MutableIntState,
    private val localStoppedForHandoffState: MutableState<Boolean>,
    private val handoffResumeMsState: MutableLongState,
    private val droppedFramesTotalState: MutableIntState,
    private val bandwidthKbpsState: MutableIntState,
    private val appliedSubtitleUriState: MutableState<String>,
    private val appliedSubtitleLabelState: MutableState<String>,
    private val appliedSubtitleSourceState: MutableState<String>,
    private val externalCueTextState: MutableState<String>,
    private val externalActiveState: MutableState<Boolean>,
    private val castActiveState: MutableState<Boolean>,
    private val castTokenState: MutableState<CastGate.Token?>,
    private val castTitleMismatchState: MutableState<Boolean>,
    private val dlnaTitleMismatchState: MutableState<Boolean>,
    private val showCastDialogState: MutableState<Boolean>,
    private val castStatusState: MutableState<String>,
    private val castVolumeState: MutableFloatState,
    private val castPlayingState: MutableState<Boolean>,
    private val dlnaDevicesState: MutableState<List<Dlna.Device>>,
    private val dlnaDeviceState: MutableState<Dlna.Device?>,
    private val dlnaPositionMsState: MutableLongState,
    private val dlnaDurationMsState: MutableLongState,
    private val dlnaStatusState: MutableState<String>,
    private val dlnaDiagnosticsState: MutableState<String>,
    private val dlnaBusyState: MutableState<Boolean>,
    private val dlnaVolumeState: MutableFloatState,
    private val dlnaPlayingState: MutableState<Boolean>,
    private val dlnaSeekBusyState: MutableState<Boolean>,
    private val showDlnaDiagnosticsState: MutableState<Boolean>,
    private val lastSubtitleUrlState: MutableState<String>,
    private val lastSubtitleLanguageState: MutableState<String>,
    private val epgProgramsState: MutableState<List<EpgProgram>>,
    private val showChannelDrawerState: MutableState<Boolean>,
    private val catchupChannelState: MutableState<StreamItem?>,
    private val catchupProgramsState: MutableState<List<EpgProgram>?>,
    private val skipSegmentsState: MutableState<EpisodeSegments?>,
    val context: android.content.Context,
    val activity: android.app.Activity?,
    val session: PlayerSessionState,
    val player: ExoPlayer,
    val haptics: androidx.compose.ui.hapticfeedback.HapticFeedback,
    val playerScope: kotlinx.coroutines.CoroutineScope,
    val delayPrefs: android.content.SharedPreferences,
    val delayKey: String,
    val audioDelayProcessor: AudioDelayProcessor,
    val wtSession: WatchTogetherSession.State,
    val currentLiveItem: StreamItem?,
    val saveContinueState: androidx.compose.runtime.State<(Long, Long) -> Unit>,
    val isLive: Boolean,
    val exitPlayer: () -> Unit,
    val audioManager: android.media.AudioManager,
    val subtitleLauncher: androidx.activity.result.ActivityResultLauncher<Array<String>>,
    val request: PlayRequest,
    val settings: AppSettings,
    val liveChannels: List<StreamItem>,
    val liveCategories: List<Category>,
    val favoriteLiveIds: Set<String>,
    val recentLiveIds: List<String>,
    val onPlayRequest: (PlayRequest) -> Unit,
    val onLastChannel: () -> Unit,
    val onDownload: (PlayRequest) -> Unit,
    val onFetchEpg: suspend (String) -> List<EpgProgram>,
    val onWatchTogetherSwitch: suspend (WatchTogether.Identity, PlayRequest, Long) -> PlayRequest?,
    val onSelectChannel: (StreamItem) -> Unit,
    val onToggleFavoriteChannel: (StreamItem) -> Unit,
    val onCatchupProgram: (StreamItem, EpgProgram) -> Boolean,
    val onStartOver: (StreamItem, List<EpgProgram>) -> Boolean,
    val onGoLive: () -> Boolean,
    val onToggleBackgroundAudio: (Boolean) -> Unit,
    val onToggleDlnaArabicSubtitles: (Boolean) -> Unit,
    val onPersistAudio: (String, Boolean) -> Unit,
    private val saveSessionFn: ((PlayerSessionState) -> PlayerSessionState) -> Unit,
    private val transportClickAllowedFn: () -> Boolean,
    private val persistSubtitleStyleFn: () -> Unit,
    private val claimCastFn: (CastOwnership.Owner, Boolean) -> CastGate.Token,
    private val markPendingCastNavFn: () -> Unit,
    private val navEpisodeFn: (Int) -> Unit,
    private val navZapFn: (Int) -> Unit,
    private val navZapIndexFn: (Int) -> Unit,
    private val releaseCastFn: (CastGate.Token?) -> Unit,
    private val castGateHeldFn: () -> Boolean,
    private val dlnaArabicSrtBytesFn: suspend () -> ByteArray?,
    private val requestDlnaSeekFn: (Long) -> Unit,
    private val requestDlnaSeekByFn: (Long) -> Unit,
    private val toggleDlnaPlayPauseFn: () -> Unit,
    private val toggleCastPlayPauseFn: () -> Unit,
    private val transportSeekByFn: (Long) -> Unit,
    private val transportSeekToFn: (Long) -> Unit,
    private val exactPhoneSeekToFn: (Long, Long) -> Unit,
    private val loadPlaybackUrlFn: (String, Long, String?) -> Unit,
    private val recoveryResumeMsFn: () -> Long,
    private val stopLocalForHandoffFn: (String) -> Boolean,
    private val applyOnlineSubtitleFn: suspend (SubtitleSearch.Result) -> Boolean,
    private val setSubtitleDelayFn: (Long) -> Unit,
    private val currentPersistProgressFn: () -> Pair<Long, Long>,
    private val takeScreenshotFn: () -> Unit,
) {
    var subtitleDelayMs: Long
        get() = subtitleDelayMsState.longValue
        set(value) { subtitleDelayMsState.longValue = value }
    var useDelayProcessor: Boolean
        get() = useDelayProcessorState.value
        set(value) { useDelayProcessorState.value = value }
    var rebuildResumeMs: Long
        get() = rebuildResumeMsState.longValue
        set(value) { rebuildResumeMsState.longValue = value }
    var isPlaying: Boolean
        get() = isPlayingState.value
        set(value) { isPlayingState.value = value }
    var isBuffering: Boolean
        get() = isBufferingState.value
        set(value) { isBufferingState.value = value }
    var errorText: String?
        get() = errorTextState.value
        set(value) { errorTextState.value = value }
    var positionMs: Long
        get() = positionMsState.longValue
        set(value) { positionMsState.longValue = value }
    var durationMs: Long
        get() = durationMsState.longValue
        set(value) { durationMsState.longValue = value }
    var showControls: Boolean
        get() = showControlsState.value
        set(value) { showControlsState.value = value }
    var controlsShownAtMs: Long
        get() = controlsShownAtMsState.longValue
        set(value) { controlsShownAtMsState.longValue = value }
    var locked: Boolean
        get() = lockedState.value
        set(value) { lockedState.value = value }
    var inPip: Boolean
        get() = inPipState.value
        set(value) { inPipState.value = value }
    var resizeMode: Int
        get() = resizeModeState.intValue
        set(value) { resizeModeState.intValue = value }
    var speed: Float
        get() = speedState.floatValue
        set(value) { speedState.floatValue = value }
    var showSpeedDialog: Boolean
        get() = showSpeedDialogState.value
        set(value) { showSpeedDialogState.value = value }
    var showAudioDialog: Boolean
        get() = showAudioDialogState.value
        set(value) { showAudioDialogState.value = value }
    var showSubtitleDialog: Boolean
        get() = showSubtitleDialogState.value
        set(value) { showSubtitleDialogState.value = value }
    var showInfoDialog: Boolean
        get() = showInfoDialogState.value
        set(value) { showInfoDialogState.value = value }
    var tracks: Tracks?
        get() = tracksState.value
        set(value) { tracksState.value = value }
    var gestureHint: String?
        get() = gestureHintState.value
        set(value) { gestureHintState.value = value }
    var swipeKind: String?
        get() = swipeKindState.value
        set(value) { swipeKindState.value = value }
    var swipeFraction: Float
        get() = swipeFractionState.floatValue
        set(value) { swipeFractionState.floatValue = value }
    var swipeActive: Boolean
        get() = swipeActiveState.value
        set(value) { swipeActiveState.value = value }
    var showMoreDialog: Boolean
        get() = showMoreDialogState.value
        set(value) { showMoreDialogState.value = value }
    var showKeypad: Boolean
        get() = showKeypadState.value
        set(value) { showKeypadState.value = value }
    var showSleepDialog: Boolean
        get() = showSleepDialogState.value
        set(value) { showSleepDialogState.value = value }
    var showEqDialog: Boolean
        get() = showEqDialogState.value
        set(value) { showEqDialogState.value = value }
    var sleepEndsAt: Long
        get() = sleepEndsAtState.longValue
        set(value) { sleepEndsAtState.longValue = value }
    var statsOn: Boolean
        get() = statsOnState.value
        set(value) { statsOnState.value = value }
    var autoNextCountdown: Int
        get() = autoNextCountdownState.intValue
        set(value) { autoNextCountdownState.intValue = value }
    var eqPreset: String
        get() = eqPresetState.value
        set(value) { eqPresetState.value = value }
    var dialogueBoost: Boolean
        get() = dialogueBoostState.value
        set(value) { dialogueBoostState.value = value }
    var sleepAtEpisodeEnd: Boolean
        get() = sleepAtEpisodeEndState.value
        set(value) { sleepAtEpisodeEndState.value = value }
    var showQualityDialog: Boolean
        get() = showQualityDialogState.value
        set(value) { showQualityDialogState.value = value }
    var pinchZoom: Float
        get() = pinchZoomState.floatValue
        set(value) { pinchZoomState.floatValue = value }
    var pinchPanX: Float
        get() = pinchPanXState.floatValue
        set(value) { pinchPanXState.floatValue = value }
    var pinchPanY: Float
        get() = pinchPanYState.floatValue
        set(value) { pinchPanYState.floatValue = value }
    var equalizer: android.media.audiofx.Equalizer?
        get() = equalizerState.value
        set(value) { equalizerState.value = value }
    var scrubbing: Boolean
        get() = scrubbingState.value
        set(value) { scrubbingState.value = value }
    var scrubValue: Float
        get() = scrubValueState.floatValue
        set(value) { scrubValueState.floatValue = value }
    var bufferedMs: Long
        get() = bufferedMsState.longValue
        set(value) { bufferedMsState.longValue = value }
    var playbackEnded: Boolean
        get() = playbackEndedState.value
        set(value) { playbackEndedState.value = value }
    var aspectToast: Pair<String, String>?
        get() = aspectToastState.value
        set(value) { aspectToastState.value = value }
    var audioDelayMs: Long
        get() = audioDelayMsState.longValue
        set(value) { audioDelayMsState.longValue = value }
    var showAudioDelayDialog: Boolean
        get() = showAudioDelayDialogState.value
        set(value) { showAudioDelayDialogState.value = value }
    var subtitleSizeSp: Int
        get() = subtitleSizeSpState.intValue
        set(value) { subtitleSizeSpState.intValue = value }
    var subtitleColorName: String
        get() = subtitleColorNameState.value
        set(value) { subtitleColorNameState.value = value }
    var subtitleBackgroundOn: Boolean
        get() = subtitleBackgroundOnState.value
        set(value) { subtitleBackgroundOnState.value = value }
    var subtitleBoldOn: Boolean
        get() = subtitleBoldOnState.value
        set(value) { subtitleBoldOnState.value = value }
    var subtitleOutlineOn: Boolean
        get() = subtitleOutlineOnState.value
        set(value) { subtitleOutlineOnState.value = value }
    var showSubtitleSearch: Boolean
        get() = showSubtitleSearchState.value
        set(value) { showSubtitleSearchState.value = value }
    var subtitleLanguage: String
        get() = subtitleLanguageState.value
        set(value) { subtitleLanguageState.value = value }
    var subtitleResults: List<SubtitleSearch.Result>
        get() = subtitleResultsState.value
        set(value) { subtitleResultsState.value = value }
    var subtitleStatus: String
        get() = subtitleStatusState.value
        set(value) { subtitleStatusState.value = value }
    var subtitleBusy: Boolean
        get() = subtitleBusyState.value
        set(value) { subtitleBusyState.value = value }
    var showWatchTogether: Boolean
        get() = showWatchTogetherState.value
        set(value) { showWatchTogetherState.value = value }
    var activePlaybackUrl: String
        get() = activePlaybackUrlState.value
        set(value) { activePlaybackUrlState.value = value }
    var recoveryAttempt: Int
        get() = recoveryAttemptState.intValue
        set(value) { recoveryAttemptState.intValue = value }
    var localStoppedForHandoff: Boolean
        get() = localStoppedForHandoffState.value
        set(value) { localStoppedForHandoffState.value = value }
    var handoffResumeMs: Long
        get() = handoffResumeMsState.longValue
        set(value) { handoffResumeMsState.longValue = value }
    var droppedFramesTotal: Int
        get() = droppedFramesTotalState.intValue
        set(value) { droppedFramesTotalState.intValue = value }
    var bandwidthKbps: Int
        get() = bandwidthKbpsState.intValue
        set(value) { bandwidthKbpsState.intValue = value }
    var appliedSubtitleUri: String
        get() = appliedSubtitleUriState.value
        set(value) { appliedSubtitleUriState.value = value }
    var appliedSubtitleLabel: String
        get() = appliedSubtitleLabelState.value
        set(value) { appliedSubtitleLabelState.value = value }
    var appliedSubtitleSource: String
        get() = appliedSubtitleSourceState.value
        set(value) { appliedSubtitleSourceState.value = value }
    var externalCueText: String
        get() = externalCueTextState.value
        set(value) { externalCueTextState.value = value }
    var externalActive: Boolean
        get() = externalActiveState.value
        set(value) { externalActiveState.value = value }
    var castActive: Boolean
        get() = castActiveState.value
        set(value) { castActiveState.value = value }
    var castToken: CastGate.Token?
        get() = castTokenState.value
        set(value) { castTokenState.value = value }
    var castTitleMismatch: Boolean
        get() = castTitleMismatchState.value
        set(value) { castTitleMismatchState.value = value }
    var dlnaTitleMismatch: Boolean
        get() = dlnaTitleMismatchState.value
        set(value) { dlnaTitleMismatchState.value = value }
    var showCastDialog: Boolean
        get() = showCastDialogState.value
        set(value) { showCastDialogState.value = value }
    var castStatus: String
        get() = castStatusState.value
        set(value) { castStatusState.value = value }
    var castVolume: Float
        get() = castVolumeState.floatValue
        set(value) { castVolumeState.floatValue = value }
    var castPlaying: Boolean
        get() = castPlayingState.value
        set(value) { castPlayingState.value = value }
    var dlnaDevices: List<Dlna.Device>
        get() = dlnaDevicesState.value
        set(value) { dlnaDevicesState.value = value }
    var dlnaDevice: Dlna.Device?
        get() = dlnaDeviceState.value
        set(value) { dlnaDeviceState.value = value }
    var dlnaPositionMs: Long
        get() = dlnaPositionMsState.longValue
        set(value) { dlnaPositionMsState.longValue = value }
    var dlnaDurationMs: Long
        get() = dlnaDurationMsState.longValue
        set(value) { dlnaDurationMsState.longValue = value }
    var dlnaStatus: String
        get() = dlnaStatusState.value
        set(value) { dlnaStatusState.value = value }
    var dlnaDiagnostics: String
        get() = dlnaDiagnosticsState.value
        set(value) { dlnaDiagnosticsState.value = value }
    var dlnaBusy: Boolean
        get() = dlnaBusyState.value
        set(value) { dlnaBusyState.value = value }
    var dlnaVolume: Float
        get() = dlnaVolumeState.floatValue
        set(value) { dlnaVolumeState.floatValue = value }
    var dlnaPlaying: Boolean
        get() = dlnaPlayingState.value
        set(value) { dlnaPlayingState.value = value }
    var dlnaSeekBusy: Boolean
        get() = dlnaSeekBusyState.value
        set(value) { dlnaSeekBusyState.value = value }
    var showDlnaDiagnostics: Boolean
        get() = showDlnaDiagnosticsState.value
        set(value) { showDlnaDiagnosticsState.value = value }
    var lastSubtitleUrl: String
        get() = lastSubtitleUrlState.value
        set(value) { lastSubtitleUrlState.value = value }
    var lastSubtitleLanguage: String
        get() = lastSubtitleLanguageState.value
        set(value) { lastSubtitleLanguageState.value = value }
    var epgPrograms: List<EpgProgram>
        get() = epgProgramsState.value
        set(value) { epgProgramsState.value = value }
    var showChannelDrawer: Boolean
        get() = showChannelDrawerState.value
        set(value) { showChannelDrawerState.value = value }
    var catchupChannel: StreamItem?
        get() = catchupChannelState.value
        set(value) { catchupChannelState.value = value }
    var catchupPrograms: List<EpgProgram>?
        get() = catchupProgramsState.value
        set(value) { catchupProgramsState.value = value }
    var skipSegments: EpisodeSegments?
        get() = skipSegmentsState.value
        set(value) { skipSegmentsState.value = value }
    fun saveSession(transform: (PlayerSessionState) -> PlayerSessionState) =
        saveSessionFn(transform)
    fun transportClickAllowed(): Boolean = transportClickAllowedFn()
    fun persistSubtitleStyle() = persistSubtitleStyleFn()
    fun claimCast(owner: CastOwnership.Owner, mismatch: Boolean = false): CastGate.Token =
        claimCastFn(owner, mismatch)
    fun markPendingCastNav() = markPendingCastNavFn()
    fun navEpisode(delta: Int) = navEpisodeFn(delta)
    fun navZap(delta: Int) = navZapFn(delta)
    fun navZapIndex(index: Int) = navZapIndexFn(index)
    fun releaseCast(token: CastGate.Token? = castToken) = releaseCastFn(token)
    fun castGateHeld(): Boolean = castGateHeldFn()
    suspend fun dlnaArabicSrtBytes(): ByteArray? = dlnaArabicSrtBytesFn()
    fun requestDlnaSeek(rawTargetMs: Long) = requestDlnaSeekFn(rawTargetMs)
    fun requestDlnaSeekBy(deltaMs: Long) = requestDlnaSeekByFn(deltaMs)
    fun toggleDlnaPlayPause() = toggleDlnaPlayPauseFn()
    fun toggleCastPlayPause() = toggleCastPlayPauseFn()
    fun transportSeekBy(deltaMs: Long) = transportSeekByFn(deltaMs)
    fun transportSeekTo(targetMs: Long) = transportSeekToFn(targetMs)
    fun exactPhoneSeekTo(targetMs: Long, toleranceMs: Long = 750L) =
        exactPhoneSeekToFn(targetMs, toleranceMs)
    fun loadPlaybackUrl(url: String, resumeMs: Long, hint: String? = null) =
        loadPlaybackUrlFn(url, resumeMs, hint)
    fun recoveryResumeMs(): Long = recoveryResumeMsFn()
    fun stopLocalForHandoff(what: String): Boolean = stopLocalForHandoffFn(what)
    suspend fun applyOnlineSubtitle(result: SubtitleSearch.Result): Boolean =
        applyOnlineSubtitleFn(result)
    fun setSubtitleDelay(newMs: Long) = setSubtitleDelayFn(newMs)
    fun currentPersistProgress(): Pair<Long, Long> = currentPersistProgressFn()
    fun takeScreenshot() = takeScreenshotFn()
}
