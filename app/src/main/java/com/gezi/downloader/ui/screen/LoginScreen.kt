package com.gezi.downloader.ui.screen

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.CookieManager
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

            val kindRows = PanKind.entries.chunked(columns)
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
            TipCard("提示：夸克/UC 用「网页登录」最省事；阿里与迅雷需要粘贴令牌。凭证仅保存在本机。")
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
                PanKind.Xunlei -> "粘贴迅雷云盘 token"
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
                        "粘贴迅雷云盘的 pan token（形如 xlrec:… 或 JWT 串）。"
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
    }
    var cookie by remember { mutableStateOf("") }
    var jsDump by remember { mutableStateOf("") }
    val credential = remember(cookie, jsDump) { extractCredential(kind, cookie, jsDump) }

    // 轮询：一旦识别到登录态就自动完成
    LaunchedEffect(credential) {
        if (!credential.isNullOrEmpty()) onDone(credential)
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
                SolidButton("完成", { onDone(credential ?: cookie.ifEmpty { jsDump }) })
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(geziColors.surfaceSunken)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            // 电脑端 UA：部分网盘在手机 UA 下会拒绝网页登录 / 只给极简页
                            settings.userAgentString = PC_WEB_UA
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.setSupportZoom(true)
                            settings.builtInZoomControls = false
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.setSupportMultipleWindows(false)
                            CookieManager.getInstance().setAcceptCookie(true)
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    // 部分网盘页面自带 width=device-width 的视口，会退回手机版排版；
                                    // 改成桌面宽度让页面按电脑版渲染
                                    view?.evaluateJavascript(JS_DESKTOP_VIEWPORT, null)
                                    cookie = CookieManager.getInstance().getCookie(homeUrl) ?: ""
                                    view?.evaluateJavascript(JS_DUMP) { result ->
                                        jsDump = (result ?: "").replace("\\\"", "\"")
                                    }
                                }
                            }
                            loadUrl(homeUrl)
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
                        cookie.isEmpty() -> "用手机 App 扫描页面上的二维码，或在页面内登录"
                        else -> "等待扫码确认…（已捕获 ${cookie.length} 字符 Cookie）"
                    },
                    Modifier.weight(1f)
                )
            }
        }
    }
}

private const val JS_DUMP =
    "(function(){try{var o={};for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);o[k]=localStorage.getItem(k);}return JSON.stringify(o);}catch(e){return '{}';}})()"

/** 把页面视口强制成桌面宽度，避免带 width=device-width 的页面在电脑端 UA 下仍按手机版排版。 */
private const val JS_DESKTOP_VIEWPORT =
    "(function(){try{var m=document.querySelector('meta[name=viewport]');" +
        "if(m){m.setAttribute('content','width=1280');}else{" +
        "var e=document.createElement('meta');e.name='viewport';e.content='width=1280';" +
        "document.head&&document.head.appendChild(e);}}catch(x){}})()"

/** 网页登录用的电脑端 UA：网盘对手机 UA 常给残缺页面或直接拒绝登录。 */
private const val PC_WEB_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

/** 从 Cookie + localStorage 里提取该网盘可用的凭证。 */
private fun extractCredential(kind: PanKind, cookie: String, dump: String): String? {
    val src = dump + " " + cookie
    return when (kind) {
        PanKind.Quark, PanKind.Uc ->
            if (cookie.contains("__pus=") || cookie.contains("__puus=")) cookie else null

        PanKind.Aliyun ->
            Regex("\"refresh_token\"\\s*:\\s*\"([^\"]+)\"").find(src)?.groupValues?.getOrNull(1)

        PanKind.Xunlei ->
            Regex("xlrec:[A-Za-z0-9+/=_\\-.]+").find(src)?.value
                ?: Regex("eyJ[A-Za-z0-9_\\-]+\\.[A-Za-z0-9_\\-]+\\.[A-Za-z0-9_\\-]+").find(src)?.value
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
