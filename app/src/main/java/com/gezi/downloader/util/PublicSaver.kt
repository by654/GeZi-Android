package com.gezi.downloader.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

object PublicSaver {

    const val SUB_DIR = "GeZi"

    fun supported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    fun publicDirLabel(): String = "Download/$SUB_DIR"

    fun saveToPublic(
        context: Context,
        src: File,
        displayName: String,
        subDir: String? = null
    ): String? {
        if (!supported() || !src.exists()) return null
        val relative = buildString {
            append(Environment.DIRECTORY_DOWNLOADS).append('/').append(SUB_DIR)
            if (!subDir.isNullOrBlank()) append('/').append(subDir)
        }
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(displayName))
                put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            try {
                val out = resolver.openOutputStream(uri)
                    ?: throw java.io.IOException("无法打开输出流")
                out.use { o ->
                    src.inputStream().use { input -> input.copyTo(o, 256 * 1024) }
                }
                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            try {
                src.delete()
                File(src.path + ".geziresume").delete()
            } catch (_: Exception) {
            }
            LogStore.i("Storage", "已保存到 $relative/$displayName")
            if (subDir.isNullOrBlank()) "${publicDirLabel()}/$displayName"
            else "${publicDirLabel()}/$subDir/$displayName"
        } catch (e: Exception) {
            LogStore.w("Storage", "写入公共目录失败，保留在应用目录：${e.message}")
            null
        }
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        "apk" -> "application/vnd.android.package-archive"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }
}
