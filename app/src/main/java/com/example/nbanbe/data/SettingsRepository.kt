package com.example.nbanbe.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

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

enum class SponsorBlockCategory(val key: String, val label: String, val description: String) {
    SPONSOR("sponsor", "유료 광고 (PPL)", "영상 속 협찬·제품 홍보 구간"),
    SELFPROMO("selfpromo", "자체 홍보", "굿즈·멤버십·채널 홍보 구간"),
    INTERACTION("interaction", "구독/좋아요 멘트", "구독·좋아요·알림 설정 요청"),
    INTRO("intro", "인트로", "오프닝·무음·애니메이션 구간"),
    OUTRO("outro", "아웃트로", "엔딩 크레딧·마무리 구간");

    companion object {
        val DEFAULT_KEYS: Set<String> = entries.map { it.key }.toSet()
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
    val hidePopupsAndShopping: Boolean = true,
    val returnYoutubeDislikeEnabled: Boolean = false,
    val debugOverlayEnabled: Boolean = false,

    // Display behavior
    val refreshRateMode: RefreshRateMode = RefreshRateMode.AUTO,
    val fullscreenGesturesEnabled: Boolean = true,

    // Playback & Quality
    val preferredQuality: VideoQuality = VideoQuality.AUTO,
    val preferredShortsQuality: VideoQuality = VideoQuality.AUTO,
    val defaultPlaybackSpeed: Float = 1.0f,
    val loopSingleVideo: Boolean = false,
    val sponsorBlockEnabled: Boolean = true,
    val sponsorBlockCategories: Set<String> = SponsorBlockCategory.DEFAULT_KEYS,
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
    val adBlockerStatusMessage: String = "",

    // App update badge tracking
    val lastAppUpdateCheckMillis: Long = 0L,
    val availableAppUpdateVersion: String = ""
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
        val HIDE_POPUPS_SHOPPING = booleanPreferencesKey("hide_popups_and_shopping")
        val RETURN_YT_DISLIKE = booleanPreferencesKey("return_youtube_dislike_enabled")
        val DEBUG_OVERLAY = booleanPreferencesKey("debug_overlay_enabled")
        val REFRESH_RATE_MODE = stringPreferencesKey("refresh_rate_mode")
        val FULLSCREEN_GESTURES = booleanPreferencesKey("fullscreen_gestures_enabled")
        val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
        val PREFERRED_SHORTS_QUALITY = stringPreferencesKey("preferred_shorts_quality")
        val DEFAULT_PLAYBACK_SPEED = floatPreferencesKey("default_playback_speed")
        val LOOP_SINGLE_VIDEO = booleanPreferencesKey("loop_single_video")
        val SPONSOR_BLOCK = booleanPreferencesKey("sponsor_block_enabled")
        val SPONSOR_BLOCK_CATEGORIES = stringSetPreferencesKey("sponsor_block_categories")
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

        val LAST_APP_UPDATE_CHECK = longPreferencesKey("last_app_update_check_millis")
        val AVAILABLE_APP_UPDATE_VERSION = stringPreferencesKey("available_app_update_version")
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
            hidePopupsAndShopping = prefs[Keys.HIDE_POPUPS_SHOPPING] ?: true,
            returnYoutubeDislikeEnabled = prefs[Keys.RETURN_YT_DISLIKE] ?: false,
            debugOverlayEnabled = prefs[Keys.DEBUG_OVERLAY] ?: false,
            refreshRateMode = RefreshRateMode.fromKey(prefs[Keys.REFRESH_RATE_MODE]),
            fullscreenGesturesEnabled = prefs[Keys.FULLSCREEN_GESTURES] ?: true,
            preferredQuality = VideoQuality.fromJsKey(prefs[Keys.PREFERRED_QUALITY]),
            preferredShortsQuality = VideoQuality.fromJsKey(prefs[Keys.PREFERRED_SHORTS_QUALITY]),
            defaultPlaybackSpeed = (prefs[Keys.DEFAULT_PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.5f, 2.5f),
            loopSingleVideo = prefs[Keys.LOOP_SINGLE_VIDEO] ?: false,
            sponsorBlockEnabled = prefs[Keys.SPONSOR_BLOCK] ?: true,
            sponsorBlockCategories = prefs[Keys.SPONSOR_BLOCK_CATEGORIES] ?: SponsorBlockCategory.DEFAULT_KEYS,
            showEndScreenCards = prefs[Keys.SHOW_END_SCREEN_CARDS] ?: true,
            backgroundPlayEnabled = prefs[Keys.BACKGROUND_PLAY] ?: true,
            autoPipEnabled = prefs[Keys.AUTO_PIP] ?: true,
            showAdVideos = prefs[Keys.SHOW_AD_VIDEOS] ?: false,
            showAdWaitBadge = prefs[Keys.SHOW_AD_WAIT_BADGE] ?: true,
            installedAdBlockerId = prefs[Keys.INSTALLED_ADBLOCKER_ID] ?: "",
            installedAdBlockerName = prefs[Keys.INSTALLED_ADBLOCKER_NAME] ?: "미설치",
            installedAdBlockerVersion = prefs[Keys.INSTALLED_ADBLOCKER_VERSION] ?: "-",
            lastAdBlockerUpdateMillis = prefs[Keys.LAST_ADBLOCKER_UPDATE] ?: 0L,
            adBlockerStatusMessage = prefs[Keys.ADBLOCKER_STATUS] ?: "",
            lastAppUpdateCheckMillis = prefs[Keys.LAST_APP_UPDATE_CHECK] ?: 0L,
            availableAppUpdateVersion = prefs[Keys.AVAILABLE_APP_UPDATE_VERSION] ?: ""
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

    suspend fun setHidePopupsAndShopping(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HIDE_POPUPS_SHOPPING] = enabled }
    }

    suspend fun setReturnYoutubeDislikeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.RETURN_YT_DISLIKE] = enabled }
    }

    suspend fun setRefreshRateMode(mode: RefreshRateMode) {
        context.settingsDataStore.edit { it[Keys.REFRESH_RATE_MODE] = mode.key }
    }

    suspend fun setFullscreenGesturesEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.FULLSCREEN_GESTURES] = enabled }
    }

    suspend fun setPreferredQuality(quality: VideoQuality) {
        context.settingsDataStore.edit { it[Keys.PREFERRED_QUALITY] = quality.jsKey }
    }

    suspend fun setPreferredShortsQuality(quality: VideoQuality) {
        context.settingsDataStore.edit { it[Keys.PREFERRED_SHORTS_QUALITY] = quality.jsKey }
    }

    suspend fun setDefaultPlaybackSpeed(speed: Float) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_PLAYBACK_SPEED] = speed.coerceIn(0.5f, 2.5f) }
    }

    suspend fun setLoopSingleVideo(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.LOOP_SINGLE_VIDEO] = enabled }
    }

    suspend fun setSponsorBlockEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SPONSOR_BLOCK] = enabled }
    }

    suspend fun toggleSponsorBlockCategory(categoryKey: String, enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.SPONSOR_BLOCK_CATEGORIES] ?: SponsorBlockCategory.DEFAULT_KEYS
            val updated = if (enabled) current + categoryKey else current - categoryKey
            prefs[Keys.SPONSOR_BLOCK_CATEGORIES] = updated
        }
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

    suspend fun setAppUpdateCheckResult(checkedAtMillis: Long, availableVersion: String) {
        context.settingsDataStore.edit {
            it[Keys.LAST_APP_UPDATE_CHECK] = checkedAtMillis
            it[Keys.AVAILABLE_APP_UPDATE_VERSION] = availableVersion
        }
    }

    suspend fun exportSettingsJson(): String {
        val s = getCurrentSettings()
        val json = JSONObject().apply {
            put("schemaVersion", 1)
            put("showShortsBottomBar", s.showShortsBottomBar)
            put("showShortsHome", s.showShortsHome)
            put("showShortsSearch", s.showShortsSearch)
            put("showShortsChannel", s.showShortsChannel)
            put("showShortsSubscriptions", s.showShortsSubscriptions)
            put("redirectShortsToWatch", s.redirectShortsToWatch)
            put("autoNextShorts", s.autoNextShorts)
            put("showPostsHome", s.showPostsHome)
            put("showPostsSubscriptions", s.showPostsSubscriptions)
            put("showPostsSearch", s.showPostsSearch)
            put("showPostsChannel", s.showPostsChannel)
            put("hideComments", s.hideComments)
            put("hideAiFeatures", s.hideAiFeatures)
            put("hidePopupsAndShopping", s.hidePopupsAndShopping)
            put("returnYoutubeDislikeEnabled", s.returnYoutubeDislikeEnabled)
            put("refreshRateMode", s.refreshRateMode.key)
            put("fullscreenGesturesEnabled", s.fullscreenGesturesEnabled)
            put("preferredQuality", s.preferredQuality.jsKey)
            put("preferredShortsQuality", s.preferredShortsQuality.jsKey)
            put("defaultPlaybackSpeed", s.defaultPlaybackSpeed.toDouble())
            put("loopSingleVideo", s.loopSingleVideo)
            put("sponsorBlockEnabled", s.sponsorBlockEnabled)
            put("sponsorBlockCategories", JSONArray(s.sponsorBlockCategories.toList()))
            put("showEndScreenCards", s.showEndScreenCards)
            put("backgroundPlayEnabled", s.backgroundPlayEnabled)
            put("autoPipEnabled", s.autoPipEnabled)
            put("showAdVideos", s.showAdVideos)
            put("showAdWaitBadge", s.showAdWaitBadge)
        }
        return json.toString(2)
    }

    suspend fun importSettingsJson(rawJson: String): Boolean = runCatching {
        val json = JSONObject(rawJson)
        val validCategories = SponsorBlockCategory.entries.map { it.key }.toSet()
        val parsedCategories: Set<String>? = if (json.has("sponsorBlockCategories")) {
            val arr = json.optJSONArray("sponsorBlockCategories")
            if (arr != null) {
                buildSet {
                    for (i in 0 until arr.length()) {
                        val key = arr.optString(i, "")
                        if (key in validCategories) add(key)
                    }
                }
            } else null
        } else null

        context.settingsDataStore.edit { prefs ->
            if (json.has("showShortsBottomBar")) prefs[Keys.SHOW_SHORTS_BOTTOM_BAR] = json.optBoolean("showShortsBottomBar")
            if (json.has("showShortsHome")) prefs[Keys.SHOW_SHORTS_HOME] = json.optBoolean("showShortsHome")
            if (json.has("showShortsSearch")) prefs[Keys.SHOW_SHORTS_SEARCH] = json.optBoolean("showShortsSearch")
            if (json.has("showShortsChannel")) prefs[Keys.SHOW_SHORTS_CHANNEL] = json.optBoolean("showShortsChannel")
            if (json.has("showShortsSubscriptions")) prefs[Keys.SHOW_SHORTS_SUBSCRIPTIONS] = json.optBoolean("showShortsSubscriptions")
            if (json.has("redirectShortsToWatch")) prefs[Keys.REDIRECT_SHORTS] = json.optBoolean("redirectShortsToWatch")
            if (json.has("autoNextShorts")) prefs[Keys.AUTO_NEXT_SHORTS] = json.optBoolean("autoNextShorts")
            if (json.has("showPostsHome")) prefs[Keys.SHOW_POSTS_HOME] = json.optBoolean("showPostsHome")
            if (json.has("showPostsSubscriptions")) prefs[Keys.SHOW_POSTS_SUBSCRIPTIONS] = json.optBoolean("showPostsSubscriptions")
            if (json.has("showPostsSearch")) prefs[Keys.SHOW_POSTS_SEARCH] = json.optBoolean("showPostsSearch")
            if (json.has("showPostsChannel")) prefs[Keys.SHOW_POSTS_CHANNEL] = json.optBoolean("showPostsChannel")
            if (json.has("hideComments")) prefs[Keys.HIDE_COMMENTS] = json.optBoolean("hideComments")
            if (json.has("hideAiFeatures")) prefs[Keys.HIDE_AI] = json.optBoolean("hideAiFeatures")
            if (json.has("hidePopupsAndShopping")) prefs[Keys.HIDE_POPUPS_SHOPPING] = json.optBoolean("hidePopupsAndShopping")
            if (json.has("returnYoutubeDislikeEnabled")) prefs[Keys.RETURN_YT_DISLIKE] = json.optBoolean("returnYoutubeDislikeEnabled")
            if (json.has("refreshRateMode")) prefs[Keys.REFRESH_RATE_MODE] = RefreshRateMode.fromKey(json.optString("refreshRateMode")).key
            if (json.has("fullscreenGesturesEnabled")) prefs[Keys.FULLSCREEN_GESTURES] = json.optBoolean("fullscreenGesturesEnabled")
            if (json.has("preferredQuality")) prefs[Keys.PREFERRED_QUALITY] = VideoQuality.fromJsKey(json.optString("preferredQuality")).jsKey
            if (json.has("preferredShortsQuality")) prefs[Keys.PREFERRED_SHORTS_QUALITY] = VideoQuality.fromJsKey(json.optString("preferredShortsQuality")).jsKey
            if (json.has("defaultPlaybackSpeed")) prefs[Keys.DEFAULT_PLAYBACK_SPEED] = json.optDouble("defaultPlaybackSpeed", 1.0).toFloat().coerceIn(0.5f, 2.5f)
            if (json.has("loopSingleVideo")) prefs[Keys.LOOP_SINGLE_VIDEO] = json.optBoolean("loopSingleVideo")
            if (json.has("sponsorBlockEnabled")) prefs[Keys.SPONSOR_BLOCK] = json.optBoolean("sponsorBlockEnabled")
            if (parsedCategories != null) prefs[Keys.SPONSOR_BLOCK_CATEGORIES] = parsedCategories
            if (json.has("showEndScreenCards")) prefs[Keys.SHOW_END_SCREEN_CARDS] = json.optBoolean("showEndScreenCards")
            if (json.has("backgroundPlayEnabled")) prefs[Keys.BACKGROUND_PLAY] = json.optBoolean("backgroundPlayEnabled")
            if (json.has("autoPipEnabled")) prefs[Keys.AUTO_PIP] = json.optBoolean("autoPipEnabled")
            if (json.has("showAdVideos")) prefs[Keys.SHOW_AD_VIDEOS] = json.optBoolean("showAdVideos")
            if (json.has("showAdWaitBadge")) prefs[Keys.SHOW_AD_WAIT_BADGE] = json.optBoolean("showAdWaitBadge")
        }
        true
    }.getOrDefault(false)
}
