package com.gezi.downloader.ui.screen

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.AppContext
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.download.DownloadState
import com.gezi.downloader.hasAllFilesAccess
import com.gezi.downloader.requestAllFilesAccess
import com.gezi.downloader.store.DataBackup
import com.gezi.downloader.store.MAX_CHUNK_THREADS
import com.gezi.downloader.store.MAX_CONCURRENT_TASKS
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val CATEGORY_ORDER = listOf("视频", "音频", "图片", "文档", "安装包", "压缩包")
private val ONB_SPEED_OPTIONS = listOf(
    0L to "不限速", 1024L to "1 MB/s", 2048L to "2 MB/s", 5120L to "5 MB/s",
    10240L to "10 MB/s", 20480L to "20 MB/s", 51200L to "50 MB/s"
)
private val ONB_THREAD_PRESETS = listOf(32, 64, 128, 256, 512, 1024, 2048, 4096)
private val ONB_TASK_PRESETS = listOf(1, 2, 3, 5, 8, 16, 32, 64)
private val PAN_TABS = listOf(PanKind.Quark, PanKind.Uc, PanKind.Aliyun, PanKind.Xunlei)
private const val PUBLIC_DIR = "/storage/emulated/0/Download/GeZi"

private val SAMPLE_COOKIES = mapOf(
    PanKind.Quark to "__pus=9f2a8c71e0b34d5a; __puus=6c1d9e03ab7f42c8d1e5; __uid=gezi-demo; __it=1797657600",
    PanKind.Uc to "__pus=7b3e2c1a9d4f6e80; __puus=2f9c0b8a7d1e3c45; __uid=uc-demo; __it=1797657600",
    PanKind.Aliyun to "refresh_token=eyJ0eXAiOiJKV1QiLCJhbGciOiJSUzI1NiJ9.demo.aliyun-refresh-token; session=al-demo",
    PanKind.Xunlei to "xlrec:Z2V6aS1kZW1vLWFjY2Vzcy10b2tlbi1kZW1v|Z2V6aS1kZW1vLXJlZnJlc2g=|Z2V6aS1kZW1vLXN1Yg==|a1b2c3d4e5f60718293a4b5c6d7e8f90|Z2V6aS1kZW1vLWNhcHRjaGE="
)

