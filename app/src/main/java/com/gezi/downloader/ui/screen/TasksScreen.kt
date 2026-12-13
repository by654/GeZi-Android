package com.gezi.downloader.ui.screen

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.download.DownloadState
import com.gezi.downloader.download.TaskInfo
import com.gezi.downloader.openLocalFileWithChooser
import com.gezi.downloader.shareFile
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors

@Composable
fun TasksScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val tasks by vm.downloads.collectAsState()
    var filter by remember { mutableStateOf(0) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val visible = remember(tasks, filter) {
        when (filter) {
            1 -> tasks.filter {
                it.progress.state == DownloadState.Running || it.progress.state == DownloadState.Pending
            }
            2 -> tasks.filter {
                it.progress.state == DownloadState.Failed || it.progress.state == DownloadState.Canceled
            }
            else -> tasks
        }
    }

    val totalSpeed = tasks.sumOf { if (it.progress.state == DownloadState.Running) it.progress.speed else 0L }
    val running = tasks.count {
        it.progress.state == DownloadState.Running || it.progress.state == DownloadState.Pending
    }
    val totalConns = tasks.sumOf {
        if (it.progress.state == DownloadState.Running) it.stats.activeChunks else 0
    }

    Column(Modifier.fillMaxSize().padding(GeZiDimen.pagePadding)) {
        PageTitle("任务")
        Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            TertiaryText("共 ${tasks.size} 个任务，其中 $running 个进行中")
            if (totalConns > 0) {
                Spacer(Modifier.width(8.dp))
                MonoText("· $totalConns 条连接", color = colors.textTertiary, size = 11)
            }
            if (totalSpeed > 0) {
                Spacer(Modifier.width(8.dp))
                MonoText("· ${formatSpeed(totalSpeed)}", color = colors.success, size = 11)
            }
        }
        Spacer(Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Segmented(
                options = listOf("全部", "进行中", "失败/取消"),
                selectedIndex = filter,
                onSelect = { filter = it }
            )
            Spacer(Modifier.weight(1f))
            GhostButton(
                text = if (running > 0) "暂停全部" else "继续全部",
                onClick = {
                    if (running > 0) vm.pauseAllDownloads() else vm.resumeAllDownloads()
                }
            )
        }
        Spacer(Modifier.height(12.dp))

        if (visible.isEmpty()) {
            EmptyState("暂无下载任务", "解析分享链接并勾选文件后，任务会出现在这里", Icons.Filled.DownloadDone)
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(visible, key = { it.task.id }) { info ->
                    // 任务增删与排序变化时平滑移动/淡入淡出
                    Box(Modifier.animateItem()) {
                        TaskCard(
                            info = info,
                            expanded = expandedId == info.task.id,
                            onToggle = {
                                expandedId = if (expandedId == info.task.id) null else info.task.id
                            },
                            onPause = { vm.pauseDownload(info.task.id) },
                            onResume = { vm.resumeDownload(info.task.id) },
                            onRetry = { vm.resumeDownload(info.task.id) },
                            onCancel = { vm.cancelDownload(info.task.id) },
                            onRemove = { vm.removeDownload(info.task.id) },
                            onOpen = { openLocalFileWithChooser(context, info.filePath) },
                            onShare = { shareFile(context, info.filePath) },
                            onCopyLink = {
                                clipboard.setText(AnnotatedString(info.task.url))
                                android.widget.Toast
                                    .makeText(context, "已复制直链", android.widget.Toast.LENGTH_SHORT)
                                    .show()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskCard(
    info: TaskInfo,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onCopyLink: () -> Unit
) {
    val colors = geziColors
    var showFileMenu by remember { mutableStateOf(false) }
    val p = info.progress
    val state = p.state
    val st = info.stats

    val (stateText, stateColor) = when (state) {
        DownloadState.Pending -> "等待中" to colors.textTertiary
        DownloadState.Running -> "下载中" to colors.primary
        DownloadState.Paused -> "已暂停" to colors.warning
        DownloadState.Completed -> "已完成" to colors.success
        DownloadState.Failed -> "失败" to colors.danger
        DownloadState.Canceled -> "已取消" to colors.textTertiary
    }

    val fraction = when {
        state == DownloadState.Completed -> 1f
        p.total > 0 -> (p.downloaded.toFloat() / p.total).coerceIn(0f, 1f)
        else -> 0f
    }

    GeZiCard(
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).animateContentSize(),
        padding = 14.dp
    ) {
        Row(Modifier.clickable { onToggle() }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    info.task.name, fontSize = 13.sp, color = colors.textPrimary,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stateText, fontSize = 11.5.sp, color = stateColor, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(6.dp))
                    TertiaryText(panShortLabel(info.task.panKind))
                    if (state == DownloadState.Running && p.speed > 0) {
                        Spacer(Modifier.width(8.dp))
                        MonoText(formatSpeed(p.speed), color = colors.textSecondary, size = 11)
                    }
                    if (state == DownloadState.Running && st.activeChunks > 0) {
                        Spacer(Modifier.width(8.dp))
                        MonoText("${st.activeChunks} 路", color = colors.textTertiary, size = 11)
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            when (state) {
                DownloadState.Running, DownloadState.Pending ->
                    IconActionButton(Icons.Filled.Pause, onPause, contentDescription = "暂停")
                DownloadState.Paused ->
                    IconActionButton(Icons.Filled.PlayArrow, onResume, contentDescription = "继续")
                DownloadState.Failed, DownloadState.Canceled ->
                    IconActionButton(Icons.Filled.Refresh, onRetry, contentDescription = "重试")
                DownloadState.Completed -> {
                    // 原来是一个三角形播放键，固定用猜测的 MIME 直接打开；
                    // 现在换成更多按钮，让用户自己选「打开方式」或「分享方式」。
                    Box {
                        IconActionButton(
                            Icons.Filled.MoreVert,
                            { showFileMenu = true },
                            contentDescription = "打开文件"
                        )
                        DropdownMenu(
                            expanded = showFileMenu,
                            onDismissRequest = { showFileMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("打开方式") },
                                onClick = {
                                    showFileMenu = false
                                    onOpen()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("分享方式") },
                                onClick = {
                                    showFileMenu = false
                                    onShare()
                                }
                            )
                        }
                    }
                }
            }
            IconActionButton(
                Icons.Filled.Delete,
                if (state == DownloadState.Running || state == DownloadState.Pending) onCancel else onRemove,
                contentDescription = "移除"
            )
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "收起详情" else "展开详情",
                tint = colors.textTertiary,
                modifier = Modifier.size(20.dp).clickable { onToggle() }
            )
        }

        Spacer(Modifier.height(10.dp))
        ThinProgress(
            fraction,
            color = when (state) {
                DownloadState.Completed -> colors.success
                DownloadState.Failed -> colors.danger
                DownloadState.Paused -> colors.warning
                else -> colors.primary
            }
        )
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            MonoText(
                "${formatSize(p.downloaded)} / ${formatSize(if (p.total > 0) p.total else info.task.size)}",
                size = 11
            )
            Spacer(Modifier.weight(1f))
            MonoText("${(fraction * 100).toInt()}%", size = 11)
        }

        if (state == DownloadState.Failed && p.error.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
                    .background(colors.dangerLight)
                    .clickable { onRetry() }
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(p.error, fontSize = 11.5.sp, color = colors.danger, maxLines = 2)
            }
        }

        if (expanded) {
            Spacer(Modifier.height(12.dp))
            TaskDetail(info)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("复制直链", onCopyLink)
            }
        }
    }
}

