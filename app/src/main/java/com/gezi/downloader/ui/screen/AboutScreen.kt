package com.gezi.downloader.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gezi.downloader.BuildConfig
import androidx.compose.ui.unit.sp
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors

@Composable
fun AboutScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val accounts by vm.accounts.collectAsState()
    val taskTotal by vm.taskTotalCount.collectAsState()
    val status by vm.updateStatus.collectAsState()
    val checking by vm.checkingUpdate.collectAsState()
    val updateInfo by vm.updateInfo.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        if (vm.settingsStore.updateNotice && status.isEmpty() && updateInfo == null) {
            vm.checkUpdate()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        val pad = if (maxWidth < 560.dp) GeZiDimen.pagePaddingCompact else GeZiDimen.pagePadding

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = pad, vertical = pad)
        ) {
            GeZiCard(Modifier.fillMaxWidth(), padding = 20.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GeZiLogo(size = 56.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "鸽子下载", fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary, maxLines = 1
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
                                    .background(colors.surfaceSunken)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    "v${BuildConfig.VERSION_NAME}", fontSize = 11.sp, color = colors.textSecondary,
                                    maxLines = 1, softWrap = false
                                )
                            }
                        }
                        TertiaryText(
                            "四网盘 · GitHub · WebDAV / FTP / SFTP 多线程下载",
                            Modifier.padding(top = 4.dp),
                            maxLines = 2
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    SecondaryButton(
                        if (checking) "检查中…" else "检查更新",
                        { vm.checkUpdate() },
                        icon = Icons.Filled.Refresh
                    )
                }
                if (status.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    TertiaryText(status)
                }
            }

            Spacer(Modifier.height(12.dp))

            GeZiCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            "新手引导", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                        TertiaryText(
                            "6 步边看边设：外观、备份导入、下载分类、登录、提醒与汇总，随时可重新查看。",
                            Modifier.padding(top = 3.dp)
                        )
                    }
                    SecondaryButton("重新查看引导", { vm.replayOnboarding() }, icon = Icons.Filled.PlayCircle)
                }
            }

            Spacer(Modifier.height(12.dp))

            GeZiCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                Row(Modifier.fillMaxWidth()) {
                    StatItem("版本", BuildConfig.VERSION_NAME, Modifier.weight(1f))
                    StatItem("支持网盘", "4 家", Modifier.weight(1f))
                    StatItem("已登录", "${accounts.size} 个", Modifier.weight(1f))
                    StatItem("任务", "$taskTotal 个", Modifier.weight(1f))
                }
            }

            Spacer(Modifier.height(12.dp))

            val features: @Composable ColumnScope.() -> Unit = {
                GeZiCard(Modifier.fillMaxWidth(), padding = 18.dp) {
                    SettingsCardHeader("功能特性", Icons.Filled.AutoAwesome)
                    FeatureLine("夸克 / UC / 阿里云盘 / 迅雷云盘 统一取链")
                    FeatureLine("GitHub Release / raw / 源码包多镜像加速下载")
                    FeatureLine("免转存直链下载，支持文件夹递归解析")
                    FeatureLine("多连接分块并发，断点续传，暂停与恢复")
                    FeatureLine("任务分片视图：逐片状态、失败重试与详情统计")
                    FeatureLine("迅雷失败自动换链重试，直链线程数独立设置")
                    FeatureLine("直链 / WebDAV / FTP / SFTP 远程协议下载")
                    FeatureLine("批量下载：剪贴板读取 / 多链接勾选 / 展开网盘文件夹与 GitHub Release 附件")
                    FeatureLine("本次批量参数独立设置并持久保存，目录与分类缺失自动创建")
                    FeatureLine("浏览器增强：书签 / 历史 / 页面查找 / 无图 / 夜间 / 上传与内置开发者工具")
                    FeatureLine("剪贴板链接检测悬浮窗（申请系统悬浮窗权限），可选生效类型")
                    FeatureLine("通知栏进度卡片：暂停全部 / 继续全部 / 打开")
                    FeatureLine("Cookie 包导出导入，内嵌浏览器登录")
                    FeatureLine("设置 / 账号 / 历史 / 收藏完整备份（防篡改编码）")
                    FeatureLine("任务大小进制可选 1024 / 1000 / iB")
                    FeatureLine("横屏适配、任务排序、批量操作与细节动画")
                }
                Spacer(Modifier.height(12.dp))
                GeZiCard(Modifier.fillMaxWidth(), padding = 18.dp) {
                    SettingsCardHeader("应用简介", Icons.Filled.Description)
                    SecondaryText(
                        "鸽子下载是一个专注「拿到直链并稳定下完」的工具。它覆盖四家网盘的分享链接解析与直链获取、" +
                            "GitHub 加速和直链 / WebDAV / FTP / SFTP 下载，并把多线程分片、断点续传、通知栏进度与任务详情做扎实。"
                    )
                    Spacer(Modifier.height(10.dp))
                    SecondaryText(
                        "所有账号凭证仅保存在本机应用私有目录，不会上传到任何服务器；取链请求直接发往对应网盘官方接口。" +
                            "与 Windows 版鸽子下载共用同一套品牌图标；完整数据备份仅在本机生成，可自行保存或迁移。"
                    )
                }
            }

            val license: @Composable ColumnScope.() -> Unit = {
                GeZiCard(Modifier.fillMaxWidth(), padding = 18.dp) {
                    SettingsCardHeader("开源许可", Icons.Filled.Code)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(colors.success)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "AGPL-3.0", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    SecondaryText(
                        "本项目基于 GNU Affero 通用公共许可证第 3 版发布。" +
                            "你可以自由使用、修改与再分发，但分发修改版时须以相同许可证公开源代码。"
                    )
                    Spacer(Modifier.height(14.dp))
                    DividerLine()
                    Spacer(Modifier.height(14.dp))
                    SettingsCardHeader("第三方组件", Icons.Filled.Code)
                    SecondaryText("AndroidX · Jetpack Compose · Kotlin Coroutines · ZXing")
                }
                Spacer(Modifier.height(12.dp))
                GeZiCard(Modifier.fillMaxWidth(), padding = 18.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Copyright © 2026 GeZi", fontSize = 12.sp,
                            color = colors.textTertiary, modifier = Modifier.weight(1f)
                        )
                        GhostButton("复制版本信息", { vm.toast("鸽子下载 v${BuildConfig.VERSION_NAME}（Android）") })
                    }
                }
            }

            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), content = features)
                    Column(Modifier.weight(1f), content = license)
                }
            } else {
                Column(Modifier.fillMaxWidth(), content = features)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.fillMaxWidth(), content = license)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    updateInfo?.let { info ->
        GeZiDialog("发现新版本 ${info.version}", { vm.dismissUpdate() }, width = 560.dp) {
            TertiaryText("当前版本 v${BuildConfig.VERSION_NAME} → 新版本 ${info.version}")
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .clip(RoundedCornerShape(GeZiDimen.inputRadius))
                    .background(geziColors.surfaceSunken)
                    .padding(12.dp)
            ) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    SecondaryText(info.notes.ifEmpty { "该版本没有提供更新说明。" })
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("不再提示", { vm.ignoreUpdate(info.version) })
                Spacer(Modifier.width(6.dp))
                GhostButton("稍后", { vm.dismissUpdate() })
                Spacer(Modifier.width(6.dp))
                if (info.apkUrl.isNotEmpty()) {
                    GhostButton("浏览器打开", { com.gezi.downloader.openUrl(context, info.url) })
                    Spacer(Modifier.width(6.dp))
                    SolidButton("软件内下载", { vm.downloadUpdate(info) })
                } else {
                    SolidButton("前往下载", { com.gezi.downloader.openUrl(context, info.url) })
                }
            }
        }
    }
}

@Composable
private fun StatItem(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = geziColors.textPrimary)
        Spacer(Modifier.height(3.dp))
        TertiaryText(label)
    }
}

@Composable
private fun FeatureLine(text: String) {
    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(
            Icons.Filled.CheckCircle, null, Modifier.size(14.dp), tint = geziColors.success
        )
        Spacer(Modifier.width(9.dp))
        SecondaryText(text)
    }
}
