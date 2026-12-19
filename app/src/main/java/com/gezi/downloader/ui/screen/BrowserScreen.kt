package com.gezi.downloader.ui.screen

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.gezi.downloader.AppContext
import com.gezi.downloader.openUrl
import com.gezi.downloader.core.SearchEngines
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.MonoFontFamily
import com.gezi.downloader.ui.theme.geziColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class BrowserMark(val title: String, val url: String, val time: Long = 0L)

private data class ConsoleEntry(
    val time: Long,
    val level: String,
    val message: String,
    val source: String = ""
)

private data class NetworkEntry(
    val time: Long,
    val method: String,
    val url: String,
    val mainFrame: Boolean = false
)

private fun loadMarks(json: String): List<BrowserMark> = runCatching {
    val arr = JSONArray(json)
    (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val url = o.optString("url")
        if (url.isBlank()) null else BrowserMark(o.optString("title"), url, o.optLong("time"))
    }
}.getOrDefault(emptyList())

private fun saveMarksMarks(list: List<BrowserMark>): String {
    val arr = JSONArray()
    list.forEach { m ->
        arr.put(JSONObject().put("title", m.title).put("url", m.url).put("time", m.time))
    }
    return arr.toString()
}

private fun parseConsoleLevel(level: ConsoleMessage.MessageLevel): String = when (level) {
    ConsoleMessage.MessageLevel.ERROR -> "error"
    ConsoleMessage.MessageLevel.WARNING -> "warn"
    ConsoleMessage.MessageLevel.DEBUG -> "debug"
    else -> "log"
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val store = AppContext.settingsStore
    val initialUrl by vm.browserUrl.collectAsState()
    val searchEngine by vm.searchEngine.collectAsState()
    val customSearchUrl by vm.customSearchUrl.collectAsState()
    val desktopUa by vm.browserDesktopUa.collectAsState()

    var address by remember(initialUrl) { mutableStateOf(initialUrl) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var uaApplied by remember { mutableStateOf(false) }
    var noImage by remember { mutableStateOf(store.browserNoImage) }
    var darkPages by remember { mutableStateOf(store.browserDarkPages) }
    var showDevTools by remember { mutableStateOf(false) }
    var devTab by remember { mutableStateOf(0) }
    var showMenu by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var showBookmarks by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var bookmarks by remember { mutableStateOf(loadMarks(store.browserBookmarksJson)) }
    var history by remember { mutableStateOf(loadMarks(store.browserHistoryJson)) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var jsInput by remember { mutableStateOf("") }
    val consoleLogs = remember { mutableStateListOf<ConsoleEntry>() }
    val networkLogs = remember { mutableStateListOf<NetworkEntry>() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val shellBg = colors.appBg
    val engineLabel = SearchEngines.labelOf(searchEngine, customSearchUrl)
    val fileCallbackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = pendingFileCallback
        pendingFileCallback = null
        val uri = if (result.resultCode == Activity.RESULT_OK) result.data?.data else null
        cb?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
    }

    fun logConsole(level: String, message: String, source: String = "remote") {
        mainHandler.post {
            if (consoleLogs.size > 300) consoleLogs.removeAt(0)
            consoleLogs.add(ConsoleEntry(System.currentTimeMillis(), level, message, source))
        }
    }

    fun normalize(raw: String): String {
        val t = raw.trim()
        return when {
            t.isEmpty() -> ""
            t.startsWith("http://", true) || t.startsWith("https://", true) -> t
            !t.contains('.') || t.contains(' ') ->
                SearchEngines.searchUrl(searchEngine, customSearchUrl, t)
            else -> "https://$t"
        }
    }

    val fileExts = remember {
        listOf(
            ".zip", ".apk", ".deb", ".exe", ".rar", ".7z", ".tar", ".gz", ".xz", ".bz2",
            ".iso", ".pdf", ".mp4", ".mkv", ".avi", ".mp3", ".flac",
            ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
            ".dmg", ".msi", ".bin", ".img", ".jar"
        )
    }
    fun looksLikeFile(raw: String): Boolean {
        val path = raw.substringBefore('#').substringBefore('?').lowercase()
        return fileExts.any { path.endsWith(it) }
    }

    fun saveHistory(url: String, title: String) {
        if (!url.startsWith("http", true) || url == "about:blank") return
        val cleanTitle = title.ifBlank { url }
        val next = listOf(BrowserMark(cleanTitle, url, System.currentTimeMillis())) +
            history.filterNot { it.url == url }
        history = next.take(200)
        store.browserHistoryJson = saveMarksMarks(history)
    }

    fun applyPageModes(target: WebView?) {
        val view = target ?: return
        val dark = darkPages
        val script = "(function(on){var id='gezi-dark-mode';var el=document.getElementById(id);" +
            "if(on){if(!el){el=document.createElement('style');el.id=id;" +
            "el.textContent='html{filter:invert(1) hue-rotate(180deg);background:#111!important}img,video,picture,canvas,svg{filter:invert(1) hue-rotate(180deg)}';" +
            "document.documentElement.appendChild(el);}}else if(el){el.remove();}})($dark);"
        view.evaluateJavascript(script, null)
    }

    fun runJs(script: String) {
        val view = webView ?: return
        val code = script.trim()
        if (code.isEmpty()) return
        logConsole("input", code, "console")
        view.evaluateJavascript(code) { result ->
            val text = result
                ?.replace("\\u003c", "<")
                ?.replace("\\u003e", ">")
                ?.replace("\\\"", "\"")
                ?: "undefined"
            logConsole("result", text.take(2000), "console")
        }
    }

    val bgArgb = shellBg.toArgb()

    LaunchedEffect(initialUrl, webView) {
        val target = webView ?: return@LaunchedEffect
        if (initialUrl.isBlank()) return@LaunchedEffect
        val u = normalize(initialUrl)
        if (u.isNotEmpty()) target.loadUrl(u)
    }

    LaunchedEffect(webView, desktopUa) {
        val target = webView ?: return@LaunchedEffect
        target.settings.userAgentString = if (desktopUa) DESKTOP_UA else null
        if (uaApplied) target.reload() else uaApplied = true
    }

    LaunchedEffect(webView, noImage) {
        val target = webView ?: return@LaunchedEffect
        target.settings.blockNetworkImage = noImage
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            vm.setBrowserScrolling(false)
        }
    }

    Column(Modifier.fillMaxSize().background(shellBg)) {
        Column(
            Modifier
                .fillMaxWidth()
                .zIndex(2f)
                .background(shellBg)
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val narrowBar = maxWidth < 470.dp
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconActionButton(
                        Icons.Filled.ArrowBack,
                        { webView?.let { if (it.canGoBack()) it.goBack() } },
                        contentDescription = "后退", size = 32.dp
                    )
                    Spacer(Modifier.width(2.dp))
                    if (!narrowBar) {
                        IconActionButton(
                            Icons.Filled.ArrowForward,
                            { webView?.let { if (it.canGoForward()) it.goForward() } },
                            contentDescription = "前进", size = 32.dp
                        )
                        Spacer(Modifier.width(2.dp))
                    }
                    AppTextField(
                        value = address,
                        onValueChange = { address = it },
                        modifier = Modifier.weight(1f),
                        placeholder = if (narrowBar) "搜索或输入网址" else "搜索或输入网址（$engineLabel）"
                    )
                    Spacer(Modifier.width(4.dp))
                    val go = {
                        val u = normalize(address)
                        when {
                            u.isEmpty() -> vm.toast("先输入网址")
                            looksLikeFile(u) -> vm.downloadFromBrowser(u, "", "")
                            else -> {
                                address = u
                                webView?.loadUrl(u)
                            }
                        }
                    }
                    if (narrowBar) {
                        IconActionButton(Icons.Filled.ArrowForward, { go() }, contentDescription = "打开", size = 32.dp)
                    } else {
                        SolidButton("打开", { go() })
                    }
                    Spacer(Modifier.width(2.dp))
                    IconActionButton(
                        Icons.Filled.Refresh,
                        { webView?.reload() },
                        contentDescription = "刷新", size = 32.dp
                    )
                    IconActionButton(
                        Icons.Filled.BugReport,
                        { showDevTools = !showDevTools; if (!showDevTools) showMenu = false },
                        contentDescription = "开发者工具",
                        tint = if (showDevTools) colors.primary else colors.textTertiary,
                        size = 32.dp
                    )
                    Box {
                        IconActionButton(
                            Icons.Filled.MoreVert,
                            { showMenu = true },
                            contentDescription = "更多功能", size = 32.dp
                        )
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                            modifier = Modifier.background(colors.dialogBg)
                        ) {
                            BrowserMenuEntry("前进") { showMenu = false; webView?.let { if (it.canGoForward()) it.goForward() else vm.toast("没有可前进的页面") } }
                            BrowserMenuEntry(if (desktopUa) "切换为移动版网站" else "切换为桌面版网站") { showMenu = false;
                                vm.setBrowserDesktopUa(!desktopUa)
                            }
                            BrowserMenuEntry(if (noImage) "显示图片" else "无图模式") { showMenu = false;
                                noImage = !noImage
                                store.browserNoImage = noImage
                                webView?.reload()
                                vm.toast(if (noImage) "已开启无图模式" else "已恢复显示图片")
                            }
                            BrowserMenuEntry(if (darkPages) "关闭夜间网页" else "夜间网页") { showMenu = false;
                                darkPages = !darkPages
                                store.browserDarkPages = darkPages
                                applyPageModes(webView)
                                vm.toast(if (darkPages) "已开启夜间网页渲染" else "已关闭夜间网页渲染")
                            }
                            BrowserMenuEntry(if (showFind) "关闭页面查找" else "页面内查找") { showMenu = false;
                                showFind = !showFind
                                if (showFind) findQuery = ""
                            }
                            BrowserMenuEntry("添加书签") { showMenu = false;
                                val url = currentUrl.ifBlank { address }
                                if (!url.startsWith("http", true)) vm.toast("当前页面不能添加书签")
                                else {
                                    val mark = BrowserMark(pageTitle.ifBlank { url }, url, System.currentTimeMillis())
                                    bookmarks = (listOf(mark) + bookmarks.filterNot { it.url == url }).take(100)
                                    store.browserBookmarksJson = saveMarksMarks(bookmarks)
                                    vm.toast("已添加书签")
                                }
                            }
                            BrowserMenuEntry("书签") { showMenu = false; showBookmarks = true }
                            BrowserMenuEntry("历史记录") { showMenu = false; showHistory = true }
                            BrowserMenuEntry("分享当前链接") { showMenu = false;
                                val url = currentUrl.ifBlank { address }
                                if (url.isBlank()) vm.toast("当前没有链接")
                                else runCatching {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, url)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "分享链接"))
                                }.onFailure { vm.toast("分享失败") }
                            }
                            BrowserMenuEntry("复制当前链接") { showMenu = false;
                                val url = currentUrl.ifBlank { address }
                                if (url.isBlank()) vm.toast("当前没有链接")
                                else {
                                    clipboard.setText(AnnotatedString(url))
                                    vm.toast("已复制链接")
                                }
                            }
                            BrowserMenuEntry("在外部浏览器打开") { showMenu = false;
                                val url = currentUrl.ifBlank { address }
                                if (url.startsWith("http", true)) openUrl(context, url) else vm.toast("当前没有可打开的网页")
                            }
                            BrowserMenuEntry("清除 Cookie 与站点数据") { showMenu = false;
                                runCatching { CookieManager.getInstance().removeAllCookies(null) }
                                runCatching { WebStorage.getInstance().deleteAllData() }
                                vm.toast("已清除 Cookie 与站点数据")
                            }
                            BrowserMenuEntry("开发者工具") { showMenu = false; showDevTools = !showDevTools }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showFind) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Search, null, Modifier.size(16.dp), tint = colors.textTertiary)
                    Spacer(Modifier.width(6.dp))
                    AppTextField(
                        value = findQuery,
                        onValueChange = { findQuery = it },
                        modifier = Modifier.weight(1f),
                        placeholder = "在页面中查找文字"
                    )
                    Spacer(Modifier.width(4.dp))
                    GhostButton("上一个", {
                        if (findQuery.isNotBlank()) runJs("window.find(${jsQuote(findQuery)}, false, true)")
                    })
                    GhostButton("下一个", {
                        if (findQuery.isNotBlank()) runJs("window.find(${jsQuote(findQuery)}, false, false)")
                    })
                    IconActionButton(Icons.Filled.Close, { showFind = false; findQuery = "" }, contentDescription = "关闭查找", size = 30.dp)
                }
            }

            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = colors.primary,
                    trackColor = colors.surfaceSunken
                )
            } else if (currentUrl.isNotBlank()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        pageTitle.ifBlank { currentUrl },
                        fontSize = 10.5.sp,
                        color = colors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (desktopUa) {
                        Spacer(Modifier.width(6.dp))
                        Text("桌面版", fontSize = 9.5.sp, color = colors.primary)
                    }
                    if (noImage) {
                        Spacer(Modifier.width(6.dp))
                        Text("无图", fontSize = 9.5.sp, color = colors.warning)
                    }
                    if (darkPages) {
                        Spacer(Modifier.width(6.dp))
                        Text("夜间", fontSize = 9.5.sp, color = colors.primary)
                    }
                }
            }
        }

        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).background(shellBg)) {
            val devHeight = minOf(320.dp, maxHeight * 0.62f)
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f).background(shellBg)) {
                    val gestureScope = rememberCoroutineScope()
                    var resetJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                    AndroidView(
                        modifier = Modifier.fillMaxSize().pointerInput(vm) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                var last = down.position
                                var vertical = false
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    val pos = change.position
                                    val dx = kotlin.math.abs(pos.x - last.x)
                                    val dy = kotlin.math.abs(pos.y - last.y)
                                    if (dy > 6f && dy > dx * 1.2f) vertical = true
                                    if (vertical && dx > 12f && dx > dy * 1.5f) vertical = false
                                    if (vertical) {
                                        vm.setBrowserScrolling(true)
                                        resetJob?.cancel()
                                    }
                                    last = pos
                                }
                                if (vertical) {
                                    resetJob?.cancel()
                                    resetJob = gestureScope.launch {
                                        delay(650)
                                        vm.setBrowserScrolling(false)
                                    }
                                }
                            }
                        },
                        factory = { ctx ->
                            WebView(ctx).apply {
                                setBackgroundColor(bgArgb)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.setSupportZoom(true)
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.blockNetworkImage = noImage
                                settings.userAgentString = if (desktopUa) DESKTOP_UA else null
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                                webViewClient = object : WebViewClient() {
                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): android.webkit.WebResourceResponse? {
                                        val req = request ?: return null
                                        val entry = NetworkEntry(
                                            System.currentTimeMillis(),
                                            req.method ?: "GET",
                                            req.url?.toString().orEmpty(),
                                            req.isForMainFrame
                                        )
                                        mainHandler.post {
                                            if (networkLogs.size > 300) networkLogs.removeAt(0)
                                            networkLogs.add(entry)
                                        }
                                        return null
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val u = request?.url?.toString() ?: return false
                                        if (looksLikeFile(u)) {
                                            vm.downloadFromBrowser(
                                                u, currentUrl, view?.settings?.userAgentString ?: ""
                                            )
                                            return true
                                        }
                                        return false
                                    }

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        if (url != null) {
                                            address = url
                                            currentUrl = url
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        if (url != null) {
                                            address = url
                                            currentUrl = url
                                            pageTitle = view?.title.orEmpty()
                                            saveHistory(url, pageTitle)
                                        }
                                        applyPageModes(view)
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: android.webkit.WebResourceError?
                                    ) {
                                        super.onReceivedError(view, request, error)
                                        if (request?.isForMainFrame == true) {
                                            logConsole(
                                                "error",
                                                "页面加载失败：${error?.description ?: "未知错误"} ${request.url}",
                                                "webview"
                                            )
                                        }
                                    }
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                    }

                                    override fun onReceivedTitle(view: WebView?, title: String?) {
                                        if (!title.isNullOrBlank()) pageTitle = title
                                    }

                                    override fun onConsoleMessage(msg: ConsoleMessage?): Boolean {
                                        val m = msg ?: return super.onConsoleMessage(msg)
                                        val entry = ConsoleEntry(
                                            System.currentTimeMillis(),
                                            parseConsoleLevel(m.messageLevel()),
                                            m.message().orEmpty(),
                                            "${m.sourceId().orEmpty()}:${m.lineNumber()}"
                                        )
                                        mainHandler.post {
                                            if (consoleLogs.size > 300) consoleLogs.removeAt(0)
                                            consoleLogs.add(entry)
                                        }
                                        return true
                                    }

                                    override fun onShowFileChooser(
                                        webView: WebView?,
                                        filePathCallback: ValueCallback<Array<Uri>>?,
                                        fileChooserParams: FileChooserParams?
                                    ): Boolean {
                                        pendingFileCallback?.onReceiveValue(null)
                                        pendingFileCallback = filePathCallback
                                        return try {
                                            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                                                addCategory(Intent.CATEGORY_OPENABLE)
                                                type = "*/*"
                                            }
                                            fileCallbackLauncher.launch(Intent.createChooser(intent, "选择文件"))
                                            true
                                        } catch (_: Exception) {
                                            pendingFileCallback = null
                                            filePathCallback?.onReceiveValue(null)
                                            false
                                        }
                                    }
                                }

                                setDownloadListener { url, userAgent, _, _, _ ->
                                    if (!url.isNullOrBlank()) {
                                        vm.downloadFromBrowser(url, currentUrl, userAgent ?: "")
                                    }
                                }
                            }
                        },
                        update = { if (webView !== it) webView = it }
                    )

                    if (currentUrl.isBlank()) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            TipCard("上方输入网址或搜索关键词即可开始；网页里的下载链接会自动进入下载队列。右上角虫子按钮可打开开发者工具。")
                        }
                    }
                }

                AnimatedVisibility(visible = showDevTools) {
                    DevToolsPanel(
                        modifier = Modifier.fillMaxWidth().height(devHeight),
                        tab = devTab,
                        onTab = { devTab = it },
                        consoleLogs = consoleLogs,
                        networkLogs = networkLogs,
                        currentUrl = currentUrl,
                        pageTitle = pageTitle,
                        userAgent = if (desktopUa) DESKTOP_UA else "",
                        jsInput = jsInput,
                        onJsInput = { jsInput = it },
                        onRunJs = {
                            val code = jsInput
                            jsInput = ""
                            runJs(code)
                        },
                        onClearConsole = { consoleLogs.clear() },
                        onClearNetwork = { networkLogs.clear() },
                        onPageInfo = {
                            runJs(
                                "(function(){return JSON.stringify({title:document.title,url:location.href," +
                                    "charset:document.characterSet,viewport:window.innerWidth+'x'+window.innerHeight," +
                                    "cookies:document.cookie,links:document.links.length,forms:document.forms.length,htmlLength:document.documentElement.outerHTML.length})})()"
                            )
                        },
                        onViewSource = {
                            val view = webView
                            if (view != null) view.evaluateJavascript("document.documentElement.outerHTML.slice(0, 5000)") { value ->
                                mainHandler.post {
                                    if (consoleLogs.size > 300) consoleLogs.removeAt(0)
                                    consoleLogs.add(
                                        ConsoleEntry(
                                            System.currentTimeMillis(), "html",
                                            (value ?: "空").replace("\\u003c", "<").replace("\\u003e", ">").take(5000),
                                            "DOM"
                                        )
                                    )
                                }
                            }
                        },
                        onClearSiteData = {
                            runCatching { CookieManager.getInstance().removeAllCookies(null) }
                            runCatching { WebStorage.getInstance().deleteAllData() }
                            vm.toast("已清除 Cookie 与站点数据")
                        },
                        onReload = { webView?.reload() },
                        onClose = { showDevTools = false }
                    )
                }
            }
        }
    }

    if (showBookmarks) {
        val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
        GeZiDialog("书签", { showBookmarks = false }, width = 560.dp) {
            if (bookmarks.isEmpty()) {
                EmptyState("还没有书签", "在浏览器菜单里点「添加书签」", Icons.Filled.Star)
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(bookmarks, key = { it.url }) { mark ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable {
                                    showBookmarks = false
                                    address = mark.url
                                    webView?.loadUrl(mark.url)
                                }.padding(vertical = 6.dp, horizontal = 4.dp)
                            ) {
                                Text(mark.title, fontSize = 12.5.sp, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TertiaryText(mark.url, maxLines = 1)
                            }
                            Spacer(Modifier.width(6.dp))
                            IconActionButton(Icons.Filled.Delete, {
                                bookmarks = bookmarks.filterNot { it.url == mark.url }
                                store.browserBookmarksJson = saveMarksMarks(bookmarks)
                            }, contentDescription = "删除书签", size = 30.dp)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GhostButton("关闭", { showBookmarks = false })
                }
            }
        }
    }

    if (showHistory) {
        val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
        GeZiDialog("历史记录", { showHistory = false }, width = 580.dp) {
            if (history.isEmpty()) {
                EmptyState("还没有浏览记录", "", Icons.Filled.History)
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(history, key = { it.url + it.time }) { mark ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                                showHistory = false
                                address = mark.url
                                webView?.loadUrl(mark.url)
                            }.padding(vertical = 7.dp, horizontal = 4.dp)
                        ) {
                            Text(mark.title, fontSize = 12.5.sp, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TertiaryText("${fmt.format(Date(mark.time))} · ${mark.url}", maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    GhostButton("清空历史", {
                        history = emptyList()
                        store.browserHistoryJson = "[]"
                    }, tint = colors.danger)
                    Spacer(Modifier.weight(1f))
                    GhostButton("关闭", { showHistory = false })
                }
            }
        }
    }
}

