package com.gezi.downloader.download

/**
 * 分片算法。
 *
 * 核心目标不是「切得越碎越好」，而是**让每条连接跑得足够久**：
 *
 * - 分片太小（旧版 120MB 切成 755 片、平均 163KB）时，每条连接刚把 TCP 窗口撑开就结束，
 *   下一片又要重新发请求。实测阿里开局 18MB/s，几秒内塌到 1.2MB/s —— 就是被这种
 *   「请求风暴 + 每片重新慢启动」拖垮的。
 * - 分片太大又会拖尾：最后几片各占一条连接，慢的那片能让整个任务多等几分钟。
 *
 * 所以按文件大小给 256KB ~ 4MB 的目标片长，并把片数夹在 `worker×2` 到 `worker×4`
 * 之间：既保证每个 worker 至少两片好做负载均衡，又不会制造出几千个短连接。
 */
object ChunkSplitter {
    const val MAX_REAL_CONCURRENCY = 4096

    /** 最细分片，再小就纯粹是请求开销了。 */
    private const val MIN_SEGMENT = 256L * 1024

    data class Range(val start: Long, val end: Long)

    /** 按文件大小挑目标片长。 */
    private fun targetSegment(total: Long): Long = when {
        total < 4L * 1024 * 1024 -> MIN_SEGMENT       // 小文件：256KB 就够
        total < 32L * 1024 * 1024 -> 1024L * 1024     // <32MB：1MB
        total < 256L * 1024 * 1024 -> 2L * 1024 * 1024
        else -> 4L * 1024 * 1024                       // 大文件：4MB
    }

    fun split(total: Long, threads: Int): List<Range> {
        if (total <= 0) return emptyList()
        val workers = threads.coerceIn(1, MAX_REAL_CONCURRENCY)

        val target = targetSegment(total)
        // 文件本身能切出的最多片数（受最细分片限制）
        val hardMax = ((total + MIN_SEGMENT - 1) / MIN_SEGMENT).toInt().coerceAtLeast(1)
        val lower = minOf(workers.toLong() * 2, hardMax.toLong()).toInt().coerceAtLeast(1)
        val upper = maxOf(lower, minOf(workers.toLong() * 4, hardMax.toLong()).toInt())

        var parts = ((total + target - 1) / target).toInt().coerceIn(lower, upper)
        if (parts < 1) parts = 1

        val seg = (total + parts - 1) / parts
        val list = ArrayList<Range>(parts)
        var s = 0L
        while (s < total) {
            val e = minOf(s + seg - 1, total - 1)
            list.add(Range(s, e))
            s = e + 1
        }

        // 边下边播：头部切成 1MB 小片，让播放器需要的前几 MB 尽快到齐。
        // 只对大文件做，且上限 8MB —— 旧版切到 30MB 头部等价于凭空多出 30 次请求。
        val headZoneMinTotal = 64L * 1024 * 1024
        val headSegBytes = 1L * 1024 * 1024
        val headMaxParts = 8
        if (total >= headZoneMinTotal && parts > headMaxParts * 2) {
            val v = ArrayList<Range>(parts)
            var pos = 0L
            for (i in 0 until headMaxParts) {
                if (pos >= total) break
                val e = minOf(pos + headSegBytes - 1, total - 1)
                v.add(Range(pos, e))
                pos = e + 1
            }
            while (pos < total) {
                val e = minOf(pos + seg - 1, total - 1)
                v.add(Range(pos, e))
                pos = e + 1
            }
            return v
        }
        return list
    }
}
