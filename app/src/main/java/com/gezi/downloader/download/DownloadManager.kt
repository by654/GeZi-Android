package com.gezi.downloader.download

import android.content.Context
import com.gezi.downloader.AppContext
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.pan.PanProviderRegistry
import com.gezi.downloader.store.SpeedTier
import com.gezi.downloader.util.LogStore
import com.gezi.downloader.util.PublicSaver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

/** 单个分片的最大重试次数（对齐 Windows「失败永不判死」：真正的兜底是零进展熔断）。 */
private const val MAX_ATTEMPTS = 40

/** 单任务最多换链次数。 */
private const val MAX_REFRESH = 8

/** 慢连接观察窗口：10 秒一轮（对齐 Windows LowestSpeedLimitSeconds）。 */
private const val SLOW_WINDOW_MS = 10_000L

/** 单分片最多因「太慢」换几次连接（对齐 Windows MaxSpeedReconnects）。 */
private const val MAX_SPEED_RECONNECTS = 3

/** 绝对兜底判慢线；只在还没有同伴中位数时使用（对齐 Windows LowestSpeedLimit）。 */
private const val ABS_SLOW_FLOOR = 16L * 1024

/** 死亡底线：低于它的连接不管同伴多慢都换（对齐 Windows SlowWatchdog.DeathFloorBps）。 */
private const val DEATH_FLOOR = 4L * 1024

/** 判慢相对比例：低于同时在飞连接速度中位数的 50%。 */
private const val SLOW_RATIO = 0.5

/** 零进展熔断：连续多少轮一个字节都没读进就歇一会儿（对齐 Windows StalledChunkRounds）。 */
private const val STALL_ROUNDS = 30

/** 零进展熔断后的冷却时长（对齐 Windows StalledChunkCooldownSeconds）。 */
private const val STALL_COOLDOWN_MS = 30_000L

/**
 * 「因太慢而换连接」的全局节流（对齐 Windows SpeedReconnectGovernor）：
 * 滚动 10 秒内最多放行 4 次，避免几百路连接同时换连接把吞吐打进地板。
 * 只拦「慢但还活着」，出错重连不受此限。
 */
private object SpeedReconnectGovernor {
    private const val WINDOW_MS = 10_000L
    private const val MAX_PER_WINDOW = 4
    private val lock = Object()
    private var windowStart = 0L
    private var count = 0

    fun tryAcquire(): Boolean = synchronized(lock) {
        val now = System.currentTimeMillis()
        if (windowStart == 0L || now - windowStart >= WINDOW_MS) {
            windowStart = now
            count = 1
            true
        } else {
            count++
            count <= MAX_PER_WINDOW
        }
    }
}

/**
 * 慢启动闸门（对齐 Windows SlowStartGate）：分批放行 worker，
 * 1 → 2 → 4 → 16 → 256…（平方增长），避免开局几百条连接同时建连被 CDN 判成异常流量。
 */
private class SlowStartGate(private val maxWorkers: Int) {
    @Volatile private var allowed = 1
    private val lock = Object()

    fun advance(): Int = synchronized(lock) {
        val cur = allowed
        val next = when {
            cur >= maxWorkers -> cur
            cur < 1 -> 1
            cur == 1 -> minOf(2, maxWorkers)
            cur > maxWorkers / cur -> maxWorkers
            else -> minOf(cur * cur, maxWorkers)
        }
        if (next > cur) {
            allowed = next
            lock.notifyAll()
        }
        next
    }

    fun openAll() = synchronized(lock) {
        allowed = maxWorkers
        lock.notifyAll()
    }

    /** 换链后重新爬坡：等待中的 worker 重新排队，避免同一瞬间重建全部连接。 */
    fun reset() = synchronized(lock) {
        allowed = 1
        lock.notifyAll()
    }

    /** 等到本 worker 的轮次；期间若已该收手就返回 false。 */
    fun awaitTurn(index: Int, shouldStop: () -> Boolean): Boolean {
        while (index >= allowed) {
            if (shouldStop()) return false
            synchronized(lock) {
                if (index < allowed) return true
                lock.wait(200)
            }
        }
        return true
    }
}

/** 需要做结构完整性校验的压缩包类扩展名。 */
private val ARCHIVE_EXTENSIONS = listOf(
    ".zip", ".apk", ".apks", ".xapk", ".jar", ".xlsx", ".docx", ".pptx",
    ".epub", ".7z", ".rar", ".tar", ".gz", ".xz", ".bz2", ".tgz"
)

/** 超过该大小的压缩包跳过全量 CRC 校验，避免校验本身耗时过长。 */
private const val MAX_VERIFY_BYTES = 512L * 1024 * 1024

/** 全局限速器：所有任务共享一份配额。 */
private class RateLimiter(private val limitProvider: () -> Long) {
    private val lock = Object()
    private var windowStart = System.currentTimeMillis()
    private var windowBytes = 0L

    fun acquire(n: Int): Int {
        val maxBytesPerSecond = limitProvider()
        if (maxBytesPerSecond <= 0) return n
        if (n >= maxBytesPerSecond) return n
        synchronized(lock) {
            while (true) {
                val now = System.currentTimeMillis()
                val elapsed = now - windowStart
                if (elapsed >= 1000) {
                    windowStart = now
                    windowBytes = 0
                }
                if (windowBytes + n <= maxBytesPerSecond) {
                    windowBytes += n
                    return n
                }
                val waitMs = 1000 - elapsed
                if (waitMs > 0) {
                    try {
                        lock.wait(waitMs.coerceIn(1, 1000))
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return n
                    }
                }
            }
        }
    }
}

/**
 * HTTP 传输：OkHttp，**强制 HTTP/1.1**。
 *
 * 为什么不能用 HTTP/2：夸克/UC 的 CDN 是「按 TCP 连接」限速的，
 * 而 OkHttp 的 HTTP/2 会把同主机的几百个 Range 请求多路复用到 5 条以内的 TCP 上，
 * 于是 256 个分片共享 5 条连接的配额 —— 实测掉到 99KB/s（每条约 20KB/s）。
 * 走 HTTP/1.1 时每个并发分片各自一条 TCP，才对应 Windows 版「一个分片一条连接」的模型。
 * 同时 H2 的 64KB 流控窗口在几百个流上会造成严重队头阻塞。
 * 302 跳转仍由 OkHttp 保留 Range / Cookie / Referer，不会落回 HttpURLConnection 丢头的老坑。
 */
