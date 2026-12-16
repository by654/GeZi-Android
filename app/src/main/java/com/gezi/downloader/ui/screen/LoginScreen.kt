package com.gezi.downloader.ui.screen

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

@Composable
fun LoginScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val accounts by vm.accounts.collectAsState()
    val status by vm.accountStatus.collectAsState()
    val space by vm.space.collectAsState()

    var activePan by remember { mutableStateOf<PanKind?>(null) }
    var loginMethod by remember { mutableStateOf(0) }
    var accountListPan by remember { mutableStateOf<PanKind?>(null) }

    LaunchedEffect(Unit) { vm.validateAllAccounts() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = when {
            maxWidth >= 900.dp -> 4
            maxWidth >= 620.dp -> 2
            else -> 1
        }
        val pad = if (maxWidth < 560.dp) GeZiDimen.pagePaddingCompact else GeZiDimen.pagePadding

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = pad, vertical = pad)
        ) {
            PageTitle("登录")
            TertiaryText(
                "登录后可浏览「我的网盘」、转存分享文件；不登录也能用直链下载",
                Modifier.padding(top = 3.dp)
            )
            Spacer(Modifier.height(16.dp))

            GeZiCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "网盘账号", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary, modifier = Modifier.weight(1f)
                    )
                    GhostButton("导出 Cookie", { vm.exportCookies() })
                }
                TertiaryText(
                    "四家可同时登录。登录失败可以重试，或点「登录账号」换一种方式。凭证只加密存在本机，不外传。",
                    Modifier.padding(top = 8.dp)
                )
            }
            Spacer(Modifier.height(12.dp))

            val kindRows = PanKind.driveKinds.chunked(columns)
            kindRows.forEach { rowKinds ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowKinds.forEach { kind ->
                        val account = accounts.firstOrNull { it.kind == kind }
                        PanCard(
                            kind = kind,
                            account = account,
                            status = if (account == null) "未登录"
                            else (status[kind] ?: account.nickname.ifEmpty { "已登录" }),
                            space = space[kind],
                            modifier = Modifier.weight(1f),
                            onLogin = {
                                activePan = kind
                                loginMethod = 0
                            },
                            onAccounts = { accountListPan = kind },
                            onRemove = { account?.let { vm.removeAccount(it) } }
                        )
                    }
                    repeat(columns - rowKinds.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            Spacer(Modifier.height(6.dp))
            TipCard("提示：夸克 / UC / 迅雷都用「网页登录」最省事（迅雷会自动抓取登录记录）；阿里需要粘贴 refresh_token。凭证仅加密保存在本机。")
        }
    }

    activePan?.let { pan ->
        LoginDialog(
            vm = vm,
            kind = pan,
            method = loginMethod,
            onMethod = { loginMethod = it },
            onDismiss = { activePan = null }
        )
    }

    accountListPan?.let { pan ->
        AccountListDialog(
            vm = vm,
            kind = pan,
            onDismiss = { accountListPan = null }
        )
    }
}

