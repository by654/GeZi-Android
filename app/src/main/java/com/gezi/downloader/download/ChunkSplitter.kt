package com.gezi.downloader.download

object ChunkSplitter {
    const val MAX_REAL_CONCURRENCY = 4096

    private const val MIN_SEGMENT = 16L * 1024

    data class Range(val start: Long, val end: Long)

    private fun targetSegment(total: Long): Long = when {
        total < 512L * 1024 -> 16L * 1024
        total < 2L * 1024 * 1024 -> 32L * 1024
        total < 8L * 1024 * 1024 -> 128L * 1024
        total < 32L * 1024 * 1024 -> 1024L * 1024
        total < 256L * 1024 * 1024 -> 2L * 1024 * 1024
        else -> 4L * 1024 * 1024
    }

    fun split(total: Long, threads: Int): List<Range> {
        if (total <= 0) return emptyList()
        val workers = threads.coerceIn(1, MAX_REAL_CONCURRENCY)

        val target = targetSegment(total)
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
