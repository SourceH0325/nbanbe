package com.example.nbanbe.engine

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.example.nbanbe.data.BrowserSettings
import com.example.nbanbe.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class MediaPlaybackState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val title: String = "YouTube",
    val artist: String = "",
    val videoId: String = "",
    val durationSeconds: Double = 0.0,
    val positionSeconds: Double = 0.0,
    val isWatchPage: Boolean = false,
    val isShortsPage: Boolean = false
)

data class BrowserNavigationState(
    val currentUrl: String = GeckoEngineManager.DEFAULT_YOUTUBE_URL,
    val pageTitle: String = "YouTube",
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val isFullscreenVideo: Boolean = false,
    val hasPopupSession: Boolean = false
)

enum class DebugLogLevel { INFO, STAGE, WARN, ERROR }

data class DebugLogEntry(
    val id: Long,
    val timestampMillis: Long,
    val elapsedMs: Long?,
    val level: DebugLogLevel,
    val tag: String,
    val message: String
)

data class VideoLoadStage(
    val name: String,
    val elapsedMs: Long
)

data class DebugMonitorState(
    val videoId: String = "",
    val currentStage: String = "대기",
    val totalLoadMs: Long? = null,
    val resolution: String = "-",
    val readyState: Int = 0,
    val networkState: Int = 0,
    val bufferedSeconds: Double = 0.0,
    val isAdShowing: Boolean = false,
    val errorCount: Int = 0,
    val stages: List<VideoLoadStage> = emptyList(),
    val logs: List<DebugLogEntry> = emptyList()
)

data class WebChoiceOption(
    val id: String,
    val label: String,
    val selected: Boolean,
    val disabled: Boolean,
    val isGroupHeader: Boolean = false,
    val isSeparator: Boolean = false,
    val indent: Boolean = false
)

sealed class WebPromptRequest {
    data class Choice(
        val title: String,
        val message: String,
        val isMultiple: Boolean,
        val items: List<WebChoiceOption>,
        val onConfirmIds: (List<String>) -> Unit,
        val onDismiss: () -> Unit
    ) : WebPromptRequest()

    data class Alert(
        val title: String,
        val message: String,
        val onDismiss: () -> Unit
    ) : WebPromptRequest()

    data class Confirm(
        val title: String,
        val message: String,
        val onConfirm: (Boolean) -> Unit,
        val onDismiss: () -> Unit
    ) : WebPromptRequest()

    data class TextInput(
        val title: String,
        val message: String,
        val defaultValue: String,
        val onConfirm: (String) -> Unit,
        val onDismiss: () -> Unit
    ) : WebPromptRequest()
}

class GeckoEngineManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val adBlockerProvider: AdBlockerProvider = RemoteAdBlockerProvider()
) {
    companion object {
        private const val TAG = "GeckoEngineManager"
        const val DEFAULT_YOUTUBE_URL = "https://m.youtube.com"
        private const val CUSTOMIZER_ID = "yt_customizer@nbanbe.example.com"
        private const val CUSTOMIZER_URI = "resource://android/assets/extensions/yt_customizer/"
        private const val CUSTOMIZER_NATIVE_APP = "yt_customizer"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    val runtime: GeckoRuntime by lazy {
        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(true)
            .consoleOutput(false)
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
            .automaticFontSizeAdjustment(true)
            .build()
        GeckoRuntime.create(context.applicationContext, runtimeSettings)
    }

    private var mainSession: GeckoSession? = null
    private var miniPlayerSession: GeckoSession? = null
    private var miniWatchUrl: String? = null
    private var miniCanGoBack: Boolean = false
    private var miniCanGoForward: Boolean = false
    private var lastNonWatchUrl: String = DEFAULT_YOUTUBE_URL
    private var popupSession: GeckoSession? = null
    private var activeGeckoMediaSession: MediaSession? = null
    private var customizerPort: WebExtension.Port? = null
    private var isInitialized = false
    private var lastCrashRecoveryAtMs: Long = 0L
    private var consecutiveCrashRecoveries: Int = 0
    @Volatile
    private var lastPlayingAtMs: Long = 0L
    @Volatile
    private var isExplicitlyPausedByUser: Boolean = false
    @Volatile
    private var lastGoBackAtMs: Long = 0L
    @Volatile
    private var isDebugOverlayEnabled: Boolean = false
    private var nextDebugLogId: Long = 1L
    @Volatile
    var isInPipMode: Boolean = false
    @Volatile
    var userPauseGeneration: Long = 0L
        private set
    @Volatile
    private var isBackgroundModeActive: Boolean = false
    @Volatile
    private var isVideoOnlyModeActive: Boolean = false
    @Volatile
    private var videoOnlyTargetUrl: String? = null

    var onShareRequested: ((title: String, url: String) -> Unit)? = null
    var onOpenSettingsRequested: (() -> Unit)? = null
    var onExternalUrlRequested: ((url: String) -> Unit)? = null

    private val _activeSession = MutableStateFlow<GeckoSession?>(null)
    val activeSession: StateFlow<GeckoSession?> = _activeSession.asStateFlow()

    private val _miniSession = MutableStateFlow<GeckoSession?>(null)
    val miniSession: StateFlow<GeckoSession?> = _miniSession.asStateFlow()

    // Newly opened GeckoSession covered with #0F0F0F until first contentful paint (eliminates white flash)
    private val _obscuredSession = MutableStateFlow<GeckoSession?>(null)
    val obscuredSession: StateFlow<GeckoSession?> = _obscuredSession.asStateFlow()
    private var obscuredSessionLoadedRealPage = false
    private var obscuredFallbackRunnable: Runnable? = null
    private var lastAppliedAdBlockerEnabled: Boolean? = null

    private val _navigationState = MutableStateFlow(BrowserNavigationState())
    val navigationState: StateFlow<BrowserNavigationState> = _navigationState.asStateFlow()

    private val _mediaState = MutableStateFlow(MediaPlaybackState())
    val mediaState: StateFlow<MediaPlaybackState> = _mediaState.asStateFlow()

    private val _isUpdatingExtension = MutableStateFlow(false)
    val isUpdatingExtension: StateFlow<Boolean> = _isUpdatingExtension.asStateFlow()

    private val _debugState = MutableStateFlow(DebugMonitorState())
    val debugState: StateFlow<DebugMonitorState> = _debugState.asStateFlow()

    private val _sleepTimerRemainingSeconds = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingSeconds: StateFlow<Long?> = _sleepTimerRemainingSeconds.asStateFlow()
    private var sleepTimerJob: Job? = null

    private val _activePrompt = MutableStateFlow<WebPromptRequest?>(null)
    val activePrompt: StateFlow<WebPromptRequest?> = _activePrompt.asStateFlow()
    private var activePromptDismissAction: (() -> Unit)? = null

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes <= 0) {
            _sleepTimerRemainingSeconds.value = null
            return
        }
        val totalSeconds = minutes * 60L
        _sleepTimerRemainingSeconds.value = totalSeconds
        sleepTimerJob = scope.launch {
            var remaining = totalSeconds
            while (remaining > 0L) {
                delay(1000L)
                remaining -= 1L
                _sleepTimerRemainingSeconds.value = remaining
            }
            _sleepTimerRemainingSeconds.value = null
            pause()
            appendDebugLog(DebugLogLevel.INFO, "SLEEP", "취침 타이머 종료 → 재생 일시정지")
        }
    }

    fun clearDebugLogs() {
        _debugState.update {
            it.copy(
                errorCount = 0,
                stages = emptyList(),
                logs = emptyList()
            )
        }
    }

    private fun appendDebugLog(
        level: DebugLogLevel,
        tag: String,
        message: String,
        elapsedMs: Long? = null
    ) {
        if (!isDebugOverlayEnabled) return
        val entry = DebugLogEntry(
            id = nextDebugLogId++,
            timestampMillis = System.currentTimeMillis(),
            elapsedMs = elapsedMs,
            level = level,
            tag = tag,
            message = message
        )
        _debugState.update { cur ->
            val updatedLogs = (cur.logs + entry).takeLast(60)
            cur.copy(
                errorCount = if (level == DebugLogLevel.ERROR) cur.errorCount + 1 else cur.errorCount,
                logs = updatedLogs
            )
        }
    }

    fun initialize(initialUrl: String? = null) {
        if (isInitialized) {
            val existing = mainSession
            if (existing == null || !existing.isOpen) {
                val recovered = createConfiguredSession(isPopup = false)
                recovered.open(runtime)
                mainSession = recovered
                _activeSession.value = recovered
                recovered.loadUri(initialUrl?.takeIf { it.isNotBlank() } ?: DEFAULT_YOUTUBE_URL)
            } else {
                existing.setActive(true)
                if (!initialUrl.isNullOrBlank()) {
                    loadUrl(initialUrl)
                }
            }
            return
        }
        isInitialized = true

        val primary = createConfiguredSession(isPopup = false)
        primary.open(runtime)
        mainSession = primary
        markSessionObscuredUntilPaint(primary)
        _activeSession.value = primary

        registerExtensionPromptDelegate()
        installBuiltInCustomizer()
        observeSettingsForExtension()

        // Start loading YouTube immediately before running ad-blocker check.
        primary.loadUri(initialUrl?.takeIf { it.isNotBlank() } ?: DEFAULT_YOUTUBE_URL)

        // First-run users (no ad-blocker installed yet) get immediate installation within 1.5s;
        // existing installations defer remote update check 25s so cold start runs at full speed.
        scope.launch {
            val current = settingsRepository.getCurrentSettings()
            val delayMs = if (current.installedAdBlockerId.isBlank()) 1500L else 25000L
            delay(delayMs)
            ensureAdBlockerInstalled(forceCheck = false)
        }
    }

    private fun registerExtensionPromptDelegate() {
        runtime.webExtensionController.promptDelegate =
            object : WebExtensionController.PromptDelegate {
                override fun onInstallPromptRequest(
                    extension: WebExtension,
                    permissions: Array<out String>,
                    origins: Array<out String>
                ): GeckoResult<WebExtension.PermissionPromptResponse> {
                    Log.i(TAG, "Auto-approving extension install: ${extension.id}")
                    return GeckoResult.fromValue(
                        WebExtension.PermissionPromptResponse(
                            /* isPermissionsGranted = */ true,
                            /* isPrivateModeGranted = */ true
                        )
                    )
                }

                override fun onUpdatePrompt(
                    currentlyInstalled: WebExtension,
                    updatedExtension: WebExtension,
                    newPermissions: Array<out String>,
                    newOrigins: Array<out String>
                ): GeckoResult<AllowOrDeny> {
                    Log.i(TAG, "Auto-approving extension update: ${updatedExtension.id}")
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                }
            }
    }

    fun loadUrl(url: String) {
        closePopupSession()
        mainSession?.loadUri(url)
    }

    fun goHome() {
        // If watching a video in full screen, drop it into the mini player while opening Home!
        if (miniPlayerSession == null && (_mediaState.value.isWatchPage || _mediaState.value.isPlaying)) {
            enterMiniPlayer(DEFAULT_YOUTUBE_URL)
        } else {
            loadUrl(DEFAULT_YOUTUBE_URL)
        }
    }

    fun reload() {
        (_activeSession.value ?: mainSession)?.reload()
    }

    fun goBack(): Boolean {
        val popup = popupSession
        if (popup != null) {
            closePopupSession()
            return true
        }
        val currentUrl = _navigationState.value.currentUrl
        val isWatching = currentUrl.contains("/watch") || currentUrl.contains("/shorts/")
        val isPlayingNow = _mediaState.value.isPlaying || wasRecentlyPlaying(1500L)
        if (miniPlayerSession == null && isWatching && isPlayingNow) {
            // Drop active playing video smoothly into Mini Player without unloading /watch
            // so playback continues with zero pause and zero black YouTube overlay button.
            val targetUrl = lastNonWatchUrl.ifBlank { DEFAULT_YOUTUBE_URL }
            enterMiniPlayer(targetBrowseUrl = targetUrl, forceResume = true)
            return true
        }
        if (_navigationState.value.canGoBack) {
            lastGoBackAtMs = SystemClock.elapsedRealtime()
            mainSession?.goBack()
            return true
        }
        return false
    }

    fun closePopupSession() {
        val popup = popupSession ?: return
        dismissActivePrompt()
        popupSession = null
        popup.close()
        _activeSession.value = mainSession
        _navigationState.update { it.copy(hasPopupSession = false) }
    }

    fun exitFullscreen() {
        if (_navigationState.value.isFullscreenVideo) {
            mainSession?.exitFullScreen()
        }
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { block() }
        }
    }

    // -------------------------------------------------------------------------
    // Dual-Session Real YouTube In-App Mini Player
    // -------------------------------------------------------------------------
    fun enterMiniPlayer(
        targetBrowseUrl: String = DEFAULT_YOUTUBE_URL,
        forceResume: Boolean? = null
    ) {
        runOnMain {
            if (miniPlayerSession != null) {
                mainSession?.loadUri(targetBrowseUrl)
                return@runOnMain
            }

            val playingSession = mainSession ?: return@runOnMain
            dismissActivePrompt()
            val watchUrl = _navigationState.value.currentUrl
            miniCanGoBack = _navigationState.value.canGoBack
            miniCanGoForward = _navigationState.value.canGoForward
            val recentlyPlaying = (SystemClock.elapsedRealtime() - lastPlayingAtMs) < 2500L
            val wasPlaying = forceResume ?: (_mediaState.value.isPlaying || recentlyPlaying)

            // Create a fresh browsing session sharing the same persistent GeckoRuntime & cookies
            val browseSession = createConfiguredSession(isPopup = false)
            browseSession.open(runtime)
            markSessionObscuredUntilPaint(browseSession)
            browseSession.loadUri(targetBrowseUrl)

            miniPlayerSession = playingSession
            miniWatchUrl = watchUrl
            mainSession = browseSession

            _miniSession.value = playingSession
            _activeSession.value = browseSession
            _navigationState.update {
                it.copy(
                    currentUrl = targetBrowseUrl,
                    pageTitle = "YouTube",
                    canGoBack = false,
                    canGoForward = false
                )
            }

            playingSession.setActive(true)
            browseSession.setActive(true)

            setVideoOnlyMode(
                enabled = true,
                resumeIfPlaying = wasPlaying,
                targetUrl = watchUrl
            )

            if (wasPlaying) {
                val resumeGen = userPauseGeneration
                mainHandler.postDelayed({
                    if (miniPlayerSession === playingSession && userPauseGeneration == resumeGen) {
                        playingSession.setActive(true)
                        play()
                    }
                }, 150L)
                mainHandler.postDelayed({
                    if (miniPlayerSession === playingSession && userPauseGeneration == resumeGen) {
                        playingSession.setActive(true)
                        if (!_mediaState.value.isPlaying) {
                            play()
                        }
                    }
                }, 500L)
                mainHandler.postDelayed({
                    if (miniPlayerSession === playingSession && userPauseGeneration == resumeGen) {
                        playingSession.setActive(true)
                        if (!_mediaState.value.isPlaying) {
                            play()
                        }
                    }
                }, 950L)
            }
        }
    }

    fun expandMiniPlayer() {
        expandMiniPlayerInternal(keepVideoOnly = false)
    }

    /**
     * Promotes miniPlayerSession to mainSession while entering PiP WITHOUT sending
     * SET_VIDEO_ONLY_MODE(false), avoiding a video-only toggle race and gray/paused surface.
     */
    fun expandMiniPlayerForPip() {
        expandMiniPlayerInternal(keepVideoOnly = true)
    }

    private fun expandMiniPlayerInternal(keepVideoOnly: Boolean) {
        runOnMain {
            val mini = miniPlayerSession ?: return@runOnMain
            dismissActivePrompt()
            val oldBrowse = mainSession
            val watchUrl = miniWatchUrl
            val restoredCanGoBack = miniCanGoBack
            val restoredCanGoForward = miniCanGoForward
            val wasPlaying = _mediaState.value.isPlaying || wasRecentlyPlaying(2500L)

            miniPlayerSession = null
            miniWatchUrl = null
            miniCanGoBack = false
            miniCanGoForward = false
            _miniSession.value = null

            mainSession = mini
            _activeSession.value = mini
            mini.setActive(true)

            _navigationState.update {
                it.copy(
                    currentUrl = watchUrl ?: it.currentUrl,
                    pageTitle = _mediaState.value.title.ifBlank { "YouTube" },
                    canGoBack = restoredCanGoBack,
                    canGoForward = restoredCanGoForward
                )
            }

            if (!keepVideoOnly) {
                setVideoOnlyMode(enabled = false, resumeIfPlaying = wasPlaying, targetUrl = watchUrl)
            }
            oldBrowse?.let { clearSessionObscured(it) }
            oldBrowse?.close()

            if (wasPlaying) {
                val resumeGen = userPauseGeneration
                mainHandler.postDelayed({
                    if (mainSession === mini && userPauseGeneration == resumeGen) {
                        mini.setActive(true)
                        play()
                    }
                }, 200L)
            }
        }
    }

    fun closeMiniPlayer() {
        runOnMain {
            val mini = miniPlayerSession ?: return@runOnMain
            dismissActivePrompt()
            miniPlayerSession = null
            miniWatchUrl = null
            miniCanGoBack = false
            miniCanGoForward = false
            _miniSession.value = null
            activeGeckoMediaSession = null
            mini.close()
            mainSession?.setActive(true)
            _mediaState.update {
                it.copy(isActive = false, isPlaying = false, isWatchPage = false)
            }
        }
    }

    private fun markSessionObscuredUntilPaint(session: GeckoSession) {
        obscuredFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        obscuredSessionLoadedRealPage = false
        _obscuredSession.value = session
        val fallback = Runnable {
            if (_obscuredSession.value === session) {
                obscuredSessionLoadedRealPage = false
                _obscuredSession.value = null
            }
        }
        obscuredFallbackRunnable = fallback
        mainHandler.postDelayed(fallback, 2000L)
    }

    private fun clearSessionObscured(session: GeckoSession) {
        if (_obscuredSession.value === session) {
            obscuredFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
            obscuredFallbackRunnable = null
            obscuredSessionLoadedRealPage = false
            _obscuredSession.value = null
        }
    }

    private fun isRecentBackNavigation(windowMs: Long = 2000L): Boolean =
        (SystemClock.elapsedRealtime() - lastGoBackAtMs) < windowMs

    // -------------------------------------------------------------------------
    // PiP & Lifecycle Helpers
    // -------------------------------------------------------------------------
    fun wasRecentlyPlaying(windowMs: Long = 3500L): Boolean {
        if (isExplicitlyPausedByUser) return false
        return _mediaState.value.isPlaying || (SystemClock.elapsedRealtime() - lastPlayingAtMs) < windowMs
    }

    fun keepPlaybackSessionActive() {
        runOnMain {
            mainSession?.let { session ->
                session.setActive(true)
                session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
            }
            miniPlayerSession?.let { session ->
                session.setActive(true)
                session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
            }
        }
    }

    fun setVideoOnlyMode(
        enabled: Boolean,
        resumeIfPlaying: Boolean,
        targetUrl: String? = miniWatchUrl ?: _navigationState.value.currentUrl
    ) {
        isVideoOnlyModeActive = enabled
        videoOnlyTargetUrl = if (enabled) targetUrl else null
        runOnMain {
            mainSession?.setActive(true)
            miniPlayerSession?.setActive(true)
            val port = customizerPort ?: return@runOnMain
            try {
                val payload = JSONObject().apply {
                    put("type", "SET_VIDEO_ONLY_MODE")
                    put("enabled", enabled)
                    put("resumeIfPlaying", resumeIfPlaying)
                    if (!targetUrl.isNullOrBlank()) {
                        put("targetUrl", targetUrl)
                    }
                }
                port.postMessage(payload)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to post SET_VIDEO_ONLY_MODE", e)
            }
        }
    }

    fun setBackgroundMode(enabled: Boolean, resumeIfPlaying: Boolean) {
        isBackgroundModeActive = enabled
        runOnMain {
            if (enabled) {
                keepPlaybackSessionActive()
            }
            val port = customizerPort ?: return@runOnMain
            try {
                val payload = JSONObject().apply {
                    put("type", "SET_BACKGROUND_MODE")
                    put("enabled", enabled)
                    put("resumeIfPlaying", resumeIfPlaying)
                }
                port.postMessage(payload)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to post SET_BACKGROUND_MODE", e)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Media Controls (GeckoView MediaSession + yt_customizer fallback)
    // -------------------------------------------------------------------------
    fun play() {
        isExplicitlyPausedByUser = false
        lastPlayingAtMs = SystemClock.elapsedRealtime()
        runOnMain {
            keepPlaybackSessionActive()
            sendMediaCommandToExtension("play")
            activeGeckoMediaSession?.play()
        }
    }

    fun pause() {
        userPauseGeneration++
        isExplicitlyPausedByUser = true
        runOnMain {
            // Send explicit pause to yt_customizer FIRST so it bypasses the PiP/MiniPlayer auto-pause guard,
            // and invoke GeckoView MediaSession pause immediately if port is unavailable or as fallback after 80ms.
            val sent = sendMediaCommandToExtension("pause")
            if (!sent) {
                activeGeckoMediaSession?.pause()
            } else {
                mainHandler.postDelayed({
                    if (_mediaState.value.isPlaying) {
                        activeGeckoMediaSession?.pause()
                    }
                }, 80L)
            }
        }
    }

    fun togglePlayPause() {
        if (_mediaState.value.isPlaying) pause() else play()
    }

    fun seekBy(deltaSeconds: Double) {
        runOnMain {
            keepPlaybackSessionActive()
            val sent = sendMediaCommandToExtension("seekBy", JSONObject().put("deltaSeconds", deltaSeconds))
            if (!sent) {
                val ms = activeGeckoMediaSession
                if (ms != null) {
                    if (deltaSeconds >= 0) ms.seekForward() else ms.seekBackward()
                }
            }
        }
    }

    fun seekTo(positionSeconds: Double) {
        runOnMain {
            keepPlaybackSessionActive()
            val sent = sendMediaCommandToExtension("seekTo", JSONObject().put("positionSeconds", positionSeconds))
            if (!sent) {
                activeGeckoMediaSession?.seekTo(positionSeconds, false)
            }
        }
    }

    fun skipToNext() {
        runOnMain {
            keepPlaybackSessionActive()
            if (!sendMediaCommandToExtension("next")) {
                activeGeckoMediaSession?.nextTrack()
            }
        }
    }

    fun skipToPrevious() {
        runOnMain {
            keepPlaybackSessionActive()
            if (!sendMediaCommandToExtension("previous")) {
                activeGeckoMediaSession?.previousTrack()
            }
        }
    }

    private fun sendMediaCommandToExtension(command: String, extras: JSONObject? = null): Boolean {
        val port = customizerPort ?: return false
        val payload = extras ?: JSONObject()
        payload.put("type", "MEDIA_COMMAND")
        payload.put("command", command)
        val target = miniWatchUrl ?: _navigationState.value.currentUrl
        if (target.isNotBlank()) {
            payload.put("targetUrl", target)
        }
        return try {
            port.postMessage(payload)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to post media command to extension", e)
            false
        }
    }

    private fun resyncActiveModesToExtension() {
        val shouldResume = wasRecentlyPlaying(4000L)
        if (isBackgroundModeActive) {
            setBackgroundMode(enabled = true, resumeIfPlaying = shouldResume)
        }
        if (isVideoOnlyModeActive) {
            setVideoOnlyMode(
                enabled = true,
                resumeIfPlaying = shouldResume,
                targetUrl = videoOnlyTargetUrl ?: miniWatchUrl ?: _navigationState.value.currentUrl
            )
        }
    }

    // -------------------------------------------------------------------------
    // Built-in Customizer WebExtension
    // -------------------------------------------------------------------------
    private fun installBuiltInCustomizer() {
        runtime.webExtensionController
            .ensureBuiltIn(CUSTOMIZER_URI, CUSTOMIZER_ID)
            .accept(
                { extension ->
                    if (extension != null) {
                        Log.i(TAG, "Built-in extension loaded: ${extension.id}")
                        extension.setMessageDelegate(customizerMessageDelegate, CUSTOMIZER_NATIVE_APP)
                    }
                },
                { error ->
                    Log.e(TAG, "Failed to install built-in yt_customizer extension", error)
                }
            )
    }

    private val customizerPortDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            val json = message as? JSONObject ?: return
            when (json.optString("type")) {
                "READY" -> {
                    scope.launch {
                        pushSettingsToExtension(settingsRepository.getCurrentSettings())
                        resyncActiveModesToExtension()
                    }
                }
                "REQUEST_MINI_PLAYER" -> {
                    val targetUrl = json.optString("targetUrl", DEFAULT_YOUTUBE_URL)
                        .ifBlank { DEFAULT_YOUTUBE_URL }
                    val wasPlaying = if (json.has("wasPlaying")) json.optBoolean("wasPlaying") else null
                    enterMiniPlayer(targetBrowseUrl = targetUrl, forceResume = wasPlaying)
                }
                "SHARE_CONTENT" -> {
                    val title = json.optString("title", "")
                    val url = json.optString("url", "").ifBlank { _navigationState.value.currentUrl }
                    if (url.isNotBlank()) {
                        runOnMain {
                            onShareRequested?.invoke(title, url)
                        }
                    }
                }
                "OPEN_SETTINGS" -> {
                    runOnMain {
                        onOpenSettingsRequested?.invoke()
                    }
                }
                "DEBUG_EVENT" -> {
                    if (!isDebugOverlayEnabled) return
                    val levelStr = json.optString("level", "INFO")
                    val level = when (levelStr.uppercase()) {
                        "STAGE" -> DebugLogLevel.STAGE
                        "WARN" -> DebugLogLevel.WARN
                        "ERROR" -> DebugLogLevel.ERROR
                        else -> DebugLogLevel.INFO
                    }
                    val tag = json.optString("tag", "JS")
                    val msg = json.optString("message", "")
                    val elapsedMs = if (json.has("elapsedMs") && !json.isNull("elapsedMs")) {
                        json.optLong("elapsedMs", -1L).takeIf { it >= 0L }
                    } else null
                    val videoId = json.optString("videoId", "")
                    val stageName = json.optString("stage", "")
                    val resetTimeline = json.optBoolean("resetTimeline", false)

                    if (resetTimeline) {
                        _debugState.update { cur ->
                            cur.copy(
                                videoId = videoId.ifBlank { cur.videoId },
                                currentStage = stageName.ifBlank { "로딩 시작" },
                                totalLoadMs = null,
                                resolution = "-",
                                readyState = 0,
                                networkState = 0,
                                bufferedSeconds = 0.0,
                                isAdShowing = false,
                                stages = if (stageName.isNotBlank() && elapsedMs != null) {
                                    listOf(VideoLoadStage(stageName, elapsedMs))
                                } else emptyList()
                            )
                        }
                    } else if (stageName.isNotBlank() && elapsedMs != null) {
                        _debugState.update { cur ->
                            val alreadyRecorded = cur.stages.any { it.name == stageName }
                            val nextStages = if (alreadyRecorded) cur.stages else (cur.stages + VideoLoadStage(stageName, elapsedMs))
                            val nextTotal = if (stageName == "playing" && cur.totalLoadMs == null) elapsedMs else cur.totalLoadMs
                            cur.copy(
                                videoId = videoId.ifBlank { cur.videoId },
                                currentStage = stageName,
                                totalLoadMs = nextTotal,
                                stages = nextStages
                            )
                        }
                    }

                    if (msg.isNotBlank()) {
                        appendDebugLog(level, tag, msg, elapsedMs)
                    }
                }
                "DEBUG_STATS" -> {
                    if (!isDebugOverlayEnabled) return
                    val videoId = json.optString("videoId", "")
                    val resolution = json.optString("resolution", "-")
                    val readyState = json.optInt("readyState", 0)
                    val networkState = json.optInt("networkState", 0)
                    val buffered = json.optDouble("bufferedSeconds", 0.0)
                    val isAd = json.optBoolean("isAdShowing", false)
                    _debugState.update { cur ->
                        cur.copy(
                            videoId = videoId.ifBlank { cur.videoId },
                            resolution = resolution.ifBlank { cur.resolution },
                            readyState = readyState,
                            networkState = networkState,
                            bufferedSeconds = buffered,
                            isAdShowing = isAd
                        )
                    }
                }
                "VIDEO_STATE" -> {
                    val isWatch = json.optBoolean("isWatchPage", false)
                    val isShorts = json.optBoolean("isShortsPage", false)
                    val isPlaying = json.optBoolean("isPlaying", false)
                    val stateUrl = json.optString("url", "")
                    // While Mini Player is active, ignore non-watch states emitted by the top browsing tab
                    if (miniPlayerSession != null && !isWatch && !isShorts && stateUrl != miniWatchUrl) {
                        return
                    }
                    val wasPlayingBefore = _mediaState.value.isPlaying
                    if (isPlaying) {
                        isExplicitlyPausedByUser = false
                        lastPlayingAtMs = SystemClock.elapsedRealtime()
                    } else if (isWatch || isShorts) {
                        if (json.optBoolean("explicitlyPausedByUser", false)) {
                            isExplicitlyPausedByUser = true
                        } else if (wasPlayingBefore) {
                            // Video was actively playing until this instant (e.g. PiP/background transition pause)
                            lastPlayingAtMs = SystemClock.elapsedRealtime()
                        }
                    }
                    val title = json.optString("title", "")
                    val videoId = json.optString("videoId", "")
                    val duration = json.optDouble("durationSeconds", 0.0)
                    val position = json.optDouble("positionSeconds", 0.0)
                    _mediaState.update { current ->
                        val isNewVideo = videoId.isNotBlank() &&
                            current.videoId.isNotBlank() &&
                            videoId != current.videoId
                        current.copy(
                            isWatchPage = isWatch || isShorts || (miniPlayerSession != null),
                            isShortsPage = isShorts,
                            isPlaying = if (isWatch || isShorts) isPlaying else current.isPlaying,
                            isActive = current.isActive || ((isWatch || isShorts) && isPlaying),
                            title = if (title.isNotBlank() && (current.title == "YouTube" || isNewVideo)) title else current.title,
                            artist = if (isNewVideo) "" else current.artist,
                            videoId = if (videoId.isNotBlank()) videoId else current.videoId,
                            durationSeconds = when {
                                duration > 0.0 -> duration
                                isNewVideo -> 0.0
                                else -> current.durationSeconds
                            },
                            positionSeconds = when {
                                position >= 0.0 && duration > 0.0 -> position
                                isNewVideo -> 0.0
                                else -> current.positionSeconds
                            }
                        )
                    }
                }
            }
        }

        override fun onDisconnect(port: WebExtension.Port) {
            if (customizerPort == port) {
                customizerPort = null
            }
        }
    }

    private val customizerMessageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            customizerPort = port
            port.setDelegate(customizerPortDelegate)
            scope.launch {
                pushSettingsToExtension(settingsRepository.getCurrentSettings())
                resyncActiveModesToExtension()
            }
        }
    }

    private fun observeSettingsForExtension() {
        scope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                isDebugOverlayEnabled = settings.debugOverlayEnabled
                pushSettingsToExtension(settings)
                val shouldEnableAdBlocker = !settings.showAdVideos
                if (lastAppliedAdBlockerEnabled != shouldEnableAdBlocker) {
                    lastAppliedAdBlockerEnabled = shouldEnableAdBlocker
                    syncAdBlockerEnabledState(shouldEnableAdBlocker, settings)
                }
            }
        }
    }

    private suspend fun syncAdBlockerEnabledState(enabled: Boolean, settings: BrowserSettings) {
        runCatching {
            val existingExtensions = awaitGeckoResult { runtime.webExtensionController.list() }
            val adBlocker = existingExtensions?.firstOrNull { ext ->
                ext.id == AdBlockerReleaseInfo.UBLOCK_ORIGIN_ID ||
                    ext.id.contains("uBlock", ignoreCase = true) ||
                    ext.id.contains("uBOL", ignoreCase = true)
            } ?: return
            if (enabled) {
                awaitGeckoResult {
                    runtime.webExtensionController.enable(
                        adBlocker,
                        WebExtensionController.EnableSource.USER
                    )
                }
            } else {
                awaitGeckoResult {
                    runtime.webExtensionController.disable(
                        adBlocker,
                        WebExtensionController.EnableSource.USER
                    )
                }
            }
            val actualVersion = adBlocker.metaData.version.takeIf { it.isNotBlank() }
            if (adBlocker.id == AdBlockerReleaseInfo.UBLOCK_ORIGIN_ID &&
                actualVersion != null &&
                actualVersion != settings.installedAdBlockerVersion
            ) {
                settingsRepository.updateAdBlockerMetadata(
                    id = adBlocker.id,
                    name = "uBlock Origin",
                    version = actualVersion,
                    updatedAtMillis = System.currentTimeMillis(),
                    statusMessage = "uBlock Origin $actualVersion 적용 완료"
                )
            }
            Log.i(TAG, "Synced ad-blocker enabled=$enabled (${adBlocker.id})")
        }.onFailure { e ->
            Log.w(TAG, "Failed to sync ad-blocker enabled state=$enabled", e)
        }
    }

    private fun pushSettingsToExtension(settings: BrowserSettings) {
        val port = customizerPort ?: return
        val settingsJson = JSONObject().apply {
            put("showShortsBottomBar", settings.showShortsBottomBar)
            put("showShortsHome", settings.showShortsHome)
            put("showShortsSearch", settings.showShortsSearch)
            put("showShortsChannel", settings.showShortsChannel)
            put("showShortsSubscriptions", settings.showShortsSubscriptions)
            put("redirectShortsToWatch", settings.redirectShortsToWatch)
            put("autoNextShorts", settings.autoNextShorts)
            put("showPostsHome", settings.showPostsHome)
            put("showPostsSubscriptions", settings.showPostsSubscriptions)
            put("showPostsSearch", settings.showPostsSearch)
            put("showPostsChannel", settings.showPostsChannel)
            put("hideComments", settings.hideComments)
            put("hideAiFeatures", settings.hideAiFeatures)
            put("hidePopupsAndShopping", settings.hidePopupsAndShopping)
            put("returnYoutubeDislikeEnabled", settings.returnYoutubeDislikeEnabled)
            put("debugOverlayEnabled", settings.debugOverlayEnabled)
            put("preferredQuality", settings.preferredQuality.jsKey)
            put("preferredShortsQuality", settings.preferredShortsQuality.jsKey)
            put("defaultPlaybackSpeed", settings.defaultPlaybackSpeed.toDouble())
            put("loopSingleVideo", settings.loopSingleVideo)
            put("sponsorBlockEnabled", settings.sponsorBlockEnabled)
            put("sponsorBlockCategories", JSONArray(settings.sponsorBlockCategories.toList()))
            put("showEndScreenCards", settings.showEndScreenCards)
            put("backgroundPlayEnabled", settings.backgroundPlayEnabled)
            put("showAdVideos", settings.showAdVideos)
            put("showAdWaitBadge", settings.showAdWaitBadge)
            put("hasAppUpdate", settings.availableAppUpdateVersion.isNotBlank())
        }
        val envelope = JSONObject().apply {
            put("type", "UPDATE_SETTINGS")
            put("settings", settingsJson)
        }
        try {
            port.postMessage(envelope)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to push settings to yt_customizer", e)
        }
    }

    // -------------------------------------------------------------------------
    // Ad-Blocker Installation & Automatic Update (uBOL with uBO Fallback)
    // -------------------------------------------------------------------------
    suspend fun ensureAdBlockerInstalled(forceCheck: Boolean): Boolean {
        if (!_isUpdatingExtension.compareAndSet(expect = false, update = true)) return false
        return try {
            withContext(Dispatchers.Main.immediate) {
                registerExtensionPromptDelegate()
            }

            val settings = settingsRepository.getCurrentSettings()
            val existingExtensions = awaitGeckoResult { runtime.webExtensionController.list() }
            val existingAdBlocker = existingExtensions?.firstOrNull { ext ->
                ext.id == settings.installedAdBlockerId ||
                    ext.id.contains("uBlock", ignoreCase = true) ||
                    ext.id.contains("uBOL", ignoreCase = true)
            }

            val matchesUbo = existingAdBlocker != null &&
                existingAdBlocker.id == AdBlockerReleaseInfo.UBLOCK_ORIGIN_ID
            val actualInstalledVersion = existingAdBlocker?.metaData?.version?.takeIf { it.isNotBlank() }
            if (matchesUbo &&
                actualInstalledVersion != null &&
                actualInstalledVersion != settings.installedAdBlockerVersion
            ) {
                settingsRepository.updateAdBlockerMetadata(
                    id = existingAdBlocker!!.id,
                    name = "uBlock Origin",
                    version = actualInstalledVersion,
                    updatedAtMillis = System.currentTimeMillis(),
                    statusMessage = "uBlock Origin $actualInstalledVersion 적용 완료"
                )
            }
            val effectiveInstalledVersion = actualInstalledVersion ?: settings.installedAdBlockerVersion

            if (!forceCheck && matchesUbo && effectiveInstalledVersion != "-") {
                return true
            }

            settingsRepository.setAdBlockerStatus("최신 uBlock Origin 확인 중...")
            val candidates = adBlockerProvider.fetchLatestRelease()
            if (candidates.isEmpty()) {
                settingsRepository.setAdBlockerStatus("원격 저장소에서 uBlock Origin을 찾지 못했습니다.")
                return false
            }

            var lastErrorSummary: String? = null
            for (release in candidates) {
                try {
                    if (existingAdBlocker != null &&
                        existingAdBlocker.id == release.extensionId &&
                        effectiveInstalledVersion == release.version &&
                        !forceCheck
                    ) {
                        settingsRepository.setAdBlockerStatus("최신 버전 사용 중 (${release.version})")
                        return true
                    }

                    if (existingAdBlocker != null &&
                        existingAdBlocker.id == release.extensionId &&
                        effectiveInstalledVersion == release.version
                    ) {
                        val updated = awaitGeckoResult {
                            runtime.webExtensionController.update(existingAdBlocker)
                        }
                        val effectiveExt = updated ?: existingAdBlocker
                        settingsRepository.updateAdBlockerMetadata(
                            id = effectiveExt.id,
                            name = release.name,
                            version = effectiveExt.metaData.version.ifBlank { release.version },
                            updatedAtMillis = System.currentTimeMillis(),
                            statusMessage = "최신 버전 확인 완료"
                        )
                        return true
                    }

                    settingsRepository.setAdBlockerStatus("${release.name} ${release.version} 설치 중...")
                    val installed = try {
                        awaitGeckoResult { runtime.webExtensionController.install(release.downloadUrl) }
                    } catch (directError: Exception) {
                        if (isInstallPostponed(directError)) throw directError
                        Log.w(TAG, "Direct HTTPS install failed for ${release.name}, trying local file", directError)
                        val xpiFile = adBlockerProvider.downloadXpi(context, release)
                        val fileUri = Uri.fromFile(xpiFile).toString()
                        awaitGeckoResult { runtime.webExtensionController.install(fileUri) }
                    } ?: throw IllegalStateException("GeckoView returned null WebExtension")

                    runCatching {
                        awaitGeckoResult {
                            if (settings.showAdVideos) {
                                runtime.webExtensionController.disable(
                                    installed,
                                    WebExtensionController.EnableSource.USER
                                )
                            } else {
                                runtime.webExtensionController.enable(
                                    installed,
                                    WebExtensionController.EnableSource.USER
                                )
                            }
                        }
                    }

                    if (existingAdBlocker != null && existingAdBlocker.id != installed.id) {
                        runCatching {
                            awaitGeckoResult { runtime.webExtensionController.uninstall(existingAdBlocker) }
                        }
                    }

                    val installedVersion = installed.metaData.version.ifBlank { release.version }
                    settingsRepository.updateAdBlockerMetadata(
                        id = installed.id,
                        name = release.name,
                        version = installedVersion,
                        updatedAtMillis = System.currentTimeMillis(),
                        statusMessage = "${release.name} $installedVersion 적용 완료"
                    )
                    Log.i(TAG, "Installed ad-blocker: ${release.name} ($installedVersion)")
                    return true
                } catch (e: Exception) {
                    if (isInstallPostponed(e)) {
                        Log.i(TAG, "Ad-blocker update postponed until restart: ${release.name} (${release.version})")
                        settingsRepository.setAdBlockerStatus(
                            "${release.name} ${release.version} 업데이트 준비 완료 (앱 재시작 시 적용)"
                        )
                        return true
                    }
                    lastErrorSummary = formatInstallError(e)
                    Log.w(TAG, "Failed to install ${release.name} (${release.version}): $lastErrorSummary", e)
                    settingsRepository.setAdBlockerStatus(
                        "${release.name} 설치 재시도 중... ($lastErrorSummary)"
                    )
                }
            }

            val reasonSuffix = lastErrorSummary?.let { " ($it)" }.orEmpty()
            settingsRepository.setAdBlockerStatus("광고 차단 확장 설치에 실패했습니다$reasonSuffix")
            false
        } finally {
            _isUpdatingExtension.value = false
        }
    }

    private fun isInstallPostponed(error: Throwable): Boolean =
        error is WebExtension.InstallException &&
            error.code == WebExtension.InstallException.ErrorCodes.ERROR_POSTPONED

    private fun formatInstallError(error: Throwable): String {
        if (error is WebExtension.InstallException) {
            return when (error.code) {
                WebExtension.InstallException.ErrorCodes.ERROR_NETWORK_FAILURE -> "ERROR_NETWORK_FAILURE"
                WebExtension.InstallException.ErrorCodes.ERROR_INCORRECT_HASH -> "ERROR_INCORRECT_HASH"
                WebExtension.InstallException.ErrorCodes.ERROR_CORRUPT_FILE -> "ERROR_CORRUPT_FILE"
                WebExtension.InstallException.ErrorCodes.ERROR_FILE_ACCESS -> "ERROR_FILE_ACCESS"
                WebExtension.InstallException.ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED -> "ERROR_SIGNEDSTATE_REQUIRED"
                WebExtension.InstallException.ErrorCodes.ERROR_UNEXPECTED_ADDON_TYPE -> "ERROR_UNEXPECTED_ADDON_TYPE"
                WebExtension.InstallException.ErrorCodes.ERROR_UNEXPECTED_ADDON_VERSION -> "ERROR_UNEXPECTED_ADDON_VERSION"
                WebExtension.InstallException.ErrorCodes.ERROR_INCORRECT_ID -> "ERROR_INCORRECT_ID"
                WebExtension.InstallException.ErrorCodes.ERROR_INVALID_DOMAIN -> "ERROR_INVALID_DOMAIN"
                WebExtension.InstallException.ErrorCodes.ERROR_BLOCKLISTED -> "ERROR_BLOCKLISTED"
                WebExtension.InstallException.ErrorCodes.ERROR_INCOMPATIBLE -> "ERROR_INCOMPATIBLE"
                WebExtension.InstallException.ErrorCodes.ERROR_UNSUPPORTED_ADDON_TYPE -> "ERROR_UNSUPPORTED_ADDON_TYPE"
                WebExtension.InstallException.ErrorCodes.ERROR_ADMIN_INSTALL_ONLY -> "ERROR_ADMIN_INSTALL_ONLY"
                WebExtension.InstallException.ErrorCodes.ERROR_SOFT_BLOCKED -> "ERROR_SOFT_BLOCKED"
                WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED -> "ERROR_USER_CANCELED"
                WebExtension.InstallException.ErrorCodes.ERROR_POSTPONED -> "ERROR_POSTPONED"
                else -> "InstallException(${error.code})"
            }
        }
        return error.message?.take(60)?.ifBlank { error.javaClass.simpleName }
            ?: error.javaClass.simpleName
    }

    // -------------------------------------------------------------------------
    // GeckoSession Configuration & Delegates
    // -------------------------------------------------------------------------
    private fun createConfiguredSession(isPopup: Boolean): GeckoSession {
        val sessionSettingsBuilder = GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            .allowJavascript(true)
            .suspendMediaWhenInactive(false)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
        // Always keep native GeckoView mobile UA (do NOT spoof Chrome UA):
        // Spoofing Chrome UA on Gecko breaks YouTube's BotGuard/PO-token attestation
        // (/api/jnn/v1/GenerateIT), causing /api/timedtext captions to return 0 bytes
        // and Blink-only mobile web components (e.g. channel Posts tab) to render blank.
        val sessionSettings = sessionSettingsBuilder.build()

        val session = GeckoSession(sessionSettings)
        if (!isPopup) {
            session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
        }

        session.promptDelegate = createPromptDelegate()

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (isPopup || url.isNullOrBlank()) return
                if (session === mainSession) {
                    val prevUrl = _navigationState.value.currentUrl
                    val isShorts = url.contains("/shorts/")
                    val isWatch = url.contains("/watch") || isShorts
                    val isChannel = isChannelUrl(url)
                    val isSearchResults = isSearchResultsUrl(url)

                    // Native fallback: if user was watching a video and navigated FORWARD to a channel or search results page,
                    // keep the video playing in Mini Player while opening the new page above it.
                    // Never hijack system back navigation (e.g. Search/Channel -> Watch -> Back),
                    // which would double-call goBack() and leave a paused/black YouTube button in Mini Player!
                    val recentlyPlaying = (SystemClock.elapsedRealtime() - lastPlayingAtMs) < 2500L
                    if (!isRecentBackNavigation() &&
                        miniPlayerSession == null &&
                        (prevUrl.contains("/watch") || prevUrl.contains("/shorts/")) &&
                        (isChannel || isSearchResults) &&
                        (_mediaState.value.isPlaying || _mediaState.value.isActive || recentlyPlaying)
                    ) {
                        val wasPlaying = _mediaState.value.isPlaying || recentlyPlaying
                        session.goBack()
                        enterMiniPlayer(targetBrowseUrl = url, forceResume = wasPlaying)
                        if (wasPlaying) {
                            mainHandler.postDelayed({
                                keepPlaybackSessionActive()
                                play()
                            }, 650L)
                        }
                        return
                    }

                    // If user opens a new video while mini player is active, close old mini player
                    if (isWatch && miniPlayerSession != null) {
                        closeMiniPlayer()
                    }
                    if (!isWatch &&
                        !url.contains("accounts.google.com") &&
                        !url.contains("google.com/signin") &&
                        !url.contains("accounts.youtube.com")
                    ) {
                        lastNonWatchUrl = url
                    }
                    _navigationState.update { it.copy(currentUrl = url) }
                    val parsedVideoId = extractVideoIdFromUrl(url)
                    if (miniPlayerSession == null) {
                        _mediaState.update {
                            it.copy(
                                isWatchPage = isWatch,
                                isShortsPage = isShorts,
                                videoId = if (parsedVideoId.isNotBlank()) parsedVideoId else it.videoId
                            )
                        }
                    }
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                if (!isPopup && session === mainSession) {
                    _navigationState.update { it.copy(canGoBack = canGoBack) }
                }
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                if (!isPopup && session === mainSession) {
                    _navigationState.update { it.copy(canGoForward = canGoForward) }
                }
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                val uri = request.uri
                if (!uri.startsWith("http://") && !uri.startsWith("https://") && !uri.startsWith("about:")) {
                    if (uri.startsWith("mailto:") || uri.startsWith("tel:")) {
                        runOnMain { onExternalUrlRequested?.invoke(uri) }
                    }
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }

                // Intercept forward full-page navigations to Search Results or Channel pages while watching a video
                // BEFORE the watch session leaves the page -> zero reload, zero restart from 0:00!
                if (!isPopup &&
                    !isRecentBackNavigation() &&
                    session === mainSession &&
                    miniPlayerSession == null &&
                    request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_CURRENT
                ) {
                    val prevUrl = _navigationState.value.currentUrl
                    val watchingVideo = prevUrl.contains("/watch") || prevUrl.contains("/shorts/")
                    val isMiniTarget = isChannelUrl(uri) || isSearchResultsUrl(uri)
                    if (watchingVideo && isMiniTarget && (wasRecentlyPlaying(3000L) || _mediaState.value.isActive)) {
                        val wasPlaying = wasRecentlyPlaying(3000L)
                        enterMiniPlayer(targetBrowseUrl = uri, forceResume = wasPlaying)
                        return GeckoResult.fromValue(AllowOrDeny.DENY)
                    }
                }

                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: org.mozilla.geckoview.WebRequestError
            ): GeckoResult<String>? {
                appendDebugLog(
                    DebugLogLevel.ERROR,
                    "GECKO",
                    "LoadError code=${error.code} cat=${error.category} uri=${uri.orEmpty().take(60)}"
                )
                return null
            }

            override fun onNewSession(
                session: GeckoSession,
                uri: String
            ): GeckoResult<GeckoSession> {
                val isGoogleAuth = uri.contains("accounts.google.com") ||
                    uri.contains("google.com/signin") ||
                    uri.contains("accounts.youtube.com")

                if (isGoogleAuth) {
                    closePopupSession()
                    val newPopup = createConfiguredSession(isPopup = true)
                    popupSession = newPopup
                    _activeSession.value = newPopup
                    _navigationState.update { it.copy(hasPopupSession = true) }
                    return GeckoResult.fromValue(newPopup)
                }

                if (!isYouTubeOrGoogleUrl(uri) &&
                    (uri.startsWith("http://") || uri.startsWith("https://"))
                ) {
                    runOnMain { onExternalUrlRequested?.invoke(uri) }
                    return GeckoResult.fromValue(null)
                }

                mainSession?.loadUri(uri)
                return GeckoResult.fromValue(null)
            }
        }

        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int> {
                val allowed = when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                    GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> true
                    else -> false
                }
                return GeckoResult.fromValue(
                    if (allowed) {
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                    } else {
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                    }
                )
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                if (session === _obscuredSession.value &&
                    (url.startsWith("http://") || url.startsWith("https://"))
                ) {
                    obscuredSessionLoadedRealPage = true
                }
                if (!isPopup && session === mainSession) {
                    _navigationState.update { it.copy(isLoading = true, progress = 10) }
                    appendDebugLog(DebugLogLevel.INFO, "NAV", "onPageStart: ${url.take(60)}")
                }
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                if (!isPopup && session === mainSession) {
                    _navigationState.update { it.copy(progress = progress) }
                }
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                if (session === _obscuredSession.value && obscuredSessionLoadedRealPage) {
                    mainHandler.postDelayed({ clearSessionObscured(session) }, 160L)
                }
                if (!isPopup && session === mainSession) {
                    _navigationState.update { it.copy(isLoading = false, progress = 100) }
                    appendDebugLog(
                        if (success) DebugLogLevel.INFO else DebugLogLevel.ERROR,
                        "NAV",
                        if (success) "onPageStop: OK" else "onPageStop: FAILED"
                    )
                }
            }
        }

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (!isPopup && session === mainSession && !title.isNullOrBlank()) {
                    _navigationState.update { it.copy(pageTitle = title) }
                }
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                if (!isPopup && session === mainSession) {
                    _navigationState.update { it.copy(isFullscreenVideo = fullScreen) }
                }
            }

            override fun onFirstContentfulPaint(session: GeckoSession) {
                // Only reveal after a real http(s) YouTube page painted (ignore initial about:blank!),
                // with a short buffer so dark styles.css background is guaranteed composited.
                if (session === _obscuredSession.value && obscuredSessionLoadedRealPage) {
                    mainHandler.postDelayed({ clearSessionObscured(session) }, 180L)
                }
            }

            override fun onCloseRequest(session: GeckoSession) {
                if (isPopup) {
                    closePopupSession()
                }
            }

            override fun onCrash(session: GeckoSession) {
                handleSessionTerminated(session, reason = "onCrash")
            }

            override fun onKill(session: GeckoSession) {
                handleSessionTerminated(session, reason = "onKill")
            }
        }

        if (!isPopup) {
            session.mediaSessionDelegate = object : MediaSession.Delegate {
                private fun shouldIgnore(s: GeckoSession): Boolean =
                    miniPlayerSession != null && s !== miniPlayerSession

                override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
                    if (shouldIgnore(session)) return
                    activeGeckoMediaSession = mediaSession
                    _mediaState.update { it.copy(isActive = true) }
                }

                override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
                    if (shouldIgnore(session)) return
                    if (_mediaState.value.isPlaying && !isExplicitlyPausedByUser) {
                        lastPlayingAtMs = SystemClock.elapsedRealtime()
                    }
                    if (activeGeckoMediaSession == mediaSession) {
                        activeGeckoMediaSession = null
                    }
                    _mediaState.update { it.copy(isActive = false, isPlaying = false) }
                }

                override fun onMetadata(
                    session: GeckoSession,
                    mediaSession: MediaSession,
                    meta: MediaSession.Metadata
                ) {
                    if (shouldIgnore(session)) return
                    activeGeckoMediaSession = mediaSession
                    _mediaState.update {
                        it.copy(
                            title = meta.title?.takeIf { t -> t.isNotBlank() } ?: it.title,
                            artist = meta.artist ?: it.artist
                        )
                    }
                }

                override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
                    if (shouldIgnore(session)) return
                    isExplicitlyPausedByUser = false
                    lastPlayingAtMs = SystemClock.elapsedRealtime()
                    activeGeckoMediaSession = mediaSession
                    _mediaState.update { it.copy(isActive = true, isPlaying = true) }
                }

                override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
                    if (shouldIgnore(session)) return
                    if (_mediaState.value.isPlaying && !isExplicitlyPausedByUser) {
                        lastPlayingAtMs = SystemClock.elapsedRealtime()
                    }
                    activeGeckoMediaSession = mediaSession
                    _mediaState.update { it.copy(isPlaying = false) }
                }

                override fun onStop(session: GeckoSession, mediaSession: MediaSession) {
                    if (shouldIgnore(session)) return
                    if (_mediaState.value.isPlaying && !isExplicitlyPausedByUser) {
                        lastPlayingAtMs = SystemClock.elapsedRealtime()
                    }
                    _mediaState.update { it.copy(isPlaying = false) }
                }

                override fun onPositionState(
                    session: GeckoSession,
                    mediaSession: MediaSession,
                    state: MediaSession.PositionState
                ) {
                    if (shouldIgnore(session)) return
                    if (_mediaState.value.isPlaying) {
                        lastPlayingAtMs = SystemClock.elapsedRealtime()
                    }
                    _mediaState.update {
                        it.copy(
                            durationSeconds = state.duration,
                            positionSeconds = state.position
                        )
                    }
                }
            }
        }

        return session
    }

    fun dismissActivePrompt() {
        runOnMain {
            activePromptDismissAction?.invoke()
            activePromptDismissAction = null
            _activePrompt.value = null
        }
    }

    private fun handleSessionTerminated(session: GeckoSession, reason: String) {
        runOnMain {
            Log.w(TAG, "GeckoSession terminated ($reason)")
            appendDebugLog(DebugLogLevel.ERROR, "GECKO", "콘텐츠 프로세스 종료 감지 ($reason) → 복구 시도")
            if (session === popupSession) {
                closePopupSession()
                return@runOnMain
            }
            if (session === miniPlayerSession) {
                closeMiniPlayer()
                return@runOnMain
            }
            if (session === mainSession) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastCrashRecoveryAtMs > 10_000L) {
                    consecutiveCrashRecoveries = 0
                }
                if (consecutiveCrashRecoveries >= 2) {
                    Log.e(TAG, "Skipping repeated crash recovery loop")
                    return@runOnMain
                }
                lastCrashRecoveryAtMs = now
                consecutiveCrashRecoveries++
                dismissActivePrompt()
                activeGeckoMediaSession = null
                val wasPlayingBeforeCrash = wasRecentlyPlaying(4000L)
                val baseRestoreUrl = _navigationState.value.currentUrl.ifBlank { DEFAULT_YOUTUBE_URL }
                val resumeSec = _mediaState.value.positionSeconds.toInt()
                val restoreUrl = if (
                    baseRestoreUrl.contains("/watch") &&
                    resumeSec >= 5 &&
                    !baseRestoreUrl.contains("&t=") &&
                    !baseRestoreUrl.contains("?t=")
                ) {
                    val sep = if (baseRestoreUrl.contains("?")) "&" else "?"
                    "${baseRestoreUrl}${sep}t=${resumeSec}s"
                } else {
                    baseRestoreUrl
                }
                runCatching {
                    if (!session.isOpen) {
                        session.open(runtime)
                    }
                    session.setActive(true)
                    session.loadUri(restoreUrl)
                    if (isBackgroundModeActive || isVideoOnlyModeActive) {
                        val resumeGen = userPauseGeneration
                        mainHandler.postDelayed({
                            if (mainSession === session) {
                                session.setActive(true)
                                resyncActiveModesToExtension()
                                if (wasPlayingBeforeCrash && userPauseGeneration == resumeGen) {
                                    play()
                                }
                            }
                        }, 1200L)
                    }
                }.onFailure { err ->
                    Log.e(TAG, "Failed to recover crashed mainSession", err)
                }
            }
        }
    }

    private fun isYouTubeOrGoogleUrl(url: String): Boolean = runCatching {
        val host = Uri.parse(url).host?.lowercase() ?: return@runCatching false
        host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtu.be" ||
            host == "google.com" ||
            host.endsWith(".google.com")
    }.getOrDefault(false)

    private fun showWebPrompt(request: WebPromptRequest, dismissAction: () -> Unit) {
        runOnMain {
            activePromptDismissAction?.invoke()
            activePromptDismissAction = dismissAction
            _activePrompt.value = request
        }
    }

    private fun clearWebPrompt(request: WebPromptRequest) {
        runOnMain {
            if (_activePrompt.value === request) {
                activePromptDismissAction = null
                _activePrompt.value = null
            }
        }
    }

    private fun flattenChoiceItems(
        choices: Array<GeckoSession.PromptDelegate.ChoicePrompt.Choice>?,
        indent: Boolean = false
    ): List<WebChoiceOption> {
        if (choices.isNullOrEmpty()) return emptyList()
        val out = ArrayList<WebChoiceOption>(choices.size)
        for (choice in choices) {
            if (choice.separator) {
                out.add(
                    WebChoiceOption(
                        id = choice.id,
                        label = "",
                        selected = false,
                        disabled = true,
                        isSeparator = true
                    )
                )
                continue
            }
            val subItems = choice.items
            if (!subItems.isNullOrEmpty()) {
                if (choice.label.isNotBlank()) {
                    out.add(
                        WebChoiceOption(
                            id = choice.id,
                            label = choice.label,
                            selected = false,
                            disabled = true,
                            isGroupHeader = true
                        )
                    )
                }
                out.addAll(flattenChoiceItems(subItems, indent = true))
            } else {
                out.add(
                    WebChoiceOption(
                        id = choice.id,
                        label = choice.label,
                        selected = choice.selected,
                        disabled = choice.disabled,
                        indent = indent
                    )
                )
            }
        }
        return out
    }

    private fun createPromptDelegate(): GeckoSession.PromptDelegate =
        object : GeckoSession.PromptDelegate {
            override fun onChoicePrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ChoicePrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val completed = AtomicBoolean(false)
                val items = flattenChoiceItems(prompt.choices)
                val isMultiple = prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE
                lateinit var request: WebPromptRequest.Choice

                fun finishDismiss() {
                    if (completed.compareAndSet(false, true)) {
                        clearWebPrompt(request)
                        result.complete(prompt.dismiss())
                    }
                }

                request = WebPromptRequest.Choice(
                    title = prompt.title.orEmpty(),
                    message = prompt.message.orEmpty(),
                    isMultiple = isMultiple,
                    items = items,
                    onConfirmIds = { selectedIds ->
                        if (completed.compareAndSet(false, true)) {
                            clearWebPrompt(request)
                            val response = if (isMultiple) {
                                prompt.confirm(selectedIds.toTypedArray())
                            } else {
                                val firstId = selectedIds.firstOrNull()
                                if (firstId != null) prompt.confirm(firstId) else prompt.dismiss()
                            }
                            result.complete(response)
                        }
                    },
                    onDismiss = { finishDismiss() }
                )

                showWebPrompt(request, ::finishDismiss)
                return result
            }

            override fun onAlertPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AlertPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val completed = AtomicBoolean(false)
                lateinit var request: WebPromptRequest.Alert

                fun finishDismiss() {
                    if (completed.compareAndSet(false, true)) {
                        clearWebPrompt(request)
                        result.complete(prompt.dismiss())
                    }
                }

                request = WebPromptRequest.Alert(
                    title = prompt.title.orEmpty(),
                    message = prompt.message.orEmpty(),
                    onDismiss = { finishDismiss() }
                )
                showWebPrompt(request, ::finishDismiss)
                return result
            }

            override fun onButtonPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ButtonPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val completed = AtomicBoolean(false)
                lateinit var request: WebPromptRequest.Confirm

                fun finishDismiss() {
                    if (completed.compareAndSet(false, true)) {
                        clearWebPrompt(request)
                        result.complete(prompt.dismiss())
                    }
                }

                request = WebPromptRequest.Confirm(
                    title = prompt.title.orEmpty(),
                    message = prompt.message.orEmpty(),
                    onConfirm = { positive ->
                        if (completed.compareAndSet(false, true)) {
                            clearWebPrompt(request)
                            val btnType = if (positive) {
                                GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE
                            } else {
                                GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE
                            }
                            result.complete(prompt.confirm(btnType))
                        }
                    },
                    onDismiss = { finishDismiss() }
                )
                showWebPrompt(request, ::finishDismiss)
                return result
            }

            override fun onTextPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.TextPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val completed = AtomicBoolean(false)
                lateinit var request: WebPromptRequest.TextInput

                fun finishDismiss() {
                    if (completed.compareAndSet(false, true)) {
                        clearWebPrompt(request)
                        result.complete(prompt.dismiss())
                    }
                }

                request = WebPromptRequest.TextInput(
                    title = prompt.title.orEmpty(),
                    message = prompt.message.orEmpty(),
                    defaultValue = prompt.defaultValue.orEmpty(),
                    onConfirm = { text ->
                        if (completed.compareAndSet(false, true)) {
                            clearWebPrompt(request)
                            result.complete(prompt.confirm(text))
                        }
                    },
                    onDismiss = { finishDismiss() }
                )
                showWebPrompt(request, ::finishDismiss)
                return result
            }
        }

    private fun isChannelUrl(url: String): Boolean = runCatching {
        val parsed = Uri.parse(url)
        if (!parsed.isHierarchical) return@runCatching false
        val path = parsed.path ?: return@runCatching false
        path.startsWith("/@") ||
            path.startsWith("/channel/") ||
            path.startsWith("/c/") ||
            path.startsWith("/user/")
    }.getOrDefault(false)

    private fun isSearchResultsUrl(url: String): Boolean = runCatching {
        val parsed = Uri.parse(url)
        if (!parsed.isHierarchical) return@runCatching false
        val path = parsed.path ?: return@runCatching false
        path.startsWith("/results")
    }.getOrDefault(false)

    private fun extractVideoIdFromUrl(url: String): String = runCatching {
        val parsed = Uri.parse(url)
        if (!parsed.isHierarchical) return@runCatching ""
        val vParam = parsed.getQueryParameter("v")
        if (!vParam.isNullOrBlank()) return@runCatching vParam
        val path = parsed.path ?: return@runCatching ""
        val shortsMatch = Regex("^/shorts/([a-zA-Z0-9_-]{6,})").find(path)
        shortsMatch?.groupValues?.getOrNull(1).orEmpty()
    }.getOrDefault("")

    private suspend fun <T> awaitGeckoResult(block: () -> GeckoResult<T>): T? =
        withContext(Dispatchers.Main.immediate) {
            val result = block()
            suspendCancellableCoroutine { cont ->
                result.accept(
                    { value ->
                        if (cont.isActive) cont.resume(value)
                    },
                    { error ->
                        if (cont.isActive) {
                            cont.resumeWithException(error ?: RuntimeException("GeckoResult error"))
                        }
                    }
                )
            }
        }
}