@Composable
private fun PanCard(
    kind: PanKind,
    account: com.gezi.downloader.store.Account?,
    status: String,
    space: com.gezi.downloader.core.PanSpaceInfo?,
    modifier: Modifier = Modifier,
    onLogin: () -> Unit,
    onAccounts: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = geziColors
    val loggedIn = account != null && status != "登录态失效" && status != "未登录"
    GeZiCard(modifier, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(panLabel(kind), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Spacer(Modifier.weight(1f))
            Text(
                status,
                fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                color = if (loggedIn) colors.success else colors.textTertiary,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(4.dp))
        TertiaryText(
            when (kind) {
                PanKind.Quark -> "扫码或内嵌登录"
                PanKind.Uc -> "内嵌登录或粘贴 Cookie"
                PanKind.Aliyun -> "粘贴 refresh_token"
                PanKind.Xunlei -> "扫码 / 网页登录（自动抓取）"
                PanKind.GitHub -> "GitHub 无需登录"
                PanKind.Direct -> "直链下载无需登录"
                PanKind.Ftp -> "FTP 下载无需登录"
                PanKind.Sftp -> "SFTP 下载无需登录"
            }
        )

        if (account != null && space != null && space.total > 0) {
            Spacer(Modifier.height(10.dp))
            CapacityBar(space.used, space.total)
            Spacer(Modifier.height(5.dp))
            MonoText("${formatSize(space.used)} / ${formatSize(space.total)}", size = 10)
        }

        Spacer(Modifier.height(10.dp))
        SecondaryButton("账号列表", onAccounts, Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        Row {
            SecondaryButton(
                if (account == null) "登录账号" else "重新登录",
                onLogin, Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            GhostButton(
                if (account == null) "导入凭证" else "注销",
                {
                    if (account == null) onLogin() else onRemove()
                },
                Modifier.width(78.dp)
            )
        }
    }
}

@Composable
private fun LoginDialog(
    vm: GeZiViewModel,
    kind: PanKind,
    method: Int,
    onMethod: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = geziColors
    val context = LocalContext.current
    var pasted by remember { mutableStateOf("") }
    var qrResult by remember { mutableStateOf("") }

    val qrLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            qrResult = decodeQrFromUri(context, uri) ?: "未能识别二维码"
            if (qrResult.startsWith("http") || qrResult.contains("pan.")) {
                vm.setInput(qrResult)
                vm.toast("已识别链接，请到「下载」页解析")
            }
        }
    }

    val methods = listOf("扫码 / 网页登录", "粘贴凭证", "扫码识别")
    val current = method.coerceIn(0, methods.lastIndex)

    if (current == 0) {
        WebLoginDialog(
            kind = kind,
            onDismiss = onDismiss,
            onDone = { credential ->
                if (credential.isBlank()) {
                    vm.toast("没有拿到登录凭证，请确认已登录后再点完成")
                } else {
                    vm.saveAccount(kind, credential)
                    onDismiss()
                }
            },
            onSwitchPaste = { onMethod(1) }
        )
        return
    }

    GeZiDialog("登录 ${panLabel(kind)}", onDismiss, width = 520.dp) {
        Segmented(methods, current, onMethod)
        Spacer(Modifier.height(14.dp))

        if (methods[current] == "扫码识别") {
            TertiaryText("从相册选择分享二维码图片，识别出的链接会填到下载页。")
            Spacer(Modifier.height(12.dp))
            SecondaryButton("选择图片", { qrLauncher.launch("image/*") }, icon = Icons.Filled.QrCodeScanner)
            if (qrResult.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(GeZiDimen.inputRadius))
                        .background(colors.surfaceSunken)
                        .padding(10.dp)
                ) {
                    Text(qrResult, fontSize = 12.sp, color = colors.textSecondary)
                }
            }
        } else {
            TertiaryText(
                when (kind) {
                    PanKind.Quark ->
                        "在浏览器登录 pan.quark.cn 后，按 F12 → Network → 复制任意请求的 Cookie 整行粘贴。"
                    PanKind.Uc ->
                        "在浏览器登录 drive.uc.cn 后，复制请求头里的 Cookie 整行粘贴。"
                    PanKind.Aliyun ->
                        "需 refresh_token。可用官方开放接口换取，或从旧设备导出后粘贴。"
                    PanKind.Xunlei ->
                        "推荐用「扫码 / 网页登录」让 App 自动抓取（含设备号与验证码种子）。\n" +
                            "也可粘贴别处导出的 xlrec:… 记录；单独粘贴 a1. 开头的 refresh_token 通常无效——" +
                            "它和浏览器设备号绑定，且用一次就轮换。"
                    PanKind.GitHub -> "GitHub 无需登录，直接到「GitHub」页粘贴仓库或 Release 链接。"
                    PanKind.Direct -> "直链下载无需登录，直接在「下载 → 直链」粘贴链接即可。"
                    PanKind.Ftp -> "FTP 下载无需登录，直接在「下载 → 直链」粘贴 ftp:// 地址。"
                    PanKind.Sftp -> "SFTP 下载无需登录，直接在「下载 → 直链」粘贴 sftp:// 地址。"
                }
            )
            Spacer(Modifier.height(12.dp))
            val pasteScroll = rememberScrollState()
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 170.dp)
                    .verticalScroll(pasteScroll)
            ) {
                AppTextField(
                    pasted, { pasted = it },
                    Modifier.fillMaxWidth().heightIn(min = 90.dp),
                    placeholder = "粘贴到这里",
                    singleLine = false
                )
            }
            Spacer(Modifier.height(6.dp))
            TertiaryText("内容较长时窗口内可上下滑动；已捕获 ${pasted.length} 字符")
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", onDismiss)
                Spacer(Modifier.width(6.dp))
                SolidButton(
                    "保存并校验",
                    {
                        if (pasted.isBlank()) {
                            vm.toast("内容不能为空")
                        } else {
                            vm.saveAccount(kind, pasted.trim())
                            onDismiss()
                        }
                    },
                    icon = Icons.Filled.ContentPaste
                )
            }
        }
    }
}

