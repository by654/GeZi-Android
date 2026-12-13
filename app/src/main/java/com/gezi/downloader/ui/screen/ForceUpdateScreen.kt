package com.gezi.downloader.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.BuildConfig
import com.gezi.downloader.download.DownloadState
import com.gezi.downloader.openLocalFile
import com.gezi.downloader.openUrl
import com.gezi.downloader.ui.ForceUpdateInfo
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.GeZiCard
import com.gezi.downloader.ui.component.GhostButton
import com.gezi.downloader.ui.component.SecondaryButton
import com.gezi.downloader.ui.component.SolidButton
import com.gezi.downloader.ui.component.TertiaryText
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors
import com.gezi.downloader.util.Format

/**
 * 强制更新拦截页。
 *
 * 这里不渲染任何导航、账号、任务或设置入口，返回键也被吃掉；
 * 唯一开放的是「下载更新包 / 安装 / 打开 Release / 重新检查」。
 * 原有下载任务不会被暂停，后台下载服务照常运行。
 */
@Composable
fun ForceUpdateScreen(vm: GeZiViewModel, info: ForceUpdateInfo) {
    val context = LocalContext.current
    val colors = geziColors
    val checking by vm.forceUpdateChecking.collectAsState()
    val status by vm.forceUpdateStatus.collectAsState()
    val downloadId by vm.forceDownloadId.collectAsState()
    val tasks by vm.downloads.collectAsState()
    val task = tasks.firstOrNull { it.task.id == downloadId }

    // 拦截返回键：强制更新期间不能通过系统返回绕进软件内容
    BackHandler(enabled = true) {}

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(colors.appBg)
            .systemBarsPadding()
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = if (maxWidth < 560.dp) GeZiDimen.pagePaddingCompact else GeZiDimen.pagePadding,
                    vertical = 28.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.textPrimary),
                contentAlignment = Alignment.Center
            ) {
                Text("鸽", color = colors.surface, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(20.dp))
            Text(
                "需要更新", fontSize = 24.sp, fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            TertiaryText("当前 v${BuildConfig.VERSION_NAME}  →  最低要求 v${info.minVersion}")
            if (info.latestVersion.isNotEmpty() && info.latestVersion != info.minVersion) {
                TertiaryText("最新发布：v${info.latestVersion}")
            }

            Spacer(Modifier.height(22.dp))
            GeZiCard(Modifier.fillMaxWidth(), padding = 18.dp) {
                Text(
                    if (status.isNotEmpty()) status else "升级完成后即可继续使用。更新包下载通道保持开放。",
                    fontSize = 13.sp, color = colors.textSecondary
                )

                if (task != null) {
                    Spacer(Modifier.height(14.dp))
                    val p = if (task.progress.total > 0) {
                        Format.percent(task.progress.downloaded, task.progress.total)
                    } else 0f
                    Text(
                        "${task.task.name}  ${(p * 100).toInt()}%  " +
                            "${Format.bytes(task.progress.downloaded)} / ${Format.bytes(task.progress.total)}",
                        fontSize = 12.sp, color = colors.textPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        Modifier.fillMaxWidth().height(3.dp),
                        color = colors.primary, trackColor = colors.surfaceSunken
                    )
                    Spacer(Modifier.height(6.dp))
                    TertiaryText(
                        when (task.progress.state) {
                            DownloadState.Completed -> "已下载完成，可以安装"
                            DownloadState.Failed -> "下载失败：${task.progress.error.ifEmpty { "未知错误" }}"
                            DownloadState.Canceled -> "下载已取消，可重新下载"
                            else -> "速度 ${Format.speed(task.progress.speed)}"
                        }
                    )
                }
            }

            Spacer(Modifier.height(22.dp))
            val activeDownload = task != null && task.progress.state in setOf(
                DownloadState.Pending, DownloadState.Running, DownloadState.Paused
            )
            val completed = task != null && task.progress.state == DownloadState.Completed
            val installable = completed && task?.filePath?.isNotEmpty() == true
            SolidButton(
                text = when {
                    installable -> "安装更新"
                    activeDownload -> "更新包下载中…"
                    task == null -> "下载更新包"
                    else -> "重新下载更新包"
                },
                onClick = {
                    val path = task?.filePath.orEmpty()
                    if (installable && path.isNotEmpty()) openLocalFile(context, path)
                    else vm.downloadForceUpdate()
                },
                enabled = !activeDownload && (!completed || installable)
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton("打开 Release 页", { openUrl(context, info.htmlUrl) })
            Spacer(Modifier.height(10.dp))
            GhostButton(
                text = if (checking) "检查中…" else "重新检查",
                onClick = { vm.recheckForceUpdate() },
                enabled = !checking
            )

            Spacer(Modifier.height(22.dp))
            TertiaryText("更新期间仅开放更新包下载与更新检查，其他功能已锁定")
        }
    }
}
