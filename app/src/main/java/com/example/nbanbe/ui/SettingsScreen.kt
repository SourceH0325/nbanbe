package com.example.nbanbe.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nbanbe.BuildConfig
import com.example.nbanbe.data.ApkInstallResult
import com.example.nbanbe.data.AppReleaseInfo
import com.example.nbanbe.data.AppUpdateChecker
import com.example.nbanbe.data.BrowserSettings
import com.example.nbanbe.data.RefreshRateMode
import com.example.nbanbe.data.UpdateCheckResult
import com.example.nbanbe.data.VideoQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BgObsidian = Color(0xFF0A0B0E)
private val CardSurface = Color(0xFF14161D)
private val CardInner = Color(0xFF1B1E28)
private val CardBorder = Color(0xFF242836)
private val DividerSubtle = Color(0xFF212531)
private val AccentRed = Color(0xFFFF3B4E)
private val AccentBlue = Color(0xFF4DA6FF)
private val AccentPurple = Color(0xFFA78BFA)
private val AccentGreen = Color(0xFF34D399)
private val AccentAmber = Color(0xFFFBBF24)
private val TextSecondary = Color(0xFF98A0B3)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: BrowserSettings,
    isUpdatingExtension: Boolean,
    sleepTimerRemainingSeconds: Long?,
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
    onDebugOverlayChanged: (Boolean) -> Unit,
    onRefreshRateModeSelected: (RefreshRateMode) -> Unit,
    onQualitySelected: (VideoQuality) -> Unit,
    onShortsQualitySelected: (VideoQuality) -> Unit,
    onSponsorBlockChanged: (Boolean) -> Unit,
    onSleepTimerMinutesSelected: (Int) -> Unit,
    onBackgroundPlayChanged: (Boolean) -> Unit,
    onAutoPipChanged: (Boolean) -> Unit,
    onShowAdVideosChanged: (Boolean) -> Unit,
    onShowAdWaitBadgeChanged: (Boolean) -> Unit,
    onManualUpdateClick: () -> Unit
) {
    var showQualityDialog by remember { mutableStateOf(false) }
    var showShortsQualityDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showRefreshRateDialog by remember { mutableStateOf(false) }
    var shortsExpanded by remember { mutableStateOf(false) }
    var postsExpanded by remember { mutableStateOf(false) }

    var isCheckingAppUpdate by remember { mutableStateOf(false) }
    var appUpdateStatusMsg by remember { mutableStateOf("") }
    var pendingReleaseUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var apkDownloadJob by remember { mutableStateOf<Job?>(null) }
    var isDownloadingApk by remember { mutableStateOf(false) }
    var apkDownloadedBytes by remember { mutableStateOf(0L) }
    var apkTotalBytes by remember { mutableStateOf(0L) }
    var downloadedApkFile by remember { mutableStateOf<File?>(null) }
    var apkDownloadStatusMsg by remember { mutableStateOf("") }
    var apkDownloadErrorMsg by remember { mutableStateOf("") }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun dismissUpdateModal() {
        apkDownloadJob?.cancel()
        apkDownloadJob = null
        isDownloadingApk = false
        apkDownloadedBytes = 0L
        apkTotalBytes = 0L
        downloadedApkFile = null
        apkDownloadStatusMsg = ""
        apkDownloadErrorMsg = ""
        pendingReleaseUpdate = null
    }

    fun triggerInstall(apkFile: File) {
        when (AppUpdateChecker.launchApkInstall(context, apkFile)) {
            ApkInstallResult.LAUNCHED -> {
                apkDownloadErrorMsg = ""
                apkDownloadStatusMsg = "다운로드 완료! 안드로이드 설치 화면을 열었습니다."
            }
            ApkInstallResult.PERMISSION_REQUIRED -> {
                apkDownloadErrorMsg = ""
                apkDownloadStatusMsg = "'알 수 없는 앱 설치' 권한을 허용한 뒤 아래 [설치하기]를 눌러주세요."
            }
            ApkInstallResult.FAILED -> {
                apkDownloadErrorMsg = "설치 화면을 열지 못했습니다. 브라우저로 열기를 이용해 주세요."
            }
        }
    }

    fun startInAppUpdateDownload(release: AppReleaseInfo) {
        val targetUrl = release.downloadUrl.ifBlank { release.releasePageUrl }
        if (!AppUpdateChecker.isDirectApkUrl(targetUrl)) {
            dismissUpdateModal()
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
            }
            return
        }
        apkDownloadJob?.cancel()
        isDownloadingApk = true
        apkDownloadedBytes = 0L
        apkTotalBytes = 0L
        downloadedApkFile = null
        apkDownloadStatusMsg = "APK 다운로드 준비 중..."
        apkDownloadErrorMsg = ""
        apkDownloadJob = scope.launch {
            try {
                val file = AppUpdateChecker.downloadApk(
                    context = context,
                    downloadUrl = targetUrl,
                    version = release.latestVersion,
                    onProgress = { dl, total ->
                        apkDownloadedBytes = dl
                        apkTotalBytes = total
                    }
                )
                isDownloadingApk = false
                downloadedApkFile = file
                triggerInstall(file)
            } catch (_: CancellationException) {
                isDownloadingApk = false
            } catch (e: Exception) {
                isDownloadingApk = false
                apkDownloadErrorMsg = e.message?.ifBlank { null } ?: "APK 다운로드 중 오류가 발생했습니다."
            }
        }
    }

    BackHandler(enabled = pendingReleaseUpdate != null) {
        dismissUpdateModal()
    }

    Box(modifier = Modifier.fillMaxSize().background(BgObsidian)) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .then(if (pendingReleaseUpdate != null) Modifier.blur(14.dp) else Modifier),
            containerColor = BgObsidian,
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "설정",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 20.sp
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(AccentRed.copy(alpha = 0.16f))
                                        .border(1.dp, AccentRed.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "nbanbe",
                                        color = AccentRed,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "뒤로",
                                    tint = Color.White
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = BgObsidian
                        )
                    )
                    HorizontalDivider(color = DividerSubtle, thickness = 1.dp)
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Content Filtering Card
                SettingsSectionCard(
                    title = "콘텐츠 필터링",
                    icon = Icons.Default.FilterList,
                    accent = AccentRed
                ) {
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

                    ExpandableGroupRow(
                        title = "쇼츠(Shorts) 표시 위치",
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
                                .padding(top = 6.dp, bottom = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(CardInner)
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            ToggleSettingRow(
                                title = "하단바에 쇼츠 표시",
                                subtitle = "하단 내비게이션 바의 쇼츠 탭",
                                checked = settings.showShortsBottomBar,
                                onCheckedChange = onShowShortsBottomBarChanged
                            )
                            CardRowDivider()
                            ToggleSettingRow(
                                title = "홈 피드에 쇼츠 표시",
                                subtitle = "홈 화면 쇼츠 선반 및 카드",
                                checked = settings.showShortsHome,
                                onCheckedChange = onShowShortsHomeChanged
                            )
                            CardRowDivider()
                            ToggleSettingRow(
                                title = "검색 결과에 쇼츠 표시",
                                subtitle = "검색 목록 내 쇼츠 항목",
                                checked = settings.showShortsSearch,
                                onCheckedChange = onShowShortsSearchChanged
                            )
                            CardRowDivider()
                            ToggleSettingRow(
                                title = "채널에 쇼츠 표시",
                                subtitle = "채널 페이지 쇼츠 탭 및 목록",
                                checked = settings.showShortsChannel,
                                onCheckedChange = onShowShortsChannelChanged
                            )
                            CardRowDivider()
                            ToggleSettingRow(
                                title = "구독 피드에 쇼츠 표시",
                                subtitle = "구독 탭 쇼츠 선반 및 항목",
                                checked = settings.showShortsSubscriptions,
                                onCheckedChange = onShowShortsSubscriptionsChanged
                            )
                        }
                    }

                    CardRowDivider()
                    ToggleSettingRow(
                        title = "쇼츠 → 일반 플레이어 전환",
                        subtitle = "/shorts/ 링크 접속 시 /watch?v= 플레이어로 자동 전환",
                        checked = settings.redirectShortsToWatch,
                        onCheckedChange = onRedirectShortsChanged
                    )
                    CardRowDivider()
                    ToggleSettingRow(
                        title = "쇼츠 자동 다음 영상",
                        subtitle = "쇼츠 재생이 끝나면 자동으로 다음 쇼츠로 이동",
                        checked = settings.autoNextShorts,
                        onCheckedChange = onAutoNextShortsChanged
                    )

                    CardRowDivider()
                    val postsShownLabels = buildList {
                        if (settings.showPostsHome) add("홈")
                        if (settings.showPostsSubscriptions) add("구독")
                        if (settings.showPostsSearch) add("검색")
                        if (settings.showPostsChannel) add("채널")
                    }
                    val postsSummary =
                        if (postsShownLabels.isEmpty()) "모두 숨김"
                        else "표시: ${postsShownLabels.joinToString(", ")}"

                    ExpandableGroupRow(
                        title = "게시물(커뮤니티) 표시 위치",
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
                                .padding(top = 6.dp, bottom = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(CardInner)
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            ToggleSettingRow(
                                title = "홈 피드에 게시물 표시",
                                subtitle = "홈 화면 커뮤니티 게시물",
                                checked = settings.showPostsHome,
                                onCheckedChange = onShowPostsHomeChanged
                            )
                            CardRowDivider()
                            ToggleSettingRow(
                                title = "구독 피드에 게시물 표시",
                                subtitle = "구독 탭 커뮤니티 게시물",
                                checked = settings.showPostsSubscriptions,
                                onCheckedChange = onShowPostsSubscriptionsChanged
                            )
                            CardRowDivider()
                            ToggleSettingRow(
                                title = "검색 결과에 게시물 표시",
                                subtitle = "검색 결과 커뮤니티 게시물",
                                checked = settings.showPostsSearch,
                                onCheckedChange = onShowPostsSearchChanged
                            )
                            CardRowDivider()
                            ToggleSettingRow(
                                title = "채널에 게시물 표시",
                                subtitle = "채널 페이지 게시물(커뮤니티) 탭",
                                checked = settings.showPostsChannel,
                                onCheckedChange = onShowPostsChannelChanged
                            )
                        }
                    }
                }

                // 2. Playback & Quality Card
                SettingsSectionCard(
                    title = "재생 및 화질",
                    icon = Icons.Default.PlayCircle,
                    accent = AccentBlue
                ) {
                    ClickableSettingRow(
                        title = "일반 영상 선호 화질",
                        value = settings.preferredQuality.label,
                        subtitle = "지정 화질이 없으면 가장 가까운 하위 화질 선택",
                        accent = AccentBlue,
                        onClick = { showQualityDialog = true }
                    )
                    CardRowDivider()
                    ClickableSettingRow(
                        title = "쇼츠(Shorts) 선호 화질",
                        value = settings.preferredShortsQuality.label,
                        subtitle = "쇼츠 재생 시 선호 화질 자동 적용",
                        accent = AccentBlue,
                        onClick = { showShortsQualityDialog = true }
                    )
                    CardRowDivider()
                    ToggleSettingRow(
                        title = "SponsorBlock 자동 스킵",
                        subtitle = "영상 속 유튜버 광고(PPL)·인트로·구독 멘트 자동 건너뛰기",
                        checked = settings.sponsorBlockEnabled,
                        onCheckedChange = onSponsorBlockChanged
                    )
                    CardRowDivider()
                    val sleepLabel = sleepTimerRemainingSeconds?.let { sec ->
                        val mins = sec / 60L
                        val secs = sec % 60L
                        String.format(Locale.US, "%02d:%02d 남음", mins, secs)
                    } ?: "꺼짐"
                    ClickableSettingRow(
                        title = "취침 타이머",
                        value = sleepLabel,
                        subtitle = "지정한 시간이 지나면 영상/백그라운드 재생 자동 일시정지",
                        accent = if (sleepTimerRemainingSeconds != null) AccentAmber else AccentBlue,
                        onClick = { showSleepTimerDialog = true }
                    )
                    CardRowDivider()
                    ToggleSettingRow(
                        title = "백그라운드 재생",
                        subtitle = "화면 꺼짐·앱 전환 시에도 재생 유지 및 알림창 컨트롤 제공",
                        checked = settings.backgroundPlayEnabled,
                        onCheckedChange = onBackgroundPlayChanged
                    )
                    CardRowDivider()
                    ToggleSettingRow(
                        title = "자동 PiP (Picture-in-Picture)",
                        subtitle = "영상 재생 중 홈으로 이동 시 PiP 창으로 자동 전환",
                        checked = settings.autoPipEnabled,
                        onCheckedChange = onAutoPipChanged
                    )
                }

                // 3. Display & UI Card
                SettingsSectionCard(
                    title = "화면 및 인터페이스",
                    icon = Icons.Default.Tune,
                    accent = AccentPurple
                ) {
                    ClickableSettingRow(
                        title = "화면 주사율",
                        value = settings.refreshRateMode.label,
                        subtitle = "120Hz(부드러운 스크롤) 또는 60Hz(배터리 절약)",
                        accent = AccentPurple,
                        onClick = { showRefreshRateDialog = true }
                    )
                    CardRowDivider()
                    ToggleSettingRow(
                        title = "댓글 제거",
                        subtitle = "일반 영상 댓글 섹션과 쇼츠 댓글 버튼 숨김",
                        checked = settings.hideComments,
                        onCheckedChange = onHideCommentsChanged
                    )
                    CardRowDivider()
                    ToggleSettingRow(
                        title = "Gemini / AI 기능 제거",
                        subtitle = "영상 하단 질문하기(Ask) 버튼 및 AI 요약 카드 숨김",
                        checked = settings.hideAiFeatures,
                        onCheckedChange = onHideAiChanged
                    )
                    CardRowDivider()
                    ToggleSettingRow(
                        title = "디버그 오버레이 표시",
                        subtitle = "영상 로딩 단계·네트워크·오류 로그 실시간 표시 (드래그 이동)",
                        checked = settings.debugOverlayEnabled,
                        onCheckedChange = onDebugOverlayChanged
                    )
                }

                // 4. Ad-Blocker Card
                SettingsSectionCard(
                    title = "광고 차단 확장 (uBlock Origin)",
                    icon = Icons.Default.Shield,
                    accent = AccentGreen
                ) {
                    ToggleSettingRow(
                        title = "광고 영상 표시하기",
                        subtitle = "켜면 광고 차단을 중지하고 유튜브 광고 영상을 그대로 재생합니다",
                        checked = settings.showAdVideos,
                        onCheckedChange = onShowAdVideosChanged
                    )
                    CardRowDivider()
                    ToggleSettingRow(
                        title = "광고 대기 시간 표시",
                        subtitle = "광고 차단으로 영상 시작이 지연될 때 좌상단에 대기 시간 표시",
                        checked = settings.showAdWaitBadge,
                        onCheckedChange = onShowAdWaitBadgeChanged
                    )
                    CardRowDivider()
                    InfoRow(label = "설치된 확장", value = settings.installedAdBlockerName)
                    InfoRow(label = "현재 버전", value = settings.installedAdBlockerVersion)
                    InfoRow(
                        label = "마지막 업데이트",
                        value = formatTimestamp(settings.lastAdBlockerUpdateMillis)
                    )

                    if (settings.adBlockerStatusMessage.isNotBlank()) {
                        Text(
                            text = settings.adBlockerStatusMessage,
                            color = AccentBlue,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = onManualUpdateClick,
                        enabled = !isUpdatingExtension,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CardInner,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .border(1.dp, CardBorder, RoundedCornerShape(12.dp))
                    ) {
                        if (isUpdatingExtension) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = AccentGreen
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("확장 업데이트 확인 중...", fontWeight = FontWeight.SemiBold)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = AccentGreen,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("uBlock 수동 업데이트 확인", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // 5. App Info & GitHub Release Update Card
                SettingsSectionCard(
                    title = "앱 정보 및 업데이트",
                    icon = Icons.Default.SystemUpdate,
                    accent = AccentAmber
                ) {
                    InfoRow(
                        label = "현재 앱 버전",
                        value = "v${BuildConfig.ACTIVE_VERSION} (${BuildConfig.BUILD_CHANNEL})"
                    )
                    InfoRow(label = "디버그 버전", value = "v${BuildConfig.DEBUG_VERSION}")
                    InfoRow(label = "릴리즈 버전", value = "v${BuildConfig.RELEASE_VERSION}")

                    if (appUpdateStatusMsg.isNotBlank()) {
                        Text(
                            text = appUpdateStatusMsg,
                            color = AccentGreen,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = {
                            if (isCheckingAppUpdate) return@Button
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
                                        appUpdateStatusMsg = "새 버전 v${result.release.latestVersion} 발견!"
                                        pendingReleaseUpdate = result.release
                                    }
                                    is UpdateCheckResult.UpToDate -> {
                                        appUpdateStatusMsg =
                                            "현재 최신 버전입니다 (v${result.currentVersion})"
                                    }
                                    is UpdateCheckResult.Error -> {
                                        appUpdateStatusMsg = result.message
                                    }
                                }
                                isCheckingAppUpdate = false
                            }
                        },
                        enabled = !isCheckingAppUpdate,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentRed,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                    ) {
                        if (isCheckingAppUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("최신 버전 확인 중...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("앱 최신 버전 확인", fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardInner)
                            .border(1.dp, CardBorder, RoundedCornerShape(12.dp))
                            .clickable {
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.GITHUB_URL))
                                    context.startActivity(intent)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = GitHubIcon,
                            contentDescription = "GitHub",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "GitHub",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = BuildConfig.GITHUB_URL,
                                color = AccentBlue,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "외부 링크 열기",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
            }
        }

        // Blurred-background Update Confirmation Modal
        val release = pendingReleaseUpdate
        if (release != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x9905060A))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { /* Keep focus on explicit 네 / 아니요 buttons */ }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xF2171A23))
                        .border(1.dp, Color(0xFF333A4D), RoundedCornerShape(24.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(AccentRed.copy(alpha = 0.16f))
                            .border(1.dp, AccentRed.copy(alpha = 0.4f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = null,
                            tint = AccentRed,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "새로운 버전이 있습니다",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardInner)
                            .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "v${release.currentVersion}  →  v${release.latestVersion}",
                            color = AccentGreen,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    val readyApk = downloadedApkFile
                    when {
                        isDownloadingApk -> {
                            val progressFraction = if (apkTotalBytes > 0L) {
                                (apkDownloadedBytes.toFloat() / apkTotalBytes.toFloat()).coerceIn(0f, 1f)
                            } else null
                            val pctText = progressFraction?.let { "${(it * 100).toInt()}%" } ?: "다운로드 중..."
                            val sizeText = if (apkTotalBytes > 0L) {
                                "${formatMegabytes(apkDownloadedBytes)} / ${formatMegabytes(apkTotalBytes)}"
                            } else {
                                formatMegabytes(apkDownloadedBytes)
                            }

                            Text(
                                text = "업데이트 파일 다운로드 중 ($pctText)",
                                color = Color(0xFFE5E9F2),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            if (progressFraction != null) {
                                LinearProgressIndicator(
                                    progress = { progressFraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = AccentRed,
                                    trackColor = Color(0xFF282D3B)
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = AccentRed,
                                    trackColor = Color(0xFF282D3B)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = sizeText,
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        apkDownloadErrorMsg.isNotBlank() -> {
                            Text(
                                text = apkDownloadErrorMsg,
                                color = AccentRed,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                        readyApk != null -> {
                            Text(
                                text = apkDownloadStatusMsg.ifBlank { "다운로드가 완료되었습니다." },
                                color = AccentGreen,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )
                        }
                        else -> {
                            Text(
                                text = "지금 업데이트 하시겠습니까?",
                                color = Color(0xFFE5E9F2),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )
                            if (release.releaseNotes.isNotBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = release.releaseNotes,
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFF10131A))
                                        .padding(10.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    when {
                        isDownloadingApk -> {
                            OutlinedButton(
                                onClick = { dismissUpdateModal() },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFFD0D6E2)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                            ) {
                                Text("취소", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            }
                        }
                        readyApk != null -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { dismissUpdateModal() },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = Color(0xFFD0D6E2)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Text("닫기", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                }
                                Button(
                                    onClick = { triggerInstall(readyApk) },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentRed,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Text("설치하기", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                            }
                        }
                        apkDownloadErrorMsg.isNotBlank() -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val fallbackUrl = release.releasePageUrl.ifBlank { release.downloadUrl }
                                        dismissUpdateModal()
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = Color(0xFFD0D6E2)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Text("브라우저", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                }
                                Button(
                                    onClick = { startInAppUpdateDownload(release) },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentRed,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Text("다시 시도", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                            }
                        }
                        else -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { dismissUpdateModal() },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = Color(0xFFD0D6E2)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Text("아니요", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                }

                                Button(
                                    onClick = { startInAppUpdateDownload(release) },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentRed,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Text("네", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQualityDialog) {
        ModernSelectionDialog(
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
        ModernSelectionDialog(
            title = "쇼츠(Shorts) 선호 화질",
            options = VideoQuality.entries.map { it to it.label },
            selected = settings.preferredShortsQuality,
            onSelect = {
                onShortsQualitySelected(it)
                showShortsQualityDialog = false
            },
            onDismiss = { showShortsQualityDialog = false }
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
        ModernSelectionDialog(
            title = "취침 타이머 설정",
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
        ModernSelectionDialog(
            title = "화면 주사율 선택",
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
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    accent: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardSurface)
            .border(1.dp, CardBorder, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
        content()
    }
}

@Composable
private fun CardRowDivider() {
    HorizontalDivider(
        color = DividerSubtle,
        thickness = 1.dp,
        modifier = Modifier.padding(vertical = 2.dp)
    )
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AccentRed,
                uncheckedThumbColor = Color(0xFFB0B7C6),
                uncheckedTrackColor = Color(0xFF282D3B),
                uncheckedBorderColor = Color(0xFF363C4E)
            )
        )
    }
}

@Composable
private fun ClickableSettingRow(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(accent.copy(alpha = 0.14f))
                .padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            Text(
                text = value,
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.width(2.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun ExpandableGroupRow(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = summary,
                color = AccentBlue,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = if (expanded) "접기" else "펼치기",
            tint = TextSecondary
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 13.sp
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun <T> ModernSelectionDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF171A23),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(text = title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                options.forEach { (item, label) ->
                    val isSelected = item == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) AccentRed.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onSelect(item) }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { onSelect(item) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = AccentRed,
                                unselectedColor = TextSecondary
                            )
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = label,
                            color = if (isSelected) Color.White else Color(0xFFD0D6E2),
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("닫기", color = AccentBlue, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

private fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return "기록 없음"
    val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return formatter.format(Date(millis))
}

private val GitHubIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "GitHubIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(12f, 2f)
            curveTo(6.477f, 2f, 2f, 6.484f, 2f, 12.017f)
            curveTo(2f, 16.442f, 4.865f, 20.197f, 8.839f, 21.522f)
            curveTo(9.339f, 21.614f, 9.521f, 21.305f, 9.521f, 21.04f)
            curveTo(9.521f, 20.803f, 9.512f, 20.175f, 9.508f, 19.342f)
            curveTo(6.726f, 19.947f, 6.139f, 17.999f, 6.139f, 17.999f)
            curveTo(5.684f, 16.842f, 5.029f, 16.535f, 5.029f, 16.535f)
            curveTo(4.121f, 15.914f, 5.098f, 15.927f, 5.098f, 15.927f)
            curveTo(6.101f, 15.997f, 6.629f, 16.958f, 6.629f, 16.958f)
            curveTo(7.521f, 18.488f, 8.97f, 18.046f, 9.541f, 17.79f)
            curveTo(9.631f, 17.143f, 9.889f, 16.702f, 10.175f, 16.452f)
            curveTo(7.954f, 16.199f, 5.62f, 15.34f, 5.62f, 11.503f)
            curveTo(5.62f, 10.41f, 6.01f, 9.516f, 6.649f, 8.816f)
            curveTo(6.546f, 8.563f, 6.203f, 7.545f, 6.747f, 6.168f)
            curveTo(6.747f, 6.168f, 7.586f, 5.899f, 9.497f, 7.194f)
            curveTo(10.295f, 6.972f, 11.15f, 6.861f, 12f, 6.857f)
            curveTo(12.85f, 6.861f, 13.705f, 6.972f, 14.505f, 7.194f)
            curveTo(16.414f, 5.899f, 17.251f, 6.168f, 17.251f, 6.168f)
            curveTo(17.797f, 7.545f, 17.454f, 8.563f, 17.351f, 8.816f)
            curveTo(17.991f, 9.516f, 18.379f, 10.41f, 18.379f, 11.503f)
            curveTo(18.379f, 15.35f, 16.041f, 16.196f, 13.813f, 16.444f)
            curveTo(14.172f, 16.754f, 14.491f, 17.365f, 14.491f, 18.3f)
            curveTo(14.491f, 19.641f, 14.479f, 20.722f, 14.479f, 21.04f)
            curveTo(14.479f, 21.307f, 14.659f, 21.619f, 15.167f, 21.521f)
            curveTo(19.138f, 20.194f, 22f, 16.44f, 22f, 12.017f)
            curveTo(22f, 6.484f, 17.522f, 2f, 12f, 2f)
            close()
        }
    }.build()
}