private val httpClient: okhttp3.OkHttpClient by lazy {
    okhttp3.OkHttpClient.Builder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .connectionPool(okhttp3.ConnectionPool(128, 5, java.util.concurrent.TimeUnit.MINUTES))
        // 只走 HTTP/1.1：每个分片独占一条 TCP，避免几百个 Range 复用到 5 条连接后被按连接限速
        .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
        .build()
}

private fun buildRequest(
    url: String,
    headers: Map<String, String>,
    rangeStart: Long = -1,
    rangeEnd: Long = -1
): okhttp3.Request {
    val builder = okhttp3.Request.Builder().url(url).get()
    headers.forEach { (k, v) -> if (v.isNotEmpty()) builder.header(k, v) }
    builder.header("Accept-Encoding", "identity")
    if (rangeStart >= 0 && rangeEnd >= 0) {
        builder.header("Range", "bytes=$rangeStart-$rangeEnd")
    }
    return builder.build()
}

/** 换链后让在途分片断流重连的信号（不计入失败次数）。 */
private class ReconnectSignal : RuntimeException("link-switched")

/** 「这条连接太慢，换一条」——零退避、不计失败次数（对齐 Windows SlowReconnectException）。 */
private class SlowReconnectSignal(val bps: Double) : RuntimeException("slow-reconnect")

/** 单个分片的慢连接观察窗口状态（跨重连保留）。 */
private class ChunkWatch {
    var windowStart = System.currentTimeMillis()
    var windowBytes = 0L
    var speedReconnects = 0
}

/** 中位数（对齐 Windows SlowWatchdog.Median）：不受少数快连接拉高的影响。 */
private fun medianOf(values: List<Double>): Double {
    if (values.isEmpty()) return 0.0
    val sorted = values.map { if (it > 0) it else 0.0 }.sorted()
    val n = sorted.size
    return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
}

/**
 * 判慢后是否值得断开重连（对齐 Windows SlowWatchdog.ShouldReconnect）：
 * 已下完不换；窗口内 0 字节（彻底挂死）必换；否则按当前速度还要下超过重连成本才换。
 */
private fun worthReconnect(bps: Double, remainingBytes: Long, costMs: Long): Boolean {
    if (remainingBytes <= 0) return false
    if (bps <= 0) return true
    return remainingBytes * 1000.0 / bps > costMs
}

private data class ProbeResult(val status: Int, val supportsRange: Boolean, val totalBytes: Long)

private fun probeUrl(url: String, headers: Map<String, String>): ProbeResult {
    return try {
        httpClient.newCall(buildRequest(url, headers, 0, 0)).execute().use { resp ->
            val code = resp.code
            val supportsRange = code == 206
            val total = when {
                code == 206 -> resp.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: 0L
                code == 200 -> resp.body?.contentLength()?.takeIf { it > 0 } ?: 0L
                else -> 0L
            }
            ProbeResult(code, supportsRange, total)
        }
    } catch (_: Exception) {
        ProbeResult(-1, false, 0)
    }
}

/** 服务器忽略 Range（对分片请求返回 200 全量体），需要退回单连接整文件下载。 */
private class RangeUnsupportedException : java.io.IOException("服务器不支持分段下载")

private fun parseContentRangeStart(header: String?): Long {
    if (header.isNullOrEmpty()) return -1
    val idx = header.indexOf("bytes")
    if (idx < 0) return -1
    val rest = header.substring(idx + 5).trim()
    val dash = rest.indexOf('-')
    if (dash <= 0) return -1
    return rest.substring(0, dash).trim().toLongOrNull() ?: -1
}

/** 并发安全落盘：FileChannel 定位写（pwrite）不动通道读写位置。 */
private fun writeAt(channel: FileChannel, buffer: ByteArray, length: Int, position: Long) {
    val bb = ByteBuffer.wrap(buffer, 0, length)
    var pos = position
    while (bb.hasRemaining()) {
        val n = channel.write(bb, pos)
        if (n <= 0) throw java.io.IOException("写入文件失败")
        pos += n
    }
}

/**
 * 下载引擎（移植自项目内旧版安卓实现）：
 * 手动重定向 + Range 探测 + 分片并发 + FileChannel 定位写 + 断点续传 + 换链 + 完整性校验。
 */
class DownloadManager(private val context: Context) {

    private val _tasks = MutableStateFlow<List<TaskInfo>>(emptyList())
    val tasks: StateFlow<List<TaskInfo>> = _tasks

    private val runners = CopyOnWriteArrayList<Runner>()
    private val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorStarted = false
    private val notified = ConcurrentHashMap.newKeySet<String>()

    private val limiter = RateLimiter { settings.maxTotalSpeedKB * 1024 }

    private val settings get() = AppContext.settingsStore

    @Volatile private var lastPersistAt = 0L

    val downloadDir: File
        get() {
            val custom = settings.downloadDir
            if (custom.isNotEmpty()) {
                val dir = File(custom)
                if ((dir.exists() || dir.mkdirs()) && dir.canWrite()) return dir
            }
            return File(context.getExternalFilesDir(null) ?: context.filesDir, "GeZiDownloads")
                .apply { mkdirs() }
        }

    // ---------------- 对外 API ----------------

    fun enqueue(task: DownloadTask) {
        if (runners.any { it.spec.id == task.id }) return
        val runner = Runner(task, targetFileOf(task).absolutePath)
        runners.add(runner)
        ensureMonitor()
        publish()
        LogStore.i("Download", "任务入队：${task.name}（${task.size / 1024}KB，${task.panKind.name}）")
    }

