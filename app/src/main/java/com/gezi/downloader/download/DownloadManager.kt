package com.gezi.downloader.download

import android.content.Context
import com.gezi.downloader.AppContext
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.pan.PanProviderRegistry
import com.gezi.downloader.store.MAX_CHUNK_THREADS
import com.gezi.downloader.util.LogStore
import com.gezi.downloader.util.PublicSaver
import com.gezi.downloader.util.SoundFx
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
import java.io.FileOutputStream
import java.io.InputStream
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

private const val MAX_ATTEMPTS = 40

private const val MAX_REFRESH = 8

private const val HEAL_COOLDOWN_MS = 8_000L

private const val BUSY_RETRY_BEFORE_HEAL = 3

private const val RANGE_RETRY_BEFORE_FALLBACK = 3

private const val IO_BUFFER_BYTES = 128 * 1024

private const val WRITE_BATCH_BYTES = 256 * 1024

private const val ADAPTIVE_MIN_WORKERS = 32

private const val SHRINK_OBSERVE_MS = 12_000L

private const val TAIL_SPLIT_MIN_BYTES = 128 * 1024

private const val SLOW_WINDOW_MS = 10_000L

private const val MAX_SPEED_RECONNECTS = 3

private const val ABS_SLOW_FLOOR = 16L * 1024

private const val DEATH_FLOOR = 4L * 1024

private const val SLOW_RATIO = 0.5

private const val STALL_ROUNDS = 30

private const val STALL_COOLDOWN_MS = 30_000L

private const val CHUNK_ERROR_MIN_MS = 800L

private const val SMALL_FILE_FAST_START_BYTES = 16L * 1024 * 1024

private const val XUNLEI_RETRY_BASE_MS = 1_500L

private const val XUNLEI_RETRY_MAX_MS = 15_000L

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

private class SlowStartGate(maxWorkersInit: Int) {
    @Volatile private var maxWorkers = maxWorkersInit.coerceAtLeast(1)
    @Volatile private var allowed = 1
    private val lock = Object()

    fun allowedCount(): Int = allowed

    fun ceiling(): Int = maxWorkers

    fun advance(): Int = synchronized(lock) {
        val cap = maxWorkers
        val cur = allowed
        val next = when {
            cur >= cap -> cur
            cur < 1 -> 1
            cur == 1 -> minOf(4, cap)
            cur > cap / cur -> cap
            else -> minOf(cur * 4, cap)
        }
        if (next > cur) {
            allowed = next
            lock.notifyAll()
        }
        next
    }

    fun shrink(newMax: Int) = synchronized(lock) {
        val v = newMax.coerceIn(1, maxWorkers)
        maxWorkers = v
        if (allowed > v) allowed = v
        lock.notifyAll()
    }

    fun capTo(newMax: Int) = synchronized(lock) {
        val v = newMax.coerceAtLeast(1)
        if (maxWorkers > v) {
            maxWorkers = v
            if (allowed > v) allowed = v
            lock.notifyAll()
        }
    }

    fun raiseTo(target: Int) = synchronized(lock) {
        val v = target.coerceAtLeast(1)
        if (maxWorkers < v) {
            maxWorkers = v
            allowed = v
            lock.notifyAll()
        }
    }

    fun grow(ceilingWanted: Int) = synchronized(lock) {
        val target = ceilingWanted.coerceAtLeast(1)
        if (maxWorkers < target) {
            maxWorkers = target
        }
        if (allowed < maxWorkers) {
            allowed = maxWorkers
            lock.notifyAll()
        }
    }

    fun restore(to: Int) = synchronized(lock) {
        maxWorkers = to.coerceAtLeast(1)
        allowed = maxWorkers
        lock.notifyAll()
    }

    fun openAll() = synchronized(lock) {
        allowed = maxWorkers
        lock.notifyAll()
    }

    fun reset() = synchronized(lock) {
        allowed = maxOf(1, maxWorkers / 2)
        lock.notifyAll()
    }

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

private val ZIP_LIKE_EXTENSIONS = listOf(
    ".zip", ".apk", ".apks", ".xapk", ".jar", ".xlsx", ".docx", ".pptx", ".epub"
)

private const val MAX_VERIFY_BYTES = 512L * 1024 * 1024

private class RateLimiter(private val limitProvider: () -> Long) {
    private val lock = Object()
    private var windowStart = System.currentTimeMillis()
    private var windowBytes = 0L

    @Volatile private var cachedLimit = -1L
    @Volatile private var cachedAt = 0L

