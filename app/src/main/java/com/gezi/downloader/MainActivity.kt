package com.gezi.downloader

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.WebView
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gezi.downloader.download.DownloadState
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.overlay.ClipOverlayController
import com.gezi.downloader.ui.overlay.OverlayPermission
import com.gezi.downloader.ui.screen.GeZiRoot
import com.gezi.downloader.ui.theme.GeZiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : FragmentActivity() {
    private val sharedText = androidx.compose.runtime.mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WebView.setWebContentsDebuggingEnabled(true)
        handleShare(intent)

        setContent {
            val vm: GeZiViewModel = viewModel()
            val themeMode by vm.themeMode.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val dark = when (themeMode) {
                0 -> false
                1 -> true
                else -> systemDark
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val launcher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) {}
                LaunchedEffect(Unit) {
                    if (ContextCompat.checkSelfPermission(
                            this@MainActivity, Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }

            val clipPrompt by vm.clipPromptLink.collectAsState()
            val overlayOwner = LocalLifecycleOwner.current
            var overlayTick by remember { mutableIntStateOf(0) }
            DisposableEffect(overlayOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) overlayTick++
                }
                overlayOwner.lifecycle.addObserver(observer)
                onDispose { overlayOwner.lifecycle.removeObserver(observer) }
            }
            LaunchedEffect(clipPrompt, overlayTick) {
                val link = clipPrompt
                if (link != null && OverlayPermission.canDraw(this@MainActivity)) {
                    ClipOverlayController.show(
                        this@MainActivity.applicationContext,
                        link,
                        onAccept = { vm.acceptClipPrompt() },
                        onDismiss = { vm.dismissClipPrompt() }
                    )
                } else {
                    ClipOverlayController.hide()
                }
            }

            GeZiTheme(darkTheme = dark) {
                GeZiRoot(vm, intent?.getStringExtra("page"))

            val shared = sharedText.value
            LaunchedEffect(shared) {
                if (!shared.isNullOrBlank()) {
                    if (shared.contains("github.com", ignoreCase = true)) {
                        vm.setGitHubInput(shared.trim())
                        vm.parseGitHub()
                        vm.toast("已接收 GitHub 链接，请到 GitHub 页查看")
                    } else {
                        vm.setInput(shared)
                        vm.parseShare()
                        vm.toast("已接收分享链接")
                    }
                    sharedText.value = null
                }
            }
            }

            LaunchedEffect(dark) {
                val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }

            val running by vm.runningCount.collectAsState()
            val paused by vm.pausedCount.collectAsState()
            val completed by vm.completedCount.collectAsState()
            val totalTasks by vm.taskTotalCount.collectAsState()
            val bgDownload by vm.backgroundDownload.collectAsState()
            val notifSummary by vm.notificationSummary.collectAsState()
            val notifProgress by vm.notificationProgress.collectAsState()
            val ctx = LocalContext.current
            LaunchedEffect(running, bgDownload, notifProgress) {
                if (running > 0 && bgDownload) {
                    DownloadService.start(ctx, "$running 个任务正在下载", notifProgress)
                } else {
                    DownloadService.stop(ctx)
                }
            }
            LaunchedEffect(notifSummary, notifProgress, running, bgDownload) {
                if (running > 0 && bgDownload && notifSummary.isNotEmpty()) {
                    DownloadService.update(ctx, notifSummary, notifProgress)
                }
            }
            LaunchedEffect(totalTasks, running, paused, completed) {
                withContext(Dispatchers.IO) {
                    com.gezi.downloader.widget.GeZiWidgetProvider.refreshAll(ctx)
                }
            }

            val owner = LocalLifecycleOwner.current
            LaunchedEffect(owner) {
                while (true) {
                    if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                        if (text.isNotEmpty()) vm.onClipboardText(text)
                    }
                    kotlinx.coroutines.delay(1500)
                }
            }
            DisposableEffect(owner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                        if (text.isNotEmpty()) {
                            vm.onClipboardText(text)
                            if (vm.settingsStore.clipboardAutoParse && text != vm.input.value && looksLikeShare(text)) {
                                vm.setInput(text)
                                vm.parseShare()
                            }
                        }
                    }
                }
                owner.lifecycle.addObserver(observer)
                onDispose { owner.lifecycle.removeObserver(observer) }
            }
        }
    }

    override fun onDestroy() {
        ClipOverlayController.hide()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val t = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!t.isNullOrBlank()) sharedText.value = t
        }
    }
}

private fun looksLikeShare(text: String): Boolean =
    text.contains("pan.quark.cn") || text.contains("drive.uc.cn") ||
        text.contains("alipan.com") || text.contains("aliyundrive.com") ||
        text.contains("pan.xunlei.com") || text.startsWith("夸克网盘") ||
        text.contains("pan.quark")

fun openLocalFileWithChooser(context: Context, path: String) {
    if (path.isEmpty()) return
    val file = File(path)
    if (!file.exists()) return
    try {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, guessMime(file.name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, "选择打开方式")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    } catch (_: Exception) {
    }
}

fun openLocalFile(context: Context, path: String) {
    if (path.isEmpty()) return
    val file = File(path)
    if (!file.exists()) return
    try {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, guessMime(file.name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}

fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "mp4" -> "video/mp4"
    "mkv" -> "video/x-matroska"
    "avi" -> "video/x-msvideo"
    "mov" -> "video/quicktime"
    "mp3" -> "audio/mpeg"
    "flac" -> "audio/flac"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "pdf" -> "application/pdf"
    "apk" -> "application/vnd.android.package-archive"
    else -> "*/*"
}

fun openDownloadDir(context: Context, dir: String) {
    try {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", File(dir)
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "resource/folder")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        android.widget.Toast.makeText(context, "下载目录：$dir", android.widget.Toast.LENGTH_LONG).show()
    }
}

fun shareFile(context: Context, path: String, mime: String = "") {
    val file = File(path)
    if (!file.exists()) {
        android.widget.Toast.makeText(context, "文件不存在", android.widget.Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime.ifEmpty { guessMime(file.name) }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, "分享文件").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (_: Exception) {
        android.widget.Toast.makeText(context, "分享失败", android.widget.Toast.LENGTH_SHORT).show()
    }
}

fun shareFiles(context: Context, paths: List<String>, mime: String = "") {
    val files = paths.mapNotNull { runCatching { File(it) }.getOrNull() }
        .filter { it.exists() && it.isFile }
    if (files.isEmpty()) {
        android.widget.Toast.makeText(context, "没有可分享的文件", android.widget.Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val uris = ArrayList<Uri>()
        files.forEach { f ->
            uris.add(
                androidx.core.content.FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", f
                )
            )
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime.ifEmpty {
                val types = files.map { guessMime(it.name) }.distinct()
                if (types.size == 1) types[0] else "*/*"
            }
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, "分享 ${files.size} 个文件").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (_: Exception) {
        android.widget.Toast.makeText(context, "分享失败", android.widget.Toast.LENGTH_SHORT).show()
    }
}

fun hasAllFilesAccess(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        android.os.Environment.isExternalStorageManager()
    } else {
        true
    }

fun requestAllFilesAccess(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    try {
        context.startActivity(
            Intent(
                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        )
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        } catch (_: Exception) {
        }
    }
}

fun openUrl(context: Context, url: String) {
    if (url.isEmpty()) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: Exception) {
        android.widget.Toast.makeText(context, url, android.widget.Toast.LENGTH_LONG).show()
    }
}