    fun pause(id: String) = runners.firstOrNull { it.spec.id == id }?.pause()
    fun resume(id: String) = runners.firstOrNull { it.spec.id == id }?.resume()
    fun cancel(id: String) = runners.firstOrNull { it.spec.id == id }?.cancel()

    fun remove(id: String) {
        val r = runners.firstOrNull { it.spec.id == id } ?: return
        r.cancel()
        runners.remove(r)
        notified.remove(id)
        publish(force = true)
    }

    /**
     * 启动时恢复上次的任务列表（不依赖内存）。
     * 未完成的按原状态回到队列：之前在跑的继续跑，暂停的保持暂停，已完成的只留记录。
     */
    fun restore() {
        val saved = TaskStore.loadAll()
        if (saved.isEmpty()) return
        var resumed = 0
        for (s in saved) {
            if (runners.any { it.spec.id == s.task.id }) continue
            val task = TaskStore.revive(s)
            val runner = Runner(task, targetFileOf(task).absolutePath)
            runner.downloaded = s.downloaded
            when (s.state) {
                DownloadState.Running, DownloadState.Pending -> {
                    runner.state = DownloadState.Pending
                    resumed++
                }
                DownloadState.Paused -> runner.state = DownloadState.Paused
                DownloadState.Failed -> {
                    runner.state = DownloadState.Failed
                    runner.error = "上次运行未完成，可点继续"
                }
                DownloadState.Completed -> {
                    runner.state = DownloadState.Completed
                    runner.downloaded = if (s.task.size > 0) s.task.size else s.downloaded
                    runner.total = if (s.task.size > 0) s.task.size else runner.total
                }
                DownloadState.Canceled -> continue
            }
            runners.add(runner)
        }
        if (runners.isNotEmpty()) {
            ensureMonitor()
            publish(force = true)
            LogStore.i("Download", "已恢复 ${runners.size} 个任务（其中 $resumed 个继续下载）")
        }
    }