@Composable
private fun AccountListDialog(vm: GeZiViewModel, kind: PanKind, onDismiss: () -> Unit) {
    val accounts by vm.accounts.collectAsState()
    val status by vm.accountStatus.collectAsState()
    val list = accounts.filter { it.kind == kind }
    GeZiDialog("${panLabel(kind)}账号", onDismiss, width = 520.dp) {
        if (list.isEmpty()) {
            EmptyState("还没有登录", "点「登录账号」绑定一个", Icons.Filled.AccountCircle)
        } else {
            TertiaryText("同一网盘可以保存多个账号，点一下切换为当前使用账号。")
            Spacer(Modifier.height(10.dp))
            Column(Modifier.heightIn(max = 380.dp)) {
                list.forEach { account ->
                    val active = vm.isActiveAccount(account)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
                            .clickable {
                                vm.setActiveAccount(account)
                            }
                            .padding(vertical = 9.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(account.displayName, 32.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    account.displayName,
                                    fontSize = 13.5.sp, color = geziColors.textPrimary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                if (active) {
                                    Spacer(Modifier.width(6.dp))
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
                                            .background(geziColors.primaryLight)
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            "当前", fontSize = 10.sp,
                                            color = geziColors.primary, fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            TertiaryText(
                                listOf(
                                    if (active) (status[kind] ?: "") else "点击切换",
                                    maskId(account.accountId)
                                ).filter { it.isNotEmpty() }.joinToString(" · "),
                                Modifier.padding(top = 2.dp)
                            )
                        }
                        IconActionButton(
                            Icons.Filled.Delete, { vm.removeAccount(account) },
                            contentDescription = "移除", size = 30.dp
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                SecondaryButton("重新校验", {
                    vm.toast("正在校验…")
                    vm.validateAllAccounts()
                }, icon = Icons.Filled.VerifiedUser)
            }
        }
    }
}

private fun maskId(id: String): String =
    if (id.length <= 4) "" else id.take(3) + "****" + id.takeLast(2)

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebLoginDialog(
    kind: PanKind,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
    onSwitchPaste: () -> Unit
) {
    val homeUrl = when (kind) {
        PanKind.Quark -> "https://pan.quark.cn/"
        PanKind.Uc -> "https://drive.uc.cn/"
        PanKind.Aliyun -> "https://www.alipan.com/sign/in"
        PanKind.Xunlei -> "https://pan.xunlei.com/login"
        PanKind.GitHub -> "https://github.com/"
        PanKind.Direct -> "https://example.com/"
        PanKind.Ftp -> "https://example.com/"
        PanKind.Sftp -> "https://example.com/"
    }
    var cookie by remember { mutableStateOf("") }
    var jsDump by remember { mutableStateOf("") }
    var xlRecord by remember { mutableStateOf("") }
    var xlCaptcha by remember { mutableStateOf("") }
    val webRef = remember(kind) { arrayOfNulls<WebView>(1) }
    var loadingText by remember { mutableStateOf("正在加载电脑版登录页…") }
    val retryCount = remember(kind) { intArrayOf(0) }
    val checkSeq = remember(kind) { intArrayOf(0) }
    val mobileMode = remember(kind) { intArrayOf(0) }
    val uaHolder = remember(kind) { arrayOf(PC_WEB_UA) }
    val credential = remember(kind, cookie, jsDump, xlRecord) {
        if (kind == PanKind.Xunlei && xlRecord.isNotEmpty()) xlRecord
        else extractCredential(kind, cookie, jsDump)
    }

    LaunchedEffect(credential) {
        val text = credential
        if (!text.isNullOrEmpty() && xunleiRecordReady(kind, text)) onDone(text)
    }

    LaunchedEffect(kind) {
        if (kind != PanKind.Xunlei) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(1200)
            val w = webRef[0] ?: continue
            w.evaluateJavascript(JS_XUNLEI_CAPTCHA) { c ->
                val cap = (c ?: "").trim().trim('"')
                if (cap.length > 20) xlCaptcha = cap
            }
            w.evaluateJavascript(JS_XUNLEI_RECORD) { res ->
                val text = (res ?: "").trim().trim('"')
                if (text.startsWith("xlrec:")) {
                    val merged = mergeCaptcha(text, xlCaptcha)
                    if (merged != xlRecord) {
                        xlRecord = merged
                        val parts = merged.removePrefix("xlrec:").split("|")
                        com.gezi.downloader.util.LogStore.i(
                            "WebView",
                            "[迅雷] 已捕获登录记录：access ${parts.getOrNull(0)?.length ?: 0} 字符，" +
                                "refresh ${if (parts.getOrNull(1).isNullOrEmpty()) "无" else "有"}，" +
                                "device ${if (parts.getOrNull(3).isNullOrEmpty()) "无" else "有"}，" +
                                "captcha ${if (parts.getOrNull(4).isNullOrEmpty()) "无" else "有"}"
                        )
                    }
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(geziColors.surface)
                .padding(top = 10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${panLabel(kind)} · 扫码 / 网页登录",
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    color = geziColors.textPrimary, modifier = Modifier.weight(1f)
                )
                GhostButton("粘贴方式", onSwitchPaste)
                Spacer(Modifier.width(4.dp))
                GhostButton("取消", onDismiss)
                Spacer(Modifier.width(4.dp))
                SolidButton("完成", {
                    val picked = credential ?: xlRecord.ifEmpty { cookie.ifEmpty { jsDump } }
                    if (xunleiRecordReady(kind, picked)) {
                        onDone(picked)
                    } else {
                        loadingText = "正在读取验证码种子，请再等一两秒…"
                    }
                })
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(geziColors.surfaceSunken)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webRef[0] = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            val realUa = desktopUaFrom(
                                settings.userAgentString ?: WebSettings.getDefaultUserAgent(ctx)
                            )
                            uaHolder[0] = realUa
                            settings.userAgentString = realUa
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.setSupportZoom(true)
                            settings.builtInZoomControls = false
                            settings.displayZoomControls = false
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.setSupportMultipleWindows(false)
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            settings.cacheMode = WebSettings.LOAD_DEFAULT
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            WebStorage.getInstance().deleteAllData()
                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(msg: android.webkit.ConsoleMessage): Boolean {
                                    com.gezi.downloader.util.LogStore.w(
                                        "WebView",
                                        "[${panShortLabel(kind)}] ${msg.message()} @${msg.sourceId()}:${msg.lineNumber()}"
                                    )
                                    return true
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    if (mobileMode[0] == 0) {
                                        val dpi = view?.resources?.displayMetrics?.density ?: 0f
                                        val cssWidth = if (dpi > 0f && view != null) view.width / dpi else 360f
                                        val scale = (cssWidth / 980f).coerceIn(0.2f, 1f)
                                        view?.evaluateJavascript(desktopViewportJs(980, scale), null)
                                        view?.setInitialScale((scale * 100).toInt())
                                    }
                                    cookie = CookieManager.getInstance().getCookie(homeUrl) ?: ""
                                    view?.evaluateJavascript(JS_DUMP) { result ->
                                        jsDump = (result ?: "").replace("\\\"", "\"")
                                    }
                                    if (kind == PanKind.Xunlei) {
                                        view?.evaluateJavascript(JS_XUNLEI_RECORD) { res ->
                                            val text = (res ?: "").trim().trim('"')
                                            if (text.startsWith("xlrec:")) {
                                                xlRecord = mergeCaptcha(text, xlCaptcha)
                                            }
                                        }
                                    }
                                    val seq = ++checkSeq[0]
                                    view?.postDelayed({
                                        if (seq == checkSeq[0]) {
                                            view.evaluateJavascript(JS_PAGE_OK) { raw ->
                                                val ok = raw?.trim()?.trim('"') != "0"
                                                if (ok) {
                                                    loadingText = ""
                                                } else if (retryCount[0] < 3) {
                                                    val n = retryCount[0]
                                                    retryCount[0] = n + 1
                                                    view.evaluateJavascript(JS_PAGE_DIAG) { diag ->
                                                        com.gezi.downloader.util.LogStore.w(
                                                            "WebView",
                                                            "[${panShortLabel(kind)}] 空白页诊断 #$n：$diag"
                                                        )
                                                    }
                                                    when (n) {
                                                        0 -> {
                                                            loadingText = "页面为空，正在重新加载…"
                                                            view.reload()
                                                        }
                                                        1 -> {
                                                            loadingText = "电脑版页面未渲染，正在重试…"
                                                            view.settings.userAgentString = uaHolder[0]
                                                            view.reload()
                                                        }
                                                        else -> {
                                                            loadingText = "电脑版页面加载失败，已切换兼容模式…"
                                                            mobileMode[0] = 1
                                                            view.settings.userAgentString = MOBILE_WEB_UA
                                                            view.setInitialScale(100)
                                                            view.settings.loadWithOverviewMode = true
                                                            view.settings.useWideViewPort = true
                                                            view.loadUrl(homeUrl)
                                                        }
                                                    }
                                                } else {
                                                    loadingText = "页面加载异常，可点「粘贴方式」改用 Cookie 登录"
                                                }
                                            }
                                        }
                                    }, 3000L)
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    if (retryCount[0] == 0) loadingText = "正在加载电脑版登录页…"
                                    view?.evaluateJavascript(JS_DESKTOP_ENV, null)
                                    if (mobileMode[0] == 0) {
                                        view?.evaluateJavascript(JS_UA_CH_DESKTOP, null)
                                    }
                                    if (kind == PanKind.Xunlei) {
                                        view?.evaluateJavascript(JS_XUNLEI_CAPTCHA_SPY, null)
                                    }
                                }
                            }
                            val cm = CookieManager.getInstance()
                            cm.removeAllCookies(null)
                            cm.flush()
                            val entryUrl = homeUrl
                            postDelayed({ loadUrl(entryUrl) }, 300L)
                        }
                    }
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TertiaryText(
                    when {
                        credential != null -> "已识别登录状态，正在保存账号…"
                        loadingText.isNotEmpty() -> loadingText
                        cookie.isEmpty() -> "用手机 App 扫描页面上的二维码，或在页面内登录（可双指放大页面）"
                        else -> "等待扫码确认…（已捕获 ${cookie.length} 字符 Cookie）"
                    },
                    Modifier.weight(1f)
                )
            }
        }
    }
}

private const val JS_XUNLEI_CAPTCHA =
    "(function(){try{return window.__geziCap||'';}catch(e){return '';}})()"

private const val JS_XUNLEI_CAPTCHA_SPY =
    "(function(){if(window.__geziSpy)return;window.__geziSpy=1;" +
        "function rec(u,h){try{u=''+u;if(u.indexOf('api-pan')<0)return;" +
        "for(var k in h){if((''+k).toLowerCase()==='x-captcha-token'){window.__geziCap=''+h[k];}}}catch(e){}}" +
        "try{var of=window.fetch;window.fetch=function(i,o){try{var u=(typeof i==='string')?i:(i&&i.url);" +
        "var h={};(o&&o.headers)?((o.headers.forEach)?o.headers.forEach(function(v,k){h[k]=v;}):(h=o.headers)):0;" +
        "rec(u,h);}catch(e){}return of.apply(this,arguments);};}catch(e){}" +
        "try{var os=XMLHttpRequest.prototype.setRequestHeader;" +
        "XMLHttpRequest.prototype.setRequestHeader=function(k,v){try{this.__h=this.__h||{};this.__h[k]=v;}catch(e){}" +
        "return os.apply(this,arguments);};" +
        "var oo=XMLHttpRequest.prototype.open;" +
        "XMLHttpRequest.prototype.open=function(m,u){try{var self=this;self.__u=u;" +
        "self.addEventListener('send',function(){rec(self.__u,self.__h||{});});}catch(e){}" +
        "return oo.apply(this,arguments);};}catch(e){}})()"

private const val JS_DUMP =
    "(function(){try{var o={};for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);o[k]=localStorage.getItem(k);}return JSON.stringify(o);}catch(e){return '{}';}})()"

private const val JS_XUNLEI_RECORD =
    "(function(){try{" +
        "var CID='Xqp0kJBXWhwaTpB6';" +
        "function g(k){var v=null;try{v=localStorage.getItem(k);}catch(e){}" +
        "if(v)return v;try{v=sessionStorage.getItem(k);}catch(e){}return v;}" +
        "function ks(){var o=[];try{for(var i=0;i<localStorage.length;i++)o.push(localStorage.key(i));}catch(e){}" +
        "try{for(var j=0;j<sessionStorage.length;j++)o.push(sessionStorage.key(j));}catch(e){}return o;}" +
        "function po(v){if(!v||typeof v!=='string')return null;try{var o=JSON.parse(v);" +
        "return (o&&typeof o==='object')?o:null;}catch(e){return null;}}" +
        "function has(o){return !!(o&&(o.access_token||o.accessToken||o.token));}" +
        "function deep(o,d){if(!o||d>4)return null;" +
        "if(typeof o==='string'){var p=po(o);return p?deep(p,d+1):null;}" +
        "if(Object.prototype.toString.call(o)==='[object Array]'){for(var i=0;i<o.length;i++){" +
        "var r=deep(o[i],d+1);if(has(r))return r;}return null;}" +
        "if(typeof o!=='object')return null;if(has(o))return o;" +
        "var n=['credentials','token','data','auth','value'];" +
        "for(var k=0;k<n.length;k++){if(o[n[k]]){var r2=deep(o[n[k]],d+1);if(has(r2))return r2;}}" +
        "return null;}" +
        "function s(o,ns){for(var i=0;i<ns.length;i++){var v=o[ns[i]];" +
        "if(typeof v==='string'&&v.trim())return v.trim();}return '';}" +
        "function ok(t){if(!t||typeof t!=='string')return '';t=t.trim();" +
        "if(t.length<16)return '';if(t==='null'||t==='undefined')return '';return t;}" +
        "var sub=g('current_sub')||'';" +
        "var cd=[];if(sub)cd.push('credentials_'+CID+'@'+sub);cd.push('credentials_'+CID);" +
        "var o=null;for(var i=0;i<cd.length;i++){var p=deep(po(g(cd[i])),0);if(has(p)){o=p;break;}}" +
        "if(!o){var ak=ks();for(var j=0;j<ak.length;j++){var kk=(''+ak[j]).toLowerCase();" +
        "if(kk.indexOf('credential')<0&&kk.indexOf('xunlei')<0)continue;" +
        "var p2=deep(po(g(ak[j])),0);if(has(p2)){o=p2;break;}}}" +
        "if(!o)return '';" +
        "var at=ok(s(o,['access_token','accessToken','token']));if(!at)return '';" +
        "var rt=ok(s(o,['refresh_token','refreshToken']));" +
        "var sb=s(o,['sub'])||sub;" +
        "var cap='';try{var ck=['captcha_'+CID];var cks=ks();" +
        "for(var q=0;q<cks.length;q++){var qk=''+cks[q];if(qk.lastIndexOf('captcha_',0)===0)ck.push(qk);}" +
        "for(var r=0;r<ck.length&&!cap;r++){var c=po(g(ck[r]));if(c&&c.token){" +
        "var ex=c.expires_at?Date.parse(c.expires_at):0;if(!ex||ex>Date.now())cap=ok(''+c.token);}}}catch(e){}" +
        "var dev='';try{var dv=g('deviceid');if(dv)dev=ok(''+dv);}catch(e){}" +
        "if(!dev){try{var cs=(''+document.cookie).split(';');for(var m=0;m<cs.length;m++){" +
        "var d=cs[m].trim();if(d.indexOf('deviceid=')===0){dev=ok(d.substring(9));break;}}}catch(e){}}" +
        "return 'xlrec:'+[at,rt,sb,dev,cap].join('|');" +
        "}catch(e){return '';}})()"

private fun desktopViewportJs(width: Int, scale: Float): String {
    val s = "%.3f".format(scale)
    return "(function(){try{" +
        "var c='width=$width, initial-scale=$s, minimum-scale=0.2, maximum-scale=3, user-scalable=yes';" +
        "var m=document.querySelector('meta[name=viewport]');" +
        "if(m){m.setAttribute('content',c);}else{" +
        "var e=document.createElement('meta');e.name='viewport';e.content=c;" +
        "if(document.head){document.head.appendChild(e);}}}" +
        "catch(x){}})()"
}

private const val JS_PAGE_OK =
    "(function(){try{var b=document.body||{};" +
        "var t=String(b.innerText||'').length;" +
        "var n=document.querySelectorAll('input,canvas,iframe').length;" +
        "return (t<120&&n===0)?'0':'1';}catch(e){return '1';}})()"

private const val JS_PAGE_DIAG =
    "(function(){try{var dm='na';try{document.domain='xunlei.com';dm='ok';}catch(e){dm='err:'+e.message;}" +
        "return JSON.stringify({" +
        "u:String(location.href).slice(0,100)," +
        "r:String(document.readyState)," +
        "t:document.body?String(document.body.innerText).length:-1," +
        "h:document.body?document.body.innerHTML.length:-1," +
        "dm:dm," +
        "ch:!!window.chrome," +
        "app:(function(){var a=document.querySelector('#app,#root,.app');return a?a.children.length:-1;})()," +
        "res:(performance.getEntriesByType?performance.getEntriesByType('resource').length:-1)," +
        "b:document.body?String(document.body.innerHTML).slice(0,300):''" +
        "});}catch(e){return 'diag-fail:'+e;}})()"

private const val MOBILE_WEB_UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

private const val PC_WEB_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

private fun desktopUaFrom(defaultUa: String): String {
    val ver = Regex("Chrome/([0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+)").find(defaultUa)
        ?.groupValues?.getOrNull(1)
        ?: "120.0.0.0"
    return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/$ver Safari/537.36"
}

private const val JS_UA_CH_DESKTOP =
    "(function(){try{" +
        "var b=[{brand:'Chromium',version:'147'},{brand:'Google Chrome',version:'147'}," +
        "{brand:'Not?A_Brand',version:'24'}];" +
        "var d={brands:b,mobile:false,platform:'Windows'," +
        "getHighEntropyValues:function(){return Promise.resolve({brands:b,mobile:false," +
        "platform:'Windows',platformVersion:'10.0.0',architecture:'x86',bitness:'64',model:''," +
        "uaFullVersion:'147.0.0.0',fullVersionList:b,wow64:false});}," +
        "toJSON:function(){return {brands:b,mobile:false,platform:'Windows'};}};" +
        "Object.defineProperty(navigator,'userAgentData',{configurable:true,get:function(){return d;}});" +
        "Object.defineProperty(navigator,'platform',{configurable:true,get:function(){return 'Win32';}});" +
        "Object.defineProperty(navigator,'maxTouchPoints',{configurable:true,get:function(){return 0;}});" +
        "}catch(e){}})()"

private const val JS_DESKTOP_ENV =
    "(function(){try{if(!window.chrome){window.chrome={};}" +
        "var c=window.chrome;if(!c.app){c.app={isInstalled:false};}" +
        "if(!c.runtime){c.runtime={};}" +
        "if(!c.csi){c.csi=function(){return {};};}" +
        "if(!c.loadTimes){c.loadTimes=function(){return {};};}" +
        "}catch(e){}try{Object.defineProperty(navigator,'webdriver',{get:function(){return false;}});}catch(e){}" +
        "try{window.addEventListener('error',function(e){" +
        "console.error('PAGEERR '+(e.message||'')+' @'+(e.filename||'')+':'+(e.lineno||0));},true);" +
        "window.addEventListener('unhandledrejection',function(e){" +
        "var r=e.reason;console.error('PROMISEERR '+(r&&(r.stack||r.message)||r));});}catch(e){}})()"

internal fun xunleiRecordReady(kind: PanKind, record: String): Boolean {
    if (kind != PanKind.Xunlei) return true
    if (!record.startsWith("xlrec:")) return true
    return record.removePrefix("xlrec:").split("|").getOrNull(4).orEmpty().isNotEmpty()
}

internal fun mergeCaptcha(record: String, captcha: String): String {
    if (!record.startsWith("xlrec:")) return record
    val parts = record.removePrefix("xlrec:").split("|").toMutableList()
    while (parts.size < 5) parts.add("")
    parts[3] = com.gezi.downloader.pan.XunleiProtocol.shortDeviceId(parts[3])
    if (captcha.isNotEmpty()) parts[4] = captcha.replace("|", "")
    return "xlrec:" + parts.joinToString("|")
}

private fun extractCredential(kind: PanKind, cookie: String, dump: String): String? {
    val src = dump + " " + cookie
    return when (kind) {
        PanKind.Quark, PanKind.Uc ->
            if (cookie.contains("__pus=") || cookie.contains("__puus=")) cookie else null

        PanKind.Aliyun ->
            Regex("\"refresh_token\"\\s*:\\s*\"([^\"]+)\"").find(src)?.groupValues?.getOrNull(1)

        PanKind.Xunlei ->
            Regex("xlrec:[A-Za-z0-9+/=_\\-.|]+").find(src)?.value
                ?: Regex("eyJ[A-Za-z0-9_\\-]+\\.[A-Za-z0-9_\\-]+\\.[A-Za-z0-9_\\-]+").find(src)?.value

        PanKind.GitHub -> null
        PanKind.Direct -> null
        PanKind.Ftp -> null
        PanKind.Sftp -> null
    }
}

internal fun decodeQrFromUri(context: android.content.Context, uri: Uri): String? {
    return try {
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it)
        } ?: return null
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val source = RGBLuminanceSource(width, height, pixels)
        val binary = BinaryBitmap(HybridBinarizer(source))
        MultiFormatReader().decode(binary).text
    } catch (_: Exception) {
        null
    }
}
