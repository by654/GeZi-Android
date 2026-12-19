package com.gezi.downloader.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.download.ChunkStatus
import com.gezi.downloader.download.ChunkUi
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
    val sortMode by vm.taskSortMode.collectAsState()
    var filter by remember { mutableStateOf(0) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showBatchMenu by remember { mutableStateOf(false) }
    var compact by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val visible = remember(tasks, filter, sortMode) {
        val filtered = when (filter) {
            1 -> tasks.filter {
                it.progress.state == DownloadState.Running || it.progress.state == DownloadState.Pending
            }
            2 -> tasks.filter {
                it.progress.state == DownloadState.Failed || it.progress.state == DownloadState.Canceled
            }
            else -> tasks
        }
        when (sortMode) {
            1 -> filtered
            2 -> filtered.sortedBy { it.task.name.lowercase() }
            3 -> filtered.sortedByDescending { it.task.name.lowercase() }
            4 -> filtered.reversed().sortedBy { taskStateRank(it.progress.state) }
            else -> filtered.reversed()
        }
    }

    val totalSpeed = tasks.sumOf { if (it.progress.state == DownloadState.Running) it.progress.speed else 0L }
    val running = tasks.count {
        it.progress.state == DownloadState.Running || it.progress.state == DownloadState.Pending
    }
    val totalConns = tasks.sumOf {
        if (it.progress.state == DownloadState.Running) it.stats.activeChunks else 0
    }

    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val pagePad = if (landscape) 12.dp else GeZiDimen.pagePadding
    Column(Modifier.fillMaxSize().padding(pagePad)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                PageTitle("任务")
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    TertiaryText("共 ${tasks.size} 个任务，其中 $running 个进行中")
                    if (totalConns > 0) {
                        Spacer(Modifier.width(8.dp))
                        MonoText("· $totalConns 条连接", color = colors.textTertiary, size = 11)
                    }
                    if (totalSpeed > 0) {
                        Spacer(Modifier.width(8.dp))
                        MonoText("· ${formatTaskSpeed(totalSpeed)}", color = colors.success, size = 11)
                    }
                }
            }
            Box {
                IconActionButton(
                    Icons.Filled.Sort,
                    { showSortMenu = true },
                    contentDescription = "排序方式"
                )
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false }
                ) {
                    MenuSectionLabel("任务排序")
                    TASK_SORT_OPTIONS.forEach { (mode, label) ->
                        DropdownMenuItem(
                            text = { Text(if (sortMode == mode) "✓ $label" else label) },
                            onClick = {
                                showSortMenu = false
                                vm.setTaskSortMode(mode)
                            }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        if (selecting) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "已选 ${selectedIds.size} / ${visible.size}",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                GhostButton("全选", { selectedIds = visible.map { it.task.id }.toSet() })
                Spacer(Modifier.width(2.dp))
                GhostButton("清空", { selectedIds = emptySet() })
                Spacer(Modifier.width(2.dp))
                GhostButton("完成", {
                    selecting = false
                    selectedIds = emptySet()
                })
            }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GhostButton("暂停", { vm.batchPauseTasks(selectedIds) })
                Spacer(Modifier.width(2.dp))
                GhostButton("继续", { vm.batchResumeTasks(selectedIds) })
                Spacer(Modifier.width(2.dp))
                GhostButton("重试", { vm.batchRetryTasks(selectedIds) })
                Spacer(Modifier.width(2.dp))
                GhostButton("移除", {
                    vm.batchRemoveTasks(selectedIds)
                    selectedIds = emptySet()
                })
            }
        } else {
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
                Spacer(Modifier.width(2.dp))
                Box {
                    IconActionButton(
                        Icons.Filled.MoreVert,
                        { showBatchMenu = true },
                        contentDescription = "批量操作"
                    )
                    DropdownMenu(
                        expanded = showBatchMenu,
                        onDismissRequest = { showBatchMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("多选批量操作") },
                            onClick = {
                                showBatchMenu = false
                                filter = 0
                                expandedId = null
                                selecting = true
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("重试全部失败") },
                            onClick = { showBatchMenu = false; vm.retryAllFailed() }
                        )
                        DropdownMenuItem(
                            text = { Text("清除已完成") },
                            onClick = { showBatchMenu = false; vm.clearFinishedDownloads() }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (compact) "切换详细视图" else "切换紧凑视图") },
                            onClick = { showBatchMenu = false; compact = !compact }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        if (visible.isEmpty()) {
            EmptyState("暂无下载任务", "解析分享链接并勾选文件后，任务会出现在这里", Icons.Filled.DownloadDone)
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(visible, key = { it.task.id }) { info ->
                    Box(Modifier.animateItem()) {
                        TaskCard(
                            info = info,
                            expanded = expandedId == info.task.id,
                            compact = compact,
                            selecting = selecting,
                            selected = info.task.id in selectedIds,
                            onSelectToggle = {
                                val id = info.task.id
                                selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                            },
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
                            },
                            onPriority = { vm.setTaskPriority(info.task.id, it) },
                            onSpeedLimit = { vm.setTaskSpeedLimit(info.task.id, it) },
                            onToggleSegmentView = {
                                vm.setTaskSegmentView(info.task.id, !info.task.segmentView)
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
    compact: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onSelectToggle: () -> Unit,
    onToggle: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onCopyLink: () -> Unit,
    onPriority: (Int) -> Unit,
    onSpeedLimit: (Int) -> Unit,
    onToggleSegmentView: () -> Unit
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
        modifier = Modifier.fillMaxWidth().padding(bottom = if (compact) 6.dp else 10.dp).animateContentSize(),
        padding = if (compact) 10.dp else 14.dp
    ) {
        Row(
            Modifier.clickable { if (selecting) onSelectToggle() else onToggle() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selecting) {
                GeZiCheckBox(checked = selected, onCheckedChange = { onSelectToggle() }, label = "")
                Spacer(Modifier.width(6.dp))
            }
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
                    if (!compact && state == DownloadState.Running && p.speed > 0) {
                        Spacer(Modifier.width(8.dp))
                        MonoText(formatTaskSpeed(p.speed), color = colors.textSecondary, size = 11)
                    }
                    if (!compact && state == DownloadState.Running && st.activeChunks > 0) {
                        Spacer(Modifier.width(8.dp))
                        MonoText("${st.activeChunks} 路", color = colors.textTertiary, size = 11)
                    }
                }
            }
            if (!selecting) {
            Spacer(Modifier.width(10.dp))
            when (state) {
                DownloadState.Running, DownloadState.Pending ->
                    IconActionButton(Icons.Filled.Pause, onPause, contentDescription = "暂停")
                DownloadState.Paused ->
                    IconActionButton(Icons.Filled.PlayArrow, onResume, contentDescription = "继续")
                DownloadState.Failed, DownloadState.Canceled ->
                    IconActionButton(Icons.Filled.Refresh, onRetry, contentDescription = "重试")
                DownloadState.Completed ->
                    IconActionButton(Icons.Filled.PlayArrow, onOpen, contentDescription = "打开文件")
            }

            Box {
                IconActionButton(
                    Icons.Filled.MoreVert,
                    { showFileMenu = true },
                    contentDescription = "任务设置"
                )
                DropdownMenu(
                    expanded = showFileMenu,
                    onDismissRequest = { showFileMenu = false }
                ) {
                    if (state == DownloadState.Completed) {
                        DropdownMenuItem(
                            text = { Text("打开方式") },
                            onClick = { showFileMenu = false; onOpen() }
                        )
                        DropdownMenuItem(
                            text = { Text("分享方式") },
                            onClick = { showFileMenu = false; onShare() }
                        )
                        DropdownMenuItem(
                            text = { Text("复制直链") },
                            onClick = { showFileMenu = false; onCopyLink() }
                        )
                        HorizontalDivider()
                    }
                    MenuSectionLabel("调度优先级")
                    listOf(2 to "最高", 1 to "较高", 0 to "普通", -1 to "较低").forEach { (p, label) ->
                        DropdownMenuItem(
                            text = { Text(if (info.task.priority == p) "✓ $label" else label) },
                            onClick = { showFileMenu = false; onPriority(p) }
                        )
                    }
                    HorizontalDivider()
                    MenuSectionLabel("单任务限速")
                    listOf(0 to "不限速", 512 to "512 KB/s", 1024 to "1 MB/s", 2048 to "2 MB/s", 5120 to "5 MB/s")
                        .forEach { (kb, label) ->
                            DropdownMenuItem(
                                text = { Text(if (info.task.maxSpeedKB == kb) "✓ $label" else label) },
                                onClick = { showFileMenu = false; onSpeedLimit(kb) }
                            )
                        }
                    if (state == DownloadState.Running || state == DownloadState.Paused ||
                        state == DownloadState.Pending
                    ) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("取消任务") },
                            onClick = { showFileMenu = false; onCancel() }
                        )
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
                "${formatTaskSize(p.downloaded)} / ${formatTaskSize(if (p.total > 0) p.total else info.task.size)}",
                size = 11
            )
            Spacer(Modifier.weight(1f))
            MonoText("${(fraction * 100).toInt()}%", size = 11)
        }

        if (!info.task.resumable) {
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
                    .background(colors.warningLight)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    "此链接不支持断点续传：采用单连接从头下载，暂停后继续、失败重试或重启应用都会从 0 重新下载。",
                    fontSize = 10.5.sp,
                    color = colors.warning,
                    maxLines = 2
                )
            }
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

        if (state == DownloadState.Running && p.error.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
                    .background(colors.warningLight)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(p.error, fontSize = 11.sp, color = colors.warning, maxLines = 2)
            }
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (info.task.segmentView) "分片详情" else "任务详情",
                    fontSize = 11.sp,
                    color = colors.textTertiary,
                    modifier = Modifier.weight(1f)
                )
                GhostButton(
                    if (info.task.segmentView) "返回普通详情" else "分片视图",
                    onToggleSegmentView
                )
            }
            Spacer(Modifier.height(4.dp))
            AnimatedContent(
                targetState = info.task.segmentView,
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 24 })
                        .togetherWith(fadeOut(tween(130)))
                },
                label = "segmentView"
            ) { seg ->
                if (seg) SegmentDetail(info) else TaskDetail(info)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (state) {
                    DownloadState.Completed -> {
                        if (info.filePath.isNotEmpty()) {
                            GhostButton("打开文件", onOpen)
                            GhostButton("分享文件", onShare)
                        }
                    }
                    DownloadState.Running, DownloadState.Pending -> {
                        GhostButton("暂停", onPause)
                        GhostButton("取消任务", onCancel, tint = colors.danger)
                    }
                    DownloadState.Paused -> {
                        GhostButton("继续", onResume)
                        GhostButton("移除", onRemove, tint = colors.danger)
                    }
                    DownloadState.Failed, DownloadState.Canceled -> {
                        GhostButton("重试", onRetry)
                        GhostButton("移除", onRemove, tint = colors.danger)
                    }
                }
                GhostButton("复制直链", onCopyLink)
            }
        }
    }
}

