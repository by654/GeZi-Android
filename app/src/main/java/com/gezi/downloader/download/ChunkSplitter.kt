package com.gezi.downloader.download

/**
 * 自研分片算法（移植自项目内旧版安卓实现的 ChunkSplitter）。
 * 片数 = max(按大小算的基础值, 有效并发 × 8)，夹取到 [1, 4096]；
 * 文件 ≥8MB 时头部切 1MB 小片，让多连接并行填头（边下边播友好）。
 */
object ChunkSplitter {
    const val MAX_REAL_CONCURRENCY = 4096

    data class Range(val start: Long, val end: Long)

    fun split(total: Long, threads: Int): List<Range> {
        if (total <= 0) return emptyList()
        var eff = if (threads > 0) minOf(threads, MAX_REAL_CONCURRENCY) else 1
        if (eff < 1) eff = 1

        val minSegBytes = when {
            total < 8L * 1024 * 1024 -> 512L * 1024
            total < 64L * 1024 * 1024 -> 256L * 1024
            else -> 128L * 1024
        }
        // 分片不宜过大：CDN 会按单连接累计字节限速，2MB 以内能兼顾 TCP 提速与及时换连接
        val maxSegBytes = if (total < 32L * 1024 * 1024) 1L * 1024 * 1024 else 2L * 1024 * 1024
        val maxPartsGuard = 65536

        var seg = total / (eff.toLong() * 8)
        if (seg < 1) seg = 1
        if (seg < minSegBytes) seg = minSegBytes
        if (seg > maxSegBytes) seg = maxSegBytes

        var n = (total + seg - 1) / seg
        if (n < 1) n = 1
        if (n > maxPartsGuard) n = maxPartsGuard.toLong()

        val finalSeg = (total + n - 1) / n

        val parts = mutableListOf<Range>()
        for (i in 0 until n) {
            val s = i * finalSeg
            if (s >= total) break
            val e = minOf(s + finalSeg - 1, total - 1)
            parts.add(Range(s, e))
        }

        val headZoneMinTotal = 8L * 1024 * 1024
        val headZoneBytes = 64L * 1024 * 1024
        val headSegBytes = 1L * 1024 * 1024
        val headMaxParts = 256

        if (total >= headZoneMinTotal) {
            val headZone = minOf(headZoneBytes, total / 4)
            var headParts = headZone / headSegBytes
            if (headParts > headMaxParts) headParts = headMaxParts.toLong()
            val headEnd = headParts * headSegBytes - 1
            val remainTotal = total - (headEnd + 1)
            if (headParts >= 2 && remainTotal >= minSegBytes) {
                val v = mutableListOf<Range>()
                var s = 0L
                for (i in 0 until headParts) {
                    v.add(Range(s, s + headSegBytes - 1))
                    s += headSegBytes
                }
                while (s < total) {
                    val e = minOf(s + finalSeg - 1, total - 1)
                    v.add(Range(s, e))
                    s = e + 1
                }
                return v
            }
        }
        return parts
    }
}