@Composable
fun OnboardingScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableIntStateOf(0) }
    val totalPages = 6

    val accounts by vm.accounts.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val sizeBase by vm.sizeBase.collectAsState()
    val uiSound by vm.uiSound.collectAsState()
    val concurrent by vm.concurrentTasks.collectAsState()
    val hddThreads by vm.hddThreads.collectAsState()
    val maxSpeed by vm.maxTotalSpeed.collectAsState()
    val autoClassify by vm.autoClassify.collectAsState()
    val conflictPolicy by vm.conflictPolicy.collectAsState()
    val maskNotif by vm.maskNotification.collectAsState()
    val backgroundDownload by vm.backgroundDownload.collectAsState()
    val wifiOnly by vm.wifiOnlyDownload.collectAsState()
    val xunleiRetry by vm.xunleiAutoRetry.collectAsState()
    val clipEnabled by vm.clipPromptEnabled.collectAsState()
    val clipAll by vm.clipPromptAll.collectAsState()
    val clipPan by vm.clipPromptPan.collectAsState()
    val clipGitHub by vm.clipPromptGitHub.collectAsState()
    val clipDirect by vm.clipPromptDirect.collectAsState()

    var updateNotice by remember { mutableStateOf(vm.settingsStore.updateNotice) }
    var dirChoice by remember { mutableStateOf(if (vm.settingsStore.downloadDir == PUBLIC_DIR) "public" else "app") }
    var categories by remember { mutableStateOf(vm.settingsStore.classifyCategorySet()) }
    var pan by remember { mutableStateOf(PanKind.Quark) }
    val cookies = remember { mutableStateMapOf<PanKind, String>() }
    var loginStatus by remember { mutableStateOf("") }
    var loginStatusType by remember { mutableIntStateOf(0) }
    var webLoginKind by remember { mutableStateOf<PanKind?>(null) }
    var backupStatus by remember { mutableStateOf("未备份") }
    var backupMsg by remember { mutableStateOf("选择备份文件后点「导入并恢复」；不想现在导入也可以跳过，之后在设置里操作") }
    var backupMsgType by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var demoLink by remember { mutableStateOf("pan") }
    var lockOn by remember { mutableStateOf(vm.settingsStore.hasAppPin()) }
    val hadPin = remember { mutableStateOf(vm.settingsStore.hasAppPin()) }
    var pin by remember { mutableStateOf("") }
    var finishing by remember { mutableStateOf(false) }
    var showExportDone by remember { mutableStateOf(false) }

    fun syncLocalFromSettings() {
        updateNotice = vm.settingsStore.updateNotice
        dirChoice = if (vm.settingsStore.downloadDir == PUBLIC_DIR) "public" else "app"
        categories = vm.settingsStore.classifyCategorySet()
        val has = vm.settingsStore.hasAppPin()
        hadPin.value = has
        lockOn = has
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importing = true
            backupMsg = "正在校验签名、解压并应用设置…"
            backupMsgType = 0
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: ByteArray(0)
                        DataBackup.restoreBundle(bytes)
                    }.getOrDefault(-1)
                }
                importing = false
                if (res >= 0) {
                    vm.afterDataRestore()
                    syncLocalFromSettings()
                    backupStatus = "已导入设置包"
                    backupMsg = "已恢复 $res 项数据（设置、账号、历史、收藏）；主题与并发已同步"
                    backupMsgType = 1
                    vm.toast("设置包已导入 · 已恢复 $res 项")
                } else {
                    backupMsg = "签名校验失败：备份被改动过或文件损坏，已拒绝导入，原设置未受影响"
                    backupMsgType = 2
                    vm.toast("导入被拒绝 · 备份签名校验失败")
                }
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            exporting = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(DataBackup.exportBundle())
                        } ?: error("无法写入所选位置")
                    }.isSuccess
                }
                exporting = false
                if (ok) {
                    showExportDone = true
                    backupStatus = "已导出完整备份"
                    backupMsg = "完整备份已导出到所选位置 · 防篡改签名通过"
                    backupMsgType = 1
                    vm.toast("完整备份已导出 · 防篡改签名通过")
                } else {
                    backupMsg = "导出失败：无法写入所选位置"
                    backupMsgType = 2
                }
            }
        }
    }
    val cookiePkgLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            vm.importCookiePackage(uri)
            loginStatus = "已选择 Cookie 包，正在导入并按网盘自动识别…"
            loginStatusType = 0
        }
    }

    fun loggedCount(): Int = PAN_TABS.count { k -> accounts.any { it.kind == k } }

    val clipAllowed: (String) -> Boolean = { kind ->
        clipEnabled && (clipAll || when (kind) {
            "pan" -> clipPan
            "github" -> clipGitHub
            else -> clipDirect
        })
    }

    val summaryRows = listOf(
        "主题外观" to (when (themeMode) { 0 -> "浅色"; 1 -> "深色"; else -> "跟随系统" } +
            " · 音效" + if (uiSound) "开" else "关") + " · 更新提示" + if (updateNotice) "开" else "关",
        "任务大小" to listOf("1024 进制", "1000 进制", "1024 · iB").getOrElse(sizeBase) { "1024 进制" },
        "并发与限速" to "$concurrent 任务 / $hddThreads 连接 · " +
            if (maxSpeed <= 0L) "不限速" else "${(maxSpeed / 1024).toInt()} MB/s",
        "保存与分类" to (if (dirChoice == "public") "Download/GeZi" else "应用专属目录") +
            (if (autoClassify) {
                (if (categories.contains("安装包")) " / 安装包/" else "") + " · ${categories.size} 类"
            } else " · 不分类"),
        "已登录网盘" to PAN_TABS.filter { k -> accounts.any { it.kind == k } }
            .joinToString("、") { panLabel(it) }.ifEmpty { "未登录" },
        "提醒与检测" to (if (backgroundDownload) "后台 · " else "") +
            (if (wifiOnly) "仅 WiFi · " else "") + "悬浮窗：" + when {
                !clipEnabled -> "关闭"
                clipAll -> "全部有效链接"
                else -> listOf(
                    if (clipPan) "网盘" else "",
                    if (clipGitHub) "GitHub" else "",
                    if (clipDirect) "直链" else ""
                ).filter { it.isNotEmpty() }.joinToString(" / ").ifEmpty { "未选类型" }
            },
        "应用锁" to when {
            !lockOn -> "未开启" + if (hadPin.value) "（保存后关闭并清除原 PIN）" else ""
            hadPin.value && pin.isEmpty() -> "已启用 · 保留原 PIN"
            pin.length in 4..6 -> "已启用 · ${pin.length} 位 PIN"
            hadPin.value -> "已启用 · 新 PIN 未满 4 位"
            else -> "已开启 · PIN 未填完"
        },
        "备份状态" to backupStatus
    )

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.appBg)) {
        val landscape = maxWidth > maxHeight && maxWidth >= 560.dp
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = if (landscape) 10.dp else 0.dp)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (landscape) 12.dp else 18.dp,
                        vertical = if (landscape) 4.dp else 10.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GeZiLogo(size = 26.dp)
                Spacer(Modifier.width(8.dp))
                Text("鸽子下载", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Spacer(Modifier.width(6.dp))
                Text("新手引导", fontSize = 11.sp, color = colors.textTertiary)
                Spacer(Modifier.weight(1f))
                GhostButton(
                    when (themeMode) { 0 -> "浅色"; 1 -> "深色"; else -> "跟随系统" },
                    {
                        val next = when (themeMode) {
                            0 -> 1
                            1 -> 2
                            else -> 0
                        }
                        vm.setThemeMode(next)
                    }
                )
                Spacer(Modifier.width(2.dp))
                GhostButton("跳过", {
                    vm.toast("已跳过引导 · 默认设置保持不变，可在设置页随时修改")
                    vm.completeOnboarding()
                })
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (landscape) 16.dp else 20.dp, vertical = if (landscape) 3.dp else 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                repeat(totalPages) { i ->
                    val fill by animateFloatAsState(
                        when {
                            i < page -> 1f
                            i == page -> 0.5f
                            else -> 0f
                        },
                        animationSpec = tween(420), label = "progressFill"
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.border)
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fill)
                                .clip(RoundedCornerShape(99.dp))
                                .background(colors.primary)
                        )
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        if (targetState > initialState) {
                            (slideInHorizontally(tween(360)) { it / 5 } + fadeIn(tween(300)))
                                .togetherWith(slideOutHorizontally(tween(220)) { -it / 7 } + fadeOut(tween(160)))
                        } else {
                            (slideInHorizontally(tween(360)) { -it / 5 } + fadeIn(tween(300)))
                                .togetherWith(slideOutHorizontally(tween(220)) { it / 7 } + fadeOut(tween(160)))
                        }
                    },
                    label = "onboardingPage"
                ) { p ->
                    when (p) {
                        0 -> Page1IntroAppearance(
                            landscape = landscape,
                            themeMode = themeMode,
                            onTheme = { vm.setThemeMode(it) },
                            sizeBase = sizeBase,
                            onSize = { vm.setSizeBase(it) },
                            sound = uiSound,
                            onSound = { vm.setUiSound(it) },
                            updateNotice = updateNotice,
                            onUpdateNotice = {
                                updateNotice = it
                                vm.settingsStore.updateNotice = it
                            }
                        )
                        1 -> Page2Backup(
                            landscape = landscape,
                            importing = importing,
                            exporting = exporting,
                            backupMsg = backupMsg,
                            backupMsgType = backupMsgType,
                            exportDone = showExportDone,
                            onPick = {
                                runCatching {
                                    restoreLauncher.launch(arrayOf("*/*"))
                                }.onFailure {
                                    backupMsg = "无法打开文件选择器：${it.message}"
                                    backupMsgType = 2
                                }
                            },
                            onExport = {
                                if (!exporting) {
                                    runCatching { exportLauncher.launch("gezi_full_backup.gzbk") }
                                        .onFailure {
                                            backupMsg = "无法打开保存位置选择器：${it.message}"
                                            backupMsgType = 2
                                        }
                                }
                            }
                        )
                        2 -> Page3Download(
                            landscape = landscape,
                            concurrent = concurrent,
                            onConcurrent = { vm.setConcurrentTasks(it) },
                            hddThreads = hddThreads,
                            onThreads = { vm.setHddThreads(it) },
                            maxSpeed = maxSpeed,
                            onSpeed = { vm.setMaxTotalSpeed(it) },
                            dirChoice = dirChoice,
                            onDir = { choice ->
                                if (choice == "public") {
                                    if (!hasAllFilesAccess()) {
                                        requestAllFilesAccess(context)
                                        vm.toast("请授予「所有文件访问」权限后再选择公共目录")
                                    } else {
                                        vm.setDownloadDir(PUBLIC_DIR)
                                        dirChoice = "public"
                                    }
                                } else {
                                    vm.setDownloadDir(vm.defaultDownloadDir())
                                    dirChoice = "app"
                                }
                            },
                            autoClassify = autoClassify,
                            onAutoClassify = { vm.setAutoClassify(it) },
                            categories = categories,
                            onCategories = { set ->
                                categories = set
                                vm.settingsStore.classifyCategories = CATEGORY_ORDER.filter { it in set }.joinToString(",")
                            },
                            conflictPolicy = conflictPolicy,
                            onConflict = { vm.setConflictPolicy(it) }
                        )
                        3 -> Page4Login(
                            landscape = landscape,
                            pan = pan,
                            onPan = { pan = it },
                            cookies = cookies,
                            accounts = accounts,
                            loginStatus = loginStatus,
                            loginStatusType = loginStatusType,
                            onSample = {
                                cookies[pan] = SAMPLE_COOKIES[pan] ?: ""
                                loginStatus = "已填入示例 Cookie，点击「保存并校验」试试"
                                loginStatusType = 0
                            },
                            onWebLogin = { webLoginKind = pan },
                            onSaveCookie = {
                                val valText = cookies[pan].orEmpty().trim()
                                if (valText.isEmpty()) {
                                    loginStatus = "还没有内容：请先粘贴 Cookie，或使用内嵌浏览器登录"
                                    loginStatusType = 2
                                } else {
                                    vm.saveAccount(pan, valText)
                                    loginStatus = "${panLabel(pan)}已保存，正在校验登录态…"
                                    loginStatusType = 0
                                }
                            },
                            onImportPkg = {
                                runCatching { cookiePkgLauncher.launch("*/*") }
                            },
                            onExportPkg = {
                                vm.exportCookies()
                                loginStatus = "正在导出 Cookie 包…"
                                loginStatusType = 0
                            }
                        )
                        4 -> Page5Behavior(
                            landscape = landscape,
                            maskNotif = maskNotif,
                            onMask = { vm.setMaskNotification(it) },
                            background = backgroundDownload,
                            onBackground = { vm.setBackgroundDownload(it) },
                            wifiOnly = wifiOnly,
                            onWifiOnly = { vm.setWifiOnlyDownload(it) },
                            xunleiRetry = xunleiRetry,
                            onXunleiRetry = { vm.setXunleiAutoRetry(it) },
                            clipEnabled = clipEnabled,
                            onClipEnabled = { vm.setClipPromptEnabled(it) },
                            clipAll = clipAll,
                            onClipAll = { vm.setClipPromptAll(it) },
                            clipPan = clipPan,
                            onClipPan = { vm.setClipPromptPan(it) },
                            clipGitHub = clipGitHub,
                            onClipGitHub = { vm.setClipPromptGitHub(it) },
                            clipDirect = clipDirect,
                            onClipDirect = { vm.setClipPromptDirect(it) },
                            demoLink = demoLink,
                            onDemo = { demoLink = it },
                            clipAllowed = clipAllowed,
                            lockOn = lockOn,
                            hadPin = hadPin.value,
                            onLock = { checked ->
                                lockOn = checked
                                if (!checked) pin = ""
                            },
                            pin = pin,
                            onPin = { s -> pin = s.filter { it.isDigit() }.take(6) }
                        )
                        else -> Page6Summary(
                            landscape = landscape,
                            rows = summaryRows
                        )
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (landscape) 18.dp else 20.dp,
                        vertical = if (landscape) 6.dp else 10.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(totalPages) { i ->
                        val active = i == page
                        val width by animateDpAsState(if (active) 22.dp else 6.dp, tween(280), label = "dotW")
                        Box(
                            Modifier
                                .size(width = width, height = 6.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (active) colors.primary else colors.borderStrong)
                                .clickable { page = i }
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (page > 0) {
                    SecondaryButton("上一步", { page-- }, contentPadding = 14.dp)
                    Spacer(Modifier.width(8.dp))
                }
                SolidButton(
                    text = when {
                        finishing -> "保存中…"
                        page == 0 -> "开始设置"
                        page == totalPages - 1 -> "保存并进入下载页"
                        else -> "下一步"
                    },
                    onClick = {
                        if (page == totalPages - 1) {
                            val pinInvalid = lockOn && (
                                (!hadPin.value && pin.length !in 4..6) ||
                                    (hadPin.value && pin.isNotEmpty() && pin.length !in 4..6)
                            )
                            if (pinInvalid) {
                                vm.toast("请输入 4–6 位数字 PIN，或关闭应用锁")
                            } else if (!finishing) {
                                finishing = true
                                scope.launch {
                                    if (!lockOn) {
                                        if (hadPin.value) vm.setAppPin("")
                                    } else if (pin.length in 4..6) {
                                        vm.setAppPin(pin)
                                    }
                                    delay(820)
                                    vm.completeOnboarding()
                                }
                            }
                        } else if (!finishing) {
                            page++
                        }
                    },
                    enabled = !finishing
                )
            }
        }

        AnimatedVisibility(
            visible = finishing,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200))
        ) {
            FinishOverlay(vm)
        }
    }

    webLoginKind?.let { kind ->
        WebLoginDialog(
            kind = kind,
            onDismiss = { webLoginKind = null },
            onDone = { credential ->
                if (credential.isBlank()) {
                    vm.toast("没有拿到登录凭证，请确认已登录后再点完成")
                } else {
                    vm.saveAccount(kind, credential)
                    cookies[kind] = credential
                    loginStatus = "${panLabel(kind)}登录成功，登录态已自动回填并保存"
                    loginStatusType = 1
                    webLoginKind = null
                }
            },
            onSwitchPaste = { webLoginKind = null }
        )
    }
}

