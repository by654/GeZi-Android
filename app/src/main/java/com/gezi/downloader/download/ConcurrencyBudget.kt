package com.gezi.downloader.download

object ConcurrencyBudget {
    val maxHeapMb: Int = (Runtime.getRuntime().maxMemory() / (1024 * 1024)).toInt()

    val safeGlobalMax: Int = when {
        maxHeapMb < 160 -> 16
        maxHeapMb < 256 -> 32
        maxHeapMb < 384 -> 48
        maxHeapMb < 512 -> 64
        maxHeapMb < 768 -> 96
        else -> 128
    }

    val perTaskWorkerMax: Int = minOf(safeGlobalMax, when {
        maxHeapMb < 160 -> 8
        maxHeapMb < 256 -> 16
        maxHeapMb < 384 -> 24
        maxHeapMb < 512 -> 32
        else -> 48
    })

    fun globalCap(requested: Int): Int = requested.coerceIn(1, safeGlobalMax)

    fun underMemoryPressure(): Boolean {
        val rt = Runtime.getRuntime()
        val used = rt.totalMemory() - rt.freeMemory()
        return used > rt.maxMemory() * 88 / 100
    }

    fun effectiveGlobal(requested: Int, activeTasks: Int = 1): Int {
        val base = globalCap(requested)
        val pressured = underMemoryPressure()
        val halved = if (pressured) (base / 2).coerceAtLeast(1) else base
        val starved = if (activeTasks > 1) (halved * 2 / 3).coerceAtLeast(1) else halved
        return minOf(halved, starved).coerceAtLeast(1)
    }

    fun effectiveWorkers(requested: Int, chunkCount: Int): Int =
        minOf(requested.coerceAtLeast(1), perTaskWorkerMax, chunkCount.coerceAtLeast(1)).coerceAtLeast(1)

    fun describe(): String =
        "堆=${maxHeapMb}MB，全局安全上限=${safeGlobalMax}，单任务并发上限=${perTaskWorkerMax}"
}
