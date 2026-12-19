package com.gezi.downloader.util

import com.gezi.downloader.AppContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object LogStore {
    private const val FILE_NAME = "gezi.log"
    private const val MAX_BYTES = 512L * 1024
    private const val KEEP_LINES_ON_ROTATE = 200
    private const val UI_LINES = 200

    private val lock = Any()
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
    private var lastKey = ""
    private var lastAt = 0L
    private val mutableLines = MutableStateFlow<List<String>>(emptyList())

    val lines: StateFlow<List<String>> = mutableLines

    val file: File
        get() = File(AppContext.app.filesDir, FILE_NAME)

    fun i(tag: String, message: String) = write("I", tag, message)
    fun w(tag: String, message: String) = write("W", tag, message)
    fun e(tag: String, message: String) = write("E", tag, message)

    private fun write(level: String, tag: String, message: String) {
        val msg = if (message.length > 600) message.take(600) + "…" else message
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val key = "$level/$tag:$msg"
            if (key == lastKey && now - lastAt < 600L) return
            lastKey = key
            lastAt = now
            val line = "${fmt.format(Date(now))} $level/$tag: $msg"
            try {
                val f = file
                if (f.exists() && f.length() > MAX_BYTES) {
                    f.writeText(f.readLines().takeLast(KEEP_LINES_ON_ROTATE).joinToString("\n") + "\n")
                }
                f.appendText(line + "\n")
            } catch (_: Exception) {
            }
            mutableLines.value = (mutableLines.value + line).takeLast(UI_LINES)
        }
    }

    fun snapshot(n: Int = UI_LINES): List<String> = mutableLines.value.takeLast(n)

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