@Composable
private fun Reveal(index: Int, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay((index * 55L).coerceAtMost(360L))
        shown = true
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(300), label = "revealAlpha")
    val offset by animateDpAsState(if (shown) 0.dp else 12.dp, tween(320), label = "revealOffset")
    Box(Modifier.graphicsLayer { this.alpha = alpha; translationY = offset.toPx() }) { content() }
}

@Composable
private fun PageScaffold(
    landscape: Boolean,
    copy: @Composable () -> Unit,
    body: @Composable () -> Unit
) {
    if (landscape) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                Modifier
                    .weight(0.8f)
                    .verticalScroll(rememberScrollState())
                    .padding(end = 4.dp)
            ) { copy() }
            Spacer(Modifier.width(16.dp))
            Column(
                Modifier
                    .weight(1.2f)
                    .verticalScroll(rememberScrollState())
            ) { body() }
        }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 4.dp)
        ) {
            copy()
            Spacer(Modifier.height(8.dp))
            body()
        }
    }
}

@Composable
private fun CopyBlock(
    eyebrow: String,
    title: String,
    highlight: String,
    lead: String,
    landscape: Boolean,
    centered: Boolean = false
) {
    Column(
        if (centered) Modifier.fillMaxWidth() else Modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(14.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(geziColors.primary)
            )
            Spacer(Modifier.width(6.dp))
            Text(eyebrow, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = geziColors.primary, letterSpacing = 0.6.sp)
        }
        Spacer(Modifier.height(5.dp))
        Text(
            buildAnnotatedTitle(title, highlight),
            fontSize = if (landscape || centered) 20.sp else 21.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 26.sp,
            color = geziColors.textPrimary,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start
        )
        Spacer(Modifier.height(4.dp))
        Text(
            lead,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = geziColors.textSecondary,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            modifier = if (centered) Modifier.widthIn(max = 310.dp) else Modifier
        )
    }
}

@Composable
private fun buildAnnotatedTitle(title: String, highlight: String) = androidx.compose.ui.text.buildAnnotatedString {
    append(title)
    if (highlight.isNotEmpty()) {
        withStyle(androidx.compose.ui.text.SpanStyle(color = geziColors.primary)) { append(highlight) }
    }
}

@Composable
private fun OnCard(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    GeZiCard(modifier = modifier.fillMaxWidth(), padding = padding, content = content)
}

@Composable
private fun CardTitle(icon: ImageVector, title: String, badge: String? = null) {
    val colors = geziColors
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = colors.textTertiary)
        Spacer(Modifier.width(9.dp))
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, modifier = Modifier.weight(1f))
        if (badge != null) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(colors.surfaceSunken)
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(badge, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = colors.textTertiary)
            }
        }
    }
}