    /** 把任务列表写盘；[force] 为 false 时 2 秒内最多写一次，避免高频 IO。 */
    private fun persist(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastPersistAt < 2_000L) return
        lastPersistAt = now
        val snapshot = _tasks.value.map {
            TaskStore.Snapshot(it.task, it.progress.state, it.progress.downloaded)
        }
        monitorScope.launch { TaskStore.saveAll(snapshot) }
    }

    // ---------------- 调度 ----------------

    private fun ensureMonitor() {
        if (monitorStarted) return
        monitorStarted = true
        monitorScope.launch {
            while (true) {
                try {
                    val limit = settings.concurrentTasks
                        .coerceIn(1, SpeedTier.concurrentLimit(settings.speedTier))
                    val running = runners.count { it.state == DownloadState.Running }
                    if (running < limit) {
                        runners.firstOrNull { it.state == DownloadState.Pending }?.start()
                    }
                    publish()
                    runners.filter {
                        it.state == DownloadState.Completed || it.state == DownloadState.Failed
                    }.forEach { notified.add(it.spec.id) }
                } catch (_: Exception) {
                }
                delay(400)
            }
        }
    }

    private fun publish(force: Boolean = false) {
        _tasks.value = runners.map { it.snapshot() }
        persist(force)
    }

    // ---------------- 文件命名 ----------------

    private fun targetFileOf(task: DownloadTask): File {
        val dir = downloadDir
        var name = task.name.ifBlank { "download_${task.id.take(8)}" }
        name = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        var f = File(dir, name)
        var n = 1
        while (f.exists() && f.length() != task.size) {
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            f = File(dir, "${base}($n)$ext")
            n++
        }
        return f
    }

    /**
     * 每个任务的并发分片数：速度档位天花板 → 网盘线程数 → 分片并发上限，
     * 再按「当前在跑的任务数」分摊同一档位的连接预算（避免 8 个任务各自开满被打成风控）。
     */
    private fun threadsFor(task: DownloadTask): Int {
        val tier = settings.speedTier
        val cap = SpeedTier.ceiling(tier)
        val running = runners.count { it.state == DownloadState.Running }.coerceAtLeast(1)
        val share = (cap / running).coerceAtLeast(16)
        // 每条 worker 约 64KB 读缓冲，按可用堆给一道兜底，防止超载档在小内存机上 OOM
        val memCap = (Runtime.getRuntime().maxMemory() / (256 * 1024)).toInt().coerceAtLeast(32)
        val want = minOf(settings.threadsOf(task.panKind.name), settings.hddThreads, cap, share, memCap)
        return want.coerceIn(1, 4096)
    }

    // ---------------- 单个任务 ----------------

    private inner class Runner(val spec: DownloadTask, val targetPath: String) {
        @Volatile var state: DownloadState = DownloadState.Pending
        @Volatile var total: Long = spec.size
        @Volatile var downloaded: Long = 0
        @Volatile var speed: Long = 0
        @Volatile var error: String = ""

        /** 完成后最终的可见路径（公共下载目录或应用目录）。 */
        @Volatile var savedPath: String = ""

        @Volatile private var url: String = spec.url
        @Volatile private var headers: Map<String, String> = spec.headers

        /** 换链代数：变化后在途分片断流重连（对应 Windows 的 RequestReconnectUnfinished）。 */
        @Volatile private var linkGeneration = 0

        /** 本轮峰值 / 全局峰值 / 平滑速度，对应 Windows 的 peakBps / globalPeakBps / DisplaySpeed。 */
        private var peakBps = 0.0
        private var globalPeakBps = 0.0
        private var smoothBps = 0.0
        private var peakSmoothBps = 0.0

        /** 换链后请求「重开慢启动闸门」，让分片分批重连而不是同时握手。 */
        @Volatile private var gateResetRequested = false
        private var lastEvalAt = 0L
        private var lastEvalBytes = 0L
        private var lowStreak = 0
        private var roundStartAt = 0L
        private var nextHealAt = 0L

        /** 直链池：单向消费，用完才重新取（Windows 定稿策略）。 */
        private val linkPool = java.util.concurrent.CopyOnWriteArrayList<String>()
        private var poolCursor = 0

        /** 在途请求，换链时统一 cancel，做到「全部未完成分片断流重连」。 */
        private val activeCalls: MutableSet<okhttp3.Call> =
            java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

        /** 各在途分片本轮窗口速度（字节/秒），用于算中位数判慢线。 */
        private val chunkBps = ConcurrentHashMap<Long, Double>()

        /** 由同伴中位数推出的动态判慢线；0 = 本轮还没有样本。 */
        @Volatile private var dynamicFloorBps = 0.0

        /** 收尾期标记：在飞分片很少时抬高换连接门槛。 */
        @Volatile private var endgameNow = false

        init {
            if (spec.urls.isNotEmpty() && settings.linkPool) {
                linkPool.addAll(spec.urls.filter { it.isNotBlank() && it != spec.url })
                url = spec.urls.firstOrNull { it.isNotBlank() } ?: spec.url
                poolCursor = 1
            }
            if (url.isBlank()) url = spec.url
            roundStartAt = System.currentTimeMillis()
            lastEvalAt = roundStartAt
        }

        private fun cancelAllCalls() {
            for (call in activeCalls) {
                try {
                    call.cancel()
                } catch (_: Exception) {
                }
            }
        }

        private val paused = AtomicBoolean(false)
        private val cancelled = AtomicBoolean(false)
        private val runningFlag = AtomicBoolean(false)
        private var refreshUsed = 0

        fun snapshot(): TaskInfo = TaskInfo(
            task = spec.copy(url = url),
            progress = DownloadProgress(downloaded, total, speed, state, error),
            filePath = if (state == DownloadState.Completed) savedPath.ifEmpty { targetPath } else ""
        )

        fun start() {
            // 冷却期间 monitor 会反复调用 start()，这里直接忽略
            if (paused.get()) return
            if (!runningFlag.compareAndSet(false, true)) return
            state = DownloadState.Running
            paused.set(false)
            cancelled.set(false)
            error = ""
            Thread({ runEngine() }, "gezi-task-${spec.id.take(8)}").start()
        }

        fun pause() {
            paused.set(true)
            if (state == DownloadState.Running || state == DownloadState.Pending) {
                state = DownloadState.Paused
            }
        }

        fun resume() {
            if (state != DownloadState.Paused && state != DownloadState.Failed) return
            start()
        }

        fun cancel() {
            cancelled.set(true)
            paused.set(false)
            if (state != DownloadState.Completed) state = DownloadState.Canceled
        }

        private fun runEngine() {
            LogStore.i("Download", "开始下载：${spec.name}（${spec.panKind.name}，线程 ${threadsFor(spec)}）")
            try {
                val targetFile = File(targetPath)
                targetFile.parentFile?.mkdirs()

                var sizeKnown = total > 0
                var supportsRange = false
                if (!sizeKnown || threadsFor(spec) > 1) {
                    var probe = probeUrl(url, headers)
                    var probeTry = 0
                    while ((probe.status == 401 || probe.status == 403 || probe.status == 412) && probeTry < 3) {
                        LogStore.w("Download", "探测返回 ${probe.status}，续期请求头并换链（第 ${probeTry + 1} 次）")
                        // 401/403 常见于 Cookie 过期：先续期请求头，再换链
                        if (probe.status == 401 || probe.status == 403) {
                            spec.headerRefresher?.invoke()?.let { headers = it }
                        }
                        if (!healToNextLink()) break
                        probeTry++
                        Thread.sleep(1200L * probeTry)
                        probe = probeUrl(url, headers)
                    }
                    if (probe.totalBytes > 0) {
                        if (!sizeKnown) total = probe.totalBytes
                        supportsRange = probe.supportsRange
                    }
                }
                val known = total

                if (known <= 0 || !supportsRange) {
                    runStreamDownload(targetFile)
                } else {
                    try {
                        runChunkedDownload(targetFile, known)
                    } catch (_: RangeUnsupportedException) {
                        ResumeStore.clear(targetPath)
                        try {
                            targetFile.delete()
                        } catch (_: Exception) {
                        }
                        downloaded = 0
                        runStreamDownload(targetFile)
                    }
                }

                if (state == DownloadState.Completed) verifyResult(targetFile)
                if (state == DownloadState.Completed) finishTask(targetFile)
            } catch (e: Exception) {
                if (!cancelled.get() && !paused.get()) {
                    state = DownloadState.Failed
                    error = when {
                        (e.message ?: "").contains("412") ->
                            "HTTP 412 · 网盘风控拦截（已自动换链仍失败，请降低并发或稍后重试）"
                        else -> e.message ?: e.javaClass.simpleName
                    }
                    LogStore.e("Download", "任务失败：${spec.name} · $error")
                }
            } finally {
                runningFlag.set(false)
                if (state == DownloadState.Completed) {
                    LogStore.i("Download", "任务完成：${spec.name} ${downloaded / 1024}KB → $targetPath")
                }
                publish(force = true)
            }
        }

        /** 完成后：严格哈希校验 + 清理云盘转存副本。 */
        private fun finishTask(file: File) {
            if (settings.strictVerify) {
                val mismatch = verifyHash(file)
                if (mismatch != null) {
                    state = DownloadState.Failed
                    error = mismatch
                    return
                }
            }
            if (settings.autoClean && spec.storedId.isNotEmpty()) {
                try {
                    val account = AppContext.accountStore.byKind(spec.panKind)
                    if (account != null) {
                        runBlocking {
                            PanProviderRegistry.create(spec.panKind, account.credential)
                                .cleanupStored(listOf(spec.storedId))
                        }
                    }
                } catch (_: Exception) {
                }
            }
            state = DownloadState.Completed
            downloaded = file.length()
            speed = 0

            // 默认落到公共下载目录（Android 10+ 无需存储权限）；失败就保留在应用目录
            if (settings.publicDownloads && settings.downloadDir.isEmpty()) {
                val public = PublicSaver.saveToPublic(context, file, file.name)
                if (public != null) savedPath = public
            }
        }

        private fun verifyHash(file: File): String? {
            return try {
                fun digest(algo: String): String {
                    val md = MessageDigest.getInstance(algo)
                    file.inputStream().use { input ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            md.update(buf, 0, n)
                        }
                    }
                    return md.digest().joinToString("") { "%02x".format(it) }
                }
                if (spec.md5.isNotEmpty() && !digest("MD5").equals(spec.md5, true)) return "哈希校验不通过（MD5）"
                if (spec.sha1.isNotEmpty() && !digest("SHA-1").equals(spec.sha1, true)) return "哈希校验不通过（SHA1）"
                if (spec.sha256.isNotEmpty() && !digest("SHA-256").equals(spec.sha256, true)) return "哈希校验不通过（SHA256）"
                null
            } catch (_: Exception) {
                null
            }
        }

        /**
         * 降速自愈（对齐 Windows FusionDownloader）：
         * 每 2 秒采样，平滑速度跌破网盘绝对下限、或瞬时跌破本轮峰值 30%，
         * 连续 3 次（6 秒）且不在换链后 12 秒爬升期，就换下一条链，
         * 并让所有未完成分片断流重连（热切换，不清进度）。
         */
        private fun maybeHealSlow() {
            val now = System.currentTimeMillis()
            if (now - lastEvalAt < 2_000L) return
            val elapsedSec = ((now - lastEvalAt) / 1000.0).coerceAtLeast(0.5)
            val instBps = ((downloaded - lastEvalBytes) / elapsedSec).coerceAtLeast(0.0)
            lastEvalAt = now
            lastEvalBytes = downloaded
            smoothBps = if (smoothBps <= 0) instBps else smoothBps * 0.6 + instBps * 0.4
            if (instBps > peakBps) peakBps = instBps
            if (instBps > globalPeakBps) globalPeakBps = instBps
            if (smoothBps > peakSmoothBps) peakSmoothBps = smoothBps

            val floor = healFloorBps(spec.panKind)
            val inRampUp = now - roundStartAt < 12_000L
            // 绝对判据：只有本任务曾经跑到过该网盘的下限之上才启用
            val lowAbs = globalPeakBps >= floor && smoothBps < floor
            // 相对判据：用**平滑峰值**比较，且要求跑到过 1MB/s 以上。
            // 用 2 秒瞬时值对比峰值会把正常抖动误判成掉速，一误判就全断重连，越换越慢。
            val lowRel = peakSmoothBps >= 1.0 * 1024 * 1024 && smoothBps < peakSmoothBps * 0.3
            val low = !inRampUp && (lowAbs || lowRel)
            lowStreak = if (low) lowStreak + 1 else 0
            if (lowStreak < 3) return
            if (now < nextHealAt) return
            LogStore.w(
                "Download",
                "判定掉速：平滑 ${(smoothBps / 1024).toLong()}KB/s，平滑峰值 ${(peakSmoothBps / 1024).toLong()}KB/s，" +
                    "全局峰值 ${(globalPeakBps / 1024).toLong()}KB/s，下限 ${(floor / 1024).toLong()}KB/s，连续 $lowStreak 次"
            )
            if (healToNextLink()) {
                lowStreak = 0
                // 换链后 60 秒内不再判掉速：全断重连本身有 2~3 秒空窗，
                // 20 秒一轮会变成「一直在重连」，反而把速度压到几百 KB。
                nextHealAt = now + 60_000L
            } else {
                // 换不到链就拉开判定间隔，避免每 6 秒空转
                lowStreak = 0
                nextHealAt = now + 60_000L
            }
        }

        private fun healFloorBps(kind: PanKind): Double = when (kind) {
            PanKind.Xunlei -> 512.0 * 1024
            PanKind.Aliyun -> 2.5 * 1024 * 1024
            PanKind.Uc -> 1.5 * 1024 * 1024
            else -> 5.0 * 1024 * 1024
        }

        /** 取池里的下一条链；池空则重新取一条。拿到后热切换并让在途分片重连。 */
        private fun healToNextLink(): Boolean {
            if (refreshUsed >= MAX_REFRESH) return false
            refreshUsed++
            var next: String? = null
            // 1) 池内单向消费
            synchronized(linkPool) {
                while (poolCursor < linkPool.size) {
                    val candidate = linkPool[poolCursor]
                    poolCursor++
                    if (candidate.isNotBlank() && candidate != url) {
                        next = candidate
                        break
                    }
                }
            }
            // 2) 池空：向宿主重新取一条
            // 🚨 必须带超时：这段跑在监控线程上，取链一旦挂住，整个速度统计和自愈都会停摆
            if (next == null && spec.refresher != null) {
                next = try {
                    runBlocking {
                        kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                            spec.refresher?.invoke()
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            }
            if (next.isNullOrEmpty() || next == url) return false

            url = next
            LogStore.i(
                "Download",
                "换链 #$refreshUsed：已下 $downloaded/${total}，平滑 ${(smoothBps / 1024).toLong()}KB/s，新链 ${next.take(60)}"
            )
            // 新链配新 Cookie
            spec.headerRefresher?.invoke()?.let { headers = it }
            // 全部未完成分片断流，用新链重建
            linkGeneration++
            cancelAllCalls()
            roundStartAt = System.currentTimeMillis()
            peakBps = 0.0
            smoothBps = 0.0
            peakSmoothBps = 0.0
            lastEvalBytes = downloaded
            lastEvalAt = roundStartAt
            // 重连也要分批：128 条连接同一瞬间重新握手会被 CDN 判成异常流量，越换越慢
            gateResetRequested = true
            error = "已切换直链，分片重连中…"
            return true
        }

        // ---------------- 单连接流式下载 ----------------

        private fun runStreamDownload(targetFile: File) {
            val tmp = File(targetFile.path + ".part")
            try {
                var attempt = 0
                var call: okhttp3.Call
                var resp: okhttp3.Response
                while (true) {
                    call = httpClient.newCall(buildRequest(url, headers))
                    resp = call.execute()
                    val code = resp.code
                    if (code in 200..299) break
                    resp.close()
                    attempt++
                    if ((code == 401 || code == 403 || code == 412) && attempt <= 3 && healToNextLink()) {
                        Thread.sleep(1200L * attempt)
                        continue
                    }
                    state = DownloadState.Failed
                    error = "HTTP $code"
                    return
                }
                resp.use { response ->
                    val len = response.body?.contentLength() ?: -1
                    if (len > 0) total = len
                    val input = response.body?.byteStream() ?: throw java.io.IOException("响应为空")
                    var lastBytes = 0L
                    var lastTick = System.currentTimeMillis()
                    val speedBytes = AtomicLong(0)
                    tmp.outputStream().use { out ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            if (cancelled.get() || paused.get()) {
                                state = if (paused.get()) DownloadState.Paused else DownloadState.Canceled
                                return
                            }
                            val n = input.read(buffer)
                            if (n <= 0) break
                            val allowed = limiter.acquire(n)
                            out.write(buffer, 0, allowed)
                            downloaded += allowed
                            speedBytes.addAndGet(allowed.toLong())
                            val now = System.currentTimeMillis()
                            if (now - lastTick >= 1000) {
                                speed = speedBytes.getAndSet(0).coerceAtLeast(downloaded - lastBytes)
                                lastBytes = downloaded
                                lastTick = now
                            }
                        }
                    }
                }
                if (paused.get()) {
                    state = DownloadState.Paused
                    return
                }
                if (cancelled.get()) {
                    state = DownloadState.Canceled
                    tmp.delete()
                    return
                }
                if (targetFile.exists()) targetFile.delete()
                tmp.renameTo(targetFile)
                val expected = total
                if (expected > 0 && targetFile.length() != expected) {
                    state = DownloadState.Failed
                    error = "下载不完整（${targetFile.length()} / $expected）"
                    return
                }
                state = DownloadState.Completed
                downloaded = targetFile.length()
                speed = 0
            } catch (e: Exception) {
                if (!cancelled.get() && !paused.get()) {
                    state = DownloadState.Failed
                    error = e.message ?: e.javaClass.simpleName
                }
            }
        }

        // ---------------- 分片下载 ----------------

        private fun runChunkedDownload(targetFile: File, known: Long) {
            var raf: RandomAccessFile? = null
            try {
                val effThreads = threadsFor(spec)
                var chunks = ChunkSplitter.split(known, effThreads)
                    .map { ResumeChunk(it.start, it.end, it.start) }
                val fileIntact = targetFile.exists() && targetFile.length() == known
                val resume = if (fileIntact) ResumeStore.load(targetPath) else null
                if (resume != null && resume.totalBytes == known &&
                    resume.chunks.size == chunks.size &&
                    resume.chunks.sortedBy { it.start }.map { it.start } == chunks.map { it.start }
                ) {
                    chunks = resume.chunks.sortedBy { it.start }
                } else {
                    ResumeStore.clear(targetPath)
                }
                downloaded = chunks.sumOf { it.position - it.start }
                LogStore.i(
                    "Download",
                    "分片下载：${spec.name} 总 ${known / 1024}KB，线程 $effThreads，片数 ${chunks.size}，" +
                        "链池 ${linkPool.size}，已下 ${downloaded / 1024}KB"
                )

                raf = RandomAccessFile(targetFile, "rw")
                if (raf.length() != known) raf.setLength(known)
                val channel = raf.channel

                val queue = ConcurrentLinkedQueue(chunks)
                val speedBytes = AtomicLong(0)
                val fatal = java.util.concurrent.atomic.AtomicReference<Exception?>(null)
                val gate = SlowStartGate(max(1, min(effThreads, chunks.size)))

                val workerCount = max(1, min(effThreads, chunks.size))
                val workers = (0 until workerCount).map { w ->
                    Thread({
                        while (true) {
                            if (cancelled.get() || paused.get()) break
                            if (fatal.get() != null) break
                            // 慢启动：先放 1 路确认能通，再 2→4→16→256 放量
                            val ok = gate.awaitTurn(w) {
                                cancelled.get() || paused.get() || fatal.get() != null ||
                                    queue.isEmpty()
                            }
                            if (!ok) break
                            val chunk = queue.poll() ?: break
                            if (chunk.position > chunk.end) continue
                            try {
                                downloadChunk(channel, chunk, speedBytes)
                            } catch (e: Exception) {
                                fatal.compareAndSet(null, e)
                                break
                            }
                        }
                    }, "gezi-worker-${spec.id.take(8)}-$w")
                }
                workers.forEach { it.start() }

                var lastBytes = 0L
                var lastAdvanceBytes = 0L
                var ticks = 0
                var lastResumeSave = System.currentTimeMillis()
                var lastProgressBytes = -1L
                var lastProgressAt = System.currentTimeMillis()
                while (workers.any { it.isAlive }) {
                    Thread.sleep(400)
                    ticks++
                    val now = chunks.sumOf { it.position - it.start }
                    downloaded = now
                    // 周期性落盘分片快照：应用被杀/断电后重启才能从断点继续，而不是从 0 重下
                    val clock = System.currentTimeMillis()
                    if (clock - lastResumeSave >= 5_000L) {
                        lastResumeSave = clock
                        try {
                            ResumeStore.save(targetPath, ResumeState(known, "", chunks))
                        } catch (_: Exception) {
                        }
                    }

                    // 假死抢救：整整 30 秒一个字节都没进来，说明在途连接全挂住了，
                    // 全部断流重连比等 readTimeout 一轮轮空转快得多。
                    if (now > lastProgressBytes) {
                        lastProgressBytes = now
                        lastProgressAt = clock
                    } else if (now < known && clock - lastProgressAt > 30_000L) {
                        LogStore.w(
                            "Download",
                            "30 秒无任何进展（在飞 ${chunkBps.size}），强制断开全部在途分片重连"
                        )
                        lastProgressAt = clock
                        linkGeneration++
                        cancelAllCalls()
                        roundStartAt = clock
                        gateResetRequested = true
                    }
                    // speedBytes 是这 400ms 内的增量，换算成每秒
                    val windowBytes = speedBytes.getAndSet(0)
                    speed = (windowBytes * 1000L / 400L).coerceAtLeast(now - lastBytes)
                    lastBytes = now
                    if (ticks % 10 == 0) {
                        LogStore.i(
                            "Speed",
                            "速度 ${speed / 1024}KB/s，已下 ${downloaded / 1024 / 1024}MB/${known / 1024 / 1024}MB，" +
                                "在飞 ${chunkBps.size}，判慢线 ${(effectiveSlowFloor() / 1024).toLong()}KB/s"
                        )
                    }

                    // 同伴中位数 → 动态判慢线（对齐 Windows DownloadService 监控任务）
                    val samples = chunkBps.values.toList()
                    if (samples.size >= 2) {
                        val median = medianOf(samples)
                        if (median > 0) dynamicFloorBps = median * SLOW_RATIO
                    }
                    val inFlight = queue.size + chunkBps.size
                    endgameNow = inFlight <= 2

                    // 有进展才继续放量，卡住就不再堆连接
                    if (gateResetRequested) {
                        gateResetRequested = false
                        gate.reset()
                        lastAdvanceBytes = now
                    }
                    if (fatal.get() == null && now > lastAdvanceBytes) {
                        lastAdvanceBytes = now
                        gate.advance()
                    }
                    maybeHealSlow()
                }
                gate.openAll()
                workers.forEach { it.join() }
                raf.close()
                raf = null

                val finalDownloaded = chunks.sumOf { it.position - it.start }
                downloaded = finalDownloaded
                when {
                    cancelled.get() -> {
                        state = DownloadState.Canceled
                        ResumeStore.clear(targetPath)
                        try {
                            File(targetPath).delete()
                        } catch (_: Exception) {
                        }
                    }
                    paused.get() -> {
                        state = DownloadState.Paused
                        ResumeStore.save(targetPath, ResumeState(known, "", chunks))
                    }
                    fatal.get() != null -> throw fatal.get()!!
                    finalDownloaded >= known -> {
                        state = DownloadState.Completed
                        ResumeStore.clear(targetPath)
                    }
                    else -> {
                        state = DownloadState.Failed
                        error = "下载未完成（$finalDownloaded / $known 字节）"
                        ResumeStore.save(targetPath, ResumeState(known, "", chunks))
                    }
                }
            } catch (e: RangeUnsupportedException) {
                throw e
            } catch (e: Exception) {
                if (!cancelled.get() && !paused.get()) {
                    state = DownloadState.Failed
                    error = e.message ?: e.javaClass.simpleName
                }
            } finally {
                try {
                    raf?.close()
                } catch (_: Exception) {
                }
            }
        }

        private fun downloadChunk(channel: FileChannel, chunk: ResumeChunk, speedBytes: AtomicLong) {
            var attempt = 0
            var zeroProgress = 0
            val watch = ChunkWatch()
            try {
                while (true) {
                    if (cancelled.get() || paused.get()) return
                    if (chunk.position > chunk.end) return
                    var written = 0L
                    var status = 0
                    val gen = linkGeneration
                    val reqUrl = url
                    var call: okhttp3.Call? = null
                    try {
                        call = httpClient.newCall(
                            buildRequest(reqUrl, headers, chunk.position, chunk.end)
                        )
                        activeCalls.add(call)
                        call.execute().use { resp ->
                            status = resp.code
                            when (status) {
                                206 -> {
                                    val rangeStart = parseContentRangeStart(resp.header("Content-Range"))
                                    if (rangeStart >= 0 && rangeStart != chunk.position) {
                                        throw java.io.IOException(
                                            "分片区间不一致（请求 ${chunk.position}，返回 $rangeStart）"
                                        )
                                    }
                                    written = readIntoChannel(
                                        resp.body?.byteStream() ?: throw java.io.IOException("响应为空"),
                                        channel, chunk, speedBytes, gen, watch
                                    )
                                }
                                200 -> throw RangeUnsupportedException()
                                else -> throw java.io.IOException("HTTP $status")
                            }
                        }
                    } catch (_: ReconnectSignal) {
                        // 换链了：本片已写入的部分保留，立刻用新链从当前位置续
                        attempt = 0
                        continue
                    } catch (e: SlowReconnectSignal) {
                        // 慢连接换连接：零退避、不占失败预算，位置保留
                        watch.windowStart = System.currentTimeMillis()
                        watch.windowBytes = 0
                        attempt = 0
                        continue
                    } catch (e: RangeUnsupportedException) {
                        throw e
                    } catch (e: Exception) {
                        if (cancelled.get() || paused.get()) return
                        // 换链 cancel 掉的请求不当失败处理
                        if (gen != linkGeneration) {
                            attempt = 0
                            continue
                        }
                        written = 0
                        val expired = status == 401 || status == 403 || status == 412 ||
                            status == 502 || status == 503 || status == 504
                        if (expired) {
                            // 401/403 多半是 Cookie 过期：先续期请求头，再重取直链
                            if (status == 401 || status == 403) {
                                spec.headerRefresher?.invoke()?.let { headers = it }
                            }
                            if (healToNextLink()) {
                                // 直链签名过期/节点异常：换链后原地重试，不退避
                                attempt = 0
                                continue
                            }
                        }
                        LogStore.w("Download", "分片 ${chunk.start} 请求失败：HTTP $status，第 ${attempt + 1} 次重试")
                        attempt++
                        if (attempt > MAX_ATTEMPTS) throw e
                        backoff(attempt)
                        continue
                    } finally {
                        call?.let { activeCalls.remove(it) }
                    }
                    if (chunk.position > chunk.end) return
                    if (written > 0) {
                        attempt = 0
                        zeroProgress = 0
                    } else {
                        // 零进展熔断（对齐 Windows StalledChunkRounds）：
                        // 一条彻底挂死的连接不让它无限重连，歇一会儿再回来，任务本身不停
                        zeroProgress++
                        attempt++
                        if (zeroProgress >= STALL_ROUNDS) {
                            zeroProgress = 0
                            attempt = 0
                            error = "分片 ${chunk.start} 长时间无进展，冷却后重试"
                            LogStore.w("Download", "分片 ${chunk.start} 连续无进展，冷却 30 秒后重试")
                            if (!sleepInterruptible(STALL_COOLDOWN_MS)) return
                            continue
                        }
                        if (attempt > MAX_ATTEMPTS) throw java.io.IOException("分片下载中断")
                        backoff(attempt)
                    }
                }
            } finally {
                chunkBps.remove(chunk.start)
            }
        }

        /** 可被打断的等待：暂停/取消时立刻返回 false。 */
        private fun sleepInterruptible(totalMs: Long): Boolean {
            var left = totalMs
            while (left > 0) {
                if (cancelled.get() || paused.get()) return false
                val step = min(left, 500L)
                Thread.sleep(step)
                left -= step
            }
            return !(cancelled.get() || paused.get())
        }

        /** 本轮生效的判慢线：同伴中位数优先，没有样本时用绝对兜底；都不低于死亡底线。 */
        private fun effectiveSlowFloor(): Double {
            val dynamic = dynamicFloorBps
            val chosen = if (dynamic > 0) dynamic else ABS_SLOW_FLOOR.toDouble()
            return max(chosen, DEATH_FLOOR.toDouble())
        }

        /** 重连成本：收尾期抬高到 5 秒，避免最后几十 KB 反复握手（对齐 Windows EndgameReconnectCostMs）。 */
        private fun reconnectCostMs(): Long = if (endgameNow) 5_000L else 1_000L

        private fun readIntoChannel(
            input: java.io.InputStream,
            channel: FileChannel,
            chunk: ResumeChunk,
            speedBytes: AtomicLong,
            gen: Int,
            watch: ChunkWatch
        ): Long {
            val buffer = ByteArray(64 * 1024)
            var written = 0L
            while (true) {
                if (gen != linkGeneration) throw ReconnectSignal()
                if (cancelled.get() || paused.get()) return written
                val room = chunk.end - chunk.position + 1
                if (room <= 0) return written
                val n = input.read(buffer)
                if (n <= 0) return written
                val len = if (n.toLong() > room) room.toInt() else n
                val allowed = limiter.acquire(len)
                if (allowed <= 0) continue
                writeAt(channel, buffer, allowed, chunk.position)
                chunk.position += allowed
                written += allowed
                speedBytes.addAndGet(allowed.toLong())

                // ---- 分片级慢连接看门狗（对齐 Windows ChunkDownloader + SlowWatchdog）----
                watch.windowBytes += allowed.toLong()
                val nowMs = System.currentTimeMillis()
                val elapsedMs = nowMs - watch.windowStart
                if (elapsedMs >= SLOW_WINDOW_MS) {
                    val bps = watch.windowBytes * 1000.0 / elapsedMs
                    chunkBps[chunk.start] = bps
                    val remain = chunk.end - chunk.position + 1
                    // 收尾期（只剩一两片）单独加一条线：这时总速度就等于这一片的速度，
                    // 40KB/s 的尾巴能让整个任务多卡好几分钟，必须换连接。
                    val endgameSlow = endgameNow && bps < 64 * 1024 && remain > 256 * 1024
                    if ((bps < effectiveSlowFloor() || endgameSlow) &&
                        worthReconnect(bps, remain, reconnectCostMs()) &&
                        watch.speedReconnects < MAX_SPEED_RECONNECTS &&
                        SpeedReconnectGovernor.tryAcquire()
                    ) {
                        watch.speedReconnects++
                        LogStore.i(
                            "Download",
                            "分片 ${chunk.start} 慢连接换连接（第 ${watch.speedReconnects}/$MAX_SPEED_RECONNECTS 次）：" +
                                "${(bps / 1024).toLong()}KB/s，判慢线 ${(effectiveSlowFloor() / 1024).toLong()}KB/s，剩余 $remain"
                        )
                        throw SlowReconnectSignal(bps)
                    }
                    watch.windowStart = nowMs
                    watch.windowBytes = 0
                }
            }
        }

        private fun backoff(attempt: Int) {
            val base = 150.0 * Math.pow(2.0, attempt.toDouble())
            Thread.sleep(min(base, 5000.0).toLong())
        }

        // ---------------- 完整性校验 ----------------

        private fun verifyResult(targetFile: File) {
            if (!targetFile.exists()) {
                state = DownloadState.Failed
                error = "文件不存在"
                return
            }
            val known = total
            if (known > 0 && targetFile.length() != known) {
                state = DownloadState.Failed
                error = "文件大小不符（本地 ${targetFile.length()} / 远端 $known）"
                return
            }
            val lower = targetFile.name.lowercase()
            if (ARCHIVE_EXTENSIONS.none { lower.endsWith(it) }) return
            if (archiveIntact(targetFile)) return

            // 压缩包损坏：删掉后整体单连接重下一次
            try {
                targetFile.delete()
            } catch (_: Exception) {
            }
            ResumeStore.clear(targetPath)
            downloaded = 0
            error = ""
            state = DownloadState.Running
            runStreamDownload(targetFile)
            if (state != DownloadState.Completed) return
            if (!archiveIntact(targetFile)) {
                state = DownloadState.Failed
                error = "文件校验失败，下载内容不完整"
            }
        }

        private fun archiveIntact(file: File): Boolean {
            if (file.length() > MAX_VERIFY_BYTES) return true
            return try {
                java.util.zip.ZipFile(file).use { zip ->
                    var entries = 0
                    for (entry in zip.entries()) {
                        if (entry.isDirectory) continue
                        entries++
                        val input = zip.getInputStream(entry)
                        val buffer = ByteArray(64 * 1024)
                        val crc = java.util.zip.CRC32()
                        var size = 0L
                        try {
                            while (true) {
                                val n = input.read(buffer)
                                if (n <= 0) break
                                crc.update(buffer, 0, n)
                                size += n
                            }
                        } finally {
                            input.close()
                        }
                        if (size != entry.size) return false
                        if (entry.crc != -1L && crc.value != entry.crc) return false
                    }
                    entries > 0
                }
            } catch (_: java.util.zip.ZipException) {
                false
            } catch (_: Exception) {
                true
            }
        }
    }
}
