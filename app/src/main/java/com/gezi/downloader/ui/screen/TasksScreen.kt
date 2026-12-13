package com.gezi.downloader.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.download.DownloadState
import com.gezi.downloader.download.TaskInfo
import com.gezi.downloader.openLocalFile
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors

@Composable
fun TasksScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val tasks by vm.downloads.collectAsState()
    var filter by remember { mutableStateOf(0) }
    val context = LocalContext.current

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

    Column(Modifier.fillMaxSize().padding(GeZiDimen.pagePadding)) {
        PageTitle("任务")
        TertiaryText("共 ${tasks.size} 个任务，其中 $running 个进行中", Modifier.padding(top = 3.dp))
        Spacer(Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Segmented(
                options = listOf("全部", "进行中", "失败/取消"),
                selectedIndex = filter,
                onSelect = { filter = it }
            )
            Spacer(Modifier.weight(1f))
            if (totalSpeed > 0) {
                MonoText(formatSpeed(totalSpeed), color = colors.success, size = 13)
            }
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
                            onPause = { vm.pauseDownload(info.task.id) },
                            onResume = { vm.resumeDownload(info.task.id) },
                            onRetry = { vm.resumeDownload(info.task.id) },
                            onCancel = { vm.cancelDownload(info.task.id) },
                            onRemove = { vm.removeDownload(info.task.id) },
                            onOpen = { openLocalFile(context, info.filePath) }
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
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onOpen: () -> Unit
) {
    val colors = geziColors
    val p = info.progress
    val state = p.state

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
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        padding = 14.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
                DownloadState.Completed ->
                    IconActionButton(Icons.Filled.PlayArrow, onOpen, contentDescription = "播放")
            }
            IconActionButton(
                Icons.Filled.Delete,
                if (state == DownloadState.Running || state == DownloadState.Pending) onCancel else onRemove,
                contentDescription = "移除"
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
    }
}
