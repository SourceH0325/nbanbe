package com.example.nbanbe

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Rational
import android.view.OrientationEventListener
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.example.nbanbe.data.BrowserSettings
import com.example.nbanbe.data.RefreshRateMode
import com.example.nbanbe.data.SettingsRepository
import com.example.nbanbe.engine.GeckoEngineManager
import com.example.nbanbe.media.PlaybackService
import com.example.nbanbe.ui.BrowserScreen
import com.example.nbanbe.ui.SettingsScreen
import com.example.nbanbe.ui.WebPromptDialog
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var engineManager: GeckoEngineManager

    private var isInPipModeState by mutableStateOf(false)
    private var showSettingsState by mutableStateOf(false)
    private var isImmersiveFullscreen by mutableStateOf(false)
    private var currentSettings: BrowserSettings = BrowserSettings()
    private var fullscreenEnteredAtMs: Long = 0L
    private var portraitExitListener: OrientationEventListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingPortraitExit: Runnable? = null
    private val pipKeepAliveRunnable = object : Runnable {
        override fun run() {
            if (isInPictureInPictureMode) {
                engineManager.keepPlaybackSessionActive()
                mainHandler.postDelayed(this, 3000L)
            }
        }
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

        requestNotificationPermissionIfNeeded()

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
                val mediaState by engineManager.mediaState.collectAsState()
                val debugState by engineManager.debugState.collectAsState()
                val settings by settingsRepository.settingsFlow.collectAsState(initial = BrowserSettings())
                val isUpdatingExtension by engineManager.isUpdatingExtension.collectAsState()
                val sleepTimerRemainingSeconds by engineManager.sleepTimerRemainingSeconds.collectAsState()
                val activePrompt by engineManager.activePrompt.collectAsState()

                LaunchedEffect(settings.refreshRateMode) {
                    applyRefreshRateMode(settings.refreshRateMode)
                }

                LaunchedEffect(settings, mediaState.isPlaying, mediaState.isActive, isInPipModeState) {
                    currentSettings = settings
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
                        isInPipMode = isInPipModeState,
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
                            onBack = { showSettingsState = false },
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
                            onDebugOverlayChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setDebugOverlayEnabled(enabled) }
                            },
                            onRefreshRateModeSelected = { mode ->
                                lifecycleScope.launch { settingsRepository.setRefreshRateMode(mode) }
                            },
                            onQualitySelected = { quality ->
                                lifecycleScope.launch { settingsRepository.setPreferredQuality(quality) }
                            },
                            onShortsQualitySelected = { quality ->
                                lifecycleScope.launch { settingsRepository.setPreferredShortsQuality(quality) }
                            },
                            onSponsorBlockChanged = { enabled ->
                                lifecycleScope.launch { settingsRepository.setSponsorBlockEnabled(enabled) }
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
        if (isInPictureInPictureMode) {
            engineManager.keepPlaybackSessionActive()
        } else {
            engineManager.setBackgroundMode(enabled = false, resumeIfPlaying = false)
        }
    }

    override fun onResume() {
        super.onResume()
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
            val shouldResume = engineManager.wasRecentlyPlaying(2500L)
            engineManager.setVideoOnlyMode(enabled = false, resumeIfPlaying = shouldResume)
        }
    }

    override fun onPause() {
        super.onPause()
        stopPortraitAutoExitSensor()
        // Keep GeckoSession active when entering PiP or background playback
        if (isInPictureInPictureMode || currentSettings.backgroundPlayEnabled) {
            engineManager.keepPlaybackSessionActive()
        }
    }

    override fun onStop() {
        super.onStop()
        if (currentSettings.backgroundPlayEnabled &&
            (engineManager.mediaState.value.isPlaying || engineManager.mediaState.value.isActive)
        ) {
            engineManager.setBackgroundMode(enabled = true, resumeIfPlaying = engineManager.mediaState.value.isPlaying)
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
        if (isInPictureInPictureMode) {
            mainHandler.removeCallbacks(pipKeepAliveRunnable)
            mainHandler.postDelayed(pipKeepAliveRunnable, 3000L)
            val shouldResume = engineManager.wasRecentlyPlaying(3000L)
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
                window.decorView.postDelayed({
                    if (isInPictureInPictureMode) {
                        engineManager.keepPlaybackSessionActive()
                        engineManager.play()
                    }
                }, 160L)
                window.decorView.postDelayed({
                    if (isInPictureInPictureMode && !engineManager.mediaState.value.isPlaying) {
                        engineManager.keepPlaybackSessionActive()
                        engineManager.play()
                    }
                }, 480L)
            }
        } else {
            mainHandler.removeCallbacks(pipKeepAliveRunnable)
            // If lifecycle is CREATED (not STARTED/RESUMED), user tapped the PiP 'X' close button
            // rather than expanding back to the app -> seamlessly continue as background audio!
            val closedPipWithX = !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val wasPlayingOrActive =
                engineManager.wasRecentlyPlaying(3500L) || engineManager.mediaState.value.isActive
            if (closedPipWithX && currentSettings.backgroundPlayEnabled) {
                // Enable backgroundMode BEFORE disabling videoOnlyMode so YouTube JS auto-pause stays blocked!
                engineManager.setBackgroundMode(enabled = true, resumeIfPlaying = true)
                engineManager.setVideoOnlyMode(enabled = false, resumeIfPlaying = true)
                PlaybackService.startOrUpdate(this)
                engineManager.play()
                window.decorView.postDelayed({
                    if (!isInPictureInPictureMode &&
                        !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                        currentSettings.backgroundPlayEnabled
                    ) {
                        engineManager.setBackgroundMode(enabled = true, resumeIfPlaying = true)
                        engineManager.play()
                    }
                }, 250L)
            } else {
                // Returning from PiP back to full app (including Shorts & Mini->PiP->Expand!) ->
                // keep session active and resume playback cleanly so SurfaceView never stalls gray/paused.
                engineManager.keepPlaybackSessionActive()
                engineManager.setBackgroundMode(enabled = false, resumeIfPlaying = false)
                engineManager.setVideoOnlyMode(enabled = false, resumeIfPlaying = wasPlayingOrActive)
                if (wasPlayingOrActive) {
                    window.decorView.postDelayed({
                        if (!isInPictureInPictureMode && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                            engineManager.keepPlaybackSessionActive()
                            engineManager.play()
                        }
                    }, 220L)
                    window.decorView.postDelayed({
                        if (!isInPictureInPictureMode &&
                            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                            !engineManager.mediaState.value.isPlaying
                        ) {
                            engineManager.keepPlaybackSessionActive()
                            engineManager.play()
                        }
                    }, 520L)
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
            ) { media, settings -> Pair(media, settings) }
                .collect { (media, settings) ->
                    if (settings.backgroundPlayEnabled && (media.isPlaying || (media.isShortsPage && media.isActive))) {
                        PlaybackService.startOrUpdate(this@MainActivity)
                    } else if (!settings.backgroundPlayEnabled || (!media.isActive && !media.isPlaying)) {
                        PlaybackService.stop(this@MainActivity)
                    }
                }
        }
    }

    override fun onDestroy() {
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
