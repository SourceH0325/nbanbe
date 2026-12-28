package com.example.nbanbe.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.nbanbe.engine.BrowserNavigationState
import com.example.nbanbe.engine.DebugMonitorState
import com.example.nbanbe.engine.MediaPlaybackState
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import kotlin.math.abs
import kotlin.math.roundToInt

enum class FullscreenGestureKind { BRIGHTNESS, VOLUME }

data class FullscreenGestureHudState(
    val kind: FullscreenGestureKind,
    val percent: Int
)

@Composable
fun BrowserScreen(
    activeSession: GeckoSession?,
    miniSession: GeckoSession?,
    obscuredSession: GeckoSession?,
    navigationState: BrowserNavigationState,
    mediaState: MediaPlaybackState,
    debugState: DebugMonitorState,
    debugOverlayEnabled: Boolean,
    adBlockerSummary: String,
    isInstallingInitialAdBlocker: Boolean,
    isInPipMode: Boolean,
    fullscreenGestureHud: FullscreenGestureHudState?,
    onClearDebugLogs: () -> Unit,
    onEnterMiniPlayer: () -> Unit,
    onExpandMiniPlayer: () -> Unit,
    onCloseMiniPlayer: () -> Unit,
    onClosePopup: () -> Unit,
    onTogglePlayPause: () -> Unit
) {
    val showChrome = !isInPipMode && !navigationState.isFullscreenVideo
    val isMiniActive = miniSession != null && !isInPipMode && !navigationState.isFullscreenVideo
    var dragAccumulator by remember { mutableFloatStateOf(0f) }
    var miniSwipeX by remember(isMiniActive) { mutableFloatStateOf(0f) }
    var miniSwipeY by remember(isMiniActive) { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F0F0F))
            .let { if (showChrome) it.statusBarsPadding().navigationBarsPadding() else it }
    ) {
        // Only show a slim native close bar during Google OAuth sign-in popups
        if (showChrome && navigationState.hasPopupSession) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(Color(0xFF161616))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClosePopup) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "로그인 창 닫기",
                        tint = Color.White
                    )
                }
                Text(
                    text = "Google 로그인",
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (showChrome) {
            AnimatedVisibility(
                visible = navigationState.isLoading && navigationState.progress in 1..99,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                LinearProgressIndicator(
                    progress = { navigationState.progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = Color(0xFFFF0000),
                    trackColor = Color(0xFF282828)
                )
            }
        }

        // Single shared Box parent with unified key(session) loop:
        // Guarantees ZERO reparenting and ZERO releaseSession/setSession race across
        // Normal <-> Mini Player Enter / Expand / Close(X)!
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val sessionsToRender = if (isMiniActive && activeSession != null && miniSession != null && activeSession !== miniSession) {
                listOf(activeSession, miniSession)
            } else {
                listOfNotNull(miniSession ?: activeSession)
            }

            sessionsToRender.forEach { session ->
                key(session) {
                    val isMiniVideoSlot = isMiniActive && session === miniSession
                    val isBrowseAboveMini = isMiniActive && session === activeSession
                    GeckoViewHost(
                        session = session,
                        modifier = when {
                            isMiniVideoSlot -> Modifier
                                .align(Alignment.BottomStart)
                                .width(136.dp)
                                .height(76.dp)
                            isBrowseAboveMini -> Modifier
                                .fillMaxSize()
                                .padding(bottom = 77.dp)
                            else -> Modifier.fillMaxSize()
                        }
                    )
                }
            }

            // Cover brand-new GeckoSession immediately (0ms enter) until real dark page paints,
            // then fade out smoothly so logo/channel taps never flash white.
            val shouldObscureActive = obscuredSession != null && obscuredSession === activeSession
            val obscureAlpha by animateFloatAsState(
                targetValue = if (shouldObscureActive) 1f else 0f,
                animationSpec = tween(durationMillis = if (shouldObscureActive) 0 else 160),
                label = "obscure_cover_alpha"
            )
            if (shouldObscureActive || obscureAlpha > 0.01f) {
                Box(
                    modifier = (if (isMiniActive) {
                        Modifier
                            .fillMaxSize()
                            .padding(bottom = 77.dp)
                    } else {
                        Modifier.fillMaxSize()
                    }).background(Color(0xFF0F0F0F).copy(alpha = if (shouldObscureActive) 1f else obscureAlpha))
                )
            }

            if (isMiniActive) {
                HorizontalDivider(
                    color = Color(0xFF2E2E2E),
                    thickness = 1.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 76.dp)
                )

                val visualOffsetX = if (abs(miniSwipeX) > abs(miniSwipeY)) {
                    miniSwipeX.coerceAtLeast(0f)
                } else {
                    0f
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset { IntOffset(visualOffsetX.roundToInt(), 0) }
                        .fillMaxWidth()
                        .padding(start = 136.dp)
                        .height(76.dp)
                        .background(Color(0xFF1B1B1B))
                        .pointerInput(isMiniActive) {
                            detectDragGestures(
                                onDragStart = {
                                    miniSwipeX = 0f
                                    miniSwipeY = 0f
                                },
                                onDragCancel = {
                                    miniSwipeX = 0f
                                    miniSwipeY = 0f
                                },
                                onDragEnd = {
                                    when {
                                        miniSwipeY < -65f && abs(miniSwipeY) > abs(miniSwipeX) -> {
                                            miniSwipeX = 0f
                                            miniSwipeY = 0f
                                            onExpandMiniPlayer()
                                        }
                                        abs(miniSwipeX) > 120f -> {
                                            miniSwipeX = 0f
                                            miniSwipeY = 0f
                                            onCloseMiniPlayer()
                                        }
                                        else -> {
                                            miniSwipeX = 0f
                                            miniSwipeY = 0f
                                        }
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    miniSwipeX += dragAmount.x
                                    miniSwipeY += dragAmount.y
                                }
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onExpandMiniPlayer)
                            .padding(horizontal = 10.dp)
                    ) {
                        Text(
                            text = mediaState.title.ifBlank { "재생 중인 영상" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = mediaState.artist.ifBlank {
                                if (mediaState.isPlaying) "재생 중" else "일시정지됨"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB3B3B3),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(onClick = onTogglePlayPause) {
                        Icon(
                            imageVector = if (mediaState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (mediaState.isPlaying) "일시정지" else "재생",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onExpandMiniPlayer) {
                        Icon(
                            imageVector = Icons.Default.OpenInFull,
                            contentDescription = "전체 복원",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onCloseMiniPlayer) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "닫기",
                            tint = Color(0xFFB3B3B3)
                        )
                    }
                }

                // Tap or swipe-up to expand overlay over the 136x76 mini video area
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .width(136.dp)
                        .height(76.dp)
                        .pointerInput(isMiniActive) {
                            var videoSwipeY = 0f
                            detectVerticalDragGestures(
                                onDragStart = { videoSwipeY = 0f },
                                onVerticalDrag = { _, dy ->
                                    videoSwipeY += dy
                                    if (videoSwipeY < -55f) {
                                        videoSwipeY = 0f
                                        onExpandMiniPlayer()
                                    }
                                }
                            )
                        }
                        .clickable(onClick = onExpandMiniPlayer)
                )
            }

            // First-run uBlock Origin installation subtle indicator
            androidx.compose.animation.AnimatedVisibility(
                visible = isInstallingInitialAdBlocker && showChrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 54.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xE6141418))
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 1.8.dp,
                        color = Color.White
                    )
                    Text(
                        text = "uBlock Origin 초기 설정 중...",
                        color = Color(0xFFF4F4F5),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Minimalist Fullscreen Brightness / Volume Gesture HUD
            androidx.compose.animation.AnimatedVisibility(
                visible = fullscreenGestureHud != null && navigationState.isFullscreenVideo && !isInPipMode,
                enter = fadeIn(tween(90)),
                exit = fadeOut(tween(180)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 28.dp)
            ) {
                fullscreenGestureHud?.let { hud ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xD909090B))
                            .border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(999.dp))
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val icon = when {
                            hud.kind == FullscreenGestureKind.BRIGHTNESS -> Icons.Default.Brightness6
                            hud.percent <= 0 -> Icons.AutoMirrored.Filled.VolumeOff
                            else -> Icons.AutoMirrored.Filled.VolumeUp
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Box(
                            modifier = Modifier
                                .width(88.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0x33FFFFFF))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth((hud.percent / 100f).coerceIn(0f, 1f))
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.White)
                            )
                        }
                        Text(
                            text = "${hud.percent}%",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.width(34.dp)
                        )
                    }
                }
            }

            // Debug Monitor Overlay (draggable anywhere within browser bounds)
            if (debugOverlayEnabled && !isInPipMode) {
                DebugOverlay(
                    debugState = debugState,
                    adBlockerSummary = adBlockerSummary,
                    onClearLogs = onClearDebugLogs,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Swipe-down handle at top center gap (narrow/thin so it never overlaps logo or search button)
            if (showChrome && !isMiniActive && (mediaState.isWatchPage || mediaState.isActive)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .width(88.dp)
                        .height(12.dp)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { dragAccumulator = 0f },
                                onVerticalDrag = { _, dragAmount ->
                                    dragAccumulator += dragAmount
                                    if (dragAccumulator > 80f) {
                                        dragAccumulator = 0f
                                        onEnterMiniPlayer()
                                    }
                                }
                            )
                        }
                )
            }
        }
    }
}

@Composable
private fun GeckoViewHost(
    session: GeckoSession?,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            val darkBg = android.graphics.Color.parseColor("#0F0F0F")
            GeckoView(context).apply {
                setBackgroundColor(darkBg)
                // Do NOT call coverUntilFirstPaint() here: if an existing GeckoSession is
                // re-attached after Activity recreation or already completed first paint,
                // coverUntilFirstPaint stays permanently black over the live session!
                if (session != null) {
                    setSession(session)
                    session.setActive(true)
                }
            }
        },
        update = { geckoView ->
            if (session != null && geckoView.session !== session) {
                geckoView.releaseSession()
                geckoView.setSession(session)
                session.setActive(true)
            }
        },
        onRelease = { geckoView ->
            geckoView.releaseSession()
        }
    )
}