/** 详情面板：速度曲线 + 三项速度指标 + 连接/分片/重试等运行信息。 */
@Composable
private fun TaskDetail(info: TaskInfo) {
    val colors = geziColors
    val p = info.progress
    val st = info.stats
    val total = if (p.total > 0) p.total else info.task.size

    // ---- 速度曲线 ----
    val history = st.speedHistory
    if (history.size >= 2) {
        Text("速度趋势", fontSize = 11.sp, color = colors.textTertiary)
        Spacer(Modifier.height(4.dp))
        SpeedChart(
            history = history,
            color = if (p.state == DownloadState.Completed) colors.success else colors.primary,
            height = 58.dp
        )
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth()) {
            MonoText("近 ${history.size * 4} 秒", size = 10, color = colors.textTertiary)
            Spacer(Modifier.weight(1f))
            MonoText("峰值 ${formatSpeed(history.maxOrNull() ?: 0)}", size = 10, color = colors.textTertiary)
        }
        Spacer(Modifier.height(10.dp))
    }

    // ---- 三个关键速度 ----
    Row(Modifier.fillMaxWidth()) {
        MetricTile("当前", formatSpeed(p.speed), colors.primary, Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        MetricTile("平均", formatSpeed(st.avgSpeed), colors.textPrimary, Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        MetricTile("峰值", formatSpeed(st.peakSpeed), colors.textSecondary, Modifier.weight(1f))
    }
    Spacer(Modifier.height(10.dp))

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
            .background(colors.surfaceSunken)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        DetailRow("连接", if (st.concurrencyCap > 0) "${st.activeChunks} / ${st.concurrencyCap} 路" else "${st.activeChunks} 路")
        if (st.chunkTotal > 0) {
            DetailRow(
                "分片",
                "${st.chunkDone} / ${st.chunkTotal}" +
                    if (st.chunkTotal > 0) "（每片约 ${formatSize(total / st.chunkTotal)}）" else ""
            )
        }
        if (p.state == DownloadState.Running && p.speed > 0 && total > p.downloaded) {
            DetailRow("剩余时间", formatEta((total - p.downloaded) / p.speed))
        }
        if (st.elapsedMs > 0) DetailRow("已用时间", formatEta(st.elapsedMs / 1000))
        if (st.host.isNotEmpty()) DetailRow("节点", st.host)
        DetailRow("直链池", if (st.linkPoolSize > 0) "${st.linkPoolSize + 1} 条" else "1 条")
        if (st.healCount > 0) DetailRow("换链", "${st.healCount} 次", colors.warning)
        if (st.retryCount > 0) DetailRow("重试", "${st.retryCount} 次", colors.warning)
        if (st.verifyState.isNotEmpty()) {
            DetailRow(
                "校验",
                st.verifyState,
                if (st.verifyState.startsWith("失败")) colors.danger else colors.success
            )
        }
        DetailRow("来源", if (info.task.fromShare) "分享链接" else "我的网盘")
        if (info.filePath.isNotEmpty()) DetailRow("保存到", info.filePath)
    }
}

