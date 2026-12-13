package com.gezi.downloader.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.hasAllFilesAccess
import com.gezi.downloader.openDownloadDir
import com.gezi.downloader.requestAllFilesAccess
import com.gezi.downloader.shareFile
import com.gezi.downloader.store.MAX_CHUNK_THREADS
import com.gezi.downloader.store.MAX_CONCURRENT_TASKS
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val context = LocalContext.current

    val themeMode by vm.themeMode.collectAsState()
    val concurrent by vm.concurrentTasks.collectAsState()
    val hddThreads by vm.hddThreads.collectAsState()
    val globalLimit by vm.globalConnectionLimit.collectAsState()
    val uiSound by vm.uiSound.collectAsState()
    val maxSpeed by vm.maxTotalSpeed.collectAsState()
    val useProxy by vm.useSystemProxy.collectAsState()
    val linkPool by vm.linkPool.collectAsState()
    val autoClean by vm.autoClean.collectAsState()
    val strictVerify by vm.strictVerify.collectAsState()
    val clipboard by vm.clipboardAutoParse.collectAsState()
    val background by vm.backgroundDownload.collectAsState()
    val playerEnabled by vm.playerEnabled.collectAsState()
    val dir by vm.downloadDir.collectAsState()
    val panThreads by vm.panThreads.collectAsState()
    val diagnostic by vm.diagnosticFile.collectAsState()

    var threadPan by remember { mutableStateOf<PanKind?>(null) }
    var showDirPicker by remember { mutableStateOf(false) }
    var customDir by remember { mutableStateOf("") }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        val pad = if (maxWidth < 560.dp) GeZiDimen.pagePaddingCompact else GeZiDimen.pagePadding

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = pad, vertical = pad)
        ) {
            PageTitle("设置")
            TertiaryText("所有改动即时生效，无需保存", Modifier.padding(top = 3.dp))
            Spacer(Modifier.height(18.dp))

            val left: @Composable ColumnScope.() -> Unit = {
                NetworkCard(
                    concurrent = concurrent,
                    onConcurrent = vm::setConcurrentTasks,
                    hddThreads = hddThreads,
                    onHddThreads = vm::setHddThreads,
                    globalLimit = globalLimit,
                    onGlobalLimit = vm::setGlobalConnectionLimit,
                    maxSpeed = maxSpeed,
                    onMaxSpeed = vm::setMaxTotalSpeed,
                    useProxy = useProxy,
                    onProxy = vm::setUseSystemProxy,
                    panThreads = panThreads,
                    onPickPan = { threadPan = it }
                )
                Spacer(Modifier.height(12.dp))
                LinkPoolCard(linkPool) { vm.setLinkPool(it) }
                Spacer(Modifier.height(12.dp))
                PlayerCard(playerEnabled, dir, vm::setPlayerEnabled)
            }

            val right: @Composable ColumnScope.() -> Unit = {
                StorageCard(
                    dir = dir,
                    onPickDir = { showDirPicker = true },
                    onOpenDir = { openDownloadDir(context, dir) },
                    autoClean = autoClean,
                    onAutoClean = vm::setAutoClean,
                    strictVerify = strictVerify,
                    onStrictVerify = vm::setStrictVerify
                )
                Spacer(Modifier.height(12.dp))
                AppearanceCard(themeMode, uiSound, { vm.setThemeMode(it) }, { vm.setUiSound(it) })
                Spacer(Modifier.height(12.dp))
                BackgroundCard(
                    background = background,
                    onBackground = vm::setBackgroundDownload,
                    clipboard = clipboard,
                    onClipboard = vm::setClipboardAutoParse,
                    diagnostic = diagnostic,
                    onExportDiagnostic = { vm.exportLog() },
                    onShareDiagnostic = {
                        if (diagnostic.isNotEmpty()) {
                            shareFile(context, diagnostic, "text/plain")
                        } else {
                            vm.toast("请先导出日志")
                        }
                    }
                )
            }

            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), content = left)
                    Column(Modifier.weight(1f), content = right)
                }
            } else {
                Column(Modifier.fillMaxWidth(), content = left)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.fillMaxWidth(), content = right)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // 单网盘连接数
    threadPan?.let { pan ->
        val current = panThreads[pan] ?: 32
        ThreadDialog(
            pan = pan,
            current = current,
            onDismiss = { threadPan = null },
            onConfirm = {
                vm.setPanThreads(pan, it)
                threadPan = null
            }
        )
    }

    if (showDirPicker) {
        GeZiDialog("选择下载目录", { showDirPicker = false }) {
            TertiaryText("改目录后新任务才会用新路径。")
            Spacer(Modifier.height(12.dp))

            DirOption(
                title = "应用外部目录（默认）",
                path = vm.defaultDownloadDir(),
                active = dir == vm.defaultDownloadDir()
            ) {
                vm.setDownloadDir(vm.defaultDownloadDir())
                showDirPicker = false
            }

            DirOption(
                title = "公共下载目录 Download/GeZi",
                path = "/storage/emulated/0/Download/GeZi",
                active = dir == "/storage/emulated/0/Download/GeZi",
                needPermission = !hasAllFilesAccess()
            ) {
                if (!hasAllFilesAccess()) {
                    requestAllFilesAccess(context)
                    vm.toast("请授予「所有文件访问」权限后重新选择")
                } else {
                    vm.setDownloadDir("/storage/emulated/0/Download/GeZi")
                    showDirPicker = false
                }
            }

            Spacer(Modifier.height(10.dp))
            AppTextField(
                customDir, { customDir = it },
                placeholder = "自定义绝对路径，如 /storage/emulated/0/GeZi"
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { showDirPicker = false })
                Spacer(Modifier.width(6.dp))
                SolidButton("使用该路径", {
                    if (customDir.isNotBlank()) {
                        vm.setDownloadDir(customDir.trim())
                        showDirPicker = false
                    }
                })
            }
        }
    }
}

