package com.example.nbanbe.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nbanbe.BuildConfig
import com.example.nbanbe.data.AppReleaseInfo
import com.example.nbanbe.data.AppUpdateChecker
import com.example.nbanbe.data.BrowserSettings
import com.example.nbanbe.data.RefreshRateMode
import com.example.nbanbe.data.SponsorBlockCategory
import com.example.nbanbe.data.UpdateCheckResult
import com.example.nbanbe.data.VideoQuality
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Minimalist monochrome dark palette
private val MonoBg = Color(0xFF09090B)
private val MonoSurface = Color(0xFF111114)
private val MonoSubSurface = Color(0xFF16161B)
private val MonoBorder = Color(0xFF202027)
private val MonoDivider = Color(0xFF1B1B21)
private val MonoTextPrimary = Color(0xFFF4F4F5)
private val MonoTextSecondary = Color(0xFF8E8E98)
private val MonoTextMuted = Color(0xFF52525B)
private val MonoAccentDot = Color(0xFFFF3B4E)

private enum class SettingsPage(val title: String) {
    ROOT("설정"),
    PLAYBACK("재생"),
    FILTERING("필터링"),
    ADBLOCK("광고 차단 · SponsorBlock"),
    DISPLAY("화면 · 부가 기능"),
    ABOUT("앱 정보")
}