@Composable
private fun OnSwitch(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = geziColors
    val bg by animateColorAsState(
        if (checked) colors.primary else colors.borderStrong,
        tween(220), label = "switchBg"
    )
    val thumbOffset by animateDpAsState(if (checked) 17.dp else 3.dp, tween(220), label = "switchThumb")
    Box(
        modifier
            .width(40.dp)
            .height(23.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(bg)
            .clickable { onChange(!checked) }
            .padding(0.dp)
    ) {
        Box(
            Modifier
                .offset(x = thumbOffset, y = 3.dp)
                .size(17.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

@Composable
private fun SwitchRow(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit, topBorder: Boolean = false) {
    val colors = geziColors
    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (topBorder) Modifier.padding(top = 6.dp) else Modifier
            )
    ) {
        if (topBorder) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = 0.7f)))
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { onChange(!checked) }
                .padding(vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                if (hint.isNotEmpty()) {
                    Text(hint, fontSize = 10.sp, lineHeight = 14.sp, color = colors.textTertiary, modifier = Modifier.padding(top = 1.dp))
                }
            }
            OnSwitch(checked, onChange)
        }
    }
}

@Composable
private fun SegControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    blue: Boolean = false
) {
    val colors = geziColors
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceSunken)
            .padding(3.dp)
    ) {
        options.forEachIndexed { index, label ->
            val active = index == selected
            val bg by animateColorAsState(
                if (active) (if (blue) colors.primary else colors.surface) else Color.Transparent,
                tween(200), label = "segBg"
            )
            val fg by animateColorAsState(
                if (active) (if (blue) Color.White else colors.textPrimary) else colors.textTertiary,
                tween(200), label = "segFg"
            )
            Box(
                Modifier
                    .weight(1f)
                    .height(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center
            ) {
                Text(label, fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = fg, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ChipButton(text: String, active: Boolean, onClick: () -> Unit, check: Boolean = false) {
    val colors = geziColors
    val bg by animateColorAsState(if (active) colors.primaryLight else colors.surfaceSunken, tween(200), label = "chipBg")
    val border by animateColorAsState(if (active) colors.primarySoft else colors.border, tween(200), label = "chipBorder")
    val fg by animateColorAsState(if (active) colors.primary else colors.textSecondary, tween(200), label = "chipFg")
    Row(
        Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(9.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (check && active) {
            Icon(Icons.Filled.Check, null, Modifier.size(9.dp), tint = fg)
            Spacer(Modifier.width(3.dp))
        }
        Text(text, fontSize = 10.5.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = fg, maxLines = 1)
    }
}

@Composable
private fun OnStepper(value: Int, min: Int, max: Int, step: Int, onChange: (Int) -> Unit) {
    val colors = geziColors
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceSunken)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { onChange((value - step).coerceIn(min, max)) },
            contentAlignment = Alignment.Center
        ) { Text("−", fontSize = 15.sp, color = colors.textSecondary) }
        Text(
            value.toString(),
            Modifier.widthIn(min = 38.dp),
            fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
            color = colors.textPrimary, textAlign = TextAlign.Center
        )
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { onChange((value + step).coerceIn(min, max)) },
            contentAlignment = Alignment.Center
        ) { Text("+", fontSize = 15.sp, color = colors.textSecondary) }
    }
}

@Composable
private fun StatusLine(text: String, type: Int, modifier: Modifier = Modifier) {
    val colors = geziColors
    val bg = when (type) {
        1 -> Color(0xFF10B981).copy(alpha = 0.10f)
        2 -> colors.dangerLight
        else -> colors.surfaceSunken
    }
    val fg = when (type) {
        1 -> colors.success
        2 -> colors.danger
        else -> colors.textSecondary
    }
    val dot = when (type) {
        1 -> colors.success
        2 -> colors.danger
        else -> colors.textTertiary
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, if (type == 1) colors.success.copy(alpha = 0.3f) else colors.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(7.dp))
        Text(text, fontSize = 10.sp, lineHeight = 14.sp, color = fg, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PreviewStrip(text: String, modifier: Modifier = Modifier, left: String = "ubuntu-24.04.iso") {
    val colors = geziColors
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(colors.surfaceSunken)
            .border(1.dp, colors.border, RoundedCornerShape(11.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(left, fontSize = 10.5.sp, color = colors.textSecondary)
        Text("  →  ", fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = colors.primary)
        Text(text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Page1IntroAppearance(
    landscape: Boolean,
    themeMode: Int,
    onTheme: (Int) -> Unit,
    sizeBase: Int,
    onSize: (Int) -> Unit,
    sound: Boolean,
    onSound: (Boolean) -> Unit,
    updateNotice: Boolean,
    onUpdateNotice: (Boolean) -> Unit
) {
    val colors = geziColors
    PageScaffold(
        landscape = landscape,
        copy = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val infinite = rememberInfiniteTransition(label = "welcome")
                val spin by infinite.animateFloat(
                    initialValue = 0f, targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing)), label = "ringSpin"
                )
                val bob by infinite.animateFloat(
                    initialValue = -3f, targetValue = 3f,
                    animationSpec = infiniteRepeatable(tween(1600), androidx.compose.animation.core.RepeatMode.Reverse), label = "logoBob"
                )
                Box(Modifier.size(if (landscape) 78.dp else 92.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(if (landscape) 72.dp else 86.dp)
                            .clip(CircleShape)
                            .border(1.dp, colors.border, CircleShape)
                    )
                    Box(
                        Modifier
                            .size(if (landscape) 60.dp else 72.dp)
                            .graphicsLayer { rotationZ = -spin * 1.2f }
                            .clip(CircleShape)
                            .border(1.dp, colors.primary.copy(alpha = 0.18f), CircleShape)
                    )
                    GeZiLogo(
                        size = if (landscape) 48.dp else 56.dp,
                        modifier = Modifier.graphicsLayer { translationY = bob }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text("GEZI DOWNLOADER", fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, color = colors.primary, letterSpacing = 1.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    buildAnnotatedTitle("把链接，", "稳稳下完。"),
                    fontSize = if (landscape) 20.sp else 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    "四网盘 · GitHub · 直链 / WebDAV / FTP / SFTP，多线程分片下载，一个应用全搞定。",
                    fontSize = 11.5.sp, lineHeight = 16.5.sp, color = colors.textSecondary, textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 310.dp)
                )
                Spacer(Modifier.height(9.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("四网盘解析" to colors.primary, "分片并发" to colors.primary, "Cookie 包" to colors.success, "完整备份" to colors.warning)
                        .forEach { (label, dot) ->
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(colors.surface)
                                    .border(1.dp, colors.border, RoundedCornerShape(99.dp))
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(5.dp).clip(CircleShape).background(dot))
                                Spacer(Modifier.width(4.dp))
                                Text(label, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary)
                            }
                        }
                }
            }
        },
        body = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Reveal(2) {
                    OnCard(padding = 10.dp) {
                        CardTitle(Icons.Filled.Star, "先挑个顺眼的样子", "外观与显示")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            ThemeOption("浅色", 0, themeMode == 0, Color(0xFFEBEEF5), { onTheme(0) }, Modifier.weight(1f))
                            ThemeOption("深色", 1, themeMode == 1, Color(0xFF1A1D23), { onTheme(1) }, Modifier.weight(1f))
                            ThemeOption("跟随系统", 2, themeMode == 2, Color(0xFF8E9AB5), { onTheme(2) }, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = 0.7f)))
                        Spacer(Modifier.height(7.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("任务大小进制", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Spacer(Modifier.weight(1f))
                            Box(
                                Modifier.clip(RoundedCornerShape(99.dp)).background(colors.primaryLight).padding(horizontal = 7.dp, vertical = 2.dp)
                            ) { Text("仅影响任务显示", fontSize = 9.sp, color = colors.primary, fontWeight = FontWeight.Bold) }
                        }
                        Spacer(Modifier.height(5.dp))
                        SegControl(listOf("1024 进制", "1000 进制", "1024 · iB"), sizeBase, onSize)
                        Spacer(Modifier.height(6.dp))
                        val samples = listOf("1.00 MB" to "KB / MB / GB", "1.05 MB" to "KB / MB / GB · 1000", "1.00 MiB" to "KiB / MiB / GiB")
                        val sample = samples.getOrElse(sizeBase) { samples[0] }
                        PreviewStrip("${sample.first} · ${sample.second}", left = "1,048,576 字节")
                        Spacer(Modifier.height(2.dp))
                        SwitchRow("界面音效", "点击、解析完成与下载完成时的提示音", sound, onSound, topBorder = true)
                        SwitchRow("检查更新提示", "打开关于页时检查新版本，不强制更新", updateNotice, onUpdateNotice, topBorder = true)
                    }
                }
            }
        }
    )
}

@Composable
private fun ThemeOption(label: String, index: Int, active: Boolean, swatch: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = geziColors
    val border by animateColorAsState(if (active) colors.primary else colors.border, tween(220), label = "themeBorder")
    val bg by animateColorAsState(if (active) colors.primaryLight else colors.surfaceSunken, tween(220), label = "themeBg")
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(if (active) 1.5.dp else 1.dp, border, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(29.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (index == 2) Brush.horizontalGradient(listOf(Color(0xFFEBEEF5), Color(0xFF1A1D23)))
                    else Brush.horizontalGradient(listOf(swatch, swatch))
                )
        ) {
            Box(
                Modifier
                    .padding(start = 5.dp, top = 5.dp, end = 5.dp)
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (index == 1) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.9f))
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 10.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = if (active) colors.primary else colors.textSecondary)
    }
}