@Composable
private fun BrowserMenuEntry(label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, fontSize = 13.sp, color = geziColors.textPrimary) },
        onClick = onClick
    )
}

private fun jsQuote(text: String): String =
    "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

@Composable
private fun DevToolsPanel(
    modifier: Modifier,
    tab: Int,
    onTab: (Int) -> Unit,
    consoleLogs: SnapshotStateList<ConsoleEntry>,
    networkLogs: SnapshotStateList<NetworkEntry>,
    currentUrl: String,
    pageTitle: String,
    userAgent: String,
    jsInput: String,
    onJsInput: (String) -> Unit,
    onRunJs: () -> Unit,
    onClearConsole: () -> Unit,
    onClearNetwork: () -> Unit,
    onPageInfo: () -> Unit,
    onViewSource: () -> Unit,
    onClearSiteData: () -> Unit,
    onReload: () -> Unit,
    onClose: () -> Unit
) {
    val colors = geziColors
    val fmt = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()) }
    val cookies = remember(currentUrl) {
        runCatching { CookieManager.getInstance().getCookie(currentUrl).orEmpty() }.getOrDefault("")
    }
    Column(
        modifier
            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "开发者工具",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            Spacer(Modifier.width(8.dp))
            listOf("控制台", "网络", "页面").forEachIndexed { i, label ->
                SelectChip(
                    label = if (i == 0) "$label(${consoleLogs.size})" else if (i == 1) "$label(${networkLogs.size})" else label,
                    selected = tab == i,
                    onClick = { onTab(i) }
                )
                Spacer(Modifier.width(4.dp))
            }
            Spacer(Modifier.weight(1f))
            GhostButton("刷新", onReload)
            IconActionButton(Icons.Filled.Close, onClose, contentDescription = "关闭开发者工具", size = 28.dp)
        }
        DividerLine()
        when (tab) {
            0 -> Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppTextField(
                        value = jsInput,
                        onValueChange = onJsInput,
                        modifier = Modifier.weight(1f),
                        placeholder = "输入 JavaScript，回车或点执行（如 document.title）"
                    )
                    Spacer(Modifier.width(6.dp))
                    SolidButton("执行", onRunJs, enabled = jsInput.isNotBlank())
                    Spacer(Modifier.width(4.dp))
                    GhostButton("清空", onClearConsole)
                }
                Spacer(Modifier.height(4.dp))
                if (consoleLogs.isEmpty()) {
                    TertiaryText(
                        "页面 console.log / 报错与手动执行的脚本结果会显示在这里。",
                        Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(consoleLogs.size) { index ->
                            val entry = consoleLogs[index]
                            val tint = when (entry.level) {
                                "error" -> colors.danger
                                "warn" -> colors.warning
                                "input" -> colors.primary
                                "result" -> colors.success
                                "html" -> colors.textSecondary
                                else -> colors.textPrimary
                            }
                            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "${fmt.format(Date(entry.time))} [${entry.level}]",
                                        fontSize = 9.5.sp,
                                        fontFamily = MonoFontFamily,
                                        color = tint
                                    )
                                    if (entry.source.isNotEmpty()) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            entry.source,
                                            fontSize = 9.5.sp,
                                            fontFamily = MonoFontFamily,
                                            color = colors.textTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    entry.message,
                                    fontSize = 11.sp,
                                    fontFamily = MonoFontFamily,
                                    color = tint,
                                    maxLines = 12,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
            1 -> Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TertiaryText("记录 WebView 发起的主文档与子资源请求；响应状态/响应体请在远程 DevTools 查看。", Modifier.weight(1f))
                    GhostButton("清空", onClearNetwork)
                }
                Spacer(Modifier.height(4.dp))
                if (networkLogs.isEmpty()) {
                    TertiaryText("暂无网络请求记录，刷新页面或打开新网址后会出现。", Modifier.padding(vertical = 8.dp))
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(networkLogs.size) { index ->
                            val e = networkLogs[index]
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text(
                                    fmt.format(Date(e.time)),
                                    fontSize = 9.5.sp,
                                    fontFamily = MonoFontFamily,
                                    color = colors.textTertiary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    e.method,
                                    fontSize = 10.sp,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = if (e.mainFrame) FontWeight.Bold else FontWeight.Normal,
                                    color = if (e.mainFrame) colors.primary else colors.textSecondary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    e.url,
                                    fontSize = 10.sp,
                                    fontFamily = MonoFontFamily,
                                    color = if (e.mainFrame) colors.textPrimary else colors.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
            else -> Column(
                Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp).verticalScroll(rememberScrollState())
            ) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    SecondaryButton("读取页面信息", onPageInfo, contentPadding = 10.dp)
                    Spacer(Modifier.width(6.dp))
                    SecondaryButton("查看页面源码", onViewSource, contentPadding = 10.dp)
                    Spacer(Modifier.width(6.dp))
                    GhostButton("清除站点数据", onClearSiteData, tint = colors.danger)
                }
                Spacer(Modifier.height(6.dp))
                DevInfoLine("标题", pageTitle.ifBlank { "（无）" })
                DevInfoLine("地址", currentUrl.ifBlank { "（未打开网页）" })
                DevInfoLine("UA", userAgent.ifBlank { "移动版默认 UA" })
                DevInfoLine("Cookie", cookies.ifBlank { "（无）" })
                Spacer(Modifier.height(6.dp))
                TertiaryText(
                    "远程调试已启用（WebView.setWebContentsDebuggingEnabled(true)）：\n" +
                        "1. 手机开启 USB 调试并连接电脑；\n" +
                        "2. 电脑 Chrome 打开 chrome://inspect 即可看到本页 WebView；\n" +
                        "3. 或执行 adb forward tcp:9222 localabstract:webview_devtools_remote_${android.os.Process.myPid()} 后打开 chrome://inspect 添加 localhost:9222。\n" +
                        "这里的内置面板提供控制台日志、JS 执行、网络请求与页面信息/源码查看。"
                )
            }
        }
    }
}

@Composable
private fun DevInfoLine(label: String, value: String) {
    val colors = geziColors
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, fontSize = 10.5.sp, color = colors.textTertiary, modifier = Modifier.width(50.dp))
        Text(
            value,
            fontSize = 11.sp,
            fontFamily = MonoFontFamily,
            color = colors.textPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
