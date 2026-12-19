package com.gezi.downloader.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.core.SearchEngines
import com.gezi.downloader.download.ConcurrencyBudget
import com.gezi.downloader.hasAllFilesAccess
import com.gezi.downloader.openDownloadDir
import com.gezi.downloader.requestAllFilesAccess
import com.gezi.downloader.shareFile
import com.gezi.downloader.store.MAX_CHUNK_THREADS
import com.gezi.downloader.store.MAX_CONCURRENT_TASKS
import com.gezi.downloader.ui.GeZiViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.overlay.OverlayPermission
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
    val autoClassify by vm.autoClassify.collectAsState()
    val conflictPolicy by vm.conflictPolicy.collectAsState()
    val keepDays by vm.keepDays.collectAsState()
    val clipboard by vm.clipboardAutoParse.collectAsState()
    val background by vm.backgroundDownload.collectAsState()
    val playerEnabled by vm.playerEnabled.collectAsState()
    val dir by vm.downloadDir.collectAsState()
    val panThreads by vm.panThreads.collectAsState()
    val diagnostic by vm.diagnosticFile.collectAsState()
    val searchEngine by vm.searchEngine.collectAsState()
    val customSearchUrl by vm.customSearchUrl.collectAsState()
    val browserDesktopUa by vm.browserDesktopUa.collectAsState()
    val wifiOnly by vm.wifiOnlyDownload.collectAsState()
    val xunleiAutoRetry by vm.xunleiAutoRetry.collectAsState()
    val sizeBase by vm.sizeBase.collectAsState()
    val clipEnabled by vm.clipPromptEnabled.collectAsState()
    val clipAll by vm.clipPromptAll.collectAsState()
    val clipPan by vm.clipPromptPan.collectAsState()
    val clipGitHub by vm.clipPromptGitHub.collectAsState()
    val clipDirect by vm.clipPromptDirect.collectAsState()
    val autoResume by vm.autoResumeOnLaunch.collectAsState()
    val classifyCats by vm.classifyCategories.collectAsState()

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
            Spacer(Modifier.height(12.dp))
            var searchQuery by remember { mutableStateOf("") }
            AppTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "搜索设置项（如 主题 / 搜索引擎 / 应用锁 / 备份）"
            )
            Spacer(Modifier.height(14.dp))
            val q = searchQuery.trim()
            fun matches(vararg keys: String): Boolean =
                q.isEmpty() || keys.any { it.contains(q, ignoreCase = true) }
            val showNetwork = matches("网络", "并发", "连接", "线程", "限速", "代理", "下载", "wifi", "WiFi", "磁盘", "迅雷", "重试", "直链")
            val showLinkPool = matches("链接池", "直链", "下载", "网络")
            val showPlayer = matches("播放", "播放器", "视频")
            val showRepair = matches("修复", "失败", "断点")
            val showStorage = matches("存储", "目录", "清理", "校验", "分类", "冲突", "保留", "文件")
            val showAppearance = matches("外观", "主题", "音效", "配色", "颜色", "深色", "浅色", "进制", "大小", "单位", "KiB", "KiB/MiB")
            val showBrowser = matches("浏览器", "搜索", "引擎", "UA", "桌面")
            val showAdvanced = matches("隐私", "通知", "语言", "应用锁", "PIN", "归档", "规则", "快照", "统计", "订阅", "备份", "导入", "导出", "重置", "恢复默认", "后台", "解锁")
            val showBackground = matches("后台", "剪贴板", "日志", "调试", "悬浮窗", "链接", "通知", "检测", "GitHub", "直链", "网盘", "自动继续", "续传", "启动")
            val anyMatch = showNetwork || showLinkPool || showPlayer || showRepair ||
                showStorage || showAppearance || showBrowser || showAdvanced || showBackground
            if (!anyMatch && q.isNotEmpty()) {
                TertiaryText("没有匹配「$q」的设置项，换个关键词试试")
                Spacer(Modifier.height(12.dp))
            }

            val left: @Composable ColumnScope.() -> Unit = {
                if (showNetwork) {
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
                        wifiOnly = wifiOnly,
                        onWifiOnly = vm::setWifiOnlyDownload,
                        xunleiAutoRetry = xunleiAutoRetry,
                        onXunleiAutoRetry = vm::setXunleiAutoRetry,
                        panThreads = panThreads,
                        onPickPan = { threadPan = it },
                        onSetPan = vm::setPanThreads
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (showLinkPool) {
                    LinkPoolCard(linkPool) { vm.setLinkPool(it) }
                    Spacer(Modifier.height(12.dp))
                }
                if (showPlayer) {
                    PlayerCard(playerEnabled, dir, vm::setPlayerEnabled)
                    Spacer(Modifier.height(12.dp))
                }
                if (showRepair) {
                    GeZiCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "一键修复", fontSize = 13.sp, color = colors.textPrimary,
                                    fontWeight = FontWeight.Medium
                                )
                                TertiaryText(
                                    "清理失败任务损坏的断点残留并自动重试；不动正在下载和已完成的任务",
                                    Modifier.padding(top = 2.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            GhostButton("立即修复", { vm.repairBrokenTasks() })
                        }
                    }
                }
            }

            val right: @Composable ColumnScope.() -> Unit = {
                if (showStorage) {
                    StorageCard(
                        dir = dir,
                        onPickDir = { showDirPicker = true },
                        onOpenDir = { openDownloadDir(context, dir) },
                        autoClean = autoClean,
                        onAutoClean = vm::setAutoClean,
                        strictVerify = strictVerify,
                        onStrictVerify = vm::setStrictVerify,
                        autoClassify = autoClassify,
                        onAutoClassify = vm::setAutoClassify,
                        categories = classifyCats,
                        onCategories = vm::setClassifyCategories,
                        conflictPolicy = conflictPolicy,
                        onConflictPolicy = vm::setConflictPolicy,
                        keepDays = keepDays,
                        onKeepDays = vm::setKeepDays,
                        onCleanExpired = vm::cleanExpiredFiles
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (showAppearance) {
                    AppearanceCard(themeMode, sizeBase, uiSound, { vm.setThemeMode(it) }, { vm.setSizeBase(it) }, { vm.setUiSound(it) })
                    Spacer(Modifier.height(12.dp))
                }
                if (showBrowser) {
                    BrowserSearchCard(
                        engine = searchEngine,
                        customUrl = customSearchUrl,
                        desktopUa = browserDesktopUa,
                        onEngine = vm::setSearchEngine,
                        onCustomUrl = vm::setCustomSearchUrl,
                        onDesktopUa = vm::setBrowserDesktopUa
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (showAdvanced) {
                    AdvancedCard(vm)
                    Spacer(Modifier.height(12.dp))
                }
                if (showBackground) {
                    BackgroundCard(
                        background = background,
                        onBackground = vm::setBackgroundDownload,
                        autoResume = autoResume,
                        onAutoResume = vm::setAutoResumeOnLaunch,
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
                    Spacer(Modifier.height(12.dp))
                    ClipPromptCard(
                        enabled = clipEnabled,
                        all = clipAll,
                        pan = clipPan,
                        github = clipGitHub,
                        direct = clipDirect,
                        onEnabled = vm::setClipPromptEnabled,
                        onAll = vm::setClipPromptAll,
                        onPan = vm::setClipPromptPan,
                        onGitHub = vm::setClipPromptGitHub,
                        onDirect = vm::setClipPromptDirect
                    )
                }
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
    wifiOnly: Boolean,
    onWifiOnly: (Boolean) -> Unit,
    xunleiAutoRetry: Boolean,
    onXunleiAutoRetry: (Boolean) -> Unit,
    panThreads: Map<PanKind, Int>,
    onPickPan: (PanKind) -> Unit,
    onSetPan: (PanKind, Int) -> Unit
) {
    val colors = geziColors
    var showHddDialog by remember { mutableStateOf(false) }
    var showTaskDialog by remember { mutableStateOf(false) }
    var showGlobalDialog by remember { mutableStateOf(false) }
    var showPanThreadsDialog by remember { mutableStateOf(false) }

    SettingsCardContainer(
        title = "网络与下载",
        icon = Icons.Filled.Speed
    ) {
        SectionHeader("连接")

        SettingsRow(
            label = "单文件并发连接数",
            hint = "夸克 / UC / 阿里 / 迅雷 / GitHub / 直链 六个来源分别设置；点开弹窗逐个填数字（1 – $MAX_CHUNK_THREADS），直链线程数即直链任务与浏览器下载的并发分片数。"
        ) {
            SecondaryButton("分别设置", { showPanThreadsDialog = true })
        }

        if (showPanThreadsDialog) {
            PanThreadsDialog(
                values = panThreads,
                onSet = onSetPan,
                onDismiss = { showPanThreadsDialog = false }
            )
        }

        SettingsRow(
            label = "全局连接数上限",
            hint = "全软件同时在途的下载连接总数，范围 1 – $MAX_CHUNK_THREADS，默认 512。设备会按可用内存自动限制在安全上限（当前设备 ${ConcurrencyBudget.safeGlobalMax} 路，内存预算 ${ConcurrencyBudget.maxHeapMb}MB），超过部分自动收敛并在内存吃紧时动态减半，避免高连接数导致闪退；调低更稳。"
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

        SettingsRow(
            label = "仅 WiFi 下载",
            hint = "开启后只在 WiFi/以太网下下载；切到移动网络或断开 WiFi 会自动暂停任务，WiFi 恢复后自动继续。"
        ) {
            GeZiCheckBox(wifiOnly, onWifiOnly, "仅在 WiFi 下下载")
        }

        SettingsRow(
            label = "迅雷链接自动重试",
            hint = "开启后，迅雷任务失败会自动换链并重试直到下载完成（可随时暂停或取消）；关闭后恢复原逻辑，失败需手动点重试。"
        ) {
            GeZiCheckBox(xunleiAutoRetry, onXunleiAutoRetry, "迅雷任务失败自动重试")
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
            hint = "范围 1 – $MAX_CHUNK_THREADS，默认 512。所有任务共享这个额度；实际会按设备内存预算自动封顶并在内存吃紧时动态收缩，调低更稳。",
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

private val THREAD_PRESETS = listOf(32, 64, 128, 256, 512, 1024, 2048, 4096)

private val TASK_PRESETS = listOf(1, 2, 3, 5, 8, 16, 32)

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

@Composable
private fun PanThreadsDialog(
    values: Map<PanKind, Int>,
    onSet: (PanKind, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = geziColors
    val kinds = remember { PanKind.entries.filter { it != PanKind.Ftp && it != PanKind.Sftp } }
    val texts = remember {
        mutableStateMapOf<PanKind, String>().apply {
            kinds.forEach { put(it, (values[it] ?: 32).toString()) }
        }
    }
    var error by remember { mutableStateOf("") }

    GeZiDialog("单文件并发连接数", onDismiss, width = 440.dp) {
        TertiaryText(
            "分别设置每个来源单个文件最多同时开几路连接（1 – $MAX_CHUNK_THREADS）。" +
                "GitHub 走公共镜像时并发别太高，容易被节点掐流。"
        )
        Spacer(Modifier.height(12.dp))
        kinds.forEach { pan ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    panLabel(pan),
                    fontSize = 13.sp,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                AppTextField(
                    value = texts[pan].orEmpty(),
                    onValueChange = { s ->
                        texts[pan] = s.filter { it.isDigit() }.take(4)
                        error = ""
                    },
                    modifier = Modifier.width(120.dp)
                )
            }
        }
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(error, fontSize = 11.5.sp, color = colors.danger)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GhostButton("取消", onDismiss)
            Spacer(Modifier.width(6.dp))
            SolidButton("保存", {
                val parsed = kinds.map { pan -> pan to texts[pan]?.toIntOrNull() }
                val invalid = parsed.filter { (_, v) -> v == null || v !in 1..MAX_CHUNK_THREADS }
                if (invalid.isNotEmpty()) {
                    error = "请输入 1 – $MAX_CHUNK_THREADS 之间的整数"
                } else {
                    parsed.forEach { (pan, v) -> onSet(pan, v!!) }
                    onDismiss()
                }
            })
        }
    }
}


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


@Composable
private fun StorageCard(
    dir: String,
    onPickDir: () -> Unit,
    onOpenDir: () -> Unit,
    autoClean: Boolean,
    onAutoClean: (Boolean) -> Unit,
    strictVerify: Boolean,
    onStrictVerify: (Boolean) -> Unit,
    autoClassify: Boolean,
    onAutoClassify: (Boolean) -> Unit,
    categories: Set<String>,
    onCategories: (Set<String>) -> Unit,
    conflictPolicy: Int,
    onConflictPolicy: (Int) -> Unit,
    keepDays: Int,
    onKeepDays: (Int) -> Unit,
    onCleanExpired: () -> Unit
) {
    val colors = geziColors
    var showKeepDaysDialog by remember { mutableStateOf(false) }
    SettingsCardContainer(title = "存储", icon = Icons.Filled.Folder) {
        SettingsRow(
            label = "下载目录",
            hint = if (dir.isEmpty()) "默认保存到公共目录 Download/GeZi（Android 10+ 无需存储权限）。"
            else "改目录后新任务才会用新路径。"
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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

        SettingsRow(
            label = "自动分类",
            hint = "下载完成后按类型移到「视频 / 音频 / 图片 / 文档 / 安装包 / 压缩包」子文件夹；移动失败保持原位。"
        ) {
            GeZiCheckBox(autoClassify, onAutoClassify, "下载完成后按类型归档")
        }

        SettingsRow(
            label = "分类文件夹",
            hint = "勾选需要自动归类的分类；缺失的分类文件夹会在下载完成时自动创建。批量下载默认跟随这里的设置，也可在批量页单独指定。"
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("视频", "音频", "图片", "文档", "安装包", "压缩包").forEach { cat ->
                    SelectChip(cat, cat in categories, {
                        val next = categories.toMutableSet()
                        if (cat in next) next.remove(cat) else next.add(cat)
                        onCategories(next)
                    })
                }
            }
        }

        SettingsRow(
            label = "同名文件处理",
            hint = "下载的文件名和目录里已有文件冲突时怎么处理：自动重命名最安全；覆盖会替换原文件；跳过则直接放弃这个任务。"
        ) {
            GeZiSelect(
                value = listOf("自动重命名", "覆盖", "跳过").getOrElse(conflictPolicy) { "自动重命名" },
                options = listOf("自动重命名", "覆盖", "跳过"),
                onSelect = { onConflictPolicy(it) },
                width = 150.dp
            )
        }

        SettingsRow(
            label = "文件保留天数",
            hint = "设为大于 0 后，可用「清理现在」删除超过该天数的已完成文件（只删任务对应的文件）；0 表示不清理。"
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton(if (keepDays > 0) "$keepDays 天" else "不清理", { showKeepDaysDialog = true })
                Spacer(Modifier.width(6.dp))
                GhostButton("清理现在", onCleanExpired)
            }
        }

        if (showKeepDaysDialog) {
            NumberDialog(
                title = "文件保留天数",
                hint = "0 = 不清理；1 – 3650 天。到期后可手动点「清理现在」删除已完成文件。",
                current = keepDays,
                range = 0..3650,
                presets = listOf(0, 3, 7, 30, 90),
                onDismiss = { showKeepDaysDialog = false },
                onConfirm = {
                    onKeepDays(it)
                    showKeepDaysDialog = false
                }
            )
        }
    }
}


@Composable
private fun AppearanceCard(
    themeMode: Int,
    sizeBase: Int,
    uiSound: Boolean,
    onChange: (Int) -> Unit,
    onSizeBase: (Int) -> Unit,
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

        SettingsRow(
            label = "任务大小进制",
            hint = "仅影响任务列表、任务详情、下载进度与通知里的大小显示；网盘文件大小始终按 1024 进制显示。"
        ) {
            Column {
                Segmented(
                    options = listOf("1024 进制", "1000 进制", "1024 进制 (iB)"),
                    selectedIndex = sizeBase,
                    onSelect = onSizeBase
                )
                Spacer(Modifier.height(6.dp))
                TertiaryText(
                    when (sizeBase) {
                        1 -> "示例：1,000,000 字节 = 1.00 MB"
                        2 -> "示例：1,048,576 字节 = 1.00 MiB"
                        else -> "示例：1,048,576 字节 = 1.00 MB"
                    }
                )
            }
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


@Composable
private fun BackgroundCard(
    background: Boolean,
    onBackground: (Boolean) -> Unit,
    autoResume: Boolean,
    onAutoResume: (Boolean) -> Unit,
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
        SettingsRow(
            label = "启动自动继续",
            hint = "进入软件时自动继续上次未下完的任务（下载中/排队中；迅雷失败可重试任务）。关闭后这些任务以暂停状态恢复，需手动点继续；手动暂停的任务始终保持暂停。"
        ) {
            GeZiCheckBox(autoResume, onAutoResume, "进入软件时自动继续未下完的任务")
        }
        SettingsRow(label = "剪贴板", hint = "回到前台时静默解析，不抢焦点。") {
            GeZiCheckBox(clipboard, onClipboard, "复制分享链接时自动解析")
        }
        SettingsRow(
            label = "日志",
            hint = if (diagnostic.isEmpty())
                "登录、取链、任务事件与异常操作记在精简后的 gezi.log 里（正常下载期间不刷日志，重试/换链等会写清楚），便于排查问题。"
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



@Composable
private fun AdvancedCard(vm: GeZiViewModel) {
    val colors = geziColors
    val maskNotification by vm.maskNotification.collectAsState()
    val locale by vm.locale.collectAsState()
    val customRules by vm.customRules.collectAsState()
    val statText by vm.statsSummaryState.collectAsState()
    val relock by vm.relockOnBackground.collectAsState()

    var showPinDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showRulesDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var rulesInput by remember { mutableStateOf(customRules) }
    var pinVersion by remember { mutableIntStateOf(0) }
    val hasPin = remember(pinVersion, showPinDialog) { vm.settingsStore.hasAppPin() }

    SettingsCardContainer(title = "隐私与高级", icon = Icons.Filled.Lock) {
        SettingsRow(
            label = "通知隐私模式",
            hint = "通知栏不显示具体文件名/任务内容，改成模糊文案。"
        ) {
            GeZiCheckBox(maskNotification, vm::setMaskNotification, "隐藏通知里的任务名")
        }

        SettingsRow(
            label = "界面语言",
            hint = "简体中文 / English（当前为基础界面，切换后重新进入页面生效）。"
        ) {
            Segmented(
                options = listOf("简体中文", "English"),
                selectedIndex = if (locale == "en") 1 else 0,
                onSelect = { vm.setLocale(if (it == 1) "en" else "zh") }
            )
        }

        SettingsRow(
            label = "应用锁",
            hint = if (!hasPin) "未开启。设置 4–6 位数字 PIN，启动应用时先解锁。"
            else "已开启（PIN 以加盐哈希保存，可用系统生物识别解锁）。"
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasPin) {
                    GhostButton("关闭", { vm.setAppPin(""); pinVersion++ })
                    Spacer(Modifier.width(6.dp))
                }
                SecondaryButton(if (!hasPin) "设置 PIN" else "修改 PIN", {
                    pinInput = ""
                    showPinDialog = true
                })
            }
        }

        SettingsRow(
            label = "后台重新解锁",
            hint = "开启后，应用切到后台再回来时需要重新输入 PIN 或生物识别解锁（需已开启应用锁）。"
        ) {
            GeZiCheckBox(relock, vm::setRelockOnBackground, "切到后台后重新解锁")
        }

        SettingsRow(
            label = "自定义归档规则",
            hint = "格式：扩展名:目录，多个用逗号分隔。例如 pdf:电子书,mp3:音乐（需先开启「自动分类」）。"
        ) {
            SecondaryButton(if (customRules.isBlank()) "未设置" else "查看/修改", {
                rulesInput = customRules
                showRulesDialog = true
            })
        }

        SettingsRow(
            label = "任务快照（跨设备）",
            hint = "导出/导入任务列表，换机后导入可继续下载。文件位于应用外部目录 gezi_tasks_snapshot.json。"
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton("导出", vm::exportTaskSnapshot)
                Spacer(Modifier.width(6.dp))
                SecondaryButton("导入", vm::importTaskSnapshot)
            }
        }

        SettingsRow(label = "下载统计", hint = "当前任务统计与本周解析次数。") {
            Text(statText, fontSize = 11.sp, color = colors.textSecondary)
        }

        SettingsRow(
            label = "仓库订阅检查",
            hint = "检查已订阅的 GitHub 仓库最新 Release。在 GitHub 页解析仓库后点「订阅当前仓库」。"
        ) {
            SecondaryButton("检查订阅更新", vm::checkSubscribedRepos)
        }

        SettingsRow(
            label = "完整数据备份",
            hint = "导出/导入除下载任务外的全部数据：设置、网盘登录账号、解析历史、收藏、排序方式、GitHub 设置等。" +
                "使用自定义编码压缩并带签名校验，被篡改的备份会被拒绝导入。文件位于应用外部目录 gezi_full_backup.gzbk。"
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton("导出全部", vm::exportAllBackup)
                Spacer(Modifier.width(6.dp))
                SecondaryButton("导入全部", vm::importAllBackup)
            }
        }

        SettingsRow(
            label = "恢复默认",
            hint = "清空全部设置并恢复默认值；不会退出网盘登录，也不会删除下载文件。"
        ) {
            GhostButton("恢复默认", { showResetDialog = true }, tint = colors.danger)
        }
    }

    if (showResetDialog) {
        GeZiDialog("恢复默认设置", { showResetDialog = false }, width = 380.dp) {
            SecondaryText("确定将全部设置恢复默认？网盘账号、下载文件与任务列表不会被删除。")
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { showResetDialog = false })
                Spacer(Modifier.width(6.dp))
                DangerButton("恢复默认", {
                    showResetDialog = false
                    vm.resetAllSettings()
                    pinVersion++
                })
            }
        }
    }

    if (showPinDialog) {
        GeZiDialog("设置应用锁 PIN", { showPinDialog = false }, width = 380.dp) {
            TertiaryText("输入 4–6 位数字 PIN；直接保存空值可关闭应用锁。")
            Spacer(Modifier.height(10.dp))
            AppTextField(
                value = pinInput,
                onValueChange = { s -> pinInput = s.filter { it.isDigit() }.take(6) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "4–6 位数字"
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { showPinDialog = false })
                Spacer(Modifier.width(6.dp))
                SolidButton("保存", {
                    val pin = pinInput.filter { it.isDigit() }
                    if (pin.isNotEmpty() && pin.length < 4) {
                        vm.toast("PIN 至少需要 4 位数字")
                    } else {
                        vm.setAppPin(pin)
                        pinVersion++
                        showPinDialog = false
                    }
                })
            }
        }
    }

    if (showRulesDialog) {
        GeZiDialog("自定义归档规则", { showRulesDialog = false }, width = 420.dp) {
            TertiaryText("格式：扩展名:目录，多个用逗号分隔。例如 pdf:电子书,mp3:音乐")
            Spacer(Modifier.height(10.dp))
            AppTextField(
                value = rulesInput,
                onValueChange = { rulesInput = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "pdf:电子书,mp3:音乐"
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { showRulesDialog = false })
                Spacer(Modifier.width(6.dp))
                SolidButton("保存", {
                    vm.setCustomRules(rulesInput)
                    showRulesDialog = false
                })
            }
        }
    }
}


@Composable
private fun ClipPromptCard(
    enabled: Boolean,
    all: Boolean,
    pan: Boolean,
    github: Boolean,
    direct: Boolean,
    onEnabled: (Boolean) -> Unit,
    onAll: (Boolean) -> Unit,
    onPan: (Boolean) -> Unit,
    onGitHub: (Boolean) -> Unit,
    onDirect: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(OverlayPermission.canDraw(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = OverlayPermission.canDraw(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        granted = OverlayPermission.canDraw(context)
    }
    fun requestPermission() {
        runCatching { permissionLauncher.launch(OverlayPermission.requestIntent(context)) }
            .onFailure { OverlayPermission.request(context) }
    }

    SettingsCardContainer(title = "悬浮窗链接检测", icon = Icons.Filled.Link) {
        if (enabled && !granted) {
            SettingsRow(
                label = "悬浮窗权限未授予",
                hint = "系统悬浮窗需要「显示在其他应用的上层」权限，否则检测到链接时无法弹出悬浮窗。点击右侧按钮前往授权；未授权时仅在应用内顶部显示询问卡片。"
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("未授权", fontSize = 12.sp, color = geziColors.warning, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    SecondaryButton("去授权", { requestPermission() })
                }
            }
        } else if (granted) {
            SettingsRow(
                label = "悬浮窗权限",
                hint = "已授予「显示在其他应用的上层」权限，检测到链接时会使用系统悬浮窗显示询问。"
            ) {
                Text("已授权", fontSize = 12.sp, color = geziColors.success, fontWeight = FontWeight.SemiBold)
            }
        }
        SettingsRow(
            label = "检测到链接时询问",
            hint = "应用在前台或回到应用时检测剪贴板，若发现可下载的链接，会在顶部弹出悬浮询问，询问是否立即下载（需悬浮窗权限）。"
        ) {
            GeZiCheckBox(enabled, { checked ->
                onEnabled(checked)
                if (checked && !OverlayPermission.canDraw(context)) requestPermission()
            }, "启用链接检测悬浮窗")
        }
        if (enabled) {
            SettingsRow(
                label = "生效类型（可多选）",
                hint = "勾选「全部有效链接」时忽略下面的细分类型；全部不勾选则不会弹出提示。"
            ) {
                Column {
                    GeZiCheckBox(all, onAll, "全部有效链接")
                    GeZiCheckBox(pan, onPan, "网盘分享链接有效（夸克 / UC / 阿里 / 迅雷）")
                    GeZiCheckBox(github, onGitHub, "GitHub 链接和仓库名有效（owner/repo）")
                    GeZiCheckBox(direct, onDirect, "直链有效（HTTP / HTTPS / FTP / SFTP）")
                }
            }
        }
    }
}

@Composable
private fun BrowserSearchCard(
    engine: String,
    customUrl: String,
    desktopUa: Boolean,
    onEngine: (String) -> Unit,
    onCustomUrl: (String) -> Unit,
    onDesktopUa: (Boolean) -> Unit
) {
    val colors = geziColors
    var showEnginePicker by remember { mutableStateOf(false) }
    var showTemplateDialog by remember { mutableStateOf(false) }
    var templateInput by remember { mutableStateOf(customUrl) }
    val currentLabel = SearchEngines.labelOf(engine, customUrl)

    SettingsCardContainer(title = "浏览器与搜索", icon = Icons.Filled.Language) {
        SettingsRow(
            label = "默认搜索引擎",
            hint = "浏览器里输入关键词/搜索词时使用；当前：$currentLabel。"
        ) {
            SecondaryButton(currentLabel, { showEnginePicker = true })
        }

        SettingsRow(
            label = "自定义搜索模板",
            hint = "选择「自定义」时生效，用 %s 代表搜索词，例如 https://search.example.com/search?q=%s"
        ) {
            SecondaryButton("修改模板", {
                templateInput = customUrl
                showTemplateDialog = true
            })
        }

        SettingsRow(
            label = "桌面版网站",
            hint = "以桌面浏览器 UA 访问网页，适合网页版网盘；切换后刷新页面生效。"
        ) {
            GeZiCheckBox(desktopUa, onDesktopUa, "使用桌面版 UA")
        }
    }

    if (showEnginePicker) {
        GeZiDialog("默认搜索引擎", { showEnginePicker = false }, width = 380.dp) {
            (SearchEngines.builtin + SearchEngines.Engine(SearchEngines.CUSTOM, "自定义", ""))
                .forEach { e ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                onEngine(e.id)
                                showEnginePicker = false
                            }
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            e.label,
                            fontSize = 13.sp,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (engine == e.id) {
                            Text("✓", fontSize = 14.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
        }
    }

    if (showTemplateDialog) {
        GeZiDialog("自定义搜索模板", { showTemplateDialog = false }, width = 420.dp) {
            TertiaryText("需以 http:// 或 https:// 开头，并用 %s 代表搜索词。")
            Spacer(Modifier.height(10.dp))
            AppTextField(
                value = templateInput,
                onValueChange = { templateInput = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "https://search.example.com/search?q=%s"
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { showTemplateDialog = false })
                Spacer(Modifier.width(6.dp))
                SolidButton("保存", {
                    val t = SearchEngines.normalizeTemplate(templateInput)
                    if (t == null) {
                        showTemplateDialog = false
                        onCustomUrl(templateInput)
                    } else {
                        onCustomUrl(t)
                        showTemplateDialog = false
                    }
                })
            }
        }
    }
}
