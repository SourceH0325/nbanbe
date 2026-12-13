package com.example.nbanbe.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.nbanbe.BuildConfig
import com.example.nbanbe.data.BrowserSettings
import com.example.nbanbe.data.RefreshRateMode
import com.example.nbanbe.data.VideoQuality
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    onManualUpdateClick: () -> Unit
) {
    var showQualityDialog by remember { mutableStateOf(false) }
    var showShortsQualityDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showRefreshRateDialog by remember { mutableStateOf(false) }
    var shortsExpanded by remember { mutableStateOf(false) }
    var postsExpanded by remember { mutableStateOf(false) }
    val context = LocalContext.current

    Scaffold(
        containerColor = Color(0xFF0F0F0F),
        topBar = {
            TopAppBar(
                title = { Text("nbanbe 설정", color = Color.White) },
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
                    containerColor = Color(0xFF161616)
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SectionHeader("콘텐츠 필터링")

            val shortsShownLabels = buildList {
                if (settings.showShortsBottomBar) add("하단바")
                if (settings.showShortsHome) add("홈")
                if (settings.showShortsSearch) add("검색")
                if (settings.showShortsChannel) add("채널")
                if (settings.showShortsSubscriptions) add("구독")
            }
            val shortsSummary = if (shortsShownLabels.isEmpty()) "모두 숨김" else "표시: ${shortsShownLabels.joinToString(", ")}"

            ExpandableGroupHeader(
                title = "쇼츠(Shorts) 표시 위치",
                summary = shortsSummary,
                expanded = shortsExpanded,
                onToggle = { shortsExpanded = !shortsExpanded }
            )
            if (shortsExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF161616))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    ToggleSettingRow(
                        title = "하단바에 쇼츠 표시",
                        subtitle = "하단 내비게이션 바의 쇼츠 탭",
                        checked = settings.showShortsBottomBar,
                        onCheckedChange = onShowShortsBottomBarChanged
                    )
                    ToggleSettingRow(
                        title = "홈 피드에 쇼츠 표시",
                        subtitle = "홈 화면 쇼츠 선반 및 카드",
                        checked = settings.showShortsHome,
                        onCheckedChange = onShowShortsHomeChanged
                    )
                    ToggleSettingRow(
                        title = "검색 결과에 쇼츠 표시",
                        subtitle = "검색 목록 내 쇼츠 항목",
                        checked = settings.showShortsSearch,
                        onCheckedChange = onShowShortsSearchChanged
                    )
                    ToggleSettingRow(
                        title = "채널에 쇼츠 표시",
                        subtitle = "채널 페이지 쇼츠 탭 및 목록",
                        checked = settings.showShortsChannel,
                        onCheckedChange = onShowShortsChannelChanged
                    )
                    ToggleSettingRow(
                        title = "구독 피드에 쇼츠 표시",
                        subtitle = "구독 탭 쇼츠 선반 및 항목",
                        checked = settings.showShortsSubscriptions,
                        onCheckedChange = onShowShortsSubscriptionsChanged
                    )
                }
            }

            ToggleSettingRow(
                title = "쇼츠 URL → 일반 플레이어 리다이렉트",
                subtitle = "/shorts/ 링크 접속 시 /watch?v= 일반 플레이어로 자동 전환",
                checked = settings.redirectShortsToWatch,
                onCheckedChange = onRedirectShortsChanged
            )
            ToggleSettingRow(
                title = "쇼츠 자동 다음 영상 재생",
                subtitle = "쇼츠 영상이 끝나면 자동으로 다음 쇼츠로 이동",
                checked = settings.autoNextShorts,
                onCheckedChange = onAutoNextShortsChanged
            )

            val postsShownLabels = buildList {
                if (settings.showPostsHome) add("홈")
                if (settings.showPostsSubscriptions) add("구독")
                if (settings.showPostsSearch) add("검색")
                if (settings.showPostsChannel) add("채널")
            }
            val postsSummary = if (postsShownLabels.isEmpty()) "모두 숨김" else "표시: ${postsShownLabels.joinToString(", ")}"

            ExpandableGroupHeader(
                title = "게시물(커뮤니티) 표시 위치",
                summary = postsSummary,
                expanded = postsExpanded,
                onToggle = { postsExpanded = !postsExpanded }
            )
            if (postsExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF161616))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    ToggleSettingRow(
                        title = "홈 피드에 게시물 표시",
                        subtitle = "홈 화면 커뮤니티 게시물",
                        checked = settings.showPostsHome,
                        onCheckedChange = onShowPostsHomeChanged
                    )
                    ToggleSettingRow(
                        title = "구독 피드에 게시물 표시",
                        subtitle = "구독 탭 커뮤니티 게시물",
                        checked = settings.showPostsSubscriptions,
                        onCheckedChange = onShowPostsSubscriptionsChanged
                    )
                    ToggleSettingRow(
                        title = "검색 결과에 게시물 표시",
                        subtitle = "검색 결과 커뮤니티 게시물",
                        checked = settings.showPostsSearch,
                        onCheckedChange = onShowPostsSearchChanged
                    )
                    ToggleSettingRow(
                        title = "채널에 게시물 표시",
                        subtitle = "채널 페이지 게시물(커뮤니티) 탭",
                        checked = settings.showPostsChannel,
                        onCheckedChange = onShowPostsChannelChanged
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = Color(0xFF282828)
            )

            SectionHeader("화면 표시")

            ClickableSettingRow(
                title = "화면 주사율",
                value = settings.refreshRateMode.label,
                subtitle = "120Hz(부드러운 스크롤) 또는 60Hz(배터리 절약) 선택",
                onClick = { showRefreshRateDialog = true }
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = Color(0xFF282828)
            )

            SectionHeader("기타 UI 요소 제거")

            ToggleSettingRow(
                title = "댓글 제거",
                subtitle = "영상 하단 댓글 섹션을 숨김",
                checked = settings.hideComments,
                onCheckedChange = onHideCommentsChanged
            )
            ToggleSettingRow(
                title = "Gemini / AI 기능 제거",
                subtitle = "영상 하단 질문하기(Ask) 버튼 및 AI 요약 카드 숨김",
                checked = settings.hideAiFeatures,
                onCheckedChange = onHideAiChanged
            )
            ToggleSettingRow(
                title = "디버그 오버레이 표시",
                subtitle = "영상 로딩 단계·소요 시간·오류 로그를 화면에 실시간 표시",
                checked = settings.debugOverlayEnabled,
                onCheckedChange = onDebugOverlayChanged
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = Color(0xFF282828)
            )

            SectionHeader("화질 및 백그라운드 재생")

            ClickableSettingRow(
                title = "일반 영상 선호 화질",
                value = settings.preferredQuality.label,
                subtitle = "지정 화질이 없으면 가장 가까운 하위 화질을 자동 선택",
                onClick = { showQualityDialog = true }
            )

            ClickableSettingRow(
                title = "쇼츠(Shorts) 선호 화질",
                value = settings.preferredShortsQuality.label,
                subtitle = "쇼츠 재생 시 선호 화질 자동 적용",
                onClick = { showShortsQualityDialog = true }
            )

            ToggleSettingRow(
                title = "SponsorBlock 자동 스킵",
                subtitle = "영상 속 유튜버 광고(PPL)·인트로·구독 멘트 구간 자동 건너뛰기",
                checked = settings.sponsorBlockEnabled,
                onCheckedChange = onSponsorBlockChanged
            )

            val sleepLabel = sleepTimerRemainingSeconds?.let { sec ->
                val mins = sec / 60L
                val secs = sec % 60L
                String.format(Locale.US, "남은 시간 %02d:%02d", mins, secs)
            } ?: "꺼짐"
            ClickableSettingRow(
                title = "취침 타이머",
                value = sleepLabel,
                subtitle = "지정한 시간이 지나면 영상/백그라운드 재생을 자동으로 일시정지",
                onClick = { showSleepTimerDialog = true }
            )

            ToggleSettingRow(
                title = "백그라운드 재생",
                subtitle = "앱을 백그라운드로 전환해도 재생 유지 및 알림창 컨트롤 제공",
                checked = settings.backgroundPlayEnabled,
                onCheckedChange = onBackgroundPlayChanged
            )

            ToggleSettingRow(
                title = "자동 PiP (Picture-in-Picture)",
                subtitle = "영상 재생 중 홈 버튼 입력 시 16:9 PiP 창으로 자동 전환",
                checked = settings.autoPipEnabled,
                onCheckedChange = onAutoPipChanged
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = Color(0xFF282828)
            )

            SectionHeader("광고 차단 확장 (uBlock Origin)")

            InfoRow(label = "설치된 확장", value = settings.installedAdBlockerName)
            InfoRow(label = "현재 버전", value = settings.installedAdBlockerVersion)
            InfoRow(
                label = "마지막 업데이트",
                value = formatTimestamp(settings.lastAdBlockerUpdateMillis)
            )

            if (settings.adBlockerStatusMessage.isNotBlank()) {
                Text(
                    text = settings.adBlockerStatusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF90CAF9),
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = onManualUpdateClick,
                enabled = !isUpdatingExtension,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isUpdatingExtension) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("확장 업데이트 확인 중...")
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("수동 업데이트 확인")
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = Color(0xFF282828)
            )

            SectionHeader("앱 정보")

            InfoRow(
                label = "현재 앱 버전",
                value = "v${BuildConfig.ACTIVE_VERSION} (${BuildConfig.BUILD_CHANNEL})"
            )
            InfoRow(
                label = "디버그 버전",
                value = "v${BuildConfig.DEBUG_VERSION}"
            )
            InfoRow(
                label = "릴리즈 버전",
                value = "v${BuildConfig.RELEASE_VERSION}"
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1A1A1A))
                    .border(1.dp, Color(0xFF333333), RoundedCornerShape(12.dp))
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
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "GitHub",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = BuildConfig.GITHUB_URL,
                        color = Color(0xFF90CAF9),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "외부 링크 열기",
                    tint = Color(0xFFAAAAAA),
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            title = { Text("일반 영상 선호 화질 선택") },
            text = {
                Column {
                    VideoQuality.entries.forEach { quality ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onQualitySelected(quality)
                                    showQualityDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.preferredQuality == quality,
                                onClick = {
                                    onQualitySelected(quality)
                                    showQualityDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = quality.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) {
                    Text("닫기")
                }
            }
        )
    }

    if (showShortsQualityDialog) {
        AlertDialog(
            onDismissRequest = { showShortsQualityDialog = false },
            title = { Text("쇼츠(Shorts) 선호 화질 선택") },
            text = {
                Column {
                    VideoQuality.entries.forEach { quality ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onShortsQualitySelected(quality)
                                    showShortsQualityDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.preferredShortsQuality == quality,
                                onClick = {
                                    onShortsQualitySelected(quality)
                                    showShortsQualityDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = quality.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showShortsQualityDialog = false }) {
                    Text("닫기")
                }
            }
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
        AlertDialog(
            onDismissRequest = { showSleepTimerDialog = false },
            title = { Text("취침 타이머 설정") },
            text = {
                Column {
                    options.forEach { (minutes, label) ->
                        val isSelected = if (minutes == 0) {
                            sleepTimerRemainingSeconds == null
                        } else {
                            false
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSleepTimerMinutesSelected(minutes)
                                    showSleepTimerDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    onSleepTimerMinutesSelected(minutes)
                                    showSleepTimerDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepTimerDialog = false }) {
                    Text("닫기")
                }
            }
        )
    }

    if (showRefreshRateDialog) {
        AlertDialog(
            onDismissRequest = { showRefreshRateDialog = false },
            title = { Text("화면 주사율 선택") },
            text = {
                Column {
                    RefreshRateMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onRefreshRateModeSelected(mode)
                                    showRefreshRateDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.refreshRateMode == mode,
                                onClick = {
                                    onRefreshRateModeSelected(mode)
                                    showRefreshRateDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = mode.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRefreshRateDialog = false }) {
                    Text("닫기")
                }
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = Color(0xFFFF5252),
        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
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
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFA0A0A0)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ClickableSettingRow(
    title: String,
    value: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFFF8A80)
            )
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFA0A0A0)
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFB3B3B3)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White
        )
    }
}

private fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return "기록 없음"
    val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return formatter.format(Date(millis))
}

@Composable
private fun ExpandableGroupHeader(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1A1A1A))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = summary,
                color = Color(0xFF90CAF9),
                style = MaterialTheme.typography.bodySmall
            )
        }
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = if (expanded) "접기" else "펼치기",
            tint = Color(0xFFAAAAAA)
        )
    }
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
