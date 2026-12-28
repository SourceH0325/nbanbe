package com.example.nbanbe.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.example.nbanbe.MainActivity
import com.example.nbanbe.NbanbeApplication
import com.example.nbanbe.R
import com.example.nbanbe.engine.GeckoEngineManager
import com.example.nbanbe.engine.MediaPlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class PlaybackService : Service() {

    companion object {
        private const val CHANNEL_ID = "nbanbe_media_playback"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_PLAY_PAUSE = "com.example.nbanbe.action.PLAY_PAUSE"
        const val ACTION_REWIND_10 = "com.example.nbanbe.action.REWIND_10"
        const val ACTION_FORWARD_30 = "com.example.nbanbe.action.FORWARD_30"
        const val ACTION_PREVIOUS = "com.example.nbanbe.action.PREVIOUS"
        const val ACTION_NEXT = "com.example.nbanbe.action.NEXT"
        const val ACTION_STOP = "com.example.nbanbe.action.STOP"

        private const val CUSTOM_ACTION_REWIND_10 = "com.example.nbanbe.custom.REWIND_10"
        private const val CUSTOM_ACTION_FORWARD_30 = "com.example.nbanbe.custom.FORWARD_30"
        private const val WAKELOCK_TIMEOUT_MS = 3L * 60L * 60L * 1000L // 3 hours safety cap

        @Volatile
        var isRunning: Boolean = false
            private set

        private val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build()
        }

        fun startOrUpdate(context: Context) {
            val intent = Intent(context, PlaybackService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PlaybackService::class.java))
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pendingStopJob: Job? = null

    private lateinit var engineManager: GeckoEngineManager
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var notificationManager: NotificationManager
    private var wakeLock: PowerManager.WakeLock? = null

    private var cachedArtworkVideoId: String = ""
    private var cachedArtworkBitmap: Bitmap? = null
    private var lastMetadataKey: String = ""
    private var lastNotificationKey: String = ""
    private var lastPlaybackPlaying: Boolean? = null
    private var lastPlaybackPositionMs: Long = -1L
    private var lastPlaybackUpdateElapsedMs: Long = 0L

    private var noisyReceiverRegistered = false
    private val noisyAudioReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                engineManager.pause()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        val app = application as NbanbeApplication
        engineManager = app.geckoEngineManager
        notificationManager = getSystemService(NotificationManager::class.java)
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nbanbe:MediaPlaybackLock")?.apply {
                setReferenceCounted(false)
            }
        }.getOrNull()

        createNotificationChannel()
        initMediaSession()
        registerNoisyReceiver()

        serviceScope.launch {
            engineManager.mediaState.collectLatest { state ->
                if (state.videoId.isNotBlank() && state.videoId != cachedArtworkVideoId) {
                    loadArtworkForVideo(state.videoId)
                }
                syncWakeLock(state.isPlaying)
                updateMediaSessionAndNotification(state)
                if (!state.isActive && !state.isPlaying && !engineManager.isInPipMode) {
                    // Debounce stopSelf so brief onDeactivated -> onActivated gaps during
                    // background auto-next track transitions don't kill the foreground service.
                    if (pendingStopJob == null || pendingStopJob?.isActive != true) {
                        pendingStopJob = serviceScope.launch {
                            delay(5000L)
                            val latest = engineManager.mediaState.value
                            if (!latest.isActive && !latest.isPlaying && !engineManager.isInPipMode) {
                                stopForeground(STOP_FOREGROUND_REMOVE)
                                stopSelf()
                            }
                        }
                    }
                } else {
                    pendingStopJob?.cancel()
                    pendingStopJob = null
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always satisfy Android 12+ foreground service start contract before processing actions
        val currentState = engineManager.mediaState.value
        val notification = buildNotification(currentState)
        val startedForeground = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
            true
        }.getOrDefault(false)
        if (!startedForeground) {
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_PLAY_PAUSE -> {
                engineManager.keepPlaybackSessionActive()
                engineManager.togglePlayPause()
            }
            ACTION_REWIND_10 -> engineManager.seekBy(-10.0)
            ACTION_FORWARD_30 -> engineManager.seekBy(30.0)
            ACTION_PREVIOUS -> engineManager.skipToPrevious()
            ACTION_NEXT -> engineManager.skipToNext()
            ACTION_STOP -> {
                engineManager.pause()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        syncWakeLock(false)
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(noisyAudioReceiver) }
            noisyReceiverRegistered = false
        }
        mediaSession.isActive = false
        mediaSession.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun syncWakeLock(shouldHold: Boolean) {
        val lock = wakeLock ?: return
        runCatching {
            if (shouldHold) {
                if (!lock.isHeld) {
                    lock.acquire(WAKELOCK_TIMEOUT_MS)
                }
            } else if (lock.isHeld) {
                lock.release()
            }
        }
    }

    private fun initMediaSession() {
        mediaSession = MediaSessionCompat(this, "NbanbeMediaSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    engineManager.play()
                }

                override fun onPause() {
                    engineManager.pause()
                }

                override fun onSkipToPrevious() {
                    engineManager.skipToPrevious()
                }

                override fun onSkipToNext() {
                    engineManager.skipToNext()
                }

                override fun onRewind() {
                    engineManager.seekBy(-10.0)
                }

                override fun onFastForward() {
                    engineManager.seekBy(30.0)
                }

                override fun onSeekTo(pos: Long) {
                    engineManager.seekTo(pos / 1000.0)
                }

                override fun onCustomAction(action: String?, extras: Bundle?) {
                    when (action) {
                        CUSTOM_ACTION_REWIND_10 -> engineManager.seekBy(-10.0)
                        CUSTOM_ACTION_FORWARD_30 -> engineManager.seekBy(30.0)
                    }
                }

                override fun onStop() {
                    engineManager.pause()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            })
            isActive = true
        }
    }

    private fun loadArtworkForVideo(videoId: String) {
        cachedArtworkVideoId = videoId
        cachedArtworkBitmap = null
        serviceScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                fetchThumbnailBitmap(videoId)
            }
            if (bitmap != null && cachedArtworkVideoId == videoId) {
                cachedArtworkBitmap = bitmap
                updateMediaSessionAndNotification(engineManager.mediaState.value)
            }
        }
    }

    private fun fetchThumbnailBitmap(videoId: String): Bitmap? {
        val urls = listOf(
            "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"
        )
        for (url in urls) {
            try {
                val request = Request.Builder().url(url).build()
                val bmp = sharedHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        null
                    } else {
                        response.body?.byteStream()?.let { BitmapFactory.decodeStream(it) }
                    }
                }
                if (bmp != null) return bmp
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun updateMediaSessionAndNotification(state: MediaPlaybackState) {
        val title = state.title.ifBlank { "YouTube" }
        val artist = state.artist.ifBlank { "nbanbe" }
        val durationMs = (state.durationSeconds * 1000.0).toLong().coerceAtLeast(0L)
        val positionMs = (state.positionSeconds * 1000.0).toLong().coerceAtLeast(0L)
        val hasArt = cachedArtworkBitmap != null

        val metadataKey = "$title|$artist|$durationMs|$cachedArtworkVideoId|$hasArt"
        if (metadataKey != lastMetadataKey) {
            lastMetadataKey = metadataKey
            val metaBuilder = MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs)

            cachedArtworkBitmap?.let { bmp ->
                metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bmp)
                metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, bmp)
            }
            mediaSession.setMetadata(metaBuilder.build())
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val stateChanged = lastPlaybackPlaying != state.isPlaying
        val expectedPosMs = if (lastPlaybackPlaying == true && lastPlaybackPositionMs >= 0L) {
            lastPlaybackPositionMs + (nowElapsed - lastPlaybackUpdateElapsedMs)
        } else {
            lastPlaybackPositionMs
        }
        val positionDrifted = lastPlaybackPositionMs < 0L || kotlin.math.abs(positionMs - expectedPosMs) > 1500L
        val periodicSyncDue = (nowElapsed - lastPlaybackUpdateElapsedMs) >= 5000L

        if (stateChanged || positionDrifted || periodicSyncDue) {
            lastPlaybackPlaying = state.isPlaying
            lastPlaybackPositionMs = positionMs
            lastPlaybackUpdateElapsedMs = nowElapsed

            val rewind10Custom = PlaybackStateCompat.CustomAction.Builder(
                CUSTOM_ACTION_REWIND_10,
                "10초 뒤로",
                R.drawable.ic_replay_10
            ).build()

            val forward30Custom = PlaybackStateCompat.CustomAction.Builder(
                CUSTOM_ACTION_FORWARD_30,
                "30초 앞으로",
                R.drawable.ic_forward_30
            ).build()

            val playbackState = PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_STOP
                )
                .addCustomAction(rewind10Custom)
                .addCustomAction(forward30Custom)
                .setState(
                    if (state.isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    positionMs,
                    if (state.isPlaying) 1.0f else 0.0f,
                    nowElapsed
                )
                .build()
            mediaSession.setPlaybackState(playbackState)
        }

        // Only repost the Notification when visible fields (title/artist/isPlaying/artwork) change.
        // Reposting with a large bitmap on every 1s position tick triggers Android notification rate-limiting.
        val notificationKey = "$title|$artist|${state.isPlaying}|$cachedArtworkVideoId|$hasArt"
        if (notificationKey != lastNotificationKey) {
            lastNotificationKey = notificationKey
            notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
        }
    }

    private fun buildNotification(state: MediaPlaybackState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val rewind10Action = NotificationCompat.Action(
            R.drawable.ic_replay_10,
            "10초 뒤로",
            servicePendingIntent(ACTION_REWIND_10, 1)
        )

        val prevAction = NotificationCompat.Action(
            R.drawable.ic_skip_previous,
            "이전 영상",
            servicePendingIntent(ACTION_PREVIOUS, 2)
        )

        val playPauseAction = NotificationCompat.Action(
            if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            if (state.isPlaying) "일시정지" else "재생",
            servicePendingIntent(ACTION_PLAY_PAUSE, 3)
        )

        val nextAction = NotificationCompat.Action(
            R.drawable.ic_skip_next,
            "다음 영상",
            servicePendingIntent(ACTION_NEXT, 4)
        )

        val forward30Action = NotificationCompat.Action(
            R.drawable.ic_forward_30,
            "30초 앞으로",
            servicePendingIntent(ACTION_FORWARD_30, 5)
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(state.title.ifBlank { "YouTube" })
            .setContentText(state.artist.ifBlank { "nbanbe" })
            .setContentIntent(openAppIntent)
            .setOngoing(state.isPlaying)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(rewind10Action)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .addAction(forward30Action)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(1, 2, 3)
            )

        cachedArtworkBitmap?.let { builder.setLargeIcon(it) }
        return builder.build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).apply {
            this.action = action
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_playback_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_playback_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(
            this,
            noisyAudioReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        noisyReceiverRegistered = true
    }
}
