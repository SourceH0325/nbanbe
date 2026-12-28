package com.example.nbanbe.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nbanbe.engine.DebugLogLevel
import com.example.nbanbe.engine.DebugMonitorState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun DebugOverlay(
    debugState: DebugMonitorState,
    adBlockerSummary: String,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var expanded by remember { mutableStateOf(true) }
    var copiedNotice by remember { mutableStateOf(false) }

    var overlaySize by remember { mutableStateOf(IntSize.Zero) }
    var hasInitializedPos by remember { mutableStateOf(false) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val loadTimeText = debugState.totalLoadMs?.let { formatSec(it) } ?: debugState.currentStage
    val statusColor = when {
        debugState.errorCount > 0 -> Color(0xFFFF5252)
        debugState.totalLoadMs != null && debugState.totalLoadMs > 4000L -> Color(0xFFFF7043)
        debugState.totalLoadMs != null && debugState.totalLoadMs > 2000L -> Color(0xFFFFD54F)
        else -> Color(0xFF69F0AE)
    }

    BoxWithConstraints(modifier = modifier) {
        val edgePadPx = with(density) { 8.dp.toPx() }
        val maxWidthPx = constraints.maxWidth.toFloat()
        val maxHeightPx = constraints.maxHeight.toFloat()
        val maxX = (maxWidthPx - overlaySize.width - edgePadPx).coerceAtLeast(edgePadPx)
        val maxY = (maxHeightPx - overlaySize.height - edgePadPx).coerceAtLeast(edgePadPx)

        LaunchedEffect(overlaySize.width, maxWidthPx) {
            if (!hasInitializedPos && overlaySize.width > 0 && maxWidthPx > 0f) {
                offsetX = (maxWidthPx - overlaySize.width - edgePadPx).coerceAtLeast(edgePadPx)
                offsetY = edgePadPx
                hasInitializedPos = true
            }
        }

        val clampedX = offsetX.coerceIn(edgePadPx, maxX)
        val clampedY = offsetY.coerceIn(edgePadPx, maxY)
        val latestMaxX by rememberUpdatedState(maxX)
        val latestMaxY by rememberUpdatedState(maxY)

        if (!expanded) {
            Row(
                modifier = Modifier
                    .offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
                    .onSizeChanged { overlaySize = it }
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xD9121212))
                    .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(14.dp))
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            offsetX = (offsetX + dragAmount.x).coerceIn(edgePadPx, latestMaxX)
                            offsetY = (offsetY + dragAmount.y).coerceIn(edgePadPx, latestMaxY)
                        }
                    }
                    .clickable { expanded = true }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "⋮⋮",
                    color = Color(0x88FFFFFF),
                    fontSize = 10.sp
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = "DBG $loadTimeText | ${debugState.resolution} | ERR:${debugState.errorCount}",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            return@BoxWithConstraints
        }

        Column(
            modifier = Modifier
                .offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
                .onSizeChanged { overlaySize = it }
                .widthIn(max = 360.dp)
                .fillMaxWidth(0.94f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xE0101216))
                .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(10.dp))
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Draggable Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            offsetX = (offsetX + dragAmount.x).coerceIn(edgePadPx, latestMaxX)
                            offsetY = (offsetY + dragAmount.y).coerceIn(edgePadPx, latestMaxY)
                        }
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "⋮⋮",
                    color = Color(0x99FFFFFF),
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.width(5.dp))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "DEBUG  ${debugState.videoId.ifBlank { "-" }}",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                SmallDebugAction(
                    label = if (copiedNotice) "복사됨" else "복사",
                    onClick = {
                        val report = buildDebugReport(debugState, adBlockerSummary)
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("nbanbe_debug", report))
                        copiedNotice = true
                    }
                )
                Spacer(modifier = Modifier.width(4.dp))
                SmallDebugAction(
                    label = "지우기",
                    onClick = {
                        copiedNotice = false
                        onClearLogs()
                    }
                )
                Spacer(modifier = Modifier.width(4.dp))
                SmallDebugAction(
                    label = "접기",
                    onClick = { expanded = false }
                )
            }

            // Metrics summary
            val totalStr = debugState.totalLoadMs?.let { "완료 ${formatSec(it)}" } ?: "단계: ${debugState.currentStage}"
            val adTag = if (debugState.isAdShowing) " | AD감지" else ""
            Text(
                text = "$totalStr | ${debugState.resolution} | 버퍼 ${debugState.bufferedSeconds}s | ready:${debugState.readyState} net:${debugState.networkState} | ERR:${debugState.errorCount}$adTag",
                color = statusColor,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 2
            )
            Text(
                text = "차단기: $adBlockerSummary",
                color = Color(0xFFB0BEC5),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Stage timeline chips
            if (debugState.stages.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    debugState.stages.forEach { stage ->
                        Text(
                            text = "${stage.name}:${formatSec(stage.elapsedMs)}",
                            color = Color(0xFF81D4FA),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x334FC3F7))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = Color(0x33FFFFFF))

            // Live event & error log stream (newest first)
            val reversedLogs = remember(debugState.logs) { debugState.logs.asReversed() }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp, max = 148.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(
                    items = reversedLogs,
                    key = { it.id }
                ) { entry ->
                    val color = when (entry.level) {
                        DebugLogLevel.ERROR -> Color(0xFFFF6B6B)
                        DebugLogLevel.WARN -> Color(0xFFFFD54F)
                        DebugLogLevel.STAGE -> Color(0xFF4FC3F7)
                        DebugLogLevel.INFO -> Color(0xFFCFD8DC)
                    }
                    val timeStr = formatClock(entry.timestampMillis)
                    val elapsedStr = entry.elapsedMs?.let { "+${formatSec(it)} " } ?: ""
                    Text(
                        text = "$timeStr $elapsedStr[${entry.tag}] ${entry.message}",
                        color = color,
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallDebugAction(
    label: String,
    onClick: () -> Unit
) {
    Text(
        text = label,
        color = Color.White,
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0x33FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

private fun formatSec(ms: Long): String =
    String.format(Locale.US, "%.2fs", ms / 1000.0)

private val clockFormatter: ThreadLocal<SimpleDateFormat> = ThreadLocal.withInitial {
    SimpleDateFormat("HH:mm:ss", Locale.getDefault())
}

private fun formatClock(millis: Long): String =
    clockFormatter.get()?.format(Date(millis)).orEmpty()

private fun buildDebugReport(state: DebugMonitorState, adBlocker: String): String {
    val sb = StringBuilder()
    sb.appendLine("=== nbanbe Debug Report ===")
    sb.appendLine("videoId=${state.videoId} totalLoad=${state.totalLoadMs?.let { formatSec(it) } ?: "-"} res=${state.resolution} ready=${state.readyState} net=${state.networkState} buf=${state.bufferedSeconds}s err=${state.errorCount}")
    sb.appendLine("adBlocker=$adBlocker")
    if (state.stages.isNotEmpty()) {
        sb.appendLine("stages: " + state.stages.joinToString(" -> ") { "${it.name}(${formatSec(it.elapsedMs)})" })
    }
    sb.appendLine("--- logs ---")
    state.logs.forEach { e ->
        val elapsed = e.elapsedMs?.let { "+${formatSec(it)} " } ?: ""
        sb.appendLine("${formatClock(e.timestampMillis)} $elapsed[${e.level}/${e.tag}] ${e.message}")
    }
    return sb.toString()
}
