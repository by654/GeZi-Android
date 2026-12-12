package com.gezi.downloader.util

import java.util.Locale

object Format {
    fun bytes(size: Long): String {
        if (size <= 0) return "未知"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var v = size.toDouble()
        var i = 0
        while (v >= 1024 && i < units.size - 1) {
            v /= 1024
            i++
        }
        return if (i == 0) "${size}B" else String.format(Locale.CHINA, "%.2f%s", v, units[i])
    }

    fun speed(bytesPerSec: Long): String = if (bytesPerSec > 0) bytes(bytesPerSec) + "/s" else "--"

    fun percent(downloaded: Long, total: Long): Float =
        if (total <= 0) 0f else (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}
