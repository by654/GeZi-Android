package com.gezi.downloader

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import com.gezi.downloader.ui.screen.GeZiRoot
import com.gezi.downloader.ui.theme.GeZiTheme
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val vm: GeZiViewModel = viewModel()
            val themeMode by vm.themeMode.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val dark = when (themeMode) {
                0 -> false
                1 -> true
                else -> systemDark
            }

            // 通知权限（Android 13+），用于后台下载通知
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

            GeZiTheme(darkTheme = dark) {
                GeZiRoot(vm, intent?.getStringExtra("page"))
            }

            // 状态栏/导航栏图标明暗跟随应用主题：
            // 应用内可以强制浅色/深色，而系统栏图标默认跟系统走，不覆盖就会出现「浅色标题栏配浅色图标」看不清
            LaunchedEffect(dark) {
                val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }

            // 后台下载：有进行中的任务时拉起前台服务
            val tasks by vm.downloads.collectAsState()
            val ctx = LocalContext.current
            LaunchedEffect(tasks) {
                val running = tasks.count { it.progress.state == DownloadState.Running }
                if (running > 0 && vm.settingsStore.backgroundDownload) {
                    DownloadService.start(ctx, "$running 个任务正在下载")
                } else {
                    DownloadService.stop(ctx)
                }
            }

            // 剪贴板自动解析：回到前台时检查
            val owner = LocalLifecycleOwner.current
            DisposableEffect(owner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        if (vm.settingsStore.clipboardAutoParse) {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val text = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                            if (text.isNotEmpty() && text != vm.input.value && looksLikeShare(text)) {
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
}

private fun looksLikeShare(text: String): Boolean =
    text.contains("pan.quark.cn") || text.contains("drive.uc.cn") ||
        text.contains("alipan.com") || text.contains("aliyundrive.com") ||
        text.contains("pan.xunlei.com") || text.startsWith("夸克网盘") ||
        text.contains("pan.quark")

/** 弹出系统「打开方式」列表，让用户自己选播放器/阅读器，而不是固定用猜出来的 MIME 直接打开。 */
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

/** 用系统播放器打开已下载文件（边下边播）。 */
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

private fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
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

/** 打开下载目录（系统文件管理器）；不支持时提示路径。 */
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

/** 用系统分享发送文件（诊断包、账号导出）。 */
fun shareFile(context: Context, path: String, mime: String = "application/octet-stream") {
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
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, "分享文件").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        android.widget.Toast.makeText(context, "分享失败", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** 是否已授予「所有文件访问」权限（Android 11+ 写公共目录需要）。 */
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

/** 浏览器打开链接。 */
fun openUrl(context: Context, url: String) {
    if (url.isEmpty()) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: Exception) {
        android.widget.Toast.makeText(context, url, android.widget.Toast.LENGTH_LONG).show()
    }
}
