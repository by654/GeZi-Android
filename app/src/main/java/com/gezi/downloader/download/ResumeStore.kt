package com.gezi.downloader.download

import android.util.Base64
import java.io.File

class ResumeChunk(val start: Long, end: Long, position: Long) {
    @Volatile var end: Long = end
    @Volatile var position: Long = position
    @Volatile var active: Boolean = false
    @Volatile var errorUntil: Long = 0L
    @Volatile var lastError: String = ""
    @Volatile var attempts: Int = 0
}

data class ResumeState(
    var totalBytes: Long = 0,
    var sourceKey: String = "",
    val chunks: List<ResumeChunk> = emptyList()
) {
    fun isUsable(): Boolean {
        if (chunks.isEmpty() || totalBytes <= 0) return false
        val sorted = chunks.sortedBy { it.start }
        var next = 0L
        for (c in sorted) {
            if (c.start != next) return false
            if (c.end < c.start || c.end >= totalBytes) return false
            if (c.position < c.start || c.position > c.end + 1) return false
            next = c.end + 1
        }
        return next == totalBytes
    }

    fun downloadedBytes(): Long = chunks.sumOf { it.position - it.start }
}

object ResumeStore {
    private const val MAGIC = "GZRESUME"
    private const val VERSION = 1

    fun statePathOf(targetPath: String) = "$targetPath.geziresume"

    fun load(targetPath: String): ResumeState? {
        val file = File(statePathOf(targetPath))
        if (!file.exists()) return null
        val lines = try {
            file.readLines()
        } catch (_: Exception) {
            return null
        }
        if (lines.size < 3) return null
        val head = lines[0].trim().split(' ')
        if (head.size < 2 || head[0] != MAGIC || head[1].toIntOrNull() != VERSION) return null

        var total = 0L
        var sourceKey = ""
        val chunks = mutableListOf<ResumeChunk>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isEmpty()) continue
            val sp = line.indexOf(' ')
            if (sp <= 0) return null
            val tag = line.substring(0, sp)
            val rest = line.substring(sp + 1).trim()
            when (tag) {
                "total" -> total = rest.toLongOrNull() ?: return null
                "sourcekey" -> sourceKey = decode(rest)
                "chunk" -> {
                    val parts = rest.split(' ')
                    if (parts.size < 3) return null
                    val start = parts[0].toLongOrNull() ?: return null
                    val end = parts[1].toLongOrNull() ?: return null
                    val pos = parts[2].toLongOrNull() ?: return null
                    chunks.add(ResumeChunk(start, end, pos))
                }
            }
        }
        val state = ResumeState(total, sourceKey, chunks)
        return if (state.isUsable()) state else null
    }

    fun save(targetPath: String, state: ResumeState?) {
        if (state == null || state.chunks.isEmpty()) return
        val sb = StringBuilder()
        sb.append(MAGIC).append(' ').append(VERSION).append('\n')
        sb.append("total ").append(state.totalBytes).append('\n')
        sb.append("sourcekey ").append(encode(state.sourceKey)).append('\n')
        for (c in state.chunks) {
            sb.append("chunk ").append(c.start).append(' ').append(c.end)
                .append(' ').append(c.position).append('\n')
        }
        val path = statePathOf(targetPath)
        val tmp = File("$path.tmp")
        try {
            tmp.writeText(sb.toString())
            val dest = File(path)
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
        } catch (_: Exception) {
        }
    }

    fun clear(targetPath: String) {
        try {
            File(statePathOf(targetPath)).delete()
        } catch (_: Exception) {
        }
    }

    private fun encode(v: String?): String =
        if (v.isNullOrEmpty()) "" else Base64.encodeToString(v.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun decode(v: String?): String = try {
        if (v.isNullOrEmpty()) "" else String(Base64.decode(v, Base64.NO_WRAP), Charsets.UTF_8)
    } catch (_: Exception) {
        ""
    }
}