// ============================================================
// 网络与下载
// ============================================================

@Composable
private fun NetworkCard(
    concurrent: Int,
    onConcurrent: (Int) -> Unit,
    hddThreads: Int,
    onHddThreads: (Int) -> Unit,
    globalLimit: Int,
    onGlobalLimit: (Int) -> Unit,
    maxSpeed: Long,
    onMaxSpeed: (Long) -> Unit,
    useProxy: Boolean,
    onProxy: (Boolean) -> Unit,
    panThreads: Map<PanKind, Int>,
    onPickPan: (PanKind) -> Unit
) {
    val colors = geziColors
    var showHddDialog by remember { mutableStateOf(false) }
    var showTaskDialog by remember { mutableStateOf(false) }
    var showGlobalDialog by remember { mutableStateOf(false) }

    SettingsCardContainer(
        title = "网络与下载",
        icon = Icons.Filled.Speed
    ) {
        SectionHeader("连接")

        SettingsRow(
            label = "单文件并发连接数",
            hint = "点击网盘名单独设置，直接填数字即可，不再有档位上限（1 – $MAX_CHUNK_THREADS）。CDN 按连接限速，加连接通常线性有效，过高更容易被风控。"
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(GeZiDimen.controlHeight)
                    .clip(RoundedCornerShape(9.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(9.dp))
                    .background(colors.surface)
            ) {
                PanKind.driveKinds.forEachIndexed { index, pan ->
                    if (index > 0) {
                        Box(Modifier.width(1.dp).padding(vertical = 7.dp).background(colors.border))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable { onPickPan(pan) },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(panShortLabel(pan), fontSize = 12.sp, color = colors.textPrimary)
                            Text(
                                "${panThreads[pan] ?: 32}",
                                fontSize = 10.sp, color = colors.textTertiary
                            )
                        }
                    }
                }
            }
        }

        SettingsRow(
            label = "全局连接数上限",
            hint = "全软件同时在途的下载连接总数，范围 1 – $MAX_CHUNK_THREADS，默认 512。连接过多会让前端卡死，调低更稳。"
        ) {
            SecondaryButton("$globalLimit  路", { showGlobalDialog = true })
        }

        SettingsRow(
            label = "同时下载任务数",
            hint = "点右侧直接输入数字，不设档位上限（1 – $MAX_CONCURRENT_TASKS）。任务越多，单任务可用带宽与内存越紧张。"
        ) {
            SecondaryButton("$concurrent  个", { showTaskDialog = true })
        }

        SectionHeader("磁盘")

        SettingsRow(
            label = "分片并发上限",
            hint = "单文件最多同时分几段下载，点击右侧可直接输入数字（1 – $MAX_CHUNK_THREADS）。"
        ) {
            SecondaryButton("$hddThreads  段", { showHddDialog = true })
        }

        SectionHeader("网络")

        SettingsRow(label = "全局限速") {
            GeZiSelect(
                value = speedLabel(maxSpeed),
                options = SPEED_OPTIONS.map { it.second },
                onSelect = { onMaxSpeed(SPEED_OPTIONS[it].first) },
                width = 260.dp
            )
        }

        SettingsRow(label = "网络代理") {
            GeZiCheckBox(useProxy, onProxy, "使用系统代理（跟随 Wi‑Fi / 流量代理设置）")
        }
    }

    if (showHddDialog) {
        NumberDialog(
            title = "分片并发上限",
            hint = "范围 1 – $MAX_CHUNK_THREADS。数值越高越吃带宽和内存。",
            current = hddThreads,
            range = 1..MAX_CHUNK_THREADS,
            presets = THREAD_PRESETS,
            onDismiss = { showHddDialog = false },
            onConfirm = {
                onHddThreads(it)
                showHddDialog = false
            }
        )
    }

    if (showGlobalDialog) {
        NumberDialog(
            title = "全局连接数上限",
            hint = "范围 1 – $MAX_CHUNK_THREADS，默认 512。所有任务共享这个额度，调低可防止前端卡顿。",
            current = globalLimit,
            range = 1..MAX_CHUNK_THREADS,
            presets = GLOBAL_LIMIT_PRESETS,
            onDismiss = { showGlobalDialog = false },
            onConfirm = {
                onGlobalLimit(it)
                showGlobalDialog = false
            }
        )
    }

    if (showTaskDialog) {
        NumberDialog(
            title = "同时下载任务数",
            hint = "范围 1 – $MAX_CONCURRENT_TASKS。断点续传与暂停都不受影响。",
            current = concurrent,
            range = 1..MAX_CONCURRENT_TASKS,
            presets = TASK_PRESETS,
            onDismiss = { showTaskDialog = false },
            onConfirm = {
                onConcurrent(it)
                showTaskDialog = false
            }
        )
    }
}