@Composable
private fun TaskDetail(info: TaskInfo) {
    val colors = geziColors
    val p = info.progress
    val st = info.stats
    val total = if (p.total > 0) p.total else info.task.size

    val history = st.speedHistory
    Text("速度趋势", fontSize = 11.sp, color = colors.textTertiary)
    Spacer(Modifier.height(4.dp))
    if (history.size >= 2) {
        SpeedChart(
            history = history,
            color = if (p.state == DownloadState.Completed) colors.success else colors.primary,
            height = 58.dp
        )
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth()) {
            MonoText("近 ${history.size * 4} 秒", size = 10, color = colors.textTertiary)
            Spacer(Modifier.weight(1f))
            MonoText("峰值 ${formatTaskSpeed(history.maxOrNull() ?: 0)}", size = 10, color = colors.textTertiary)
        }
    } else {
        Box(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
                .background(colors.surfaceSunken),
            contentAlignment = Alignment.Center
        ) {
            TertiaryText("暂无速度采样（单连接下载或已完成任务会缺少曲线）")
        }
    }
    Spacer(Modifier.height(10.dp))

    Row(Modifier.fillMaxWidth()) {
        MetricTile("当前", formatTaskSpeed(p.speed), colors.primary, Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        MetricTile("平均", formatTaskSpeed(st.avgSpeed), colors.textPrimary, Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        MetricTile("峰值", formatTaskSpeed(st.peakSpeed), colors.textSecondary, Modifier.weight(1f))
    }
    Spacer(Modifier.height(10.dp))

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
            .background(colors.surfaceSunken)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        DetailRow("大小", if (total > 0) formatTaskSize(total) else "—")
        DetailRow("已下载", formatTaskSize(p.downloaded))
        DetailRow(
            "连接",
            if (st.concurrencyCap > 0) "${st.activeChunks} / ${st.concurrencyCap} 路" else "${st.activeChunks} 路"
        )
        DetailRow(
            "分片",
            if (st.chunkTotal > 0) {
                "${st.chunkDone} / ${st.chunkTotal}（每片约 ${formatTaskSize(total / st.chunkTotal)}）"
            } else "—"
        )
        DetailRow(
            "剩余时间",
            when {
                p.state == DownloadState.Completed -> "已完成"
                p.state == DownloadState.Running && p.speed > 0 && total > p.downloaded ->
                    formatEta((total - p.downloaded) / p.speed)
                p.state == DownloadState.Paused -> "已暂停（继续后计算）"
                else -> "—"
            }
        )
        DetailRow("已用时间", if (st.elapsedMs > 0) formatEta(st.elapsedMs / 1000) else "未记录")
        DetailRow("节点", st.host.ifBlank { "未记录" })
        DetailRow("直链池", if (st.linkPoolSize > 0) "${st.linkPoolSize + 1} 条" else "1 条")
        DetailRow("换链", "${st.healCount} 次", if (st.healCount > 0) colors.warning else colors.textSecondary)
        DetailRow("重试", "${st.retryCount} 次", if (st.retryCount > 0) colors.warning else colors.textSecondary)
        DetailRow(
            "校验",
            st.verifyState.ifBlank { "未校验" },
            when {
                st.verifyState.startsWith("失败") -> colors.danger
                st.verifyState.isNotEmpty() -> colors.success
                else -> colors.textSecondary
            }
        )
        DetailRow(
            "续传",
            if (info.task.resumable) "支持 · 断点续传" else "不支持 · 单连接从头下载",
            if (info.task.resumable) colors.textSecondary else colors.warning
        )
        val sourceLabel = when (info.task.panKind) {
            PanKind.Direct -> "直链"
            PanKind.Ftp -> "FTP"
            PanKind.Sftp -> "SFTP"
            PanKind.GitHub -> "GitHub"
            else -> if (info.task.fromShare) "分享链接" else "我的网盘"
        }
        DetailRow("来源", sourceLabel)
        DetailRow(
            "优先级",
            when (info.task.priority) {
                2 -> "最高"
                1 -> "较高"
                -1 -> "较低"
                else -> "普通"
            }
        )
        DetailRow(
            "单任务限速",
            if (info.task.maxSpeedKB <= 0) "不限速"
            else if (info.task.maxSpeedKB >= 1024) "%.1f MB/s".format(info.task.maxSpeedKB / 1024f)
            else "${info.task.maxSpeedKB} KB/s"
        )
        DetailRow("链接", info.task.url)
        DetailRow("保存到", info.filePath.ifBlank { "—" })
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
        drawLine(
            color = color.copy(alpha = 0.15f),
            start = Offset(0f, h),
            end = Offset(w, h),
            strokeWidth = 1f
        )
    }
}

