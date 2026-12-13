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
    var loginMethod by remember { mutableStateOf(0) } // 0 网页登录 / 1 粘贴 / 2 扫码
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
                    // 补齐空位，保证网格对齐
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
                }
            )
            Spacer(Modifier.height(12.dp))
            // 粘贴框限高 + 自身滚动：Cookie 动辄几千字符，不限制会把下面的按钮顶出屏幕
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

/** 内嵌网页 / 扫码登录：页面内显示二维码，轮询登录状态，登录成功后自动提取凭证。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebLoginDialog(
    kind: PanKind,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
    onSwitchPaste: () -> Unit
) {
    // 直接进各网盘的 PC 登录页，避免先落在下载推广页/手机版首页
    val homeUrl = when (kind) {
        PanKind.Quark -> "https://pan.quark.cn/"
        PanKind.Uc -> "https://drive.uc.cn/"
        PanKind.Aliyun -> "https://www.alipan.com/sign/in"
        PanKind.Xunlei -> "https://pan.xunlei.com/login"
        PanKind.GitHub -> "https://github.com/"
    }
    var cookie by remember { mutableStateOf("") }
    var jsDump by remember { mutableStateOf("") }
    // 迅雷专用：抓到的 xlrec 记录（含设备号与 captcha），优先级高于通用 dump
    var xlRecord by remember { mutableStateOf("") }
    // 页面自身的 captcha 令牌（App 后续靠它链式续期，缺了等于没有验证码种子）
    var xlCaptcha by remember { mutableStateOf("") }
    val webRef = remember(kind) { arrayOfNulls<WebView>(1) }
    var loadingText by remember { mutableStateOf("正在加载电脑版登录页…") }
    // 空白页抢救计数：文档几乎没内容时重载，最后退回手机版 UA 保证能看到登录框
    val retryCount = remember(kind) { intArrayOf(0) }
    // 空白检查序号：只让最后一次安排的检查生效，避免 SPA 多次 onPageFinished 触发重载风暴
    val checkSeq = remember(kind) { intArrayOf(0) }
    // 0 = 电脑版；1 = 已退回手机版（部分站点电脑版在真机 WebView 上渲染不出来）
    val mobileMode = remember(kind) { intArrayOf(0) }
    // 实际使用的桌面 UA（随内核版本生成），重试时复用它
    val uaHolder = remember(kind) { arrayOf(PC_WEB_UA) }
    val credential = remember(kind, cookie, jsDump, xlRecord) {
        if (kind == PanKind.Xunlei && xlRecord.isNotEmpty()) xlRecord
        else extractCredential(kind, cookie, jsDump)
    }

    // 轮询：一旦识别到登录态就自动完成。
    // 迅雷要额外等 captcha 种子：页面登录后约 1~2 秒才会发第一个 pan 请求并带上它，
    // 抢在这之前保存会得到"没有验证码"的记录，表现为保存成功但立刻登录态失效。
    LaunchedEffect(credential) {
        val text = credential
        if (!text.isNullOrEmpty() && xunleiRecordReady(kind, text)) onDone(text)
    }

    // 迅雷的令牌只写 localStorage、不触发页面跳转，onPageFinished 之后不会再回调，
    // 所以必须主动轮询；否则登录成功后还拿着登录前那一份（或根本没有）。
    LaunchedEffect(kind) {
        if (kind != PanKind.Xunlei) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(1200)
            val w = webRef[0] ?: continue
            // 页面自己每个 pan 请求都会带一枚 x-captcha-token，这枚是"已注册客户端"的凭证，
            // App 必须拿它当种子，之后才能链式续出其它接口的 captcha。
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
                        // 只打"有没有"，不落令牌本体（日志会给用户看）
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
                        // 常见于登录后立刻点「完成」：页面还没发出带 captcha 的请求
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
                            // 电脑端 UA：版本号跟随真实内核，避免「UA 写着 120、内核其实是 147」的矛盾
                            val realUa = desktopUaFrom(
                                settings.userAgentString ?: WebSettings.getDefaultUserAgent(ctx)
                            )
                            uaHolder[0] = realUa
                            settings.userAgentString = realUa
                            settings.useWideViewPort = true
                            // 整页按视口宽缩放：桌面页（980 布局）完整落在手机屏内，不会被裁掉右侧
                            settings.loadWithOverviewMode = true
                            settings.setSupportZoom(true)
                            settings.builtInZoomControls = false
                            settings.displayZoomControls = false
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.setSupportMultipleWindows(false)
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            settings.cacheMode = WebSettings.LOAD_DEFAULT
                            // 迅雷与阿里的登录框依赖第三方 Cookie，不开会只渲染出空白页
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            // 阿里/迅雷的登录态还会写进 localStorage，一并清掉
                            WebStorage.getInstance().deleteAllData()
                            // 没有 WebChromeClient 时 window.open / 弹窗全部失效，部分登录页会一直空白
                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(msg: android.webkit.ConsoleMessage): Boolean {
                                    // 网页脚本报错是登录页白屏的常见原因，落进 gezi.log 方便真机排查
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
                                    // 部分网盘页面自带 width=device-width 的视口，会退回手机版排版；
                                    // 统一按 980 桌面宽度重排，并用屏幕 css 宽算出缩放比例，保证整页不裁切。
                                    // 已退回手机版时不再注入，让页面按自己的 device-width 渲染。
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
                                    // 页面没有可用内容时延迟检查再挽救：SPA 登录页首屏要几秒才挂载，
                                    // 过早判断会把它当成空白页反复重载（越刷越白），所以只允许串行、限次检查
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
                                                            // 桌面模式设过的 40% 初始缩放必须还原，否则手机版会被缩成一小块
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
                                    // 补齐桌面浏览器环境对象：部分网盘前端会检测 window.chrome 才继续挂载
                                    view?.evaluateJavascript(JS_DESKTOP_ENV, null)
                                    if (mobileMode[0] == 0) {
                                        view?.evaluateJavascript(JS_UA_CH_DESKTOP, null)
                                    }
                                    if (kind == PanKind.Xunlei) {
                                        view?.evaluateJavascript(JS_XUNLEI_CAPTCHA_SPY, null)
                                    }
                                }
                            }
                            // 网页里残留的上次登录态会直接跳进「已登录」页面，导致无法重新登录/换账号。
                            // 每次打开都先清掉 WebView 的 Cookie 与本地存储（App 自己保存的凭证不受影响），
                            // 清完再加载登录页，保证一定停在登录界面。
                            val cm = CookieManager.getInstance()
                            cm.removeAllCookies(null)
                            cm.flush()
                            // 不用 removeAllCookies 的回调加载：回调不触发时页面会永远白着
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

/**
 * 读取页面里正在使用的 `x-captcha-token`。
 *
 * 网页每打一次 pan 接口都会带一枚，这枚是「已注册客户端」的种子：
 * App 用它做链式 `captcha/init`（把旧 token 填进 captcha_token 换新的），
 * 之后每个接口再按自己的 action 换专属验证码。缺了它，服务端一律
 * `captcha_invalid: no client info found`——这也是迅雷一直登录不上的最后一环。
 */