@Composable
private fun Page2Backup(
    landscape: Boolean,
    importing: Boolean,
    exporting: Boolean,
    backupMsg: String,
    backupMsgType: Int,
    exportDone: Boolean,
    onPick: () -> Unit,
    onExport: () -> Unit
) {
    val colors = geziColors
    PageScaffold(
        landscape = landscape,
        copy = {
            CopyBlock(
                eyebrow = "第 2 步 · 数据备份",
                title = "换机不丢，",
                highlight = "先备个份。",
                lead = "完整备份包含设置、账号、历史、收藏与 GitHub 设置，不含下载任务；自定义编码压缩，带防篡改签名。",
                landscape = landscape
            )
        },
        body = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Reveal(1) {
                    OnCard(padding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val infinite = rememberInfiniteTransition(label = "shield")
                            val spin by infinite.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "orb")
                            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier
                                        .size(72.dp)
                                        .graphicsLayer { rotationZ = spin }
                                        .clip(CircleShape)
                                        .border(1.dp, colors.primary.copy(alpha = 0.35f), CircleShape)
                                )
                                Box(
                                    Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(colors.primary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Filled.Lock, null, Modifier.size(23.dp), tint = Color.White)
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                BackupPoint("设置与外观 · 全部选项", "全部")
                                BackupPoint("登录账号 · 恢复时重新加密", "加密")
                                BackupPoint("历史、收藏与 GitHub 设置", "同步")
                                BackupPoint("不含下载任务，导入不覆盖任务列表", ".gzbk")
                            }
                        }
                    }
                }
                Reveal(2) {
                    OnCard(padding = 12.dp) {
                        CardTitle(Icons.Filled.Refresh, "导入设置包", "一步恢复")
                        SolidButton(
                            if (importing) "校验恢复中…" else "选择设置包并导入",
                            { runCatching { onPick() } },
                            enabled = !importing,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "支持 .gzbk 完整备份；被篡改或损坏的包会被签名校验拒绝，不影响现有数据",
                            fontSize = 9.5.sp, lineHeight = 13.5.sp, color = colors.textTertiary
                        )
                        Spacer(Modifier.height(7.dp))
                        StatusLine(backupMsg, backupMsgType)
                    }
                }
                Reveal(3) {
                    OnCard(padding = 10.dp) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("或者先导出当前设置", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                Text("生成 gezi_full_backup.gzbk，找回文件即可回来导入", fontSize = 9.5.sp, color = colors.textTertiary, modifier = Modifier.padding(top = 1.dp))
                            }
                            SecondaryButton(if (exporting) "导出中…" else "导出当前", onExport, enabled = !exporting, contentPadding = 12.dp)
                        }
                        AnimatedVisibility(visible = exportDone) {
                            Column {
                                Spacer(Modifier.height(7.dp))
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(colors.surfaceSunken)
                                        .border(1.dp, colors.border, RoundedCornerShape(11.dp))
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.size(27.dp).clip(RoundedCornerShape(8.dp)).background(colors.primaryLight),
                                        contentAlignment = Alignment.Center
                                    ) { Icon(Icons.Filled.History, null, Modifier.size(14.dp), tint = colors.primary) }
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("gezi_full_backup.gzbk", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                        Text("已导出到所选位置 · 自定义编码压缩", fontSize = 9.sp, color = colors.textTertiary)
                                    }
                                    Text(
                                        "签名通过", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = colors.success,
                                        modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(colors.success.copy(alpha = 0.12f)).padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun BackupPoint(text: String, tag: String) {
    val colors = geziColors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(15.dp).clip(CircleShape).background(colors.success.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.Check, null, Modifier.size(8.dp), tint = colors.success) }
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 10.sp, color = colors.textSecondary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(tag, fontSize = 8.5.sp, color = colors.textTertiary)
    }
}