/** 并发数快捷预设。 */
private val THREAD_PRESETS = listOf(32, 64, 128, 256, 512, 1024, 2048, 4096)

private val TASK_PRESETS = listOf(1, 2, 3, 5, 8, 16, 32)

/** 全局连接上限快捷档位，默认 512。 */
private val GLOBAL_LIMIT_PRESETS = listOf(1, 8, 32, 64, 128, 256, 512, 1024, 2048, 4096)

private val SPEED_OPTIONS = listOf(
    0L to "不限速（吃满宽带）",
    1024L to "1 MB/s — 只占一小部分",
    2048L to "2 MB/s",
    5120L to "5 MB/s — 家用推荐",
    10240L to "10 MB/s",
    20480L to "20 MB/s",
    51200L to "50 MB/s"
)

private fun speedLabel(v: Long) =
    SPEED_OPTIONS.firstOrNull { it.first == v }?.second ?: "不限速（吃满宽带）"

// ============================================================
// 数字输入弹窗（线程数 / 分片并发上限）
// ============================================================

@Composable
private fun NumberDialog(
    title: String,
    hint: String,
    current: Int,
    range: IntRange,
    presets: List<Int>,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var text by remember { mutableStateOf(current.coerceIn(range.first, range.last).toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null && parsed in range

    GeZiDialog(title, onDismiss, width = 420.dp) {
        TertiaryText(hint)
        Spacer(Modifier.height(10.dp))
        AppTextField(
            value = text,
            onValueChange = { s -> text = s.filter { it.isDigit() }.take(4) },
            modifier = Modifier.fillMaxWidth()
        )
        if (!valid) {
            Spacer(Modifier.height(6.dp))
            TertiaryText("请输入 ${range.first} – ${range.last} 之间的整数")
        }
        if (presets.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                presets.forEach { p ->
                    GhostButton("$p", { text = p.toString() })
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GhostButton("取消", onDismiss)
            Spacer(Modifier.width(6.dp))
            SolidButton("保存", { if (valid) onConfirm(parsed!!) })
        }
    }
}

// ============================================================
// 链接池
// ============================================================

@Composable
private fun LinkPoolCard(value: Boolean, onChange: (Boolean) -> Unit) {
    SettingsCardContainer(
        title = "链接池换链加速下载",
        icon = Icons.Filled.Link,
        trailing = {
            Segmented(
                options = listOf("关", "开"),
                selectedIndex = if (value) 1 else 0,
                onSelect = { onChange(it == 1) }
            )
        }
    ) {
        TertiaryText("掉速时自动换新直链（多链分流），能绕开 CDN 对单条链接的限速；会多打取链接口，可能触发风控。")
    }
}

// ============================================================
// 播放器
// ============================================================

@Composable
private fun PlayerCard(enabled: Boolean, dir: String, onChange: (Boolean) -> Unit) {
    val colors = geziColors
    SettingsCardContainer(title = "播放", icon = Icons.Filled.PlayCircle, trailing = {
        Text("系统播放器", fontSize = 11.5.sp, color = colors.textTertiary)
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (enabled) colors.success else colors.textTertiary)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (enabled) "已启用：下载完成后可一键播放" else "未启用：下载完成后不提供播放入口",
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
        }
        Spacer(Modifier.height(8.dp))
        TertiaryText(dir, maxLines = 1)
        Spacer(Modifier.height(10.dp))
        GeZiCheckBox(enabled, onChange, "下载完成后用系统播放器打开")
        Spacer(Modifier.height(4.dp))
        TertiaryText("Android 不内置播放器，调用系统或第三方播放器打开已下载文件。")
    }
}

// ============================================================
// 存储
// ============================================================

@Composable
private fun StorageCard(
    dir: String,
    onPickDir: () -> Unit,
    onOpenDir: () -> Unit,
    autoClean: Boolean,
    onAutoClean: (Boolean) -> Unit,
    strictVerify: Boolean,
    onStrictVerify: (Boolean) -> Unit
) {
    val colors = geziColors
    SettingsCardContainer(title = "存储", icon = Icons.Filled.Folder) {
        SettingsRow(
            label = "下载目录",
            hint = if (dir.isEmpty()) "默认保存到公共目录 Download/GeZi（Android 10+ 无需存储权限）。"
            else "改目录后新任务才会用新路径。"
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 路径只读展示：竖屏下再放一个输入框会把两个按钮挤没
                Text(
                    dir.ifEmpty { "Download/GeZi（公共目录，无需存储权限）" },
                    modifier = Modifier.weight(1f),
                    fontSize = 11.5.sp,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                SecondaryButton("浏览…", onPickDir)
                Spacer(Modifier.width(6.dp))
                SecondaryButton("打开", onOpenDir, icon = Icons.Filled.Folder)
            }
        }

        SettingsRow(label = "转存清理", hint = "四家网盘都生效。关掉后转存副本会保留在你的网盘里。") {
            GeZiCheckBox(autoClean, onAutoClean, "下载完成后自动清理云盘转存文件")
        }

        SettingsRow(label = "严格校验", hint = "开启后将进行严格校验，哈希不一致会标记失败。") {
            GeZiCheckBox(strictVerify, onStrictVerify, "下载完成后全量哈希校验")
        }
    }
}

// ============================================================
// 外观
// ============================================================

@Composable
private fun AppearanceCard(
    themeMode: Int,
    uiSound: Boolean,
    onChange: (Int) -> Unit,
    onSoundChange: (Boolean) -> Unit
) {
    val colors = geziColors
    SettingsCardContainer(title = "外观", icon = Icons.Filled.Star) {
        SettingsRow(
            label = "主题",
            hint = when (themeMode) {
                0 -> "始终使用浅色主题"
                1 -> "始终使用深色主题"
                else -> "跟随系统自动切换"
            }
        ) {
            Segmented(
                options = listOf("浅色", "深色", "跟随系统"),
                selectedIndex = themeMode,
                onSelect = onChange
            )
        }

        SettingsRow(label = "界面音效", hint = "按钮点击、解析完成、下载完成与失败时的提示音。") {
            GeZiCheckBox(uiSound, onSoundChange, "开启界面音效")
        }

        SettingsRow(label = "配色预览") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Swatch("页面底", colors.appBg)
                Spacer(Modifier.width(14.dp))
                Swatch("卡片", colors.surface)
                Spacer(Modifier.width(14.dp))
                Swatch("主色", colors.textPrimary)
                Spacer(Modifier.width(14.dp))
                Swatch("正文", colors.textSecondary)
            }
        }
    }
}

