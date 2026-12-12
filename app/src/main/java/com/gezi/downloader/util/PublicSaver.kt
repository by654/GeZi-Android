package com.gezi.downloader.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * 把已下载完成的文件放进公共下载目录（Download/GeZi）。
 *
 * Android 10 起用 MediaStore 写入公共目录**不需要任何存储权限**，
 * 所以默认下载位置改成这里，用户第一次装完就能直接下到能被文件管理器看到的地方。
 * Android 9 及以下写公共目录需要 WRITE_EXTERNAL_STORAGE 运行时授权，
 * 这种情况下继续留在应用私有目录（同样不需要权限），不去打扰用户。
 */
object PublicSaver {

    const val SUB_DIR = "GeZi"

    /** 是否支持无权限写入公共目录。 */
    fun supported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** 公共目录的可读路径（用于界面展示）。 */
    fun publicDirLabel(): String = "Download/$SUB_DIR"

    /**
     * 复制文件到公共下载目录并删除私有副本。
     * @return 展示用路径（如 Download/GeZi/a.zip）；失败返回 null（原文件保留）。
     */
    fun saveToPublic(context: Context, src: File, displayName: String): String? {
        if (!supported() || !src.exists()) return null
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(displayName))
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/" + SUB_DIR
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                src.inputStream().use { input -> input.copyTo(out, 256 * 1024) }
            } ?: return null
            val done = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, done, null, null)
            // 私有副本已复制成功，删掉省空间；失败也不影响公共目录里的那份
            try {
                src.delete()
                File(src.path + ".geziresume").delete()
            } catch (_: Exception) {
            }
            LogStore.i("Storage", "已保存到 ${publicDirLabel()}/$displayName")
            "${publicDirLabel()}/$displayName"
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