@Composable
private fun Page3Download(
    landscape: Boolean,
    concurrent: Int,
    onConcurrent: (Int) -> Unit,
    hddThreads: Int,
    onThreads: (Int) -> Unit,
    maxSpeed: Long,
    onSpeed: (Long) -> Unit,
    dirChoice: String,
    onDir: (String) -> Unit,
    autoClassify: Boolean,
    onAutoClassify: (Boolean) -> Unit,
    categories: Set<String>,
    onCategories: (Set<String>) -> Unit,
    conflictPolicy: Int,
    onConflict: (Int) -> Unit
) {
    val colors = geziColors
    var showTasksDialog by remember { mutableStateOf(false) }
    var showThreadsDialog by remember { mutableStateOf(false) }
    val speedIndex = ONB_SPEED_OPTIONS.indexOfFirst { it.first == maxSpeed }.let { if (it < 0) 0 else it }
    PageScaffold(
        landscape = landscape,
        copy = {
            CopyBlock(
                eyebrow = "第 3 步 · 下载与分类",
                title = "下载怎么跑，",
                highlight = "你说了算。",
                lead = "并发、限速、保存目录与自动分类，都可以在这里先定好；数值可直接点开输入，范围与原设置一致。",
                landscape = landscape
            )
        },
        body = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Reveal(1) {
                    OnCard(padding = 12.dp) {
                        CardTitle(Icons.Filled.PlayCircle, "连接与速度", "随时可改")
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("同时下载任务数", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                Text("可输入 1 – $MAX_CONCURRENT_TASKS 的任意整数", fontSize = 10.sp, color = colors.textTertiary)
                            }
                            SecondaryButton("$concurrent 个", { showTasksDialog = true }, contentPadding = 12.dp)
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = 0.6f)))
                        Row(Modifier.fillMaxWidth().padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("单文件并发上限", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                Text("可输入 1 – $MAX_CHUNK_THREADS 的任意整数，实际取各来源设置与此上限较小值", fontSize = 10.sp, color = colors.textTertiary)
                            }
                            SecondaryButton("$hddThreads 路", { showThreadsDialog = true }, contentPadding = 12.dp)
                        }
                        Spacer(Modifier.height(7.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = 0.6f)))
                        Spacer(Modifier.height(6.dp))
                        Text("全局限速", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        Spacer(Modifier.height(5.dp))
                        GeZiSelect(
                            value = ONB_SPEED_OPTIONS[speedIndex].second,
                            options = ONB_SPEED_OPTIONS.map { it.second },
                            onSelect = { onSpeed(ONB_SPEED_OPTIONS[it].first) },
                            modifier = Modifier.fillMaxWidth(),
                            width = 9999.dp
                        )
                    }
                }
                Reveal(2) {
                    OnCard(padding = 12.dp) {
                        CardTitle(Icons.Filled.Folder, "保存位置与分类")
                        PathChoice(
                            title = "公共目录（推荐）",
                            path = PUBLIC_DIR,
                            selected = dirChoice == "public",
                            onClick = { onDir("public") }
                        )
                        Spacer(Modifier.height(5.dp))
                        PathChoice(
                            title = "应用专属目录",
                            path = "Android/data/com.gezi.downloader/files/GeZiDownloads",
                            selected = dirChoice == "app",
                            onClick = { onDir("app") }
                        )
                        SimRowDivider()
                        SwitchRow(
                            "自动分类",
                            "下载完成后按类型移入子文件夹，缺失自动创建",
                            autoClassify,
                            onAutoClassify
                        )
                        AnimatedVisibility(visible = autoClassify) {
                            Column {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    CATEGORY_ORDER.forEach { cat ->
                                        val on = cat in categories
                                        ChipButton(cat, on, {
                                            val next = categories.toMutableSet()
                                            if (on) next.remove(cat) else next.add(cat)
                                            onCategories(next)
                                        }, check = true)
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                        SimRowDivider()
                        Text("同名文件处理", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        Spacer(Modifier.height(5.dp))
                        SegControl(listOf("自动重命名", "覆盖", "跳过"), conflictPolicy, onConflict)
                        Spacer(Modifier.height(7.dp))
                        val base = if (dirChoice == "public") "Download/GeZi/" else "files/GeZiDownloads/"
                        val tail = if (autoClassify && "安装包" in categories) "安装包/" else ""
                        PreviewStrip(base + tail)
                    }
                }
            }
        }
    )
    if (showTasksDialog) {
        OnboardingNumberDialog(
            title = "同时下载任务数",
            hint = "可输入 1 – $MAX_CONCURRENT_TASKS 的任意整数；任务越多，单任务可用带宽与内存越紧张。",
            current = concurrent,
            range = 1..MAX_CONCURRENT_TASKS,
            presets = ONB_TASK_PRESETS,
            suffix = "个",
            onDismiss = { showTasksDialog = false },
            onConfirm = {
                onConcurrent(it)
                showTasksDialog = false
            }
        )
    }
    if (showThreadsDialog) {
        OnboardingNumberDialog(
            title = "单文件并发上限",
            hint = "可输入 1 – $MAX_CHUNK_THREADS 的任意整数；约等于单文件最多同时开几段，数值越高越吃带宽与内存。",
            current = hddThreads,
            range = 1..MAX_CHUNK_THREADS,
            presets = ONB_THREAD_PRESETS,
            suffix = "路",
            onDismiss = { showThreadsDialog = false },
            onConfirm = {
                onThreads(it)
                showThreadsDialog = false
            }
        )
    }
}