private val PLAYBACK_SPEED_OPTIONS = listOf(
    0.75f to "0.75x",
    1.0f to "1.0x (기본)",
    1.25f to "1.25x",
    1.5f to "1.5x",
    1.75f to "1.75x",
    2.0f to "2.0x"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: BrowserSettings,
    isUpdatingExtension: Boolean,
    sleepTimerRemainingSeconds: Long?,
    backupStatusMessage: String,
    onBack: () -> Unit,
    onShowShortsBottomBarChanged: (Boolean) -> Unit,
    onShowShortsHomeChanged: (Boolean) -> Unit,
    onShowShortsSearchChanged: (Boolean) -> Unit,
    onShowShortsChannelChanged: (Boolean) -> Unit,
    onShowShortsSubscriptionsChanged: (Boolean) -> Unit,
    onRedirectShortsChanged: (Boolean) -> Unit,
    onAutoNextShortsChanged: (Boolean) -> Unit,
    onShowPostsHomeChanged: (Boolean) -> Unit,
    onShowPostsSubscriptionsChanged: (Boolean) -> Unit,
    onShowPostsSearchChanged: (Boolean) -> Unit,
    onShowPostsChannelChanged: (Boolean) -> Unit,
    onHideCommentsChanged: (Boolean) -> Unit,
    onHideAiChanged: (Boolean) -> Unit,
    onHidePopupsAndShoppingChanged: (Boolean) -> Unit,
    onReturnYoutubeDislikeChanged: (Boolean) -> Unit,
    onDebugOverlayChanged: (Boolean) -> Unit,
    onRefreshRateModeSelected: (RefreshRateMode) -> Unit,
    onFullscreenGesturesChanged: (Boolean) -> Unit,
    onQualitySelected: (VideoQuality) -> Unit,
    onShortsQualitySelected: (VideoQuality) -> Unit,
    onDefaultPlaybackSpeedSelected: (Float) -> Unit,
    onLoopSingleVideoChanged: (Boolean) -> Unit,
    onSponsorBlockChanged: (Boolean) -> Unit,
    onSponsorBlockCategoryToggled: (String, Boolean) -> Unit,
    onShowEndScreenCardsChanged: (Boolean) -> Unit,
    onSleepTimerMinutesSelected: (Int) -> Unit,
    onBackgroundPlayChanged: (Boolean) -> Unit,
    onAutoPipChanged: (Boolean) -> Unit,
    onShowAdVideosChanged: (Boolean) -> Unit,
    onShowAdWaitBadgeChanged: (Boolean) -> Unit,
    onManualUpdateClick: () -> Unit,
    onExportSettingsClick: () -> Unit,
    onImportSettingsClick: () -> Unit,
    onAppUpdateChecked: (String) -> Unit
) {
    var currentPage by remember { mutableStateOf(SettingsPage.ROOT) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showShortsQualityDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showRefreshRateDialog by remember { mutableStateOf(false) }
    var shortsExpanded by remember { mutableStateOf(false) }
    var postsExpanded by remember { mutableStateOf(false) }

    var isCheckingAppUpdate by remember { mutableStateOf(false) }
    var appUpdateStatusMsg by remember { mutableStateOf("") }
    var pendingReleaseUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }

    var versionTapCount by remember { mutableIntStateOf(0) }
    var devOptionsUnlocked by remember { mutableStateOf(settings.debugOverlayEnabled) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    BackHandler {
        when {
            pendingReleaseUpdate != null -> pendingReleaseUpdate = null
            currentPage != SettingsPage.ROOT -> currentPage = SettingsPage.ROOT
            else -> onBack()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MonoBg)
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .then(if (pendingReleaseUpdate != null) Modifier.blur(12.dp) else Modifier),
            containerColor = MonoBg,
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Text(
                                text = currentPage.title,
                                color = MonoTextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 18.sp,
                                letterSpacing = (-0.3).sp
                            )
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    if (currentPage != SettingsPage.ROOT) {
                                        currentPage = SettingsPage.ROOT
                                    } else {
                                        onBack()
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "뒤로",
                                    tint = MonoTextPrimary
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MonoBg
                        )
                    )
                    HorizontalDivider(color = MonoDivider, thickness = 0.75.dp)
                }
            }
        ) { innerPadding ->
            AnimatedContent(
                targetState = currentPage,
                transitionSpec = {
                    fadeIn(tween(130)) togetherWith fadeOut(tween(100))
                },
                label = "settings_page_transition",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) { page ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    when (page) {
                        SettingsPage.ROOT -> {
                            val playbackSummary = buildList {
                                add(settings.preferredQuality.label.substringBefore(" "))
                                add("${formatSpeedLabel(settings.defaultPlaybackSpeed)}")
                                if (settings.loopSingleVideo) add("반복")
                                if (settings.backgroundPlayEnabled) add("백그라운드")
                                if (settings.autoPipEnabled) add("PiP")
                            }.joinToString(" · ")

                            val filterSummary = buildList {
                                val shortsCount = listOf(
                                    settings.showShortsBottomBar,
                                    settings.showShortsHome,
                                    settings.showShortsSearch,
                                    settings.showShortsChannel,
                                    settings.showShortsSubscriptions
                                ).count { it }
                                add(if (shortsCount == 0) "쇼츠 숨김" else "쇼츠 일부 표시")
                                if (settings.hideComments) add("댓글 숨김")
                                if (settings.hideAiFeatures) add("AI 제거")
                                if (settings.hidePopupsAndShopping) add("팝업 정리")
                            }.joinToString(" · ")

                            val adblockSummary = buildList {
                                add(
                                    if (settings.showAdVideos) "광고 차단 일시중지"
                                    else "${settings.installedAdBlockerName} ${settings.installedAdBlockerVersion}".trim()
                                )
                                add(
                                    if (settings.sponsorBlockEnabled) "SB ${settings.sponsorBlockCategories.size}개 구간"
                                    else "SB 꺼짐"
                                )
                            }.joinToString(" · ")

                            val displaySummary = buildList {
                                add(settings.refreshRateMode.label.substringBefore(" "))
                                if (settings.fullscreenGesturesEnabled) add("제스처")
                                if (settings.showEndScreenCards) add("최종 화면")
                                if (settings.returnYoutubeDislikeEnabled) add("싫어요 복원")
                            }.joinToString(" · ")

                            val hasAppUpdate = settings.availableAppUpdateVersion.isNotBlank() &&
                                AppUpdateChecker.compareVersions(
                                    settings.availableAppUpdateVersion,
                                    BuildConfig.ACTIVE_VERSION
                                ) > 0

                            MinimalGroup(label = "환경 설정") {
                                CategoryNavRow(
                                    title = "재생",
                                    summary = playbackSummary,
                                    onClick = { currentPage = SettingsPage.PLAYBACK }
                                )
                                MinimalDivider()
                                CategoryNavRow(
                                    title = "필터링",
                                    summary = filterSummary,
                                    onClick = { currentPage = SettingsPage.FILTERING }
                                )
                                MinimalDivider()
                                CategoryNavRow(
                                    title = "광고 차단 · SponsorBlock",
                                    summary = adblockSummary,
                                    onClick = { currentPage = SettingsPage.ADBLOCK }
                                )
                                MinimalDivider()
                                CategoryNavRow(
                                    title = "화면 · 부가 기능",
                                    summary = displaySummary,
                                    onClick = { currentPage = SettingsPage.DISPLAY }
                                )
                            }

                            MinimalGroup(label = "시스템") {
                                CategoryNavRow(
                                    title = "앱 정보",
                                    summary = if (hasAppUpdate) {
                                        "v${BuildConfig.ACTIVE_VERSION} · 새 버전 v${settings.availableAppUpdateVersion}"
                                    } else {
                                        "v${BuildConfig.ACTIVE_VERSION}"
                                    },
                                    showDot = hasAppUpdate,
                                    onClick = { currentPage = SettingsPage.ABOUT }
                                )
                            }
                        }

                        SettingsPage.PLAYBACK -> {
                            MinimalGroup(label = "화질 및 배속") {
                                MinimalValueRow(
                                    title = "일반 영상 선호 화질",
                                    subtitle = "해당 화질이 없으면 가장 가까운 하위 화질 적용",
                                    value = settings.preferredQuality.label,
                                    onClick = { showQualityDialog = true }
                                )
                                MinimalDivider()
                                val shortsPlayerDisabled = settings.redirectShortsToWatch
                                MinimalValueRow(
                                    title = "쇼츠 선호 화질",
                                    subtitle = if (shortsPlayerDisabled) {
                                        "쇼츠 일반 플레이어 전환이 켜져 있어 적용되지 않습니다"
                                    } else {
                                        "쇼츠 플레이어 재생 시 자동 적용"
                                    },
                                    value = settings.preferredShortsQuality.label,
                                    enabled = !shortsPlayerDisabled,
                                    onClick = { showShortsQualityDialog = true }
                                )
                                MinimalDivider()
                                MinimalValueRow(
                                    title = "기본 재생 속도",
                                    subtitle = "새 영상을 열 때 기본으로 적용할 배속",
                                    value = formatSpeedLabel(settings.defaultPlaybackSpeed),
                                    onClick = { showSpeedDialog = true }
                                )
                                MinimalDivider()
                                MinimalSwitchRow(
                                    title = "단일 영상 반복 재생",
                                    subtitle = "영상이 끝나면 다음 영상으로 넘어가지 않고 처음부터 반복",
                                    checked = settings.loopSingleVideo,
                                    onCheckedChange = onLoopSingleVideoChanged
                                )
                            }

                            MinimalGroup(label = "백그라운드 및 타이머") {
                                MinimalSwitchRow(
                                    title = "백그라운드 재생",
                                    subtitle = "화면 꺼짐·앱 전환 시 재생 유지 및 알림창 컨트롤",
                                    checked = settings.backgroundPlayEnabled,
                                    onCheckedChange = onBackgroundPlayChanged
                                )
                                MinimalDivider()
                                MinimalSwitchRow(
                                    title = "자동 PiP",
                                    subtitle = "재생 중 홈으로 이동하면 Picture-in-Picture 전환",
                                    checked = settings.autoPipEnabled,
                                    onCheckedChange = onAutoPipChanged
                                )
                                MinimalDivider()
                                val sleepLabel = sleepTimerRemainingSeconds?.let { sec ->
                                    String.format(Locale.US, "%02d:%02d 남음", sec / 60L, sec % 60L)
                                } ?: "꺼짐"
                                MinimalValueRow(
                                    title = "취침 타이머",
                                    subtitle = "지정 시간 후 재생 자동 일시정지",
                                    value = sleepLabel,
                                    onClick = { showSleepTimerDialog = true }
                                )
                            }
                        }

                        SettingsPage.FILTERING -> {
                            val shortsShownLabels = buildList {
                                if (settings.showShortsBottomBar) add("하단바")
                                if (settings.showShortsHome) add("홈")
                                if (settings.showShortsSearch) add("검색")
                                if (settings.showShortsChannel) add("채널")
                                if (settings.showShortsSubscriptions) add("구독")
                            }
                            val shortsSummary =
                                if (shortsShownLabels.isEmpty()) "모두 숨김"
                                else "표시: ${shortsShownLabels.joinToString(", ")}"

                            MinimalGroup(label = "쇼츠 (Shorts)") {
                                MinimalExpandableRow(
                                    title = "쇼츠 표시 위치",
                                    summary = shortsSummary,
                                    expanded = shortsExpanded,
                                    onToggle = { shortsExpanded = !shortsExpanded }
                                )
                                AnimatedVisibility(
                                    visible = shortsExpanded,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 8.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MonoSubSurface)
                                            .padding(horizontal = 12.dp, vertical = 2.dp)
                                    ) {
                                        MinimalSwitchRow("하단바", null, settings.showShortsBottomBar, onShowShortsBottomBarChanged)
                                        MinimalDivider()
                                        MinimalSwitchRow("홈 피드", null, settings.showShortsHome, onShowShortsHomeChanged)
                                        MinimalDivider()
                                        MinimalSwitchRow("검색 결과", null, settings.showShortsSearch, onShowShortsSearchChanged)
                                        MinimalDivider()
                                        MinimalSwitchRow("채널 페이지", null, settings.showShortsChannel, onShowShortsChannelChanged)
                                        MinimalDivider()
                                        MinimalSwitchRow("구독 피드", null, settings.showShortsSubscriptions, onShowShortsSubscriptionsChanged)
                                    }
                                }
                                MinimalDivider()
                                MinimalSwitchRow(
                                    title = "쇼츠 → 일반 플레이어 전환",
                                    subtitle = "/shorts/ 링크를 일반 /watch 플레이어로 자동 전환",
                                    checked = settings.redirectShortsToWatch,
                                    onCheckedChange = onRedirectShortsChanged
                                )
                                MinimalDivider()
                                MinimalSwitchRow(
                                    title = "쇼츠 자동 다음 영상",
                                    subtitle = if (settings.redirectShortsToWatch) {
                                        "쇼츠 일반 플레이어 전환이 꺼져 있을 때만 적용됩니다"
                                    } else {
                                        "쇼츠 재생 완료 시 다음 쇼츠로 자동 이동"
                                    },
                                    checked = settings.autoNextShorts,
                                    enabled = !settings.redirectShortsToWatch,
                                    onCheckedChange = onAutoNextShortsChanged
                                )
                            }

                            val postsShownLabels = buildList {
                                if (settings.showPostsHome) add("홈")
                                if (settings.showPostsSubscriptions) add("구독")
                                if (settings.showPostsSearch) add("검색")
                                if (settings.showPostsChannel) add("채널")
                            }
                            val postsSummary =
                                if (postsShownLabels.isEmpty()) "모두 숨김"
                                else "표시: ${postsShownLabels.joinToString(", ")}"

                            MinimalGroup(label = "게시물 (커뮤니티)") {
                                MinimalExpandableRow(
                                    title = "게시물 표시 위치",
                                    summary = postsSummary,
                                    expanded = postsExpanded,
                                    onToggle = { postsExpanded = !postsExpanded }
                                )
                                AnimatedVisibility(
                                    visible = postsExpanded,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 8.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MonoSubSurface)
                                            .padding(horizontal = 12.dp, vertical = 2.dp)
                                    ) {
                                        MinimalSwitchRow("홈 피드", null, settings.showPostsHome, onShowPostsHomeChanged)
                                        MinimalDivider()
                                        MinimalSwitchRow("구독 피드", null, settings.showPostsSubscriptions, onShowPostsSubscriptionsChanged)
                                        MinimalDivider()
                                        MinimalSwitchRow("검색 결과", null, settings.showPostsSearch, onShowPostsSearchChanged)
                                        MinimalDivider()
                                        MinimalSwitchRow("채널 페이지", null, settings.showPostsChannel, onShowPostsChannelChanged)
                                    }
                                }
                            }

                            MinimalGroup(label = "화면 정리") {
                                MinimalSwitchRow(
                                    title = "댓글 제거",
                                    subtitle = "일반 영상 댓글 섹션 및 쇼츠 댓글 버튼 숨김",
                                    checked = settings.hideComments,
                                    onCheckedChange = onHideCommentsChanged
                                )
                                MinimalDivider()
                                MinimalSwitchRow(
                                    title = "Gemini / AI 기능 제거",
                                    subtitle = "질문하기(Ask) 버튼 및 AI 요약 카드 숨김",
                                    checked = settings.hideAiFeatures,
                                    onCheckedChange = onHideAiChanged
                                )
                                MinimalDivider()
                                MinimalSwitchRow(
                                    title = "Premium 팝업 · 쇼핑 선반 제거",
                                    subtitle = "유튜브 프리미엄 체험 팝업 및 상품 선반 자동 숨김",
                                    checked = settings.hidePopupsAndShopping,
                                    onCheckedChange = onHidePopupsAndShoppingChanged
                                )
                            }
                        }

                        SettingsPage.ADBLOCK -> {
                            MinimalGroup(label = "uBlock Origin") {
                                MinimalSwitchRow(
                                    title = "광고 영상 표시하기",
                                    subtitle = "켜면 광고 차단을 잠시 중지하고 광고를 재생합니다",
                                    checked = settings.showAdVideos,
                                    onCheckedChange = onShowAdVideosChanged
                                )
                                MinimalDivider()
                                MinimalSwitchRow(
                                    title = "광고 대기 시간 배지",
                                    subtitle = "광고 차단으로 시작이 지연될 때 좌상단에 대기 시간 표시",
                                    checked = settings.showAdWaitBadge,
                                    enabled = !settings.showAdVideos,
                                    onCheckedChange = onShowAdWaitBadgeChanged
                                )
                                MinimalDivider()
                                MinimalInfoRow(
                                    label = "설치 상태",
                                    value = "${settings.installedAdBlockerName} ${settings.installedAdBlockerVersion}".trim()
                                )
                                MinimalInfoRow(
                                    label = "마지막 확인",
                                    value = formatTimestamp(settings.lastAdBlockerUpdateMillis)
                                )
                                if (settings.adBlockerStatusMessage.isNotBlank()) {
                                    Text(
                                        text = settings.adBlockerStatusMessage,
                                        color = MonoTextSecondary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                MinimalActionButton(
                                    label = if (isUpdatingExtension) "업데이트 확인 중..." else "uBlock 수동 업데이트 확인",
                                    loading = isUpdatingExtension,
                                    onClick = onManualUpdateClick
                                )
                            }

                            MinimalGroup(label = "SponsorBlock") {
                                MinimalSwitchRow(
                                    title = "SponsorBlock 자동 스킵",
                                    subtitle = "스킵 시 좌상단 토스트에서 바로 되돌릴 수 있습니다",
                                    checked = settings.sponsorBlockEnabled,
                                    onCheckedChange = onSponsorBlockChanged
                                )
                                MinimalDivider()
                                SponsorBlockCategory.entries.forEachIndexed { index, cat ->
                                    val isChecked = cat.key in settings.sponsorBlockCategories
                                    MinimalCheckRow(
                                        title = cat.label,
                                        subtitle = cat.description,
                                        checked = isChecked,
                                        enabled = settings.sponsorBlockEnabled,
                                        onToggle = { onSponsorBlockCategoryToggled(cat.key, !isChecked) }
                                    )
                                    if (index < SponsorBlockCategory.entries.lastIndex) {
                                        MinimalDivider()
                                    }
                                }
                            }
                        }

                        SettingsPage.DISPLAY -> {
                            MinimalGroup(label = "화면 및 조작") {
                                MinimalValueRow(
                                    title = "화면 주사율",
                                    subtitle = "120Hz 부드러운 스크롤 또는 60Hz 배터리 절약",
                                    value = settings.refreshRateMode.label,
                                    onClick = { showRefreshRateDialog = true }
                                )
                                MinimalDivider()
                                MinimalSwitchRow(
                                    title = "전체화면 밝기 · 볼륨 제스처",
                                    subtitle = "좌측 상하 스와이프(밝기) · 우측 상하 스와이프(볼륨)",
                                    checked = settings.fullscreenGesturesEnabled,
                                    onCheckedChange = onFullscreenGesturesChanged
                                )
                                MinimalDivider()
                                MinimalSwitchRow(
                                    title = "영상 최종 화면 · 정보 카드",
                                    subtitle = "끝부분 추천 영상·채널 카드 및 우상단 ⓘ 카드 표시",
                                    checked = settings.showEndScreenCards,
                                    onCheckedChange = onShowEndScreenCardsChanged
                                )
                                MinimalDivider()
                                MinimalSwitchRow(
                                    title = "싫어요 수 복원",
                                    subtitle = "Return YouTube Dislike 공개 API로 싫어요 수 표시",
                                    checked = settings.returnYoutubeDislikeEnabled,
                                    onCheckedChange = onReturnYoutubeDislikeChanged
                                )
                            }

                            MinimalGroup(label = "설정 백업 · 복원") {
                                MinimalNavActionRow(
                                    title = "설정 내보내기 (JSON)",
                                    subtitle = "현재 모든 설정을 파일로 저장합니다",
                                    onClick = onExportSettingsClick
                                )
                                MinimalDivider()
                                MinimalNavActionRow(
                                    title = "설정 가져오기 (JSON)",
                                    subtitle = "백업한 설정 파일을 불러와 적용합니다",
                                    onClick = onImportSettingsClick
                                )
                                if (backupStatusMessage.isNotBlank()) {
                                    Text(
                                        text = backupStatusMessage,
                                        color = MonoTextPrimary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                            }
                        }

                        SettingsPage.ABOUT -> {
                            MinimalGroup(label = "애플리케이션") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            if (!devOptionsUnlocked) {
                                                versionTapCount++
                                                if (versionTapCount >= 5) {
                                                    devOptionsUnlocked = true
                                                }
                                            }
                                        }
                                        .padding(vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "현재 버전",
                                            color = MonoTextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        if (!devOptionsUnlocked && versionTapCount in 2..4) {
                                            Text(
                                                text = "개발자 옵션까지 ${5 - versionTapCount}회 남음",
                                                color = MonoTextSecondary,
                                                fontSize = 11.5.sp
                                            )
                                        }
                                    }
                                    Text(
                                        text = "v${BuildConfig.ACTIVE_VERSION}",
                                        color = MonoTextSecondary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                MinimalDivider()
                                MinimalNavActionRow(
                                    title = "GitHub 저장소",
                                    subtitle = BuildConfig.GITHUB_REPO,
                                    trailingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.GITHUB_URL))
                                            )
                                        }
                                    }
                                )
                                if (appUpdateStatusMsg.isNotBlank()) {
                                    Text(
                                        text = appUpdateStatusMsg,
                                        color = MonoTextSecondary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                MinimalActionButton(
                                    label = if (isCheckingAppUpdate) "최신 버전 확인 중..." else "최신 버전 확인",
                                    loading = isCheckingAppUpdate,
                                    primary = true,
                                    onClick = {
                                        if (isCheckingAppUpdate) return@MinimalActionButton
                                        isCheckingAppUpdate = true
                                        appUpdateStatusMsg = ""
                                        scope.launch {
                                            when (
                                                val result = AppUpdateChecker.checkLatestRelease(
                                                    githubRepo = BuildConfig.GITHUB_REPO,
                                                    currentVersion = BuildConfig.ACTIVE_VERSION
                                                )
                                            ) {
                                                is UpdateCheckResult.UpdateAvailable -> {
                                                    appUpdateStatusMsg = "새 버전 v${result.release.latestVersion} 확인됨"
                                                    onAppUpdateChecked(result.release.latestVersion)
                                                    pendingReleaseUpdate = result.release
                                                }
                                                is UpdateCheckResult.UpToDate -> {
                                                    appUpdateStatusMsg = "최신 버전입니다 (v${result.currentVersion})"
                                                    onAppUpdateChecked("")
                                                }
                                                is UpdateCheckResult.Error -> {
                                                    appUpdateStatusMsg = result.message
                                                }
                                            }
                                            isCheckingAppUpdate = false
                                        }
                                    }
                                )
                            }

                            if (devOptionsUnlocked || settings.debugOverlayEnabled) {
                                MinimalGroup(label = "개발자 옵션") {
                                    MinimalSwitchRow(
                                        title = "디버그 오버레이",
                                        subtitle = "로딩 단계·네트워크·오류 로그를 화면에 실시간 표시",
                                        checked = settings.debugOverlayEnabled,
                                        onCheckedChange = onDebugOverlayChanged
                                    )
                                    MinimalDivider()
                                    MinimalInfoRow(label = "빌드 채널", value = BuildConfig.BUILD_CHANNEL)
                                    MinimalInfoRow(label = "디버그 / 릴리즈", value = "v${BuildConfig.DEBUG_VERSION} / v${BuildConfig.RELEASE_VERSION}")
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }

        // Minimalist Update Confirmation Modal
        val release = pendingReleaseUpdate
        if (release != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xA6000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MonoSurface)
                        .border(1.dp, MonoBorder, RoundedCornerShape(20.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "새 버전이 있습니다",
                        color = MonoTextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "v${release.currentVersion}  →  v${release.latestVersion}",
                        color = MonoTextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "GitHub 릴리즈 페이지로 이동할까요?",
                        color = MonoTextPrimary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    if (release.releaseNotes.isNotBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = release.releaseNotes,
                            color = MonoTextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MonoBg)
                                .padding(10.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { pendingReleaseUpdate = null },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MonoTextSecondary),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                        ) {
                            Text("닫기", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Button(
                            onClick = {
                                val targetUrl = release.releasePageUrl.ifBlank { release.downloadUrl }
                                pendingReleaseUpdate = null
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MonoTextPrimary,
                                contentColor = MonoBg
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                        ) {
                            Text("이동", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    if (showQualityDialog) {
        MinimalSelectionDialog(
            title = "일반 영상 선호 화질",
            options = VideoQuality.entries.map { it to it.label },
            selected = settings.preferredQuality,
            onSelect = {
                onQualitySelected(it)
                showQualityDialog = false
            },
            onDismiss = { showQualityDialog = false }
        )
    }

    if (showShortsQualityDialog) {
        MinimalSelectionDialog(
            title = "쇼츠 선호 화질",
            options = VideoQuality.entries.map { it to it.label },
            selected = settings.preferredShortsQuality,
            onSelect = {
                onShortsQualitySelected(it)
                showShortsQualityDialog = false
            },
            onDismiss = { showShortsQualityDialog = false }
        )
    }

    if (showSpeedDialog) {
        MinimalSelectionDialog(
            title = "기본 재생 속도",
            options = PLAYBACK_SPEED_OPTIONS,
            selected = settings.defaultPlaybackSpeed,
            onSelect = {
                onDefaultPlaybackSpeedSelected(it)
                showSpeedDialog = false
            },
            onDismiss = { showSpeedDialog = false }
        )
    }

    if (showSleepTimerDialog) {
        val options = listOf(
            0 to "타이머 끄기",
            15 to "15분 후 정지",
            30 to "30분 후 정지",
            45 to "45분 후 정지",
            60 to "60분 후 정지",
            90 to "90분 후 정지"
        )
        MinimalSelectionDialog(
            title = "취침 타이머",
            options = options,
            selected = if (sleepTimerRemainingSeconds == null) 0 else -1,
            onSelect = {
                onSleepTimerMinutesSelected(it)
                showSleepTimerDialog = false
            },
            onDismiss = { showSleepTimerDialog = false }
        )
    }

    if (showRefreshRateDialog) {
        MinimalSelectionDialog(
            title = "화면 주사율",
            options = RefreshRateMode.entries.map { it to it.label },
            selected = settings.refreshRateMode,
            onSelect = {
                onRefreshRateModeSelected(it)
                showRefreshRateDialog = false
            },
            onDismiss = { showRefreshRateDialog = false }
        )
    }
}

@Composable
private fun MinimalGroup(
    label: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            color = MonoTextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.2.sp,
            modifier = Modifier.padding(start = 4.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MonoSurface)
                .border(0.75.dp, MonoBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 4.dp),
            content = content
        )
    }
}

@Composable
private fun MinimalDivider() {
    HorizontalDivider(color = MonoDivider, thickness = 0.75.dp)
}

@Composable
private fun CategoryNavRow(
    title: String,
    summary: String,
    showDot: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = MonoTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                if (showDot) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MonoAccentDot)
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = summary,
                color = MonoTextSecondary,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MonoTextMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun MinimalSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MonoTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = MonoTextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MonoBg,
                checkedTrackColor = MonoTextPrimary,
                uncheckedThumbColor = MonoTextSecondary,
                uncheckedTrackColor = Color(0xFF23232A),
                uncheckedBorderColor = Color(0xFF2E2E37),
                disabledCheckedThumbColor = MonoBg,
                disabledCheckedTrackColor = MonoTextMuted,
                disabledUncheckedThumbColor = MonoTextMuted,
                disabledUncheckedTrackColor = Color(0xFF1A1A20)
            )
        )
    }
}

@Composable
private fun MinimalValueRow(
    title: String,
    subtitle: String,
    value: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MonoTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = MonoTextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = value,
            color = MonoTextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MonoTextMuted,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun MinimalExpandableRow(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MonoTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = summary,
                color = MonoTextSecondary,
                fontSize = 12.sp
            )
        }
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = if (expanded) "접기" else "펼치기",
            tint = MonoTextMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun MinimalCheckRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MonoTextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = MonoTextSecondary,
                fontSize = 11.5.sp
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (checked) MonoTextPrimary else Color.Transparent)
                .border(
                    width = 1.dp,
                    color = if (checked) MonoTextPrimary else MonoTextMuted,
                    shape = RoundedCornerShape(6.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MonoBg,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun MinimalNavActionRow(
    title: String,
    subtitle: String,
    trailingIcon: androidx.compose.ui.graphics.vector.ImageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MonoTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = MonoTextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = trailingIcon,
            contentDescription = null,
            tint = MonoTextMuted,
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun MinimalInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = MonoTextSecondary,
            fontSize = 13.sp
        )
        Text(
            text = value,
            color = MonoTextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun MinimalActionButton(
    label: String,
    loading: Boolean,
    primary: Boolean = false,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = !loading,
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) MonoTextPrimary else MonoSubSurface,
            contentColor = if (primary) MonoBg else MonoTextPrimary
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .height(42.dp)
            .then(
                if (!primary) Modifier.border(0.75.dp, MonoBorder, RoundedCornerShape(10.dp))
                else Modifier
            )
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                strokeWidth = 1.8.dp,
                color = if (primary) MonoBg else MonoTextPrimary
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun <T> MinimalSelectionDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MonoSurface,
        titleContentColor = MonoTextPrimary,
        textContentColor = MonoTextPrimary,
        shape = RoundedCornerShape(18.dp),
        title = {
            Text(text = title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                options.forEach { (item, label) ->
                    val isSelected = item == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) MonoSubSurface else Color.Transparent)
                            .clickable { onSelect(item) }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { onSelect(item) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = MonoTextPrimary,
                                unselectedColor = MonoTextMuted
                            )
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = label,
                            color = if (isSelected) MonoTextPrimary else MonoTextSecondary,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("닫기", color = MonoTextSecondary, fontWeight = FontWeight.Medium)
            }
        }
    )
}

private fun formatSpeedLabel(speed: Float): String {
    val num = if (speed % 1f == 0f) {
        String.format(Locale.US, "%.1f", speed)
    } else {
        String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
    }
    return "${num}x"
}

private fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return "기록 없음"
    val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return formatter.format(Date(millis))
}