@Composable
private fun DetailRow(label: String, value: String, valueColor: Color? = null) {
    val colors = geziColors
    Row(Modifier.fillMaxWidth().padding(vertical = 2.5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 11.sp, color = colors.textTertiary)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            fontSize = 11.sp,
            color = valueColor ?: colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MetricTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    val colors = geziColors
    Column(
        modifier
            .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
            .background(colors.surfaceSunken)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(label, fontSize = 10.sp, color = colors.textTertiary)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 12.5.sp, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** 极简面积折线图：不引第三方库，几十个采样点用 Canvas 就够。 */
@Composable
private fun SpeedChart(history: List<Long>, color: Color, height: Dp) {
    val maxV = remember(history) { (history.maxOrNull() ?: 1L).coerceAtLeast(1L) }
    Canvas(Modifier.fillMaxWidth().height(height)) {
        if (history.size < 2) return@Canvas
        val w = size.width
        val h = size.height
        val stepX = w / (history.size - 1).toFloat()
        val line = Path()
        val area = Path()
        history.forEachIndexed { i, v ->
            val x = i * stepX
            val ratio = (v.toFloat() / maxV).coerceIn(0f, 1f)
            val y = h - ratio * h * 0.9f - h * 0.05f
            if (i == 0) {
                line.moveTo(x, y)
                area.moveTo(x, h)
                area.lineTo(x, y)
            } else {
                line.lineTo(x, y)
                area.lineTo(x, y)
            }
        }
        area.lineTo(w, h)
        area.close()
        drawPath(
            area,
            Brush.verticalGradient(listOf(color.copy(alpha = 0.30f), color.copy(alpha = 0.02f)))
        )
        drawPath(
            line,
            color,
            style = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // 基线
        drawLine(
            color = color.copy(alpha = 0.15f),
            start = Offset(0f, h),
            end = Offset(w, h),
            strokeWidth = 1f
        )
    }
}

/** 秒数 → "1:23" / "1:02:03"。 */
private fun formatEta(seconds: Long): String {
    if (seconds <= 0) return "—"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