private fun formatEta(seconds: Long): String {
    if (seconds <= 0) return "—"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun MenuSectionLabel(text: String) {
    Text(
        text,
        fontSize = 11.sp,
        color = geziColors.textTertiary,
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun SegmentDetail(info: TaskInfo) {
    val colors = geziColors
    val chunks = info.stats.chunks
    val p = info.progress
    var onlyActive by remember { mutableStateOf(false) }
    if (chunks.isEmpty()) {
        TertiaryText("当前任务没有分片数据（单连接下载、等待中或尚未开始分片）。")
        return
    }
    val doneCount = chunks.count { it.status == ChunkStatus.Completed }
    val activeCount = chunks.count { it.status == ChunkStatus.Downloading }
    val errorCount = chunks.count { it.status == ChunkStatus.Error }
    val waitingCount = chunks.size - doneCount - activeCount - errorCount
    val shown = remember(chunks, onlyActive) {
        if (onlyActive) chunks.filter { it.status != ChunkStatus.Completed } else chunks
    }
    val digits = remember(chunks.size) { chunks.size.toString().length.coerceAtLeast(2) }

    Text(
        "共 ${chunks.size} 片 · 完成 $doneCount · 下载中 $activeCount · 重试 $errorCount · 等待 $waitingCount",
        fontSize = 11.sp,
        color = colors.textSecondary
    )
    Spacer(Modifier.height(7.dp))
    SegmentBar(chunks)
    Spacer(Modifier.height(7.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LegendItem(colors.success, "完成")
        Spacer(Modifier.width(10.dp))
        LegendItem(colors.primary, "下载中")
        Spacer(Modifier.width(10.dp))
        LegendItem(colors.danger, "失败重试")
        Spacer(Modifier.width(10.dp))
        LegendItem(colors.primary.copy(alpha = 0.28f), "等待")
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "分片状态  显示 ${shown.size} / ${chunks.size}",
            fontSize = 10.5.sp,
            color = colors.textTertiary,
            modifier = Modifier.weight(1f)
        )
        GhostButton(if (onlyActive) "查看全部" else "仅看活动", { onlyActive = !onlyActive })
    }
    Spacer(Modifier.height(2.dp))
    LazyColumn(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp, max = 240.dp)
            .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
            .background(colors.surfaceSunken)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        items(shown, key = { it.index }) { c ->
            SegmentRow(c, digits)
        }
    }
}

@Composable
private fun SegmentBar(chunks: List<ChunkUi>) {
    val colors = geziColors
    val totalBytes = remember(chunks) {
        chunks.sumOf { (it.end - it.start + 1).coerceAtLeast(1L) }.coerceAtLeast(1L)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(18.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(colors.surfaceSunken)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            chunks.forEach { c ->
                val len = (c.end - c.start + 1).coerceAtLeast(1L)
                val x0 = (c.start.toDouble() / totalBytes * w).toFloat().coerceIn(0f, w)
                val x1 = ((c.end + 1).toDouble() / totalBytes * w).toFloat().coerceIn(x0, w)
                val cw = (x1 - x0).coerceAtLeast(0.5f)
                val doneFrac = when (c.status) {
                    ChunkStatus.Completed, ChunkStatus.Error -> 1f
                    else -> ((c.position - c.start).toFloat() / len).coerceIn(0f, 1f)
                }
                val fillColor = when (c.status) {
                    ChunkStatus.Completed -> colors.success
                    ChunkStatus.Error -> colors.danger
                    ChunkStatus.Downloading -> colors.primary
                    ChunkStatus.Waiting -> colors.primary.copy(alpha = 0.28f)
                }
                if (doneFrac > 0f) {
                    drawRect(
                        color = fillColor,
                        topLeft = Offset(x0, 0f),
                        size = Size(cw * doneFrac, h)
                    )
                }
                if (c.status == ChunkStatus.Downloading && doneFrac < 1f) {
                    drawRect(
                        color = colors.primary.copy(alpha = 0.16f),
                        topLeft = Offset(x0 + cw * doneFrac, 0f),
                        size = Size(cw * (1f - doneFrac), h)
                    )
                }
                if (c.status == ChunkStatus.Waiting && doneFrac < 1f) {
                    drawRect(
                        color = colors.primary.copy(alpha = 0.12f),
                        topLeft = Offset(x0 + cw * doneFrac, 0f),
                        size = Size(cw * (1f - doneFrac), h)
                    )
                }
                if (cw >= 3f) {
                    drawLine(
                        color = colors.surface.copy(alpha = 0.65f),
                        start = Offset(x1, 0f),
                        end = Offset(x1, h),
                        strokeWidth = 1f
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 10.sp, color = geziColors.textTertiary)
    }
}

@Composable
private fun SegmentRow(c: ChunkUi, digits: Int) {
    val colors = geziColors
    val len = (c.end - c.start + 1).coerceAtLeast(1L)
    val done = (c.position - c.start).coerceIn(0L, len)
    val statusLabel = when (c.status) {
        ChunkStatus.Completed -> "完成"
        ChunkStatus.Downloading -> "下载中"
        ChunkStatus.Error -> "失败重试"
        ChunkStatus.Waiting -> "等待"
    }
    val statusColor = when (c.status) {
        ChunkStatus.Completed -> colors.success
        ChunkStatus.Downloading -> colors.primary
        ChunkStatus.Error -> colors.danger
        ChunkStatus.Waiting -> colors.textTertiary
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            (c.index + 1).toString().padStart(digits, '0'),
            fontFamily = FontFamily.Monospace,
            fontSize = 10.5.sp,
            color = colors.textTertiary,
            modifier = Modifier.width((digits * 8 + 10).dp)
        )
        Column(Modifier.weight(1f).padding(end = 6.dp)) {
            Text(
                statusLabel,
                fontSize = 11.sp,
                color = statusColor,
                fontWeight = if (c.status == ChunkStatus.Completed || c.status == ChunkStatus.Waiting) {
                    FontWeight.Normal
                } else {
                    FontWeight.SemiBold
                },
                maxLines = 1
            )
            if (c.status == ChunkStatus.Error && c.error.isNotEmpty()) {
                Text(
                    c.error,
                    fontSize = 9.5.sp,
                    color = colors.danger.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            "${chunkBytesText(done)} / ${chunkBytesText(len)}",
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            color = colors.textSecondary,
            maxLines = 1
        )
    }
}

private fun chunkBytesText(v: Long): String = if (v <= 0L) "0 B" else formatTaskSize(v)

private val TASK_SORT_OPTIONS = listOf(
    0 to "最新在前",
    1 to "最旧在前",
    2 to "名称 A → Z",
    3 to "名称 Z → A",
    4 to "状态优先（进行中在前）"
)

private fun taskStateRank(state: DownloadState): Int = when (state) {
    DownloadState.Running -> 0
    DownloadState.Pending -> 1
    DownloadState.Paused -> 2
    DownloadState.Failed -> 3
    DownloadState.Canceled -> 4
    DownloadState.Completed -> 5
}