private const val JS_XUNLEI_CAPTCHA =
    "(function(){try{return window.__geziCap||'';}catch(e){return '';}})()"

/** 埋点：把页面里 pan 请求携带的 captcha 记到 window 上（只影响页面内存，不改请求）。 */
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

/**
 * 迅雷登录态抓取（打包成 `xlrec:access|refresh|sub|deviceId|captcha`）。
 *
 * 为什么不能用「把整个 localStorage 转成 JSON 再正则找 token」：
 * 1. 迅雷把令牌放在 `credentials_<clientId>`（多账号时带 `@<sub>` 后缀，sub 在 `current_sub`），
 *    值是被包了好几层的 JSON，正则很容易捞到同页面里别的字符串；
 * 2. **设备号 `deviceid`（`wdi10.<64 hex>`）必须一起拿走** —— 迅雷把令牌和设备绑定，
 *    拿随机 device_id 配网页令牌会被判 `captcha_invalid / device not match`（HTTP 400）；
 *    cookie 里那份 `div101.<32 hex>` 是另一套，用它会「设备不匹配」；
 * 3. `captcha_<aud>` 里的 `x-captcha-token` 有效期内要一起带上，过期则宁可不带。
 * 这三点全部来自桌面版实测，Android 端之前只取了 refresh_token，所以永远卡在换取失败。
 */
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

/**
 * 把页面视口强制成桌面宽度，并显式指定缩放比例（由 Kotlin 按屏幕 CSS 宽算出），
 * 既保持电脑版排版，又让整页完整落在手机屏内（不会右侧被裁掉）。
 */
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

/**
 * 判断页面是否真的渲染出来了：
 * 正文太短、且没有任何输入框 / 画布 / 内嵌页时，视为空白页（返回 "0"）。
 */
private const val JS_PAGE_OK =
    "(function(){try{var b=document.body||{};" +
        "var t=String(b.innerText||'').length;" +
        "var n=document.querySelectorAll('input,canvas,iframe').length;" +
        "return (t<120&&n===0)?'0':'1';}catch(e){return '1';}})()"

/** 空白页诊断：URL、readyState、DOM 规模、浏览器对象、资源数与首段 HTML。 */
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

/** 兜底的手机端 UA：电脑版一直空白时用它至少能把登录框显示出来。 */
private const val MOBILE_WEB_UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

