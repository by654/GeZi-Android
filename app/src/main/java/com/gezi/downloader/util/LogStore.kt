package com.gezi.downloader.util

import com.gezi.downloader.AppContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 全局单文件日志（gezi.log）。
 *
 * 只维护一个文件：超过上限时**原地截断**、只保留最近若干行，不产生 .1/.2 之类的滚动副本。
 * 同时把最近若干行发布到 [lines]，供「下载」页底部的日志区实时显示；
 * 导出日志时复制一份到缓存目录，再交给系统分享。
 */
object LogStore {
    private const val FILE_NAME = "gezi.log"
    private const val MAX_BYTES = 2L * 1024 * 1024
    private const val KEEP_LINES_ON_ROTATE = 400
    private const val UI_LINES = 300

    private val lock = Any()
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault())
    private val mutableLines = MutableStateFlow<List<String>>(emptyList())

    /** 界面日志区订阅这里。 */
    val lines: StateFlow<List<String>> = mutableLines

    val file: File
        get() = File(AppContext.app.filesDir, FILE_NAME)

    fun i(tag: String, message: String) = write("I", tag, message)
    fun w(tag: String, message: String) = write("W", tag, message)
    fun e(tag: String, message: String) = write("E", tag, message)

    private fun write(level: String, tag: String, message: String) {
        val line = "${fmt.format(Date())} $level/$tag: $message"
        synchronized(lock) {
            try {
                val f = file
                if (f.exists() && f.length() > MAX_BYTES) {
                    f.writeText(f.readLines().takeLast(KEEP_LINES_ON_ROTATE).joinToString("\n") + "\n")
                }
                f.appendText(line + "\n")
            } catch (_: Exception) {
                // 日志本身绝不能把业务搞挂
            }
            mutableLines.value = (mutableLines.value + line).takeLast(UI_LINES)
        }
    }

    /** 最近若干行（供界面显示）。 */
    fun snapshot(n: Int = UI_LINES): List<String> = mutableLines.value.takeLast(n)

    /** 复制日志到缓存目录，返回可分享的文件。 */
    fun exportCopy(): File {
        val dir = File(AppContext.app.cacheDir, "logs").apply { mkdirs() }
        val out = File(dir, "gezi-${System.currentTimeMillis()}.log")
        synchronized(lock) {
            try {
                if (file.exists()) file.copyTo(out, overwrite = true) else out.writeText("")
            } catch (_: Exception) {
                try {
                    out.writeText(mutableLines.value.joinToString("\n"))
                } catch (_: Exception) {
                }
            }
        }
        return out
    }

    /** 启动时把上一次运行的日志尾巴读进内存，界面不会一进来就空着。 */
    fun prime() {
        try {
            val f = file
            if (f.exists()) {
                mutableLines.value = f.readLines().takeLast(UI_LINES)
            }
        } catch (_: Exception) {
        }
    }
}