@Composable
private fun OnboardingNumberDialog(
    title: String,
    hint: String,
    current: Int,
    range: IntRange,
    presets: List<Int>,
    suffix: String,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var text by remember(current) { mutableStateOf(current.coerceIn(range.first, range.last).toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null && parsed in range
    GeZiDialog(title, onDismiss, width = 420.dp) {
        TertiaryText(hint)
        Spacer(Modifier.height(10.dp))
        AppTextField(
            value = text,
            onValueChange = { str -> text = str.filter { it.isDigit() }.take(4) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(5.dp))
        TertiaryText(
            if (valid) "当前输入：$text $suffix（范围 ${range.first} – ${range.last}）"
            else "请输入 ${range.first} – ${range.last} 之间的整数"
        )
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { p ->
                GhostButton("$p", { text = p.toString() })
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GhostButton("取消", onDismiss)
            Spacer(Modifier.width(6.dp))
            SolidButton("保存", { if (valid) onConfirm(parsed!!) }, enabled = valid)
        }
    }
}

@Composable
private fun SimRowDivider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(1.dp).background(geziColors.border.copy(alpha = 0.6f)))
}

@Composable
private fun PathChoice(title: String, path: String, selected: Boolean, onClick: () -> Unit) {
    val colors = geziColors
    val bg by animateColorAsState(if (selected) colors.primaryLight else colors.surfaceSunken, tween(220), label = "pathBg")
    val border by animateColorAsState(if (selected) colors.primary else colors.border, tween(220), label = "pathBorder")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, border, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(if (selected) colors.primary else colors.surface),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Folder, null, Modifier.size(15.dp), tint = if (selected) Color.White else colors.textSecondary)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Text(path, fontSize = 9.sp, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
        }
        Box(
            Modifier
                .size(16.dp)
                .clip(CircleShape)
                .border(1.5.dp, if (selected) colors.primary else colors.borderStrong, CircleShape)
                .background(if (selected) colors.primary else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            if (selected) Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
private fun Page4Login(
    landscape: Boolean,
    pan: PanKind,
    onPan: (PanKind) -> Unit,
    cookies: MutableMap<PanKind, String>,
    accounts: List<com.gezi.downloader.store.Account>,
    loginStatus: String,
    loginStatusType: Int,
    onSample: () -> Unit,
    onWebLogin: () -> Unit,
    onSaveCookie: () -> Unit,
    onImportPkg: () -> Unit,
    onExportPkg: () -> Unit
) {
    val colors = geziColors
    val loggedCount = PAN_TABS.count { k -> accounts.any { it.kind == k } }
    val value = cookies[pan].orEmpty()
    val defaultStatus = if (accounts.any { it.kind == pan }) {
        "${panLabel(pan)}已登录 · 校验通过，凭证仅加密保存在本机"
    } else {
        "选择网盘并粘贴 Cookie，或使用内嵌浏览器登录"
    }
    val shownStatus = loginStatus.ifEmpty { defaultStatus }
    val shownType = if (loginStatus.isEmpty() && accounts.any { it.kind == pan }) 1 else loginStatusType

    PageScaffold(
        landscape = landscape,
        copy = {
            CopyBlock(
                eyebrow = "第 4 步 · 登录与 Cookie",
                title = "登录，",
                highlight = "顺手就配好。",
                lead = "先粘 Cookie 也行，或者用内嵌浏览器；也能一次导入 Cookie 包。不登录也能下载直链。",
                landscape = landscape
            )
        },
        body = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Reveal(1) {
                    OnCard(padding = 11.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(colors.primaryLight),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Filled.Lock, null, Modifier.size(13.dp), tint = colors.primary) }
                            Spacer(Modifier.width(7.dp))
                            Text("网盘账号", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Spacer(Modifier.weight(1f))
                            Text(
                                "已登录 $loggedCount/4",
                                fontSize = 9.5.sp, fontWeight = FontWeight.Bold,
                                color = if (loggedCount > 0) colors.success else colors.primary,
                                modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(
                                    if (loggedCount > 0) colors.success.copy(alpha = 0.12f) else colors.primaryLight
                                ).padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.height(7.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            PAN_TABS.forEach { k ->
                                val active = k == pan
                                val logged = accounts.any { it.kind == k }
                                val bg by animateColorAsState(if (active) colors.primaryLight else colors.surfaceSunken, tween(200), label = "panBg")
                                val border = if (active) colors.primarySoft else colors.border
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(bg)
                                        .border(1.dp, border, RoundedCornerShape(10.dp))
                                        .clickable { onPan(k) }
                                        .padding(vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (logged) colors.success else if (active) colors.primary else colors.borderStrong)
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        panShortLabel(k).take(3), fontSize = 10.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) colors.primary else colors.textSecondary
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        AppTextField(
                            value = value,
                            onValueChange = { newValue -> cookies[pan] = newValue },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 66.dp, max = 88.dp),
                            placeholder = "先在此粘贴${panLabel(pan)} Cookie（整行），也可以点下方「内嵌浏览器登录」",
                            singleLine = false,
                            height = 66.dp
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("仅加密保存在本机，不会上传", fontSize = 9.5.sp, color = colors.textTertiary)
                            Spacer(Modifier.weight(1f))
                            Text("${value.length} 字符", fontSize = 9.5.sp, color = colors.textTertiary)
                        }
                        Spacer(Modifier.height(7.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            SecondaryButton("粘贴示例", onSample, contentPadding = 10.dp)
                            Spacer(Modifier.width(5.dp))
                            SecondaryButton("内嵌浏览器", onWebLogin, contentPadding = 10.dp)
                            Spacer(Modifier.weight(1f))
                            SolidButton("保存并校验", onSaveCookie)
                        }
                        Spacer(Modifier.height(7.dp))
                        StatusLine(shownStatus, shownType)
                    }
                }
                Reveal(2) {
                    OnCard(padding = 10.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(colors.primaryLight),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Filled.History, null, Modifier.size(13.dp), tint = colors.primary) }
                            Spacer(Modifier.width(7.dp))
                            Text("Cookie 包", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Spacer(Modifier.weight(1f))
                            Text(
                                "zip 压缩包", fontSize = 9.5.sp, color = colors.textTertiary,
                                modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(colors.surfaceSunken).padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("一次导入多个账号", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                Text("支持导出的 Cookie 包，自动按网盘识别", fontSize = 9.5.sp, color = colors.textTertiary, modifier = Modifier.padding(top = 1.dp))
                            }
                            SecondaryButton("导出", onExportPkg, contentPadding = 10.dp)
                            Spacer(Modifier.width(5.dp))
                            SolidButton("导入 Cookie 包", onImportPkg)
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun Page5Behavior(
    landscape: Boolean,
    maskNotif: Boolean,
    onMask: (Boolean) -> Unit,
    background: Boolean,
    onBackground: (Boolean) -> Unit,
    wifiOnly: Boolean,
    onWifiOnly: (Boolean) -> Unit,
    xunleiRetry: Boolean,
    onXunleiRetry: (Boolean) -> Unit,
    clipEnabled: Boolean,
    onClipEnabled: (Boolean) -> Unit,
    clipAll: Boolean,
    onClipAll: (Boolean) -> Unit,
    clipPan: Boolean,
    onClipPan: (Boolean) -> Unit,
    clipGitHub: Boolean,
    onClipGitHub: (Boolean) -> Unit,
    clipDirect: Boolean,
    onClipDirect: (Boolean) -> Unit,
    demoLink: String,
    onDemo: (String) -> Unit,
    clipAllowed: (String) -> Boolean,
    lockOn: Boolean,
    hadPin: Boolean,
    onLock: (Boolean) -> Unit,
    pin: String,
    onPin: (String) -> Unit
) {
    val colors = geziColors
    val infinite = rememberInfiniteTransition(label = "notif")
    val progress by infinite.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(5200, easing = LinearEasing)),
        label = "notifProgress"
    )
    val pct = 28 + (progress * 68).toInt()
    val demo = when (demoLink) {
        "github" -> Triple("检测到 GitHub 链接，是否下载？", "github.example.com/demo/app", "github")
        "direct" -> Triple("检测到直链，是否下载？", "https://download.example.com/demo-arm64.apk", "direct")
        else -> Triple("检测到链接，是否下载？", "pan.example.com/s/DEMO-0000", "pan")
    }
    val allowed = clipAllowed(demo.third)
    val clipCount = listOf(clipPan, clipGitHub, clipDirect).count { it }

    PageScaffold(
        landscape = landscape,
        copy = {
            CopyBlock(
                eyebrow = "第 5 步 · 下载行为与提醒",
                title = "下载偏好，",
                highlight = "先替你调顺。",
                lead = "后台、WiFi、通知隐私、悬浮窗询问与应用锁，按你的习惯来。",
                landscape = landscape
            )
        },
        body = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Reveal(1) {
                    OnCard(padding = 11.dp) {
                        CardTitle(Icons.Filled.Info, "通知与链接检测", "实时预览")
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(GeZiDimen.cardRadius))
                                .background(colors.surfaceSunken)
                                .border(1.dp, colors.border, RoundedCornerShape(GeZiDimen.cardRadius))
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GeZiLogo(size = 17.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (maskNotif) "鸽子下载" else "鸽子下载 · 1 个任务下载中",
                                    fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary,
                                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text("$pct%", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = colors.primary)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (maskNotif) "后台下载中…" else "ubuntu-24.04.iso · 12.8 MB/s",
                                fontSize = 10.sp, color = colors.textSecondary,
                                modifier = Modifier.padding(start = 23.dp)
                            )
                            Spacer(Modifier.height(5.dp))
                            Box(
                                Modifier
                                    .padding(start = 23.dp)
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(colors.border)
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(0.25f + progress * 0.7f)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(colors.primary)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = if (allowed) 1f else 0.55f }
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surface)
                                .border(1.dp, if (allowed) colors.primarySoft else colors.border, RoundedCornerShape(12.dp))
                                .padding(horizontal = 9.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GeZiLogo(size = 21.dp)
                            Spacer(Modifier.width(7.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (allowed) demo.first else "未勾选该类型，不会弹出询问",
                                    fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (allowed) demo.second else "${demo.second} · 已忽略",
                                    fontSize = 9.sp, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (allowed) {
                                Box(Modifier.clip(RoundedCornerShape(6.dp)).background(colors.surfaceSunken).padding(horizontal = 7.dp, vertical = 4.dp)) {
                                    Text("忽略", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = colors.textSecondary)
                                }
                                Spacer(Modifier.width(4.dp))
                                Box(Modifier.clip(RoundedCornerShape(6.dp)).background(colors.primary).padding(horizontal = 7.dp, vertical = 4.dp)) {
                                    Text("下载", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        SwitchRow("通知隐私模式", "通知栏隐藏具体文件名与任务内容", maskNotif, onMask, topBorder = true)
                        SwitchRow("后台下载", "切到后台继续下载并显示进度通知", background, onBackground, topBorder = true)
                        SwitchRow("仅 WiFi 下载", "移动网络自动暂停，WiFi 恢复后继续", wifiOnly, onWifiOnly, topBorder = true)
                        SwitchRow("迅雷失败自动重试", "自动刷新直链重试直到完成", xunleiRetry, onXunleiRetry, topBorder = true)
                    }
                }
                Reveal(2) {
                    OnCard(padding = 11.dp) {
                        CardTitle(Icons.Filled.Star, "剪贴板悬浮询问", if (clipEnabled) "已开启" else "已关闭")
                        SwitchRow("检测到链接时询问是否下载", "应用在前台检测剪贴板，在顶部弹出询问卡片", clipEnabled, onClipEnabled)
                        AnimatedVisibility(visible = clipEnabled) {
                            Column {
                                Spacer(Modifier.height(3.dp))
                                Text("生效类型（可多选）", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = colors.textTertiary)
                                Spacer(Modifier.height(5.dp))
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    ChipButton("全部有效链接", clipAll, { onClipAll(!clipAll) })
                                    ChipButton("网盘分享", clipPan && !clipAll, { onClipPan(!clipPan) }, check = true)
                                    ChipButton("GitHub", clipGitHub && !clipAll, { onClipGitHub(!clipGitHub) }, check = true)
                                    ChipButton("直链", clipDirect && !clipAll, { onClipDirect(!clipDirect) }, check = true)
                                }
                                if (clipAll) {
                                    Text("已勾选全部有效链接，忽略下方细分", fontSize = 9.sp, color = colors.textTertiary, modifier = Modifier.padding(top = 3.dp))
                                } else if (clipCount == 0) {
                                    Text("尚未勾选任何类型，不会弹出询问", fontSize = 9.sp, color = colors.warning, modifier = Modifier.padding(top = 3.dp))
                                }
                                Spacer(Modifier.height(6.dp))
                                Text("点击示例链接试试", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = colors.textTertiary)
                                Spacer(Modifier.height(5.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    ChipButton("夸克分享", demoLink == "pan", { onDemo("pan") })
                                    ChipButton("GitHub 仓库", demoLink == "github", { onDemo("github") })
                                    ChipButton("直链", demoLink == "direct", { onDemo("direct") })
                                }
                                Spacer(Modifier.height(4.dp))
                            }
                        }
                        SimRowDivider()
                        SwitchRow(
                            "应用锁",
                            when {
                                lockOn && hadPin -> "已开启；关闭将清除现有 PIN，输入新 PIN 可修改"
                                lockOn -> "启动或切回前台时需要验证，支持 4–6 位数字 PIN"
                                hadPin -> "现有应用锁已打开；关闭将在保存时清除原 PIN"
                                else -> "启动或切回前台时需要验证"
                            },
                            lockOn,
                            onLock
                        )
                        AnimatedVisibility(visible = lockOn) {
                            Row(
                                Modifier.fillMaxWidth().padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppTextField(
                                    value = pin,
                                    onValueChange = onPin,
                                    modifier = Modifier.width(126.dp),
                                    placeholder = "4–6 位 PIN"
                                )
                                Spacer(Modifier.width(8.dp))
                                val pinText = when {
                                    pin.length in 4..6 -> "PIN 已设置（加盐哈希保存）"
                                    pin.isNotEmpty() && pin.length < 4 -> "还需至少 ${4 - pin.length} 位数字"
                                    hadPin -> "留空保留原 PIN，输入 4–6 位可修改"
                                    else -> "请输入 4–6 位数字"
                                }
                                Text(
                                    pinText,
                                    fontSize = 10.sp,
                                    color = if (pin.length in 4..6) colors.success else colors.textTertiary
                                )
                            }
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun Page6Summary(
    landscape: Boolean,
    rows: List<Pair<String, String>>
) {
    val colors = geziColors
    PageScaffold(
        landscape = landscape,
        copy = {
            CopyBlock(
                eyebrow = "第 6 步 · 汇总与完成",
                title = "你的选择，",
                highlight = "已经就位。",
                lead = "确认一下刚刚的设置；点击底部按钮保存并进入下载页，之后可在「关于」页重新查看引导。",
                landscape = landscape
            )
        },
        body = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Reveal(1) {
                    OnCard(padding = 12.dp) {
                        CardTitle(Icons.Filled.Info, "刚刚的设置", "实时汇总")
                        rows.forEachIndexed { i, (k, v) ->
                            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = 0.55f)))
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(k, fontSize = 10.5.sp, color = colors.textTertiary, modifier = Modifier.width(76.dp))
                                Text(
                                    v, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary,
                                    modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                Reveal(2) {
                    Text(
                        "引导完成后不会自动再次弹出，但随时可在「关于」页重新打开这份引导",
                        fontSize = 10.sp, color = colors.textTertiary, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    )
                }
            }
        }
    )
}

@Composable
private fun FinishOverlay(vm: GeZiViewModel) {
    val colors = geziColors
    val anim = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        anim.snapTo(0f)
        anim.animateTo(1f, tween(900, easing = LinearEasing))
    }
    val particles = remember {
        List(46) {
            val angle = it * 137.5f
            Particle(
                x = (it * 37 % 100) / 100f,
                color = listOf(
                    Color(0xFF4F6BED), Color(0xFF4F6BED), Color(0xFF10B981),
                    Color(0xFFF59E0B), Color(0xFFEF4444), Color(0xFF93AEFF)
                )[it % 6],
                delay = (it % 7) * 0.04f,
                size = 6f + (it % 4) * 2f,
                drift = cos(angle * PI / 180.0).toFloat() * 36f
            )
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(colors.appBg.copy(alpha = 0.78f))
            .clickable(enabled = false) {},
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = anim.value
            particles.forEach { p ->
                val local = ((t - p.delay) / (1f - p.delay)).coerceIn(0f, 1f)
                if (local > 0f) {
                    val y = size.height * (0.15f + p.x * 0.3f) + local * size.height * 0.7f
                    val x = size.width * p.x + p.drift * local
                    drawRect(
                        color = p.color.copy(alpha = (1f - local).coerceIn(0f, 1f)),
                        topLeft = Offset(x, y),
                        size = Size(p.size, p.size * 1.6f)
                    )
                }
            }
        }
        Column(
            Modifier
                .clip(RoundedCornerShape(GeZiDimen.cardRadius))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(GeZiDimen.cardRadius))
                .padding(horizontal = 28.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            GeZiLogo(size = 48.dp)
            Spacer(Modifier.height(10.dp))
            Text("设置已保存", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text("引导完成，可在「关于」页重新查看", fontSize = 11.sp, color = colors.textTertiary)
        }
    }
}

private data class Particle(
    val x: Float,
    val color: Color,
    val delay: Float,
    val size: Float,
    val drift: Float
)
