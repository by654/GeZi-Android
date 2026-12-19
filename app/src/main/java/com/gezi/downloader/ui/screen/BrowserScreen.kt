package com.gezi.downloader.ui.screen

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import com.gezi.downloader.core.SearchEngines
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.geziColors

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val initialUrl by vm.browserUrl.collectAsState()
    val searchEngine by vm.searchEngine.collectAsState()
    val customSearchUrl by vm.customSearchUrl.collectAsState()
    val desktopUa by vm.browserDesktopUa.collectAsState()

    var address by remember(initialUrl) { mutableStateOf(initialUrl) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var progress by remember { mutableStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var uaApplied by remember { mutableStateOf(false) }
    val shellBg = colors.appBg
    val engineLabel = SearchEngines.labelOf(searchEngine, customSearchUrl)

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

    DisposableEffect(Unit) {
        onDispose { vm.setBrowserScrolling(false) }
    }

    Column(Modifier.fillMaxSize().background(shellBg)) {
        Column(
            Modifier
                .fillMaxWidth()
                .zIndex(2f)
                .background(shellBg)
                .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrowBar = maxWidth < 430.dp
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconActionButton(
                    Icons.Filled.ArrowBack,
                    { webView?.let { if (it.canGoBack()) it.goBack() } },
                    contentDescription = "后退", size = 32.dp
                )
                Spacer(Modifier.width(4.dp))
                AppTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.weight(1f),
                    placeholder = if (narrowBar) "搜索或输入网址" else "搜索或输入网址（$engineLabel）"
                )
                Spacer(Modifier.width(6.dp))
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
                    Icons.Filled.Refresh, { webView?.reload() },
                    contentDescription = "刷新", size = 32.dp
                )
            }
            }
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = colors.primary,
                    trackColor = colors.surfaceSunken
                )
            }
        }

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

                        settings.userAgentString = if (desktopUa) DESKTOP_UA else null

                        webViewClient = object : WebViewClient() {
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
                                }
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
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
                    TipCard("上方输入网址或搜索关键词即可开始；网页里的下载链接会自动进入下载队列。")
                }
            }
        }
    }
}

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