    fun acquire(n: Int): Int {
        val clock = System.currentTimeMillis()
        if (cachedLimit < 0 || clock - cachedAt > 1_000L) {
            cachedLimit = limitProvider()
            cachedAt = clock
        }
        val maxBytesPerSecond = cachedLimit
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

private val httpClient: okhttp3.OkHttpClient by lazy {
    okhttp3.OkHttpClient.Builder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .connectionPool(okhttp3.ConnectionPool(64, 5, java.util.concurrent.TimeUnit.MINUTES))
        .dispatcher(okhttp3.Dispatcher().apply {
            maxRequests = ConcurrencyBudget.safeGlobalMax
            maxRequestsPerHost = ConcurrencyBudget.safeGlobalMax
        })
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

private class ReconnectSignal : RuntimeException("link-switched")

private class SlowReconnectSignal(val bps: Double) : RuntimeException("slow-reconnect")

private class ChunkWatch {
    var windowStart = System.currentTimeMillis()
    var windowBytes = 0L
    var speedReconnects = 0
}

private fun medianOf(values: List<Double>): Double {
    if (values.isEmpty()) return 0.0
    val sorted = values.map { if (it > 0) it else 0.0 }.sorted()
    val n = sorted.size
    return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
}

private fun worthReconnect(bps: Double, remainingBytes: Long, costMs: Long): Boolean {
    if (remainingBytes <= 0) return false
    if (bps <= 0) return true
    return remainingBytes * 1000.0 / bps > costMs
}

private class ConnectionLimiter(private val limitProvider: () -> Int) {
    @Volatile private var limit = limitProvider().coerceAtLeast(1)
    @Volatile private var lastRefreshAt = 0L
    private val lock = Object()
    private var used = 0

    fun refresh() {
        limit = limitProvider().coerceAtLeast(1)
        lastRefreshAt = System.currentTimeMillis()
        synchronized(lock) { lock.notifyAll() }
    }

    fun acquire(abort: () -> Boolean): Boolean {
        while (true) {
            val now = System.currentTimeMillis()
            if (now - lastRefreshAt >= 900L) {
                lastRefreshAt = now
                val next = limitProvider().coerceAtLeast(1)
                if (next != limit) {
                    limit = next
                    synchronized(lock) { lock.notifyAll() }
                }
            }
            synchronized(lock) {
                if (used < limit) {
                    used++
                    return true
                }
            }
            if (abort()) return false
            try {
                Thread.sleep(50)
            } catch (_: InterruptedException) {
                return false
            }
        }
    }

    fun release() {
        synchronized(lock) {
            if (used > 0) used--
            lock.notifyAll()
        }
    }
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

private fun writeAt(channel: FileChannel, buffer: ByteArray, length: Int, position: Long) {
    val bb = ByteBuffer.wrap(buffer, 0, length)
    var pos = position
    while (bb.hasRemaining()) {
        val n = channel.write(bb, pos)
        if (n <= 0) throw java.io.IOException("写入文件失败")
        pos += n
    }
}

class DownloadManager(private val context: Context) {

    private val _tasks = MutableStateFlow<List<TaskInfo>>(emptyList())
    val tasks: StateFlow<List<TaskInfo>> = _tasks

    private val runners = CopyOnWriteArrayList<Runner>()
    private val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorStarted = false
    private val notified = ConcurrentHashMap.newKeySet<String>()
    private val wifiPausedIds = ConcurrentHashMap.newKeySet<String>()

    private fun isOnWifi(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
                as android.net.ConnectivityManager
            val n = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(n) ?: return false
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (_: Exception) {
            true
        }
    }

    private val limiter = RateLimiter { settings.maxTotalSpeedKB * 1024 }
    private val connectionLimiter = ConnectionLimiter {
        ConcurrencyBudget.effectiveGlobal(settings.globalConnectionLimit, 1)
    }

    private val settings get() = AppContext.settingsStore

    fun refreshConnectionLimit() {
        connectionLimiter.refresh()
        rebalanceConnections()
    }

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


    private fun rootDirFor(task: DownloadTask): File {
        val custom = task.downloadDirOverride.trim()
        if (custom.isNotEmpty()) {
            val dir = File(custom)
            if (dir.exists() || dir.mkdirs()) {
                if (dir.canWrite()) return dir
            }
            LogStore.w("Download", "任务自定义目录不可写，回退默认目录：$custom")
        }
        return downloadDir
    }

    fun enqueue(task: DownloadTask) {
        if (runners.any { it.spec.id == task.id }) return
        val target = targetFileOf(task)
        val runner = Runner(task, target.absolutePath)
        runners.add(runner)
        ensureMonitor()
        if (settings.conflictPolicy == 2 && target.exists()) {
            runner.state = DownloadState.Failed
            runner.error = "同名文件已存在，按冲突策略「跳过」"
            LogStore.i("Download", "冲突跳过：${task.name}")
            publish()
            return
        }
        if (task.size > 0) {
            val avail = runCatching { rootDirFor(task).usableSpace }.getOrDefault(Long.MAX_VALUE)
            if (avail < task.size) {
                runner.state = DownloadState.Failed
                runner.error = "磁盘空间不足：需要 ${task.size / 1024 / 1024} MB，可用 ${avail / 1024 / 1024} MB"
                LogStore.w("Download", "磁盘空间不足：${task.name} 需要 ${task.size}，可用 $avail")
            }
        }
        publish()
        LogStore.i("Download", "任务入队：${task.name}（${task.size / 1024}KB，${task.panKind.name}）")
    }

    fun setPriority(id: String, priority: Int) {
        val r = runners.firstOrNull { it.spec.id == id } ?: return
        r.spec = r.spec.copy(priority = priority.coerceIn(-1, 2))
        publish(force = true)
    }

    fun setTaskSpeedLimit(id: String, kb: Int) {
        val r = runners.firstOrNull { it.spec.id == id } ?: return
        r.spec = r.spec.copy(maxSpeedKB = kb.coerceAtLeast(0))
        publish(force = true)
    }

    fun setTaskSegmentView(id: String, enabled: Boolean) {
        val r = runners.firstOrNull { it.spec.id == id } ?: return
        if (r.spec.segmentView == enabled) return
        r.spec = r.spec.copy(segmentView = enabled)
        if (enabled) r.ensureCompletedChunks()
        publish(force = true)
        persist(force = true)
    }

    fun pauseAllActive() {
        runners.filter { it.state == DownloadState.Running || it.state == DownloadState.Pending }
            .forEach { it.pause() }
        publish(force = true)
    }

    fun resumeAllInactive() {
        runners.filter { it.state == DownloadState.Paused || it.state == DownloadState.Failed }
            .forEach { it.resume() }
        publish(force = true)
    }

    private fun classifySubFor(fileName: String, task: DownloadTask? = null): String? {
        val enabled = if (task != null && task.classifyCategoriesOverride.isNotBlank()) {
            task.classifyCategoriesOverride.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        } else {
            settings.classifyCategorySet()
        }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isNotEmpty()) {
            for (rule in settings.customRules.split(',')) {
                val parts = rule.split(':')
                if (parts.size == 2 && parts[0].trim().lowercase() == ext && parts[1].trim().isNotEmpty()) {
                    val custom = parts[1].trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    if (custom in enabled) return custom
                }
            }
        }
        val sub = classifySubOf(fileName) ?: return null
        return if (sub in enabled) sub else null
    }

    private fun autoClassifyFor(task: DownloadTask): Boolean = when (task.autoClassifyOverride) {
        1 -> true
        0 -> false
        else -> settings.autoClassify
    }

    fun repairBrokenTasks(): Int {
        var fixed = 0
        for (r in runners.toList()) {
            if (r.state != DownloadState.Failed) continue
            runCatching { ResumeStore.clear(r.targetPath) }
            r.resume()
            fixed++
        }
        LogStore.i("Download", "一键修复：清理并重试 $fixed 个失败任务")
        publish(force = true)
        return fixed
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

    fun restore() {
        val saved = TaskStore.loadAll()
        if (saved.isEmpty()) return
        var resumed = 0
        val autoResume = settings.autoResumeOnLaunch
        for (s in saved) {
            if (runners.any { it.spec.id == s.task.id }) continue
            val task = TaskStore.revive(s)
            val runner = Runner(task, targetFileOf(task).absolutePath)
            runner.downloaded = s.downloaded
            runner.applyRestoredStats(s)
            if (s.chunks.isNotEmpty()) {
                runner.restoreLiveChunks(s.chunks)
            }
            when (s.state) {
                DownloadState.Running, DownloadState.Pending -> {
                    if (autoResume) {
                        runner.state = DownloadState.Pending
                        runner.error = ""
                        resumed++
                    } else {
                        runner.state = DownloadState.Paused
                        runner.error = "启动时未自动继续，点继续可恢复下载"
                    }
                }
                DownloadState.Paused -> runner.state = DownloadState.Paused
                DownloadState.Failed -> {
                    if (autoResume && task.panKind == PanKind.Xunlei && settings.xunleiAutoRetry) {
                        runner.state = DownloadState.Pending
                        runner.error = ""
                        resumed++
                    } else {
                        runner.state = DownloadState.Failed
                        runner.error = "上次运行未完成，可点继续"
                    }
                }
                DownloadState.Completed -> {
                    runner.state = DownloadState.Completed
                    runner.downloaded = if (s.task.size > 0) s.task.size else s.downloaded
                    runner.total = if (s.task.size > 0) s.task.size else runner.total
                    runner.ensureCompletedChunks()
                }
                DownloadState.Canceled -> continue
            }
            runners.add(runner)
        }
        if (runners.isNotEmpty()) {
            ensureMonitor()
            publish(force = true)
            LogStore.i(
                "Download",
                "已恢复 ${runners.size} 个任务（其中 $resumed 个继续下载，自动继续=${if (autoResume) "开" else "关"}，${ConcurrencyBudget.describe()}）"
            )
        }
    }

    private fun persist(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastPersistAt < 2_000L) return
        lastPersistAt = now
        val snapshot = _tasks.value.map {
            TaskStore.Snapshot(
                task = it.task,
                state = it.progress.state,
                downloaded = it.progress.downloaded,
                savedPath = it.filePath,
                elapsedMs = it.stats.elapsedMs,
                avgSpeed = it.stats.avgSpeed,
                peakSpeed = it.stats.peakSpeed,
                chunkTotal = it.stats.chunkTotal,
                chunkDone = it.stats.chunkDone,
                host = it.stats.host,
                verifyState = it.stats.verifyState,
                healCount = it.stats.healCount,
                retryCount = it.stats.retryCount,
                speedHistory = it.stats.speedHistory,
                chunks = it.stats.chunks.map { c ->
                    TaskStore.SavedChunk(c.start, c.end, c.position)
                }
            )
        }
        monitorScope.launch { TaskStore.saveAll(snapshot) }
    }


    private fun rebalanceConnections() {
        val active = runners.filter {
            it.state == DownloadState.Running &&
                it.spec.panKind != PanKind.Ftp && it.spec.panKind != PanKind.Sftp
        }
        if (active.isEmpty()) return
        val limit = ConcurrencyBudget.effectiveGlobal(settings.globalConnectionLimit, active.size)
        val floor = minOf(16, maxOf(1, limit / active.size))
        val extraPool = (limit - floor * active.size).coerceAtLeast(0)
        val weights = active.map { maxOf(1L, it.total - it.downloaded) }
        val weightSum = weights.sum().coerceAtLeast(1L)
        active.forEachIndexed { i, runner ->
            val extra = if (extraPool > 0) {
                (extraPool.toLong() * weights[i] / weightSum).toInt()
            } else 0
            runner.applyGlobalCap(floor + extra)
        }
    }

    private fun ensureMonitor() {
        if (monitorStarted) return
        monitorStarted = true
        monitorScope.launch {
            while (true) {
                try {
                    val limit = settings.concurrentTasks.coerceAtLeast(1)
                    val wifiBlocked = settings.wifiOnlyDownload && !isOnWifi()
                    if (wifiBlocked) {
                        val waiting = runners.filter {
                            it.state == DownloadState.Running || it.state == DownloadState.Pending
                        }
                        waiting.forEach {
                            wifiPausedIds.add(it.spec.id)
                            it.pause()
                        }
                        if (waiting.isNotEmpty()) {
                            LogStore.i("Download", "仅 WiFi 下载：当前不是 WiFi，暂停 ${waiting.size} 个任务")
                        }
                    } else {
                        if (wifiPausedIds.isNotEmpty()) {
                            val ids = wifiPausedIds.toList()
                            wifiPausedIds.clear()
                            var resumed = 0
                            ids.forEach { id ->
                                val r = runners.firstOrNull { it.spec.id == id }
                                if (r != null && r.state == DownloadState.Paused) {
                                    r.resume()
                                    resumed++
                                }
                            }
                            if (resumed > 0) {
                                LogStore.i("Download", "WiFi 已恢复，继续 $resumed 个任务")
                            }
                        }
                        val runningList = runners.filter { it.state == DownloadState.Running }
                        if (runningList.size < limit) {
                            val candidate = runners.filter { it.state == DownloadState.Pending }
                                .sortedWith(compareByDescending<Runner> { it.spec.priority }.thenBy { it.spec.id })
                                .firstOrNull { r ->
                                    val g = r.spec.batchGroup
                                    r.spec.batchConcurrent <= 0 || g.isEmpty() ||
                                        runningList.count { it.spec.batchGroup == g } < r.spec.batchConcurrent
                                }
                            candidate?.start()
                        }
                    }
                    rebalanceConnections()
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


    private fun targetFileOf(task: DownloadTask): File {
        val root = rootDirFor(task)
        val rel = sanitizeRelativeDir(task.relativeDir)
        val dir = if (rel.isEmpty()) root else File(root, rel).also { it.mkdirs() }
        var name = task.name.ifBlank { "download_${task.id.take(8)}" }
        name = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val first = File(dir, name)
        val policy = settings.conflictPolicy
        if (!first.exists() || policy == 1 || policy == 2) return first
        var f = first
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

    private fun sanitizeRelativeDir(raw: String): String {
        if (raw.isBlank()) return ""
        val bad = Regex("[\\\\/:*?\"<>|\\x00-\\x1F]")
        return raw.split('/', '\\')
            .map { it.trim().replace(bad, "_") }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .take(10)
            .joinToString("/")
    }

    fun cleanExpiredFiles(days: Int): Int {
        if (days <= 0) return 0
        val cutoff = System.currentTimeMillis() - days * 24L * 3600_000L
        var removed = 0
        for (r in runners.toList()) {
            if (r.state != DownloadState.Completed) continue
            val candidates = buildList {
                add(File(r.targetPath))
                val saved = r.savedPath
                if (saved.isNotEmpty()) {
                    add(
                        if (saved.startsWith("/")) File(saved)
                        else File(android.os.Environment.getExternalStorageDirectory(), saved)
                    )
                }
            }.distinctBy { it.absolutePath }
            for (file in candidates) {
                if (!file.exists()) continue
                if (file.lastModified() >= cutoff) continue
                if (runCatching { file.delete() }.getOrDefault(false)) removed++
            }
        }
        LogStore.i("Download", "清理过期文件：$removed 个（保留 $days 天）")
        return removed
    }

    private fun threadsFor(task: DownloadTask): Int {
        var want = if (task.threadsOverride > 0) {
            task.threadsOverride.coerceIn(1, MAX_CHUNK_THREADS)
        } else {
            minOf(settings.threadsOf(task.panKind.name), settings.hddThreads)
        }
        if (task.connectionsOverride > 0) want = minOf(want, task.connectionsOverride)
        return want.coerceIn(1, ConcurrencyBudget.perTaskWorkerMax)
    }


    private inner class Runner(var spec: DownloadTask, val targetPath: String) {
        private val taskLimiter = RateLimiter { spec.maxSpeedKB * 1024L }

        private fun taskLimited(n: Int): Int {
            if (spec.maxSpeedKB <= 0) return n
            return taskLimiter.acquire(n)
        }
        @Volatile var state: DownloadState = DownloadState.Pending
        @Volatile var total: Long = spec.size
        @Volatile var downloaded: Long = 0
        @Volatile var speed: Long = 0
        @Volatile var error: String = ""

        @Volatile var savedPath: String = ""

        @Volatile private var url: String = spec.url
        @Volatile private var headers: Map<String, String> = spec.headers

        @Volatile private var linkGeneration = 0

        private var peakBps = 0.0
        private var globalPeakBps = 0.0
        private var smoothBps = 0.0
        private var peakSmoothBps = 0.0

        private var lastSpeedAt = System.currentTimeMillis()

        private var speedEma = 0.0

        private val ioBuffer = object : ThreadLocal<ByteArray>() {
            override fun initialValue(): ByteArray = ByteArray(IO_BUFFER_BYTES)
        }
        private val batchBuffer = object : ThreadLocal<ByteArray>() {
            override fun initialValue(): ByteArray = ByteArray(WRITE_BATCH_BYTES)
        }

        @Volatile private var gateResetRequested = false
        private var lastEvalAt = 0L
        private var lastEvalBytes = 0L
        private var lowStreak = 0
        private var roundStartAt = 0L
        private var nextHealAt = 0L

        private val linkPool = java.util.concurrent.CopyOnWriteArrayList<String>()
        private var poolCursor = 0

        private val activeCalls: MutableSet<okhttp3.Call> =
            java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

        private val chunkBps = ConcurrentHashMap<Long, Double>()

        @Volatile private var dynamicFloorBps = 0.0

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
        @Volatile private var remoteInput: InputStream? = null
        private var refreshUsed = 0

        private val healing = AtomicBoolean(false)

        @Volatile private var lastHealAt = 0L


        private val activeChunks = AtomicLong(0)

        private val activeChunkMap = ConcurrentHashMap<Long, ResumeChunk>()

        private val workerAlive = AtomicLong(0)

        @Volatile private var chunkTotal: Int = 0
        private val chunkDone = AtomicLong(0)

        private val retryCount = AtomicLong(0)

        @Volatile private var startedAt: Long = 0L
        @Volatile private var bytesAtStart: Long = 0L

        @Volatile private var pausedTotalMs: Long = 0L
        @Volatile private var pausedAt: Long = 0L

        @Volatile private var verifyState: String = ""

        @Volatile private var finishedAt: Long = 0L

        @Volatile private var currentHost: String = ""

        @Volatile private var liveChunks: List<ResumeChunk> = emptyList()

        private val speedHistory = java.util.concurrent.ConcurrentLinkedQueue<Long>()

        @Volatile private var busyStreak = 0

        private fun pushSpeedSample(v: Long) {
            speedHistory.add(v)
            while (speedHistory.size > 60) speedHistory.poll()
        }

        fun restoreLiveChunks(saved: List<TaskStore.SavedChunk>) {
            liveChunks = saved.map { ResumeChunk(it.start, it.end, it.position) }
        }

        fun ensureCompletedChunks() {
            if (state != DownloadState.Completed || liveChunks.isNotEmpty()) return
            val size = when {
                total > 0 -> total
                spec.size > 0 -> spec.size
                downloaded > 0 -> downloaded
                else -> 0L
            }
            if (size <= 0) return
            val list = ChunkSplitter.split(size, threadsFor(spec)).map {
                ResumeChunk(it.start, it.end, it.end + 1)
            }
            liveChunks = list
            chunkTotal = list.size
            chunkDone.set(list.size.toLong())
        }

        fun applyRestoredStats(s: TaskStore.Snapshot) {
            if (s.savedPath.isNotEmpty()) savedPath = s.savedPath
            if (s.chunkTotal > 0) chunkTotal = s.chunkTotal
            if (s.chunkDone > 0) chunkDone.set(s.chunkDone.toLong())
            if (s.host.isNotEmpty()) currentHost = s.host
            if (s.verifyState.isNotEmpty()) verifyState = s.verifyState
            if (s.healCount > 0) healCount = s.healCount
            if (s.retryCount > 0) retryCount.set(s.retryCount)
            if (s.peakSpeed > 0) globalPeakBps = s.peakSpeed.toDouble()
            s.speedHistory.forEach { pushSpeedSample(it) }
            if (s.elapsedMs > 0) {
                val now = System.currentTimeMillis()
                startedAt = now - s.elapsedMs
                bytesAtStart = (s.downloaded - s.avgSpeed * (s.elapsedMs / 1000.0))
                    .toLong().coerceAtLeast(0)
                pausedTotalMs = 0
                pausedAt = if (s.state == DownloadState.Paused) now else 0
                if (s.state == DownloadState.Completed || s.state == DownloadState.Failed ||
                    s.state == DownloadState.Canceled
                ) {
                    finishedAt = now
                }
            }
        }

        fun snapshot(): TaskInfo {
            if (finishedAt == 0L && (state == DownloadState.Completed ||
                    state == DownloadState.Failed || state == DownloadState.Canceled)
            ) {
                finishedAt = System.currentTimeMillis()
            }
            val chunkViews = if (spec.segmentView && liveChunks.isNotEmpty()) {
                val now = System.currentTimeMillis()
                liveChunks.mapIndexed { idx, c ->
                    val st = when {
                        now < c.errorUntil -> ChunkStatus.Error
                        c.position > c.end -> ChunkStatus.Completed
                        c.active -> ChunkStatus.Downloading
                        else -> ChunkStatus.Waiting
                    }
                    ChunkUi(
                        index = idx,
                        start = c.start,
                        end = c.end,
                        position = c.position,
                        status = st,
                        error = if (st == ChunkStatus.Error) c.lastError else ""
                    )
                }
            } else emptyList()
            return TaskInfo(
                task = spec.copy(url = url),
                progress = DownloadProgress(downloaded, total, speed, state, error),
                filePath = if (state == DownloadState.Completed) savedPath.ifEmpty { targetPath } else "",
                stats = TaskStats(
                    activeChunks = activeChunks.get().toInt(),
                    chunkTotal = chunkTotal,
                    chunkDone = chunkDone.get().toInt(),
                    retryCount = retryCount.get(),
                    healCount = healCount,
                    avgSpeed = avgSpeed(),
                    peakSpeed = globalPeakBps.toLong(),
                    elapsedMs = elapsedMs(),
                    host = currentHost,
                    verifyState = verifyState,
                    speedHistory = speedHistory.toList(),
                    linkPoolSize = linkPool.size,
                    concurrencyCap = concurrencyCap,
                    chunks = chunkViews
                )
            )
        }

        private fun elapsedMs(): Long {
            if (startedAt <= 0) return 0
            val end = if (finishedAt > 0) finishedAt else System.currentTimeMillis()
            var pauseMs = pausedTotalMs
            if (pausedAt > 0) pauseMs += (end - pausedAt).coerceAtLeast(0)
            return (end - startedAt - pauseMs).coerceAtLeast(0)
        }

        private fun avgSpeed(): Long {
            if (startedAt <= 0) return 0
            val sec = (elapsedMs() / 1000.0).coerceAtLeast(0.5)
            return ((downloaded - bytesAtStart) / sec).toLong().coerceAtLeast(0)
        }

        private fun pauseClock() {
            val now = System.currentTimeMillis()
            if (startedAt > 0 && pausedAt == 0L && finishedAt == 0L) pausedAt = now
        }

        private fun resumeClock() {
            val now = System.currentTimeMillis()
            if (pausedAt > 0) {
                pausedTotalMs += (now - pausedAt).coerceAtLeast(0)
                pausedAt = 0
            }
            finishedAt = 0
        }

        fun start() {
            if (paused.get()) return
            if (!runningFlag.compareAndSet(false, true)) return
            resumeClock()
            state = DownloadState.Running
            paused.set(false)
            cancelled.set(false)
            error = ""
            rebalanceConnections()
            if (spec.panKind == PanKind.Ftp || spec.panKind == PanKind.Sftp) {
                Thread({ runRemoteEngine() }, "gezi-remote-${spec.id.take(8)}").start()
            } else {
                Thread({ runEngine() }, "gezi-task-${spec.id.take(8)}").start()
            }
        }

        private fun runRemoteEngine() {
            LogStore.i("Download", "开始远程下载：${spec.name}（${spec.panKind.name}）")
            try {
                val targetFile = File(targetPath)
                targetFile.parentFile?.mkdirs()
                val offset = if (targetFile.exists()) targetFile.length() else 0L
                val knownTotal = runCatching {
                    when (spec.panKind) {
                        PanKind.Ftp -> FtpRemote.size(spec.url)
                        PanKind.Sftp -> SftpRemote.size(spec.url)
                        else -> null
                    }
                }.getOrNull()
                if (knownTotal != null && knownTotal > 0) total = knownTotal
                downloaded = offset
                speed = 0
                if (knownTotal == null || knownTotal <= 0 || offset < knownTotal) {
                    val input = when (spec.panKind) {
                        PanKind.Ftp -> FtpRemote.openStream(spec.url, offset)
                        PanKind.Sftp -> SftpRemote.openStream(spec.url, offset)
                        else -> throw IllegalStateException("不支持的远程协议")
                    }
                    remoteInput = input
                    input.use { inp ->
                        FileOutputStream(targetFile, true).use { out ->
                            val buf = ByteArray(256 * 1024)
                            val speedBytes = AtomicLong(0)
                            var lastTick = System.currentTimeMillis()
                            while (true) {
                                if (cancelled.get() || paused.get()) {
                                    state = if (paused.get()) DownloadState.Paused else DownloadState.Canceled
                                    speed = 0
                                    return
                                }
                                val n = inp.read(buf)
                                if (n <= 0) break
                                var written = 0
                                while (written < n) {
                                    if (cancelled.get() || paused.get()) {
                                        state = if (paused.get()) DownloadState.Paused else DownloadState.Canceled
                                        speed = 0
                                        return
                                    }
                                    val chunk = n - written
                                    val allowed = taskLimited(chunk)
                                    if (allowed <= 0) continue
                                    out.write(buf, written, allowed)
                                    written += allowed
                                    downloaded += allowed
                                    speedBytes.addAndGet(allowed.toLong())
                                    val now = System.currentTimeMillis()
                                    if (now - lastTick >= 1000) {
                                        speed = speedBytes.getAndSet(0)
                                        lastTick = now
                                    }
                                }
                            }
                            speed = 0
                        }
                    }
                }
                downloaded = targetFile.length()
                if (total <= 0) total = downloaded
                speed = 0
                finishTask(targetFile)
            } catch (e: Exception) {
                speed = 0
                when {
                    paused.get() -> {
                        state = DownloadState.Paused
                        error = ""
                    }
                    cancelled.get() -> state = DownloadState.Canceled
                    else -> {
                        state = DownloadState.Failed
                        error = e.message ?: "远程下载失败"
                    }
                }
                LogStore.w("Download", "远程下载失败：${spec.name} ${e.message}")
            } catch (e: OutOfMemoryError) {
                speed = 0
                state = DownloadState.Failed
                error = "内存不足，远程下载已中止"
                LogStore.e("Download", "远程下载内存不足：${spec.name}")
            } finally {
                remoteInput = null
                runningFlag.set(false)
                if (state == DownloadState.Completed) {
                    LogStore.i("Download", "任务完成：${spec.name} ${downloaded / 1024}KB → $targetPath")
                    SoundFx.success()
                } else if (state == DownloadState.Failed) {
                    SoundFx.error()
                }
                publish(force = true)
            }
        }

        fun pause() {
            if (state == DownloadState.Completed || state == DownloadState.Canceled) return
            pauseClock()
            paused.set(true)
            if (state == DownloadState.Running || state == DownloadState.Pending) {
                state = DownloadState.Paused
            }
            cancelAllCalls()
            closeRemoteInputAsync()
            applyGlobalCap(1)
            rebalanceConnections()
            LogStore.i("Download", "任务已暂停：${spec.name}")
            Thread({
                val deadline = System.currentTimeMillis() + 3_000L
                while (runningFlag.get() && System.currentTimeMillis() < deadline) {
                    try {
                        Thread.sleep(50)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
                if (runningFlag.get()) {
                    runningFlag.set(false)
                    LogStore.w("Download", "暂停超时，强制复位运行标记：${spec.name}")
                }
            }, "gezi-pause-${spec.id.take(8)}").start()
        }

        fun resume() {
            if (state != DownloadState.Paused && state != DownloadState.Failed) return
            paused.set(false)
            cancelled.set(false)
            error = ""
            if (!spec.resumable) {
                downloaded = 0
                speed = 0
                liveChunks = emptyList()
                LogStore.i("Download", "任务恢复（不支持断点续传，从 0 重新下载）：${spec.name}")
            } else {
                LogStore.i("Download", "任务恢复：${spec.name}")
            }
            Thread({
                val deadline = System.currentTimeMillis() + 3_000L
                while (runningFlag.get() && System.currentTimeMillis() < deadline) {
                    try {
                        Thread.sleep(50)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
                if (runningFlag.get()) {
                    runningFlag.set(false)
                    LogStore.w("Download", "恢复前强制复位运行标记：${spec.name}")
                }
                if (paused.get() || cancelled.get()) return@Thread
                state = DownloadState.Pending
                start()
                rebalanceConnections()
            }, "gezi-resume-${spec.id.take(8)}").start()
        }

        fun cancel() {
            cancelled.set(true)
            paused.set(false)
            if (state != DownloadState.Completed) state = DownloadState.Canceled
            closeRemoteInputAsync()
            cleanupTempAsync()
            applyGlobalCap(1)
            rebalanceConnections()
        }

        private fun cleanupTempAsync() {
            if (spec.resumable) return
            Thread({
                try {
                    Thread.sleep(150)
                } catch (_: InterruptedException) {
                }
                try {
                    File(targetPath + ".part").delete()
                } catch (_: Exception) {
                }
            }, "gezi-tmp-${spec.id.take(6)}").start()
        }

        private fun setResumable(value: Boolean) {
            if (spec.resumable != value) spec = spec.copy(resumable = value)
        }

        private fun closeRemoteInputAsync() {
            if (spec.panKind != PanKind.Ftp && spec.panKind != PanKind.Sftp) return
            val inp = remoteInput ?: return
            Thread({
                try { inp.close() } catch (_: Exception) {}
            }, "gezi-remote-close-${spec.id.take(6)}").start()
        }

        private fun runEngine() {
            LogStore.i("Download", "开始下载：${spec.name}（${spec.panKind.name}，线程 ${threadsFor(spec)}）")
            var autoRetryNo = 0
            try {
                while (true) {
                    try {
                        runEngineAttempt()
                    } catch (e: OutOfMemoryError) {
                        if (!cancelled.get() && !paused.get()) {
                            state = DownloadState.Failed
                            error = "内存不足，已自动中止高并发下载；请降低全局连接数或并发后重试"
                            LogStore.e("Download", "内存不足，任务中止：${spec.name}（${ConcurrencyBudget.describe()}）")
                        }
                        break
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
                    }
                    if (state != DownloadState.Failed || cancelled.get() || paused.get()) break
                    if (spec.panKind != PanKind.Xunlei || !settings.xunleiAutoRetry) break
                    autoRetryNo++
                    val delayMs = minOf(XUNLEI_RETRY_BASE_MS * autoRetryNo, XUNLEI_RETRY_MAX_MS)
                    LogStore.w("Download", "迅雷任务失败，${delayMs}ms 后自动重试（第 $autoRetryNo 次）：${spec.name} · $error")
                    state = DownloadState.Running
                    error = "迅雷任务自动重试中（第 $autoRetryNo 次，${delayMs / 1000} 秒后）…"
                    speed = 0
                    publish(force = true)
                    if (!waitAutoRetry(delayMs)) {
                        when {
                            cancelled.get() -> state = DownloadState.Canceled
                            paused.get() -> state = DownloadState.Paused
                            else -> {
                                state = DownloadState.Failed
                                error = "已关闭迅雷自动重试"
                            }
                        }
                        break
                    }
                    refreshBeforeAutoRetry()
                    error = "迅雷任务自动重试（第 $autoRetryNo 次）…"
                    publish(force = true)
                }
            } finally {
                if (state == DownloadState.Running) state = DownloadState.Failed
                runningFlag.set(false)
                if (state == DownloadState.Completed) {
                    LogStore.i("Download", "任务完成：${spec.name} ${downloaded / 1024}KB → $targetPath")
                    SoundFx.success()
                } else if (state == DownloadState.Failed) {
                    SoundFx.error()
                }
                publish(force = true)
            }
        }

        private fun waitAutoRetry(totalMs: Long): Boolean {
            val deadline = System.currentTimeMillis() + totalMs
            while (System.currentTimeMillis() < deadline) {
                if (cancelled.get() || paused.get()) return false
                if (spec.panKind != PanKind.Xunlei || !settings.xunleiAutoRetry) return false
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) break
                try {
                    Thread.sleep(minOf(left, 250L))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
            return !cancelled.get() && !paused.get() && settings.xunleiAutoRetry
        }

        private fun refreshBeforeAutoRetry() {
            spec.headerRefresher?.invoke()?.let { headers = it }
            refreshUsed = 0
            healToNextLink(force = true)
        }

        private fun runEngineAttempt() {
            val targetFile = File(targetPath)
            targetFile.parentFile?.mkdirs()

            var sizeKnown = total > 0
            var supportsRange = false
            var probe = probeUrl(url, headers)
            var probeTry = 0
            while ((probe.status == 401 || probe.status == 403 || probe.status == 412) && probeTry < 3) {
                LogStore.w("Download", "探测返回 ${probe.status}，续期请求头并换链（第 ${probeTry + 1} 次）")
                if (probe.status == 401 || probe.status == 403) {
                    spec.headerRefresher?.invoke()?.let { headers = it }
                }
                if (!healToNextLink()) break
                probeTry++
                Thread.sleep(1200L * probeTry)
                probe = probeUrl(url, headers)
            }
            supportsRange = probe.supportsRange
            if (probe.totalBytes > 0 && !sizeKnown) total = probe.totalBytes
            val known = total

            if (known <= 0 || !supportsRange) {
                if (!sizeKnown && probe.totalBytes > 0) {
                    total = probe.totalBytes
                    sizeKnown = true
                }
                setResumable(false)
                LogStore.i(
                    "Download",
                    "检测到不支持断点续传：${spec.name}（HTTP ${probe.status}，Range=${if (supportsRange) "支持" else "不支持"}），改用单连接从头下载"
                )
                liveChunks = emptyList()
                runStreamDownload(targetFile)
            } else {
                setResumable(true)
                try {
                    runChunkedDownload(targetFile, known)
                } catch (_: RangeUnsupportedException) {
                    setResumable(false)
                    LogStore.w("Download", "分段被服务器拒绝，回退单连接从头下载：${spec.name}")
                    ResumeStore.clear(targetPath)
                    try {
                        targetFile.delete()
                    } catch (_: Exception) {
                    }
                    downloaded = 0
                    liveChunks = emptyList()
                    runStreamDownload(targetFile)
                }
            }

            if (state == DownloadState.Completed) verifyResult(targetFile)
            if (state == DownloadState.Completed) finishTask(targetFile)
        }

        private fun finishTask(file: File) {
            if (settings.strictVerify || spec.forceVerify) {
                val mismatch = verifyHash(file)
                if (mismatch != null) {
                    state = DownloadState.Failed
                    error = mismatch
                    verifyState = "失败（哈希不符）"
                    return
                }
                verifyState = "通过（哈希一致）"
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

            val useAutoClassify = autoClassifyFor(spec)
            if (settings.publicDownloads && settings.downloadDir.isEmpty() && spec.downloadDirOverride.isEmpty()) {
                val rel = sanitizeRelativeDir(spec.relativeDir)
                val cls = if (useAutoClassify) classifySubFor(file.name, spec) else null
                val sub = when {
                    rel.isNotEmpty() && cls != null -> "$rel/$cls"
                    rel.isNotEmpty() -> rel
                    else -> cls
                }
                val public = PublicSaver.saveToPublic(context, file, file.name, sub)
                if (public != null) savedPath = public
            } else if (useAutoClassify) {
                val classified = classifyIntoSubdir(file)
                if (classified != null) savedPath = classified.absolutePath
            }
        }

        private fun classifyIntoSubdir(file: File): File? {
            if (!file.exists()) return null
            val sub = classifySubFor(file.name, spec) ?: return null
            return try {
                val dir = File(file.parentFile, sub)
                if (!dir.exists() && !dir.mkdirs()) return null
                val dest = File(dir, file.name)
                if (dest.exists()) return null
                if (file.renameTo(dest)) dest else null
            } catch (_: Exception) {
                null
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
            val lowAbs = globalPeakBps >= floor && smoothBps < floor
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
                nextHealAt = now + 60_000L
            } else {
                lowStreak = 0
                nextHealAt = now + 60_000L
            }
        }

        private fun healFloorBps(kind: PanKind): Double = when (kind) {
            PanKind.Xunlei -> 512.0 * 1024
            PanKind.Aliyun -> 2.5 * 1024 * 1024
            PanKind.Uc -> 1.5 * 1024 * 1024
            PanKind.GitHub -> 800.0 * 1024
            else -> 5.0 * 1024 * 1024
        }

        @Volatile private var healCount: Int = 0

        private val lastRangeHealAt = AtomicLong(0L)

        @Volatile private var globalCap: Int = MAX_CHUNK_THREADS
        @Volatile private var activeGate: SlowStartGate? = null

        fun applyGlobalCap(value: Int) {
            val capOverride = if (spec.connectionsOverride > 0) spec.connectionsOverride else ConcurrencyBudget.perTaskWorkerMax
            val v = value.coerceIn(1, minOf(ConcurrencyBudget.perTaskWorkerMax, capOverride))
            val old = globalCap
            globalCap = v
            val g = activeGate ?: return
            if (v < old) {
                g.capTo(v)
            } else if (v > old && g.ceiling() >= old) {
                g.raiseTo(minOf(threadsFor(spec), v))
            }
        }

        @Volatile private var concurrencyCap: Int = 0

        private var shrinkAt = 0L
        private var shrinkSpeed = 0.0

        private fun hostOf(u: String): String = try {
            java.net.URI(u).host ?: ""
        } catch (_: Exception) {
            ""
        }

        private fun awaitLinkChange(genAtEntry: Int): Boolean {
            val deadline = System.currentTimeMillis() + 6_000L
            while (System.currentTimeMillis() < deadline) {
                if (linkGeneration != genAtEntry) return true
                if (cancelled.get() || paused.get()) return false
                try {
                    Thread.sleep(60)
                } catch (_: InterruptedException) {
                    return false
                }
            }
            return linkGeneration != genAtEntry
        }

        private fun healToNextLink(force: Boolean = false): Boolean {
            val genAtEntry = linkGeneration
            if (!healing.compareAndSet(false, true)) return awaitLinkChange(genAtEntry)
            try {
                if (linkGeneration != genAtEntry) return true
                val now = System.currentTimeMillis()
                if (!force && now - lastHealAt < HEAL_COOLDOWN_MS) return false
                if (refreshUsed >= MAX_REFRESH) return false

                var next: String? = null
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

                refreshUsed++
                lastHealAt = System.currentTimeMillis()
                healCount++
                url = next!!
                currentHost = hostOf(url)
                LogStore.i(
                    "Download",
                    "换链 #$refreshUsed：已下 $downloaded/${total}，平滑 ${(smoothBps / 1024).toLong()}KB/s，新链 ${next!!.take(60)}"
                )
                spec.headerRefresher?.invoke()?.let { headers = it }
                linkGeneration++
                cancelAllCalls()
                roundStartAt = System.currentTimeMillis()
                peakBps = 0.0
                smoothBps = 0.0
                peakSmoothBps = 0.0
                lastEvalBytes = downloaded
                lastEvalAt = roundStartAt
                gateResetRequested = true
                error = "已切换直链，分片重连中…"
                return true
            } finally {
                healing.set(false)
            }
        }


        private fun runStreamDownload(targetFile: File) {
            val tmp = File(targetFile.path + ".part")
            downloaded = 0
            liveChunks = emptyList()
            var streamChunk: ResumeChunk? = null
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
                    val visualTotal = if (len > 0) len else total
                    if (visualTotal > 0) {
                        streamChunk = ResumeChunk(0, visualTotal - 1, 0).apply { active = true }
                        liveChunks = listOf(streamChunk!!)
                    }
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
                            val allowed = taskLimited(limiter.acquire(n))
                            out.write(buffer, 0, allowed)
                            downloaded += allowed
                            streamChunk?.position = downloaded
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
            } finally {
                streamChunk?.position = downloaded
                streamChunk?.active = false
                if (state == DownloadState.Failed && streamChunk != null) {
                    streamChunk!!.errorUntil = System.currentTimeMillis() + CHUNK_ERROR_MIN_MS
                    streamChunk!!.lastError = error
                }
                if (state != DownloadState.Completed) {
                    try {
                        tmp.delete()
                    } catch (_: Exception) {
                    }
                }
            }
        }


        private fun runChunkedDownload(targetFile: File, known: Long) {
            var raf: RandomAccessFile? = null
            try {
                val connOverride = if (spec.connectionsOverride > 0) spec.connectionsOverride else MAX_CHUNK_THREADS
                val effThreads = minOf(threadsFor(spec), globalCap.coerceAtLeast(1), ConcurrencyBudget.perTaskWorkerMax, connOverride)
                val chunkSplitThreads = effThreads.coerceAtMost(ConcurrencyBudget.perTaskWorkerMax)
                var chunks = ChunkSplitter.split(known, chunkSplitThreads)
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
                chunkTotal = chunks.size
                chunkDone.set(chunks.count { it.position > it.end }.toLong())
                liveChunks = chunks
                if (startedAt == 0L) {
                    startedAt = System.currentTimeMillis()
                    bytesAtStart = downloaded
                }
                currentHost = hostOf(url)
                LogStore.i(
                    "Download",
                    "分片下载：${spec.name} 总 ${known / 1024}KB，线程 $effThreads，片数 ${chunks.size}，" +
                        "平均每片 ${(((known / chunks.size).toDouble()) / 1024).toInt()}KB，" +
                        "链池 ${linkPool.size}，已下 ${downloaded / 1024}KB"
                )

                raf = RandomAccessFile(targetFile, "rw")
                if (raf.length() != known) raf.setLength(known)
                val channel = raf.channel

                val queue = ConcurrentLinkedQueue(chunks)
                val speedBytes = AtomicLong(0)
                val fatal = java.util.concurrent.atomic.AtomicReference<Exception?>(null)
                val workerCount = ConcurrencyBudget.effectiveWorkers(effThreads, chunks.size)
                val gate = SlowStartGate(workerCount)
                activeGate = gate
                gate.capTo(minOf(globalCap, workerCount))
                if (known <= SMALL_FILE_FAST_START_BYTES && chunks.size > 1) {
                    gate.openAll()
                    LogStore.i(
                        "Download",
                        "小文件快速启动：${chunks.size} 个分片立即并发（阈值 ${SMALL_FILE_FAST_START_BYTES / 1024 / 1024}MB）"
                    )
                }
                LogStore.i(
                    "Download",
                    "并发预算：effThreads=$effThreads，worker=$workerCount，片=${chunks.size}，" +
                        "预算=${ConcurrencyBudget.describe()}，" +
                        "设置=${settings.threadsOf(spec.panKind.name)}/hdd=${settings.hddThreads}/" +
                        "任务=${settings.concurrentTasks}"
                )
                val workers = ArrayList<Thread>(workerCount)
                for (w in 0 until workerCount) {
                    var started: Thread? = null
                    try {
                        val th = Thread({
                            workerAlive.incrementAndGet()
                            try {
                                while (true) {
                                    if (cancelled.get() || paused.get()) break
                                    if (fatal.get() != null) break
                                    val finished = {
                                        activeChunks.get() <= 0L && chunkDone.get() >= chunkTotal.toLong()
                                    }
                                    if (finished()) break
                                    val ok = gate.awaitTurn(w) {
                                        cancelled.get() || paused.get() || fatal.get() != null || finished()
                                    }
                                    if (!ok) break
                                    val chunk = queue.poll()
                                    if (chunk == null) {
                                        Thread.sleep(80)
                                        continue
                                    }
                                    if (chunk.position > chunk.end) continue
                                    try {
                                        downloadChunk(channel, chunk, speedBytes)
                                    } catch (e: Exception) {
                                        if (fatal.compareAndSet(null, e)) {
                                            LogStore.e(
                                                "Download",
                                                "worker-$w 致命异常，终止整个任务：${e.javaClass.simpleName} ${e.message}"
                                            )
                                        }
                                        break
                                    }
                                }
                            } catch (e: OutOfMemoryError) {
                                if (fatal.compareAndSet(null, java.io.IOException("内存不足，已自动收缩并发并中止本次尝试"))) {
                                    LogStore.e("Download", "worker-$w 内存不足，自动收缩并发：${spec.name}")
                                }
                            } catch (e: Throwable) {
                                if (e is Exception) fatal.compareAndSet(null, e)
                            } finally {
                                workerAlive.decrementAndGet()
                            }
                        }, "gezi-worker-${spec.id.take(8)}-$w")
                        th.start()
                        started = th
                    } catch (t: Throwable) {
                        LogStore.w(
                            "Download",
                            "线程创建受限（已启动 ${workers.size}/$workerCount）：${t.javaClass.simpleName}，自动降级"
                        )
                    }
                    if (started != null) workers.add(started) else break
                }
                if (workers.isEmpty()) {
                    throw java.io.IOException("内存不足，无法创建下载线程；请降低全局连接数后重试")
                }

                var lastBytes = 0L
                var lastAdvanceAt = 0L
                var ticks = 0
                var lastResumeSave = System.currentTimeMillis()
                var lastProgressBytes = -1L
                var lastProgressAt = System.currentTimeMillis()
                while (workers.any { it.isAlive }) {
                    Thread.sleep(400)
                    ticks++
                    val now = chunks.sumOf { it.position - it.start }
                    downloaded = now
                    val clock = System.currentTimeMillis()
                    if (clock - lastResumeSave >= 5_000L) {
                        lastResumeSave = clock
                        try {
                            ResumeStore.save(targetPath, ResumeState(known, "", chunks))
                        } catch (_: Exception) {
                        }
                    }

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
                    val windowBytes = speedBytes.getAndSet(0)
                    val tickNow = System.currentTimeMillis()
                    val dtMs = (tickNow - lastSpeedAt).coerceAtLeast(1L)
                    lastSpeedAt = tickNow
                    val inst = windowBytes * 1000.0 / dtMs
                    speedEma = if (speedEma <= 0.0) inst else speedEma * 0.55 + inst * 0.45
                    speed = speedEma.toLong().coerceAtLeast(0L)
                    lastBytes = now
                    if (ticks % 10 == 0) {
                        pushSpeedSample(speed)
                        concurrencyCap = gate.allowedCount()
                        LogStore.i(
                            "Speed",
                            "速度 ${speed / 1024}KB/s，已下 ${downloaded / 1024 / 1024}MB/${known / 1024 / 1024}MB，" +
                                "在跑 ${activeChunks.get()} 路（上限 ${gate.allowedCount()}），" +
                                "活线程 ${workerAlive.get()}，片 ${chunkDone.get()}/${chunkTotal}，" +
                                "判慢线 ${(effectiveSlowFloor() / 1024).toLong()}KB/s"
                        )
                    }

                    val samples = chunkBps.values.toList()
                    if (samples.size >= 2) {
                        val median = medianOf(samples)
                        if (median > 0) dynamicFloorBps = median * SLOW_RATIO
                    }
                    val inFlight = queue.size + chunkBps.size
                    endgameNow = inFlight <= 2
                    if (now < known && queue.size <= 2) {
                        val tails = splitTail(queue, workerCount)
                        if (tails.isNotEmpty()) {
                            chunks = chunks + tails
                            liveChunks = chunks
                        }
                    }

                    if (ticks % 5 == 0 && now < known) {
                        val cap = gate.ceiling()
                        val peak = peakSmoothBps
                        val remain = known - now
                        val clock = System.currentTimeMillis()
                        val meaningful = remain > known / 20 &&
                            activeChunks.get() >= maxOf(2, cap / 2)
                        val strained = peak > 2.0 * 1024 * 1024 && smoothBps < peak * 0.4

                        val minWorkers = minOf(ADAPTIVE_MIN_WORKERS, maxOf(1, workerCount / 2))
                        if (meaningful && strained && cap > minWorkers) {
                            if (clock - shrinkAt >= SHRINK_OBSERVE_MS) {
                                if (shrinkSpeed > 0 && smoothBps < shrinkSpeed * 1.15) {
                                    gate.restore(effThreads)
                                    LogStore.i(
                                        "Download",
                                        "收缩无效（${(smoothBps / 1024).toLong()}KB/s 未改善），" +
                                            "并发恢复到 ${gate.ceiling()}"
                                    )
                                    shrinkSpeed = 0.0
                                    shrinkAt = clock
                                } else {
                                    val next = maxOf(minWorkers, cap * 3 / 4)
                                    if (next < cap) {
                                        gate.shrink(next)
                                        shrinkSpeed = smoothBps
                                        shrinkAt = clock
                                        LogStore.i(
                                            "Download",
                                            "并发收缩 $cap → $next：当前 ${(smoothBps / 1024).toLong()}KB/s，" +
                                                "峰值 ${(peak / 1024).toLong()}KB/s，剩余 ${remain / 1024 / 1024}MB"
                                        )
                                    }
                                }
                            }
                        } else if (cap < effThreads && clock - shrinkAt >= SHRINK_OBSERVE_MS) {
                            val notWorse = shrinkSpeed <= 0.0 || smoothBps >= shrinkSpeed * 0.9
                            if (notWorse) {
                                gate.grow(effThreads)
                                if (gate.ceiling() >= effThreads) {
                                    shrinkSpeed = 0.0
                                    LogStore.i(
                                        "Download",
                                        "并发回升到 ${gate.ceiling()}（速度 ${(smoothBps / 1024).toLong()}KB/s，" +
                                            "非并发瓶颈）"
                                    )
                                }
                            }
                        }
                    }

                    if (gateResetRequested) {
                        gateResetRequested = false
                        gate.reset()
                        lastAdvanceAt = System.currentTimeMillis()
                    }
                    if (fatal.get() == null && System.currentTimeMillis() - lastAdvanceAt >= 600L) {
                        lastAdvanceAt = System.currentTimeMillis()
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
                activeGate = null
                try {
                    raf?.close()
                } catch (_: Exception) {
                }
            }
        }

        private fun markChunkError(chunk: ResumeChunk, message: String) {
            chunk.lastError = message
            chunk.errorUntil = maxOf(chunk.errorUntil, System.currentTimeMillis() + CHUNK_ERROR_MIN_MS)
            chunk.attempts += 1
        }

        private fun downloadChunk(channel: FileChannel, chunk: ResumeChunk, speedBytes: AtomicLong) {
            var attempt = 0
            var rangeUnsupportedHits = 0
            var zeroProgress = 0
            val watch = ChunkWatch()
            chunk.active = false
            chunk.lastError = ""
            try {
                while (true) {
                    if (cancelled.get() || paused.get()) return
                    if (chunk.position > chunk.end) return
                    var written = 0L
                    var status = 0
                    var rangeHealed = false
                    var rangeRetry = false
                    val gen = linkGeneration
                    val reqUrl = url
                    var call: okhttp3.Call? = null
                    if (!connectionLimiter.acquire { cancelled.get() || paused.get() }) return
                    activeChunks.incrementAndGet()
                    activeChunkMap[chunk.start] = chunk
                    chunk.active = true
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
                                200 -> {
                                    markChunkError(chunk, "HTTP 200（Range 被忽略）")
                                    val now = System.currentTimeMillis()
                                    val prev = lastRangeHealAt.get()
                                    if (now - prev >= 1_000L &&
                                        lastRangeHealAt.compareAndSet(prev, now) &&
                                        healToNextLink(force = true)
                                    ) {
                                        rangeHealed = true
                                    } else {
                                        rangeUnsupportedHits++
                                        retryCount.incrementAndGet()
                                        if (rangeUnsupportedHits <= RANGE_RETRY_BEFORE_FALLBACK) {
                                            LogStore.w(
                                                "Download",
                                                "分片 ${chunk.start} 收到 200（Range 被忽略），" +
                                                    "原地重试 ${rangeUnsupportedHits}/$RANGE_RETRY_BEFORE_FALLBACK"
                                            )
                                            rangeRetry = true
                                        } else {
                                            throw RangeUnsupportedException()
                                        }
                                    }
                                }
                                else -> throw java.io.IOException("HTTP $status")
                            }
                        }
                        if (rangeHealed || rangeRetry) {
                            if (rangeRetry) Thread.sleep(300L * rangeUnsupportedHits)
                            attempt = 0
                            continue
                        }
                    } catch (_: ReconnectSignal) {
                        attempt = 0
                        continue
                    } catch (e: SlowReconnectSignal) {
                        watch.windowStart = System.currentTimeMillis()
                        watch.windowBytes = 0
                        attempt = 0
                        continue
                    } catch (e: RangeUnsupportedException) {
                        throw e
                    } catch (e: Exception) {
                        if (cancelled.get() || paused.get()) return
                        if (gen != linkGeneration) {
                            attempt = 0
                            continue
                        }
                        written = 0
                        retryCount.incrementAndGet()
                        val authExpired = status == 401 || status == 403 || status == 412
                        val serverBusy = status == 502 || status == 503 || status == 504 || status == 429
                        markChunkError(
                            chunk,
                            when {
                                status > 0 -> "HTTP $status"
                                else -> e.message ?: e.javaClass.simpleName
                            }
                        )
                        if (authExpired) {
                            if (status == 401 || status == 403) {
                                spec.headerRefresher?.invoke()?.let { headers = it }
                            }
                            if (healToNextLink()) {
                                attempt = 0
                                continue
                            }
                        } else if (serverBusy) {
                            busyStreak++
                            if (busyStreak >= BUSY_RETRY_BEFORE_HEAL) {
                                busyStreak = 0
                                if (healToNextLink()) {
                                    attempt = 0
                                    continue
                                }
                            }
                        }
                        LogStore.w("Download", "分片 ${chunk.start} 请求失败：HTTP $status，第 ${attempt + 1} 次重试")
                        attempt++
                        if (attempt > MAX_ATTEMPTS) throw e
                        backoff(attempt)
                        continue
                    } finally {
                        activeChunkMap.remove(chunk.start)
                        activeChunks.decrementAndGet()
                        chunk.active = false
                        connectionLimiter.release()
                        call?.let { activeCalls.remove(it) }
                    }
                    if (chunk.position > chunk.end) return
                    if (written > 0) {
                        attempt = 0
                        zeroProgress = 0
                        busyStreak = 0
                    } else {
                        zeroProgress++
                        attempt++
                        markChunkError(chunk, "无进展")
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
                chunk.active = false
                chunkBps.remove(chunk.start)
                activeChunkMap.remove(chunk.start)
                if (chunk.position > chunk.end) chunkDone.incrementAndGet()
            }
        }

        private fun splitTail(queue: ConcurrentLinkedQueue<ResumeChunk>, workers: Int): List<ResumeChunk> {
            if (queue.size > 2) return emptyList()
            if (activeChunks.get() >= (workers - 1).coerceAtLeast(1)) return emptyList()
            val candidates = activeChunkMap.values
                .filter { it.end - it.position >= TAIL_SPLIT_MIN_BYTES }
                .sortedByDescending { it.end - it.position }
                .take(16)
            if (candidates.isEmpty()) return emptyList()
            val created = ArrayList<ResumeChunk>(candidates.size)
            for (c in candidates) {
                synchronized(c) {
                    val remain = c.end - c.position + 1
                    if (remain < TAIL_SPLIT_MIN_BYTES) return@synchronized
                    val mid = c.position + remain / 2
                    val tail = ResumeChunk(mid + 1, c.end, mid + 1)
                    c.end = mid
                    queue.add(tail)
                    activeChunkMap[tail.start] = tail
                    chunkTotal++
                    created.add(tail)
                    LogStore.i(
                        "Download",
                        "收尾切分：分片 ${c.start} 让出后半段 ${remain / 2 / 1024}KB 给空闲连接"
                    )
                }
            }
            return created
        }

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

        private fun effectiveSlowFloor(): Double {
            val dynamic = dynamicFloorBps
            val chosen = if (dynamic > 0) dynamic else ABS_SLOW_FLOOR.toDouble()
            return max(chosen, DEATH_FLOOR.toDouble())
        }

        private fun reconnectCostMs(): Long = if (endgameNow) 5_000L else 1_000L

        private fun readIntoChannel(
            input: java.io.InputStream,
            channel: FileChannel,
            chunk: ResumeChunk,
            speedBytes: AtomicLong,
            gen: Int,
            watch: ChunkWatch
        ): Long {
            val buffer = ioBuffer.get() ?: ByteArray(IO_BUFFER_BYTES)
            val batch = batchBuffer.get() ?: ByteArray(WRITE_BATCH_BYTES)
            var batchLen = 0
            var batchStart = chunk.position
            var written = 0L

            fun flushBatch() {
                if (batchLen > 0) {
                    writeAt(channel, batch, batchLen, batchStart)
                    batchStart += batchLen
                    batchLen = 0
                }
            }

            try {
                while (true) {
                    if (gen != linkGeneration) throw ReconnectSignal()
                    if (cancelled.get() || paused.get()) return written
                    val room = chunk.end - chunk.position + 1
                    if (room <= 0) return written
                    val n = input.read(buffer)
                    if (n <= 0) return written
                    val len = if (n.toLong() > room) room.toInt() else n
                    val allowed = taskLimited(limiter.acquire(len))
                    if (allowed <= 0) continue

                    if (batchLen + allowed > batch.size) flushBatch()
                    System.arraycopy(buffer, 0, batch, batchLen, allowed)
                    batchLen += allowed
                    chunk.position += allowed
                    written += allowed
                    speedBytes.addAndGet(allowed.toLong())
                    if (batchLen >= WRITE_BATCH_BYTES) flushBatch()

                    watch.windowBytes += allowed.toLong()
                    val nowMs = System.currentTimeMillis()
                    val elapsedMs = nowMs - watch.windowStart
                    if (elapsedMs >= SLOW_WINDOW_MS) {
                        val bps = watch.windowBytes * 1000.0 / elapsedMs
                        chunkBps[chunk.start] = bps
                        val remain = chunk.end - chunk.position + 1
                        val endgameSlow = endgameNow && bps < 64 * 1024 && remain > 1024 * 1024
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
            } finally {
                try {
                    flushBatch()
                } catch (_: Exception) {
                }
            }
        }

        private fun backoff(attempt: Int) {
            val base = 150.0 * Math.pow(2.0, attempt.toDouble())
            Thread.sleep(min(base, 5000.0).toLong())
        }


        private fun verifyResult(targetFile: File) {
            if (!targetFile.exists()) {
                state = DownloadState.Failed
                error = "文件不存在"
                verifyState = "失败（文件不存在）"
                return
            }
            val known = total
            if (known > 0 && targetFile.length() != known) {
                state = DownloadState.Failed
                error = "文件大小不符（本地 ${targetFile.length()} / 远端 $known）"
                verifyState = "失败（大小不符）"
                return
            }
            val lower = targetFile.name.lowercase()
            if (ZIP_LIKE_EXTENSIONS.none { lower.endsWith(it) }) {
                verifyState = "已跳过（非 ZIP 格式，仅校验大小）"
                return
            }
            val intact = if (settings.strictVerify) archiveIntactDeep(targetFile) else archiveIntact(targetFile)
            if (intact) {
                verifyState = if (settings.strictVerify) "通过（逐条 CRC）" else "通过（结构完整）"
                return
            }

            verifyState = "损坏，正在重下"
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
                verifyState = "失败（压缩包损坏）"
            } else {
                verifyState = "通过（重下后校验）"
            }
        }

        private fun archiveIntact(file: File): Boolean {
            return try {
                java.util.zip.ZipFile(file).use { zip ->
                    var entries = 0
                    for (entry in zip.entries()) {
                        if (entry.isDirectory) continue
                        entries++
                        if (entry.size < 0) return false
                    }
                    entries > 0
                }
            } catch (_: java.util.zip.ZipException) {
                false
            } catch (_: Exception) {
                true
            }
        }

        private fun archiveIntactDeep(file: File): Boolean {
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

private fun classifySubOf(fileName: String): String? =
    when (fileName.substringAfterLast('.', "").lowercase()) {
        "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "ts", "rmvb", "rm" -> "视频"
        "mp3", "flac", "wav", "aac", "m4a", "ogg", "opus", "wma", "amr" -> "音频"
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "svg", "tiff" -> "图片"
        "apk", "xapk", "apks" -> "安装包"
        "zip", "rar", "7z", "tar", "gz", "xz", "bz2", "iso", "dmg" -> "压缩包"
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "epub", "csv" -> "文档"
        else -> null
    }
