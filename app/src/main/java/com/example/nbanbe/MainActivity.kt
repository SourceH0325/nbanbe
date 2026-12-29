package com.example.nbanbe

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.example.nbanbe.data.AppUpdateChecker
import com.example.nbanbe.data.BrowserSettings
import com.example.nbanbe.data.RefreshRateMode
import com.example.nbanbe.data.SettingsRepository
import com.example.nbanbe.data.UpdateCheckResult
import com.example.nbanbe.engine.GeckoEngineManager
import com.example.nbanbe.engine.MediaPlaybackState
import com.example.nbanbe.media.PlaybackService
import com.example.nbanbe.ui.BrowserScreen
import com.example.nbanbe.ui.FullscreenGestureHudState
import com.example.nbanbe.ui.FullscreenGestureKind
import com.example.nbanbe.ui.SettingsScreen
import com.example.nbanbe.ui.WebPromptDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var engineManager: GeckoEngineManager

    private var isInPipModeState by mutableStateOf(false)
    private var showSettingsState by mutableStateOf(false)
    private var isImmersiveFullscreen by mutableStateOf(false)
    private var fullscreenGestureHudState by mutableStateOf<FullscreenGestureHudState?>(null)
    private var backupStatusMessage by mutableStateOf("")
    private var currentSettings: BrowserSettings = BrowserSettings()
    private var fullscreenEnteredAtMs: Long = 0L
    private var portraitExitListener: OrientationEventListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingPortraitExit: Runnable? = null
    private var hideGestureHudRunnable: Runnable? = null
    private val pipTransitionRunnables = mutableListOf<Runnable>()
    private val backgroundTransitionRunnables = mutableListOf<Runnable>()
    private var pendingPauseKeepAlive: Runnable? = null

    // Fullscreen left=brightness / right=volume swipe gesture state
    private enum class SwipeTrackMode { NONE, IGNORED, BRIGHTNESS, VOLUME }
    private var swipeTrackMode = SwipeTrackMode.NONE
    private var swipeDownX = 0f
    private var swipeDownY = 0f
    private var swipeStartBrightness = 0.5f
    private var swipeStartVolumeFloat = 0f
    private var touchSlopPx = 24f

    private val audioManager: AudioManager by lazy {
        getSystemService(AudioManager::class.java)
    }

    private val exportSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = runCatching {
                val json = settingsRepository.exportSettingsJson()
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot open output stream")
                }
                true
            }.getOrDefault(false)
            backupStatusMessage = if (ok) "설정을 파일로 백업했습니다." else "설정 백업에 실패했습니다."
        }
    }

    private val importSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = runCatching {
                val raw = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Cannot open input stream")
                }
                settingsRepository.importSettingsJson(raw)
            }.getOrDefault(false)
            backupStatusMessage = if (ok) "백업 파일에서 설정을 복원했습니다." else "올바른 설정 파일이 아닙니다."
        }
    }
    private val pipKeepAliveRunnable = object : Runnable {
        override fun run() {
            if (isInPictureInPictureMode) {
                engineManager.keepPlaybackSessionActive()
                mainHandler.postDelayed(this, 3000L)
            }
        }
    }

    private fun cancelPipTransitionRunnables() {
        for (r in pipTransitionRunnables) {
            mainHandler.removeCallbacks(r)
        }
        pipTransitionRunnables.clear()
    }

    private fun postPipTransitionDelayed(delayMs: Long, block: () -> Unit) {
        val r = object : Runnable {
            override fun run() {
                pipTransitionRunnables.remove(this)
                block()
            }
        }
        pipTransitionRunnables.add(r)
        mainHandler.postDelayed(r, delayMs)
    }

    private fun cancelBackgroundTransitionRunnables() {
        for (r in backgroundTransitionRunnables) {
            mainHandler.removeCallbacks(r)
        }
        backgroundTransitionRunnables.clear()
    }

    private fun postBackgroundTransitionDelayed(delayMs: Long, block: () -> Unit) {
        val r = object : Runnable {
            override fun run() {
                backgroundTransitionRunnables.remove(this)
                block()
            }
        }
        backgroundTransitionRunnables.add(r)
        mainHandler.postDelayed(r, delayMs)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Best-effort notification permission for playback controls */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val app = application as NbanbeApplication
        settingsRepository = app.settingsRepository
        engineManager = app.geckoEngineManager
        touchSlopPx = ViewConfiguration.get(this).scaledTouchSlop.toFloat().coerceAtLeast(16f)

        requestNotificationPermissionIfNeeded()
        scheduleDailySilentUpdateCheck()

        val initialUrl = extractIncomingYouTubeUrl(intent)
        engineManager.initialize(initialUrl)
        engineManager.onShareRequested = { title, url ->
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, url)
            }
            runCatching {
                startActivity(Intent.createChooser(shareIntent, "동영상 공유"))
            }
        }
        engineManager.onOpenSettingsRequested = {
            showSettingsState = true
        }
        engineManager.onExternalUrlRequested = { url ->
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        }

        observePlaybackServiceSync()
        registerBackNavigation()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val activeSession by engineManager.activeSession.collectAsState()
                val miniSession by engineManager.miniSession.collectAsState()
                val obscuredSession by engineManager.obscuredSession.collectAsState()
                val navState by engineManager.navigationState.collectAsState()
                // Strip per-second position/duration ticks from Compose UI state to prevent
                // ~60 unnecessary full-screen recompositions per minute during video playback.
                val uiMediaStateFlow = remember(engineManager) {
                    engineManager.mediaState
                        .map { it.copy(positionSeconds = 0.0, durationSeconds = 0.0) }
                        .distinctUntilChanged()
                }
                val mediaState by uiMediaStateFlow.collectAsState(initial = MediaPlaybackState())
                val debugState by engineManager.debugState.collectAsState()
                val settings by settingsRepository.settingsFlow.collectAsState(initial = BrowserSettings())
                val isUpdatingExtension by engineManager.isUpdatingExtension.collectAsState()
                val sleepTimerRemainingSeconds by engineManager.sleepTimerRemainingSeconds.collectAsState()
                val activePrompt by engineManager.activePrompt.collectAsState()

                LaunchedEffect(settings.refreshRateMode) {
                    applyRefreshRateMode(settings.refreshRateMode)
                }

                LaunchedEffect(settings) {
                    currentSettings = settings
                }

                LaunchedEffect(
                    settings.autoPipEnabled,
                    mediaState.isPlaying,
                    mediaState.isActive,
                    mediaState.isShortsPage,
                    isInPipModeState
                ) {
                    if (!isInPipModeState) {
                        updateAutoPipParams(
                            shouldAutoEnter = settings.autoPipEnabled &&
                                (mediaState.isPlaying || mediaState.isActive)
                        )
                    }
                }

                // Semi-automatic fullscreen: enter via YouTube button (keeps native fullscreen UI),
                // auto-exit cleanly when user rotates device back upright to portrait!
                LaunchedEffect(navState.isFullscreenVideo, isInPipModeState) {
                    val immersive = navState.isFullscreenVideo && !isInPipModeState
                    isImmersiveFullscreen = immersive
                    updateSystemBarsForFullscreen(immersive)
                    if (immersive) {
                        fullscreenEnteredAtMs = SystemClock.elapsedRealtime()
                        startPortraitAutoExitSensor()
                    } else {
                        stopPortraitAutoExitSensor()
                        restoreSystemScreenBrightness()
                        fullscreenGestureHudState = null
                    }
                    if (!isInPipModeState) {
                        requestedOrientation = if (navState.isFullscreenVideo) {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    BrowserScreen(
                        activeSession = activeSession,
                        miniSession = miniSession,
                        obscuredSession = obscuredSession,
                        navigationState = navState,
                        mediaState = mediaState,
                        debugState = debugState,
                        debugOverlayEnabled = settings.debugOverlayEnabled,
                        adBlockerSummary = "${settings.installedAdBlockerName} ${settings.installedAdBlockerVersion}",
                        isInstallingInitialAdBlocker = isUpdatingExtension && settings.installedAdBlockerId.isBlank(),
                        isInPipMode = isInPipModeState,
                        fullscreenGestureHud = fullscreenGestureHudState,
                        onClearDebugLogs = { engineManager.clearDebugLogs() },
                        onEnterMiniPlayer = { engineManager.enterMiniPlayer() },
                        onExpandMiniPlayer = { engineManager.expandMiniPlayer() },
                        onCloseMiniPlayer = { engineManager.closeMiniPlayer() },
                        onClosePopup = { engineManager.closePopupSession() },
                        onTogglePlayPause = { engineManager.togglePlayPause() }
                    )

                    if (showSettingsState && !isInPipModeState) {
                        SettingsScreen(
                            settings = settings,
                            isUpdatingExtension = isUpdatingExtension,
                            sleepTimerRemainingSeconds = sleepTimerRemainingSeconds,
                            backupStatusMessage = backupStatusMessage,
                            onBack = {
                                backupStatusMessage = ""
                                showSettingsState = false
                            },
                            onShowShortsBottomBarChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowShortsBottomBar(enabled) }
                            },
                            onShowShortsHomeChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowShortsHome(enabled) }
                            },
                            onShowShortsSearchChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowShortsSearch(enabled) }
                            },
                            onShowShortsChannelChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowShortsChannel(enabled) }
                            },
                            onShowShortsSubscriptionsChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowShortsSubscriptions(enabled) }
                            },
                            onRedirectShortsChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setRedirectShortsToWatch(enabled) }
                            },
                            onAutoNextShortsChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setAutoNextShorts(enabled) }
                            },
                            onShowPostsHomeChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowPostsHome(enabled) }
                            },
                            onShowPostsSubscriptionsChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowPostsSubscriptions(enabled) }
                            },
                            onShowPostsSearchChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowPostsSearch(enabled) }
                            },
                            onShowPostsChannelChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowPostsChannel(enabled) }
                            },
                            onHideCommentsChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setHideComments(enabled) }
                            },
                            onHideAiChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setHideAiFeatures(enabled) }
                            },
                            onHidePopupsAndShoppingChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setHidePopupsAndShopping(enabled) }
                            },
                            onReturnYoutubeDislikeChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setReturnYoutubeDislikeEnabled(enabled) }
                            },
                            onDebugOverlayChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setDebugOverlayEnabled(enabled) }
                            },
                            onRefreshRateModeSelected = { mode ->
                                lifecycleScope.launch { settingsRepository.setRefreshRateMode(mode) }
                            },
                            onFullscreenGesturesChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setFullscreenGesturesEnabled(enabled) }
                            },
                            onQualitySelected = { quality ->
                                lifecycleScope.launch { settingsRepository.setPreferredQuality(quality) }
                            },
                            onShortsQualitySelected = { quality ->
                                lifecycleScope.launch { settingsRepository.setPreferredShortsQuality(quality) }
                            },
                            onDefaultPlaybackSpeedSelected = { speed ->
                                lifecycleScope.launch { settingsRepository.setDefaultPlaybackSpeed(speed) }
                            },
                            onLoopSingleVideoChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setLoopSingleVideo(enabled) }
                            },
                            onSponsorBlockChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setSponsorBlockEnabled(enabled) }
                            },
                            onSponsorBlockCategoryToggled = { categoryKey, enabled ->
                                lifecycleScope.launch { settingsRepository.toggleSponsorBlockCategory(categoryKey, enabled) }
                            },
                            onShowEndScreenCardsChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowEndScreenCards(enabled) }
                            },
                            onSleepTimerMinutesSelected = { minutes ->
                                engineManager.setSleepTimerMinutes(minutes)
                            },
                            onBackgroundPlayChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setBackgroundPlayEnabled(enabled) }
                            },
                            onAutoPipChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setAutoPipEnabled(enabled) }
                            },
                            onShowAdVideosChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowAdVideos(enabled) }
                            },
                            onShowAdWaitBadgeChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setShowAdWaitBadge(enabled) }
                            },
                            onManualUpdateClick = {
                                lifecycleScope.launch {
                                    engineManager.ensureAdBlockerInstalled(forceCheck = true)
                                }
                            },
                            onExportSettingsClick = {
                                backupStatusMessage = ""
                                exportSettingsLauncher.launch("nbanbe-settings.json")
                            },
                            onImportSettingsClick = {
                                backupStatusMessage = ""
                                importSettingsLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            onAppUpdateChecked = { availableVersion ->
                                lifecycleScope.launch {
                                    settingsRepository.setAppUpdateCheckResult(
                                        checkedAtMillis = System.currentTimeMillis(),
                                        availableVersion = availableVersion
                                    )
                                }
                            }
                        )
                    }

                    val prompt = activePrompt
                    if (prompt != null && !isInPipModeState) {
                        WebPromptDialog(prompt = prompt)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        cancelBackgroundTransitionRunnables()
        if (isInPictureInPictureMode) {
            engineManager.keepPlaybackSessionActive()
        }
    }

    override fun onResume() {
        super.onResume()
        cancelBackgroundTransitionRunnables()
        pendingPauseKeepAlive?.let { mainHandler.removeCallbacks(it) }
        pendingPauseKeepAlive = null
        applyRefreshRateMode(currentSettings.refreshRateMode)
        if (isInPictureInPictureMode) {
            engineManager.keepPlaybackSessionActive()
            return
        }
        if (isImmersiveFullscreen && engineManager.navigationState.value.isFullscreenVideo) {
            startPortraitAutoExitSensor()
        }
        engineManager.setBackgroundMode(enabled = false, resumeIfPlaying = false)
        // Never allow normal foreground screen to remain stuck in video-only mode,
        // while preserving playback if we just returned from PiP or background.
        if (engineManager.miniSession.value == null) {
            val shouldResume = engineManager.wasRecentlyPlaying(3500L)
            engineManager.setVideoOnlyMode(enabled = false, resumeIfPlaying = shouldResume)
        }
    }

    override fun onPause() {
        super.onPause()
        stopPortraitAutoExitSensor()
        // Arm background guard and keep GeckoSession active BEFORE Android 12+ Auto-PiP
        // (which skips onUserLeaveHint) or background transition lets GeckoView/YouTube pause.
        if (isInPictureInPictureMode || currentSettings.backgroundPlayEnabled) {
            val shouldResume = engineManager.wasRecentlyPlaying(3500L)
            engineManager.keepPlaybackSessionActive()
            if (currentSettings.backgroundPlayEnabled &&
                (shouldResume || engineManager.mediaState.value.isActive)
            ) {
                engineManager.setBackgroundMode(enabled = true, resumeIfPlaying = shouldResume)
            }
            pendingPauseKeepAlive?.let { mainHandler.removeCallbacks(it) }
            val r = Runnable {
                pendingPauseKeepAlive = null
                if (isInPictureInPictureMode || currentSettings.backgroundPlayEnabled) {
                    engineManager.keepPlaybackSessionActive()
                }
            }
            pendingPauseKeepAlive = r
            mainHandler.postDelayed(r, 150L)
        }
    }

    override fun onStop() {
        super.onStop()
        cancelBackgroundTransitionRunnables()
        if (isInPictureInPictureMode) {
            engineManager.keepPlaybackSessionActive()
            return
        }
        val shouldResume = engineManager.wasRecentlyPlaying(4000L)
        val hasActiveMedia = shouldResume || engineManager.mediaState.value.isActive
        if (currentSettings.backgroundPlayEnabled && hasActiveMedia) {
            val resumeGen = engineManager.userPauseGeneration
            if (!PlaybackService.isRunning) {
                PlaybackService.startOrUpdate(this)
            }
            engineManager.keepPlaybackSessionActive()
            engineManager.setBackgroundMode(enabled = true, resumeIfPlaying = shouldResume)
            // GeckoView$Display.onSurfaceDestroyed() forces session.setActive(false) after onStop().
            // Re-assert active state + priority and recover playback if an unsolicited pause slipped through.
            val recoveryDelays = longArrayOf(120L, 380L, 850L)
            for (delayMs in recoveryDelays) {
                postBackgroundTransitionDelayed(delayMs) {
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                        currentSettings.backgroundPlayEnabled
                    ) {
                        engineManager.keepPlaybackSessionActive()
                        if (shouldResume &&
                            engineManager.userPauseGeneration == resumeGen &&
                            !engineManager.mediaState.value.isPlaying
                        ) {
                            engineManager.setBackgroundMode(enabled = true, resumeIfPlaying = true)
                            engineManager.play()
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val url = extractIncomingYouTubeUrl(intent)
        if (!url.isNullOrBlank()) {
            showSettingsState = false
            engineManager.closeMiniPlayer()
            engineManager.loadUrl(url)
        }
    }

    private fun extractIncomingYouTubeUrl(intent: Intent?): String? {
        if (intent == null) return null
        val rawCandidate = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                Regex("""https?://(?:m\.|www\.)?(?:youtube\.com|youtu\.be)/\S+""")
                    .find(sharedText)?.value
                    ?.trimEnd('.', ',', ')', ']', '>', '"', '\'')
            }
            else -> intent.dataString
        }?.trim() ?: return null

        val uri = runCatching { Uri.parse(rawCandidate) }.getOrNull() ?: return rawCandidate
        val host = uri.host?.lowercase() ?: return rawCandidate
        if (host == "youtu.be") {
            val videoId = uri.pathSegments.firstOrNull()?.takeIf { it.isNotBlank() } ?: return rawCandidate
            val tParam = uri.getQueryParameter("t")
            return buildString {
                append("https://m.youtube.com/watch?v=").append(videoId)
                if (!tParam.isNullOrBlank()) append("&t=").append(tParam)
            }
        }
        if (host == "www.youtube.com" || host == "youtube.com") {
            return uri.buildUpon().scheme("https").authority("m.youtube.com").build().toString()
        }
        return rawCandidate
    }

    private fun startPortraitAutoExitSensor() {
        if (portraitExitListener == null) {
            portraitExitListener = object : OrientationEventListener(this) {
                override fun onOrientationChanged(orientation: Int) {
                    if (orientation == ORIENTATION_UNKNOWN) return
                    if (!engineManager.navigationState.value.isFullscreenVideo || isInPipModeState) {
                        cancelPendingPortraitExit()
                        return
                    }
                    // Grace period after entering fullscreen via button so upright tap doesn't bounce out
                    if (SystemClock.elapsedRealtime() - fullscreenEnteredAtMs < 1300L) return

                    val isUprightPortrait = orientation <= 25 || orientation >= 335
                    if (isUprightPortrait) {
                        if (pendingPortraitExit == null) {
                            val runnable = Runnable {
                                pendingPortraitExit = null
                                if (engineManager.navigationState.value.isFullscreenVideo && !isInPipModeState) {
                                    engineManager.exitFullscreen()
                                }
                            }
                            pendingPortraitExit = runnable
                            mainHandler.postDelayed(runnable, 450L)
                        }
                    } else {
                        cancelPendingPortraitExit()
                    }
                }
            }
        }
        if (portraitExitListener?.canDetectOrientation() == true) {
            portraitExitListener?.enable()
        }
    }

    private fun stopPortraitAutoExitSensor() {
        cancelPendingPortraitExit()
        portraitExitListener?.disable()
    }

    private fun cancelPendingPortraitExit() {
        pendingPortraitExit?.let { mainHandler.removeCallbacks(it) }
        pendingPortraitExit = null
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val media = engineManager.mediaState.value
        if (currentSettings.autoPipEnabled && (media.isPlaying || media.isActive)) {
            enterPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState = isInPictureInPictureMode
        engineManager.isInPipMode = isInPictureInPictureMode
        cancelPipTransitionRunnables()
        val resumeGen = engineManager.userPauseGeneration

        if (isInPictureInPictureMode) {
            cancelBackgroundTransitionRunnables()
            mainHandler.removeCallbacks(pipKeepAliveRunnable)
            mainHandler.postDelayed(pipKeepAliveRunnable, 3000L)
            val shouldResume = engineManager.wasRecentlyPlaying(4000L)
            showSettingsState = false
            updateSystemBarsForFullscreen(false)
            // Handle Android 12+ Auto-PiP when entering directly from Mini Player:
            // promote miniPlayerSession to mainSession while keeping videoOnlyMode active!
            if (engineManager.miniSession.value != null) {
                engineManager.expandMiniPlayerForPip()
            }
            engineManager.keepPlaybackSessionActive()
            engineManager.setBackgroundMode(enabled = true, resumeIfPlaying = shouldResume)
            engineManager.setVideoOnlyMode(enabled = true, resumeIfPlaying = shouldResume)
            // Exit GeckoView DOM fullscreen when entering PiP so the fullscreen top-layer/backdrop
            // does not render a black screen inside the resized PiP SurfaceView.
            if (engineManager.navigationState.value.isFullscreenVideo) {
                engineManager.exitFullscreen()
            }
            if (shouldResume) {
                postPipTransitionDelayed(160L) {
                    if (isInPictureInPictureMode && engineManager.userPauseGeneration == resumeGen) {
                        engineManager.keepPlaybackSessionActive()
                        engineManager.play()
                    }
                }
                postPipTransitionDelayed(480L) {
                    if (isInPictureInPictureMode &&
                        engineManager.userPauseGeneration == resumeGen &&
                        !engineManager.mediaState.value.isPlaying
                    ) {
                        engineManager.keepPlaybackSessionActive()
                        engineManager.play()
                    }
                }
                postPipTransitionDelayed(950L) {
                    if (isInPictureInPictureMode &&
                        engineManager.userPauseGeneration == resumeGen &&
                        !engineManager.mediaState.value.isPlaying
                    ) {
                        engineManager.keepPlaybackSessionActive()
                        engineManager.play()
                    }
                }
            }
        } else {
            mainHandler.removeCallbacks(pipKeepAliveRunnable)
            // If lifecycle is CREATED (not STARTED/RESUMED), user tapped the PiP 'X' close button
            // rather than expanding back to the app -> seamlessly continue as background audio!
            val closedPipWithX = !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val shouldResume = engineManager.wasRecentlyPlaying(4000L)
            if (closedPipWithX && currentSettings.backgroundPlayEnabled) {
                // Enable backgroundMode BEFORE disabling videoOnlyMode so YouTube JS auto-pause stays blocked!
                engineManager.keepPlaybackSessionActive()
                engineManager.setBackgroundMode(enabled = true, resumeIfPlaying = shouldResume)
                engineManager.setVideoOnlyMode(enabled = false, resumeIfPlaying = shouldResume)
                if (shouldResume || engineManager.mediaState.value.isActive) {
                    if (!PlaybackService.isRunning) {
                        PlaybackService.startOrUpdate(this)
                    }
                }
                if (shouldResume && engineManager.userPauseGeneration == resumeGen) {
                    engineManager.play()
                }
                val bgRecoveryDelays = longArrayOf(180L, 480L, 900L)
                for (delayMs in bgRecoveryDelays) {
                    postPipTransitionDelayed(delayMs) {
                        if (!isInPictureInPictureMode &&
                            !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                            currentSettings.backgroundPlayEnabled
                        ) {
                            engineManager.keepPlaybackSessionActive()
                            if (shouldResume &&
                                engineManager.userPauseGeneration == resumeGen &&
                                !engineManager.mediaState.value.isPlaying
                            ) {
                                engineManager.setBackgroundMode(enabled = true, resumeIfPlaying = true)
                                engineManager.play()
                            }
                        }
                    }
                }
            } else {
                // Returning from PiP back to full app (including Shorts & Mini->PiP->Expand!) ->
                // keep session active and resume playback cleanly so SurfaceView never stalls gray/paused.
                engineManager.keepPlaybackSessionActive()
                engineManager.setBackgroundMode(enabled = false, resumeIfPlaying = false)
                engineManager.setVideoOnlyMode(enabled = false, resumeIfPlaying = shouldResume)
                if (shouldResume) {
                    postPipTransitionDelayed(220L) {
                        if (!isInPictureInPictureMode &&
                            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                            engineManager.userPauseGeneration == resumeGen
                        ) {
                            engineManager.keepPlaybackSessionActive()
                            engineManager.play()
                        }
                    }
                    postPipTransitionDelayed(520L) {
                        if (!isInPictureInPictureMode &&
                            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                            engineManager.userPauseGeneration == resumeGen &&
                            !engineManager.mediaState.value.isPlaying
                        ) {
                            engineManager.keepPlaybackSessionActive()
                            engineManager.play()
                        }
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            updateSystemBarsForFullscreen(isImmersiveFullscreen && !isInPictureInPictureMode)
        }
    }

    private fun applyRefreshRateMode(mode: RefreshRateMode) {
        val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        } ?: return

        val attrs = window.attributes
        if (mode == RefreshRateMode.AUTO) {
            attrs.preferredDisplayModeId = 0
            attrs.preferredRefreshRate = 0f
            window.attributes = attrs
            return
        }

        val activeMode = currentDisplay.mode
        val sameResolutionModes = currentDisplay.supportedModes.filter {
            it.physicalWidth == activeMode.physicalWidth &&
                it.physicalHeight == activeMode.physicalHeight
        }.ifEmpty { currentDisplay.supportedModes.toList() }

        val bestMode = sameResolutionModes.minByOrNull {
            kotlin.math.abs(it.refreshRate - mode.targetHz)
        } ?: activeMode

        attrs.preferredDisplayModeId = bestMode.modeId
        attrs.preferredRefreshRate = bestMode.refreshRate
        window.attributes = attrs
    }

    private fun updateSystemBarsForFullscreen(immersive: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (immersive) {
            controller.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
        } else {
            controller.show(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
        }
    }

    private fun enterPipMode() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        // If playing inside mini player, promote it cleanly without dropping videoOnlyMode
        if (engineManager.miniSession.value != null) {
            engineManager.expandMiniPlayerForPip()
        }
        // Arm the auto-pause guard BEFORE enterPictureInPictureMode triggers onPause()
        val shouldResume = engineManager.wasRecentlyPlaying(3000L)
        engineManager.keepPlaybackSessionActive()
        engineManager.setBackgroundMode(enabled = true, resumeIfPlaying = shouldResume)
        if (engineManager.navigationState.value.isFullscreenVideo) {
            engineManager.exitFullscreen()
        }
        // Only enable video-only mode inside onPictureInPictureModeChanged(true)
        // so cancelled PiP or screenshot events can never leave the screen stuck in video-only mode.
        val params = buildPipParams(autoEnter = currentSettings.autoPipEnabled)
        enterPictureInPictureMode(params)
    }

    private fun updateAutoPipParams(shouldAutoEnter: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            setPictureInPictureParams(buildPipParams(autoEnter = shouldAutoEnter))
        }
    }

    private fun buildPipParams(autoEnter: Boolean): PictureInPictureParams {
        val aspectRatio = if (engineManager.mediaState.value.isShortsPage) {
            Rational(9, 16)
        } else {
            Rational(16, 9)
        }
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(aspectRatio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(false)
        }
        return builder.build()
    }

    private fun observePlaybackServiceSync() {
        lifecycleScope.launch {
            combine(
                engineManager.mediaState,
                settingsRepository.settingsFlow
            ) { media, settings ->
                val shouldStart = settings.backgroundPlayEnabled &&
                    (media.isPlaying || (media.isActive && (media.isWatchPage || media.isShortsPage)))
                Pair(settings.backgroundPlayEnabled, shouldStart)
            }
                .distinctUntilChanged()
                .collect { (backgroundPlayEnabled, shouldStart) ->
                    if (shouldStart) {
                        if (!PlaybackService.isRunning) {
                            PlaybackService.startOrUpdate(this@MainActivity)
                        }
                    } else if (!backgroundPlayEnabled) {
                        PlaybackService.stop(this@MainActivity)
                    }
                    // When backgroundPlayEnabled is true and playback pauses/transitions,
                    // let PlaybackService manage its own 5s debounced shutdown so transient
                    // onDeactivated gaps in PiP/background never kill the foreground service.
                }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val gestureEligible = isImmersiveFullscreen &&
            !isInPipModeState &&
            currentSettings.fullscreenGesturesEnabled &&
            !showSettingsState &&
            engineManager.activePrompt.value == null

        if (!gestureEligible) {
            swipeTrackMode = SwipeTrackMode.NONE
            return super.dispatchTouchEvent(ev)
        }

        val viewW = window.decorView.width.toFloat().coerceAtLeast(1f)
        val viewH = window.decorView.height.toFloat().coerceAtLeast(1f)

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeDownX = ev.x
                swipeDownY = ev.y
                val inSafeY = ev.y in (viewH * 0.16f)..(viewH * 0.80f)
                // Restrict to outer 25% edges so the center 50% stays free for YouTube swipe-up & scrolling
                val inSideZone = ev.x < viewW * 0.25f || ev.x > viewW * 0.75f
                swipeTrackMode = if (inSafeY && inSideZone) SwipeTrackMode.NONE else SwipeTrackMode.IGNORED
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (swipeTrackMode == SwipeTrackMode.BRIGHTNESS || swipeTrackMode == SwipeTrackMode.VOLUME) {
                    scheduleHideFullscreenGestureHud()
                }
                swipeTrackMode = SwipeTrackMode.IGNORED
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - swipeDownX
                val dy = ev.y - swipeDownY
                if (swipeTrackMode == SwipeTrackMode.NONE) {
                    if (abs(dx) > touchSlopPx && abs(dx) >= abs(dy)) {
                        swipeTrackMode = SwipeTrackMode.IGNORED
                    } else if (abs(dy) > touchSlopPx * 1.4f && abs(dy) > abs(dx) * 1.6f) {
                        swipeTrackMode = if (swipeDownX < viewW * 0.5f) {
                            swipeStartBrightness = readCurrentScreenBrightness()
                            SwipeTrackMode.BRIGHTNESS
                        } else {
                            swipeStartVolumeFloat = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                            SwipeTrackMode.VOLUME
                        }
                        // Cancel the in-progress touch in GeckoView so no accidental tap/drawer triggers
                        val cancelEv = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancelEv)
                        cancelEv.recycle()
                        swipeDownY = ev.y
                    }
                }
                if (swipeTrackMode == SwipeTrackMode.BRIGHTNESS) {
                    val deltaFraction = (swipeDownY - ev.y) / (viewH * 0.62f)
                    val target = (swipeStartBrightness + deltaFraction).coerceIn(0.01f, 1.0f)
                    applyWindowScreenBrightness(target)
                    showFullscreenGestureHud(FullscreenGestureKind.BRIGHTNESS, (target * 100f).roundToInt())
                    return true
                } else if (swipeTrackMode == SwipeTrackMode.VOLUME) {
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val deltaSteps = ((swipeDownY - ev.y) / (viewH * 0.62f)) * maxVol
                    val targetVol = (swipeStartVolumeFloat + deltaSteps).roundToInt().coerceIn(0, maxVol)
                    val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (targetVol != currentVol) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                    }
                    val pct = ((targetVol.toFloat() / maxVol.toFloat()) * 100f).roundToInt()
                    showFullscreenGestureHud(FullscreenGestureKind.VOLUME, pct)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val consumed = swipeTrackMode == SwipeTrackMode.BRIGHTNESS || swipeTrackMode == SwipeTrackMode.VOLUME
                swipeTrackMode = SwipeTrackMode.NONE
                if (consumed) {
                    scheduleHideFullscreenGestureHud()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun readCurrentScreenBrightness(): Float {
        val currentAttr = window.attributes.screenBrightness
        if (currentAttr in 0f..1f) return currentAttr
        return runCatching {
            val sysVal = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            (sysVal / 255f).coerceIn(0.05f, 1.0f)
        }.getOrDefault(0.5f)
    }

    private fun applyWindowScreenBrightness(value: Float) {
        val attrs = window.attributes
        attrs.screenBrightness = value.coerceIn(0.01f, 1.0f)
        window.attributes = attrs
    }

    private fun restoreSystemScreenBrightness() {
        val attrs = window.attributes
        if (attrs.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
            attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = attrs
        }
    }

    private fun showFullscreenGestureHud(kind: FullscreenGestureKind, percent: Int) {
        hideGestureHudRunnable?.let { mainHandler.removeCallbacks(it) }
        hideGestureHudRunnable = null
        fullscreenGestureHudState = FullscreenGestureHudState(kind, percent.coerceIn(0, 100))
    }

    private fun scheduleHideFullscreenGestureHud() {
        hideGestureHudRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            hideGestureHudRunnable = null
            fullscreenGestureHudState = null
        }
        hideGestureHudRunnable = r
        mainHandler.postDelayed(r, 700L)
    }

    private fun scheduleDailySilentUpdateCheck() {
        lifecycleScope.launch {
            delay(8000L)
            val current = settingsRepository.getCurrentSettings()
            val now = System.currentTimeMillis()
            val dayMs = 24L * 60L * 60L * 1000L
            if (now - current.lastAppUpdateCheckMillis < dayMs) {
                // Clear stale badge if user already updated to that version
                if (current.availableAppUpdateVersion.isNotBlank() &&
                    AppUpdateChecker.compareVersions(current.availableAppUpdateVersion, BuildConfig.ACTIVE_VERSION) <= 0
                ) {
                    settingsRepository.setAppUpdateCheckResult(current.lastAppUpdateCheckMillis, "")
                }
                return@launch
            }
            when (
                val result = AppUpdateChecker.checkLatestRelease(
                    githubRepo = BuildConfig.GITHUB_REPO,
                    currentVersion = BuildConfig.ACTIVE_VERSION
                )
            ) {
                is UpdateCheckResult.UpdateAvailable -> {
                    settingsRepository.setAppUpdateCheckResult(now, result.release.latestVersion)
                }
                is UpdateCheckResult.UpToDate -> {
                    settingsRepository.setAppUpdateCheckResult(now, "")
                }
                is UpdateCheckResult.Error -> {
                    // Retry on next launch without updating lastAppUpdateCheckMillis
                }
            }
        }
    }

    override fun onDestroy() {
        engineManager.isInPipMode = false
        restoreSystemScreenBrightness()
        hideGestureHudRunnable?.let { mainHandler.removeCallbacks(it) }
        hideGestureHudRunnable = null
        cancelPipTransitionRunnables()
        cancelBackgroundTransitionRunnables()
        pendingPauseKeepAlive?.let { mainHandler.removeCallbacks(it) }
        pendingPauseKeepAlive = null
        mainHandler.removeCallbacks(pipKeepAliveRunnable)
        stopPortraitAutoExitSensor()
        engineManager.onShareRequested = null
        engineManager.onOpenSettingsRequested = null
        engineManager.onExternalUrlRequested = null
        super.onDestroy()
    }

    private fun registerBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!handleBackPress()) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    private fun handleBackPress(): Boolean {
        if (engineManager.navigationState.value.isFullscreenVideo) {
            engineManager.exitFullscreen()
            return true
        }
        if (showSettingsState) {
            showSettingsState = false
            return true
        }
        if (engineManager.goBack()) {
            return true
        }
        if (engineManager.miniSession.value != null) {
            engineManager.expandMiniPlayer()
            return true
        }
        return false
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