@Composable
private fun Swatch(label: String, color: Color) {
    val colors = geziColors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(color)
                .border(1.dp, colors.border, RoundedCornerShape(8.dp))
        )
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = 11.sp, color = colors.textTertiary)
    }
}

@Composable
private fun DirOption(
    title: String,
    path: String,
    active: Boolean,
    needPermission: Boolean = false,
    onClick: () -> Unit
) {
    val colors = geziColors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 13.sp, color = colors.textPrimary)
                if (active) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
                            .background(colors.primaryLight)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text("当前", fontSize = 10.sp, color = colors.primary)
                    }
                }
                if (needPermission) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
                            .background(colors.warningLight)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text("需授权", fontSize = 10.sp, color = colors.warning)
                    }
                }
            }
            TertiaryText(path, Modifier.padding(top = 2.dp), maxLines = 1)
        }
        Text("›", fontSize = 18.sp, color = colors.textTertiary)
    }
}

// ============================================================
// 后台
// ============================================================

@Composable
private fun BackgroundCard(
    background: Boolean,
    onBackground: (Boolean) -> Unit,
    clipboard: Boolean,
    onClipboard: (Boolean) -> Unit,
    diagnostic: String,
    onExportDiagnostic: () -> Unit,
    onShareDiagnostic: () -> Unit
) {
    SettingsCardContainer(title = "后台与调试", icon = Icons.Filled.Settings) {
        SettingsRow(label = "后台下载", hint = "开启后切到后台仍会继续下载，并在通知栏显示进度。") {
            GeZiCheckBox(background, onBackground, "允许后台继续下载")
        }
        SettingsRow(label = "剪贴板", hint = "回到前台时静默解析，不抢焦点。") {
            GeZiCheckBox(clipboard, onClipboard, "复制分享链接时自动解析")
        }
        SettingsRow(
            label = "日志",
            hint = if (diagnostic.isEmpty())
                "登录、取链、下载与用户操作全部记在 gezi.log 一个文件里，便于排查问题。"
            else diagnostic
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton("导出日志", onExportDiagnostic)
                Spacer(Modifier.width(8.dp))
                GhostButton("分享", onShareDiagnostic)
            }
        }
    }
}

// ============================================================
// 单网盘线程弹窗
// ============================================================

@Composable
private fun ThreadDialog(
    pan: PanKind,
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    NumberDialog(
        title = "${panLabel(pan)}连接数",
        hint = "单文件分片并发数，可直接输入数字（1 – $MAX_CHUNK_THREADS），没有档位限制。",
        current = current,
        range = 1..MAX_CHUNK_THREADS,
        presets = THREAD_PRESETS,
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}