/** 网页登录用的电脑端 UA：网盘对手机 UA 常给残缺页面或直接拒绝登录。 */
private const val PC_WEB_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

/** 用 WebView 真实内核版本拼一个 Windows 桌面 UA，避免 UA 与 UA-CH 版本对不上被站点风控。 */
private fun desktopUaFrom(defaultUa: String): String {
    val ver = Regex("Chrome/([0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+)").find(defaultUa)
        ?.groupValues?.getOrNull(1)
        ?: "120.0.0.0"
    return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/$ver Safari/537.36"
}

/**
 * 把 `navigator.userAgentData` 也伪装成 Windows 桌面。
 *
 * 为什么需要：WebView 110 及以前不暴露 UA-CH，前端只看 UA 字符串就够了；
 * 从 WebView 147 起 `navigator.userAgentData` 可用且**如实报告 Android**，
 * 于是 UA 说 "Windows"、client hints 说 "Android"——迅雷的桌面端页面据此判定
 * 环境不一致，Nuxt 应用直接不挂载，表现就是白屏（DOM 里只剩 svg sprite）。
 * 真机自带浏览器没有这个问题，也正是因为它没被改过 UA。
 */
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

/** 补齐桌面浏览器才有的环境对象，避免前端按「非 Chrome」直接跳过渲染。 */
private const val JS_DESKTOP_ENV =
    "(function(){try{if(!window.chrome){window.chrome={};}" +
        "var c=window.chrome;if(!c.app){c.app={isInstalled:false};}" +
        "if(!c.runtime){c.runtime={};}" +
        "if(!c.csi){c.csi=function(){return {};};}" +
        "if(!c.loadTimes){c.loadTimes=function(){return {};};}" +
        "}catch(e){}try{Object.defineProperty(navigator,'webdriver',{get:function(){return false;}});}catch(e){}" +
        // 把页面里未捕获的脚本错误转成 console.error，才能被 onConsoleMessage 收集到日志
        "try{window.addEventListener('error',function(e){" +
        "console.error('PAGEERR '+(e.message||'')+' @'+(e.filename||'')+':'+(e.lineno||0));},true);" +
        "window.addEventListener('unhandledrejection',function(e){" +
        "var r=e.reason;console.error('PROMISEERR '+(r&&(r.stack||r.message)||r));});}catch(e){}})()"

/**
 * 记录是否可以交给上层：迅雷必须已经拿到 captcha 种子（第 5 段），
 * 否则存下来也调不通 pan 接口。
 */
internal fun xunleiRecordReady(kind: PanKind, record: String): Boolean {
    if (kind != PanKind.Xunlei) return true
    if (!record.startsWith("xlrec:")) return true
    return record.removePrefix("xlrec:").split("|").getOrNull(4).orEmpty().isNotEmpty()
}

/**
 * 把页面实测到的 captcha 令牌塞进记录，并把设备号收敛成接口要的 32 位 hex。
 *
 * 网页里的 `deviceid` 是 `wdi10.<64 位>`，而 captcha/init 与 pan 接口只认前 32 位；
 * 不转换就会得到 `captcha_invalid: no client info found`（看着像验证码错，其实是设备号格式错）。
 */
internal fun mergeCaptcha(record: String, captcha: String): String {
    if (!record.startsWith("xlrec:")) return record
    val parts = record.removePrefix("xlrec:").split("|").toMutableList()
    while (parts.size < 5) parts.add("")
    parts[3] = com.gezi.downloader.pan.XunleiProtocol.shortDeviceId(parts[3])
    if (captcha.isNotEmpty()) parts[4] = captcha.replace("|", "")
    return "xlrec:" + parts.joinToString("|")
}

/** 从 Cookie + localStorage 里提取该网盘可用的凭证。 */
private fun extractCredential(kind: PanKind, cookie: String, dump: String): String? {
    val src = dump + " " + cookie
    return when (kind) {
        PanKind.Quark, PanKind.Uc ->
            if (cookie.contains("__pus=") || cookie.contains("__puus=")) cookie else null

        PanKind.Aliyun ->
            Regex("\"refresh_token\"\\s*:\\s*\"([^\"]+)\"").find(src)?.groupValues?.getOrNull(1)

        // 记录里用 | 分隔五个字段，字符集必须包含竖线，否则会被截成半个记录
        PanKind.Xunlei ->
            Regex("xlrec:[A-Za-z0-9+/=_\\-.|]+").find(src)?.value
                ?: Regex("eyJ[A-Za-z0-9_\\-]+\\.[A-Za-z0-9_\\-]+\\.[A-Za-z0-9_\\-]+").find(src)?.value

        PanKind.GitHub -> null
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
