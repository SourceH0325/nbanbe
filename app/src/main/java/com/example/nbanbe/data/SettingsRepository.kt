package com.example.nbanbe.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "nbanbe_settings"
)

enum class VideoQuality(val jsKey: String, val label: String) {
    AUTO("auto", "자동"),
    P480("480p", "480p"),
    P720("720p", "720p (HD)"),
    P1080("1080p", "1080p (Full HD)"),
    P1440("1440p", "1440p (2K)"),
    P2160("2160p", "2160p (4K)");

    companion object {
        fun fromJsKey(key: String?): VideoQuality =
            entries.firstOrNull { it.jsKey == key } ?: AUTO
    }
}

enum class RefreshRateMode(val key: String, val label: String, val targetHz: Float) {
    AUTO("auto", "자동 (시스템 기본)", 0f),
    HZ_60("60", "60Hz (배터리 절약)", 60f),
    HZ_120("120", "120Hz (부드러운 화면)", 120f);

    companion object {
        fun fromKey(key: String?): RefreshRateMode =
            entries.firstOrNull { it.key == key } ?: AUTO
    }
}

data class BrowserSettings(
    // Granular Shorts visibility toggles (true = 표시, false = 숨김)
    val showShortsBottomBar: Boolean = false,
    val showShortsHome: Boolean = false,
    val showShortsSearch: Boolean = false,
    val showShortsChannel: Boolean = false,
    val showShortsSubscriptions: Boolean = false,
    val redirectShortsToWatch: Boolean = true,
    val autoNextShorts: Boolean = true,

    // Granular Community Posts (게시물) visibility toggles (true = 표시, false = 숨김)
    val showPostsHome: Boolean = false,
    val showPostsSubscriptions: Boolean = false,
    val showPostsSearch: Boolean = false,
    val showPostsChannel: Boolean = true,

    // Other YouTube UI toggles
    val hideComments: Boolean = false,
    val hideAiFeatures: Boolean = true,
    val debugOverlayEnabled: Boolean = false,

    // Display behavior
    val refreshRateMode: RefreshRateMode = RefreshRateMode.AUTO,

    // Playback & Quality
    val preferredQuality: VideoQuality = VideoQuality.AUTO,
    val preferredShortsQuality: VideoQuality = VideoQuality.AUTO,
    val sponsorBlockEnabled: Boolean = true,
    val showEndScreenCards: Boolean = true,
    val backgroundPlayEnabled: Boolean = true,
    val autoPipEnabled: Boolean = true,

    // Ad-blocker state (uBlock Origin)
    val showAdVideos: Boolean = false,
    val showAdWaitBadge: Boolean = true,
    val installedAdBlockerId: String = "",
    val installedAdBlockerName: String = "미설치",
    val installedAdBlockerVersion: String = "-",
    val lastAdBlockerUpdateMillis: Long = 0L,
    val adBlockerStatusMessage: String = ""
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val SHOW_SHORTS_BOTTOM_BAR = booleanPreferencesKey("show_shorts_bottom_bar")
        val SHOW_SHORTS_HOME = booleanPreferencesKey("show_shorts_home")
        val SHOW_SHORTS_SEARCH = booleanPreferencesKey("show_shorts_search")
        val SHOW_SHORTS_CHANNEL = booleanPreferencesKey("show_shorts_channel")
        val SHOW_SHORTS_SUBSCRIPTIONS = booleanPreferencesKey("show_shorts_subscriptions")
        val REDIRECT_SHORTS = booleanPreferencesKey("redirect_shorts_to_watch")
        val AUTO_NEXT_SHORTS = booleanPreferencesKey("auto_next_shorts")

        val SHOW_POSTS_HOME = booleanPreferencesKey("show_posts_home")
        val SHOW_POSTS_SUBSCRIPTIONS = booleanPreferencesKey("show_posts_subscriptions")
        val SHOW_POSTS_SEARCH = booleanPreferencesKey("show_posts_search")
        val SHOW_POSTS_CHANNEL = booleanPreferencesKey("show_posts_channel")

        val HIDE_COMMENTS = booleanPreferencesKey("hide_comments")
        val HIDE_AI = booleanPreferencesKey("hide_ai_features")
        val DEBUG_OVERLAY = booleanPreferencesKey("debug_overlay_enabled")
        val REFRESH_RATE_MODE = stringPreferencesKey("refresh_rate_mode")
        val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
        val PREFERRED_SHORTS_QUALITY = stringPreferencesKey("preferred_shorts_quality")
        val SPONSOR_BLOCK = booleanPreferencesKey("sponsor_block_enabled")
        val SHOW_END_SCREEN_CARDS = booleanPreferencesKey("show_end_screen_cards")
        val BACKGROUND_PLAY = booleanPreferencesKey("background_play_enabled")
        val AUTO_PIP = booleanPreferencesKey("auto_pip_enabled")

        val SHOW_AD_VIDEOS = booleanPreferencesKey("show_ad_videos")
        val SHOW_AD_WAIT_BADGE = booleanPreferencesKey("show_ad_wait_badge")
        val INSTALLED_ADBLOCKER_ID = stringPreferencesKey("installed_adblocker_id")
        val INSTALLED_ADBLOCKER_NAME = stringPreferencesKey("installed_adblocker_name")
        val INSTALLED_ADBLOCKER_VERSION = stringPreferencesKey("installed_adblocker_version")
        val LAST_ADBLOCKER_UPDATE = longPreferencesKey("last_adblocker_update_millis")
        val ADBLOCKER_STATUS = stringPreferencesKey("adblocker_status_message")
    }

    val settingsFlow: Flow<BrowserSettings> = context.settingsDataStore.data.map { prefs ->
        BrowserSettings(
            showShortsBottomBar = prefs[Keys.SHOW_SHORTS_BOTTOM_BAR] ?: false,
            showShortsHome = prefs[Keys.SHOW_SHORTS_HOME] ?: false,
            showShortsSearch = prefs[Keys.SHOW_SHORTS_SEARCH] ?: false,
            showShortsChannel = prefs[Keys.SHOW_SHORTS_CHANNEL] ?: false,
            showShortsSubscriptions = prefs[Keys.SHOW_SHORTS_SUBSCRIPTIONS] ?: false,
            redirectShortsToWatch = prefs[Keys.REDIRECT_SHORTS] ?: true,
            autoNextShorts = prefs[Keys.AUTO_NEXT_SHORTS] ?: true,

            showPostsHome = prefs[Keys.SHOW_POSTS_HOME] ?: false,
            showPostsSubscriptions = prefs[Keys.SHOW_POSTS_SUBSCRIPTIONS] ?: false,
            showPostsSearch = prefs[Keys.SHOW_POSTS_SEARCH] ?: false,
            showPostsChannel = prefs[Keys.SHOW_POSTS_CHANNEL] ?: true,

            hideComments = prefs[Keys.HIDE_COMMENTS] ?: false,
            hideAiFeatures = prefs[Keys.HIDE_AI] ?: true,
            debugOverlayEnabled = prefs[Keys.DEBUG_OVERLAY] ?: false,
            refreshRateMode = RefreshRateMode.fromKey(prefs[Keys.REFRESH_RATE_MODE]),
            preferredQuality = VideoQuality.fromJsKey(prefs[Keys.PREFERRED_QUALITY]),
            preferredShortsQuality = VideoQuality.fromJsKey(prefs[Keys.PREFERRED_SHORTS_QUALITY]),
            sponsorBlockEnabled = prefs[Keys.SPONSOR_BLOCK] ?: true,
            showEndScreenCards = prefs[Keys.SHOW_END_SCREEN_CARDS] ?: true,
            backgroundPlayEnabled = prefs[Keys.BACKGROUND_PLAY] ?: true,
            autoPipEnabled = prefs[Keys.AUTO_PIP] ?: true,
            showAdVideos = prefs[Keys.SHOW_AD_VIDEOS] ?: false,
            showAdWaitBadge = prefs[Keys.SHOW_AD_WAIT_BADGE] ?: true,
            installedAdBlockerId = prefs[Keys.INSTALLED_ADBLOCKER_ID] ?: "",
            installedAdBlockerName = prefs[Keys.INSTALLED_ADBLOCKER_NAME] ?: "미설치",
            installedAdBlockerVersion = prefs[Keys.INSTALLED_ADBLOCKER_VERSION] ?: "-",
            lastAdBlockerUpdateMillis = prefs[Keys.LAST_ADBLOCKER_UPDATE] ?: 0L,
            adBlockerStatusMessage = prefs[Keys.ADBLOCKER_STATUS] ?: ""
        )
    }

    suspend fun getCurrentSettings(): BrowserSettings = settingsFlow.first()

    suspend fun setShowShortsBottomBar(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_SHORTS_BOTTOM_BAR] = enabled }
    }

    suspend fun setShowShortsHome(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_SHORTS_HOME] = enabled }
    }

    suspend fun setShowShortsSearch(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_SHORTS_SEARCH] = enabled }
    }

    suspend fun setShowShortsChannel(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_SHORTS_CHANNEL] = enabled }
    }

    suspend fun setShowShortsSubscriptions(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_SHORTS_SUBSCRIPTIONS] = enabled }
    }

    suspend fun setRedirectShortsToWatch(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.REDIRECT_SHORTS] = enabled }
    }

    suspend fun setAutoNextShorts(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_NEXT_SHORTS] = enabled }
    }

    suspend fun setShowPostsHome(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_POSTS_HOME] = enabled }
    }

    suspend fun setShowPostsSubscriptions(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_POSTS_SUBSCRIPTIONS] = enabled }
    }

    suspend fun setShowPostsSearch(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_POSTS_SEARCH] = enabled }
    }

    suspend fun setShowPostsChannel(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_POSTS_CHANNEL] = enabled }
    }

    suspend fun setHideComments(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HIDE_COMMENTS] = enabled }
    }

    suspend fun setDebugOverlayEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DEBUG_OVERLAY] = enabled }
    }

    suspend fun setHideAiFeatures(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HIDE_AI] = enabled }
    }

    suspend fun setRefreshRateMode(mode: RefreshRateMode) {
        context.settingsDataStore.edit { it[Keys.REFRESH_RATE_MODE] = mode.key }
    }

    suspend fun setPreferredQuality(quality: VideoQuality) {
        context.settingsDataStore.edit { it[Keys.PREFERRED_QUALITY] = quality.jsKey }
    }

    suspend fun setPreferredShortsQuality(quality: VideoQuality) {
        context.settingsDataStore.edit { it[Keys.PREFERRED_SHORTS_QUALITY] = quality.jsKey }
    }

    suspend fun setSponsorBlockEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SPONSOR_BLOCK] = enabled }
    }

    suspend fun setShowEndScreenCards(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_END_SCREEN_CARDS] = enabled }
    }

    suspend fun setBackgroundPlayEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.BACKGROUND_PLAY] = enabled }
    }

    suspend fun setAutoPipEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_PIP] = enabled }
    }

    suspend fun setShowAdVideos(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_AD_VIDEOS] = enabled }
    }

    suspend fun setShowAdWaitBadge(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_AD_WAIT_BADGE] = enabled }
    }

    suspend fun updateAdBlockerMetadata(
        id: String,
        name: String,
        version: String,
        updatedAtMillis: Long,
        statusMessage: String
    ) {
        context.settingsDataStore.edit {
            it[Keys.INSTALLED_ADBLOCKER_ID] = id
            it[Keys.INSTALLED_ADBLOCKER_NAME] = name
            it[Keys.INSTALLED_ADBLOCKER_VERSION] = version
            it[Keys.LAST_ADBLOCKER_UPDATE] = updatedAtMillis
            it[Keys.ADBLOCKER_STATUS] = statusMessage
        }
    }

    suspend fun setAdBlockerStatus(statusMessage: String) {
        context.settingsDataStore.edit {
            it[Keys.ADBLOCKER_STATUS] = statusMessage
        }
    }
}
