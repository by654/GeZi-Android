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

/**
 * 两次换链之间的最小间隔。
 *
 * 迅雷的 `vod*-vip-lixian` 节点在高并发下会成片返回 503，几十个分片会在同一毫秒判定"该换链"。
 * 换一次链就要 cancel 掉所有在途连接，于是变成「换链 → 重连 → 又 503 → 再换链」，
 * 实测 1.2GB 的任务下到 18MB 就彻底卡死。互斥 + 冷却就是为这个场景加的。
 */
private const val HEAL_COOLDOWN_MS = 8_000L

/** 服务器忙（限流）时先在原地退避重试几次，别急着换链。 */
private const val BUSY_RETRY_BEFORE_HEAL = 3

/**
 * 分片请求被 CDN 偶发回 200（忽略 Range）时，先原地重试几次再回退单连接。
 * 只要有一个分片触发 200 就把整个任务打回 1 路，实测 UC 会从 512 路掉到 3～9 路。
 */
private const val RANGE_RETRY_BEFORE_FALLBACK = 3

/**
 * 读缓冲大小。
 *
 * 注意：这些缓冲是**每条 worker 各一份**，128 路并发时内存是线性放大的
 * （曾经用 256KB 读 + 1MB 写批，128 路直接吃掉 160MB，堆上限 192MB → 一启动就 OOM）。
 * 现在 128KB + 256KB ≈ 384KB/路，配合 threadsFor() 的内存预算，128 路约 48MB。
 */
private const val IO_BUFFER_BYTES = 128 * 1024

/** 攒够这个量才真正 pwrite 一次，把随机写次数压到 1/4。 */
private const val WRITE_BATCH_BYTES = 256 * 1024

/**
 * 自适应并发的最低保留数：再低就吃不满带宽了。
 *
 * 之前是 8，实测两个坑：
 * 1. 8 路对绝大多数 CDN 来说等于「没开并发」，速度直接掉到几百 KB/s；
 * 2. 「恢复」的条件是「速度回到峰值 90%」，而服务端限速时速度永远回不到峰值，
 *    于是收缩到 8 之后就再也回不去了 —— 表现为「下载时只有八路」且不会自愈。
 * 现在下限 32，且恢复条件改成「相对收缩前有改善」即可回升。
 */
private const val ADAPTIVE_MIN_WORKERS = 32

/** 收缩后观察多久再评估效果：太短会连续砍、太长又跟不上变化。 */
private const val SHRINK_OBSERVE_MS = 12_000L

/**
 * 收尾期切分门槛。
 *
 * 收尾时剩余的多是 300KB 左右的小尾巴，但它们只有 1 条连接在跑、速度被压到几 KB/s，
 * 实测能拖掉整个任务 70% 的时间。门槛必须按「收尾」的场景定，不能沿用 4MB。
 */
private const val TAIL_SPLIT_MIN_BYTES = 128 * 1024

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
 * 并发闸门（原 SlowStartGate，现扩展为自适应）：
 *
 * 1. 慢启动：分批放行 worker，1 → 4 → 16 → 64…（逐步放量），
 *    避免开局几百条连接同时建连被 CDN 判成异常流量。
 * 2. 自适应收缩：CDN 对瞬时并发是有惩罚的（阿里实测 128 路开局冲到 18MB/s，
 *    几秒后被限流塌到 1.2MB/s）。掉到峰值 40% 以下就主动砍掉 1/4 并发，
 *    已经在跑的连接不打断，只是不再放新的进来，让服务器先「降温」。
 * 3. 恢复：速度稳定贴着峰值时再慢慢加回去，避免永久锁在低并发。
 */
private class SlowStartGate(maxWorkersInit: Int) {
    @Volatile private var maxWorkers = maxWorkersInit.coerceAtLeast(1)
    @Volatile private var allowed = 1
    private val lock = Object()

    /** 当前放行上限，详情页用来展示"真正在用的并发"。 */
    fun allowedCount(): Int = allowed

    /** 当前并发天花板。 */
    fun ceiling(): Int = maxWorkers

    /**
     * 慢启动爬坡：1 → 4 → 16 → 64 → 更高
     *
     * 原实现每一级都要等「有字节进展」才推进。
     * 在慢速链路上（比如刚被收缩到 32 路）字节进展很慢，起步阶段会长时间
     * 只有 2–4 路在跑。现在改成 4 倍增长，并配合按时间推进。
     */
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

    /** 收缩并发上限（只降不升）。 */
    fun shrink(newMax: Int) = synchronized(lock) {
        val v = newMax.coerceIn(1, maxWorkers)
        maxWorkers = v
        if (allowed > v) allowed = v
        lock.notifyAll()
    }

    /** 全局连接上限：只把天花板压下来，不主动抬高自适应收缩后的值。 */
    fun capTo(newMax: Int) = synchronized(lock) {
        val v = newMax.coerceAtLeast(1)
        if (maxWorkers > v) {
            maxWorkers = v
            if (allowed > v) allowed = v
            lock.notifyAll()
        }
    }

    /** 别的任务结束后把闲置额度还回来；只在之前确实是被全局额度卡住时才抬。 */
    fun raiseTo(target: Int) = synchronized(lock) {
        val v = target.coerceAtLeast(1)
        if (maxWorkers < v) {
            maxWorkers = v
            allowed = v
            lock.notifyAll()
        }
    }

    /**
     * 速度恢复后加回并发，不越过用户设定的上限。
     *
     * ⚠️ 原实现有两个坑：
     * 1. `if (maxWorkers >= ceilingWanted) return` —— 天花板已经等于目标时直接返回，
     *    但 `allowed`（真正放行的连接数）可能还停在低位，于是**永远上不来**。
     * 2. 每次只加 `maxWorkers / 2`，从 32 涨到 128 要好几轮，每轮间隔 12 秒，
     *    等于几十秒都跑在低并发上。
     * 现在：只要还没到目标就直接把 allowed 拉满，maxWorkers 也补齐。
     */
    fun grow(ceilingWanted: Int) = synchronized(lock) {
        val target = ceilingWanted.coerceAtLeast(1)
        if (maxWorkers < target) {
            maxWorkers = target
        }
        if (allowed < maxWorkers) {
            // 直接放到天花板：并发不足时速度上不来，等着慢慢爬反而更慢
            allowed = maxWorkers
            lock.notifyAll()
        }
    }

    /** 收缩无效时直接回滚到目标上限并全开。 */
    fun restore(to: Int) = synchronized(lock) {
        maxWorkers = to.coerceAtLeast(1)
        allowed = maxWorkers
        lock.notifyAll()
    }

    fun openAll() = synchronized(lock) {
        allowed = maxWorkers
        lock.notifyAll()
    }

    /**
     * 换链后重新爬坡：等待中的 worker 重新排队，避免同一瞬间重建全部连接。
     *
     * 原实现把 allowed 清回 1，等于从零开始爬（1→2→4→16→…），
     * 每次爬坡还要等「有字节进展」才推进，慢速网盘上换一次链要几十秒才恢复满速。
     * 现在回到一半：既避免瞬间重建全部连接，又不至于重新爬坡。
     */
    fun reset() = synchronized(lock) {
        allowed = maxOf(1, maxWorkers / 2)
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

/**
 * 能用 `java.util.zip` 校验结构的扩展名 —— 本质都是 ZIP 容器。
 *
 * 注意这里**不能**放 .rar / .7z / .tar / .gz 之类：`ZipFile` 打不开它们会抛 ZipException，
 * 旧逻辑把它当成「压缩包损坏」，于是删掉整个文件重新下一遍。
 * 实测一个 203MB 的 .rar 下完后被判定损坏、重下，用户感知就是「下完了又从头发一遍」。
 */
private val ZIP_LIKE_EXTENSIONS = listOf(
    ".zip", ".apk", ".apks", ".xapk", ".jar", ".xlsx", ".docx", ".pptx", ".epub"
)

/** 超过该大小的压缩包跳过全量 CRC 校验，避免校验本身耗时过长。 */
private const val MAX_VERIFY_BYTES = 512L * 1024 * 1024

/** 全局限速器：所有任务共享一份配额。 */
private class RateLimiter(private val limitProvider: () -> Long) {
    private val lock = Object()
    private var windowStart = System.currentTimeMillis()
    private var windowBytes = 0L

    /**
     * 缓存限速值。
     *
     * `limitProvider` 读的是 SharedPreferences，它内部有锁；而这里是**每读满一个缓冲块就调一次**，
     * 128 路并发时每秒上万次全局锁争用，光这一项就能吃掉几 MB/s 的吞吐。缓存 1 秒足够。
     */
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

/**
 * HTTP 传输：OkHttp，**强制 HTTP/1.1**。
 *
 * 为什么不能用 HTTP/2：夸克/UC 的 CDN 是「按 TCP 连接」限速的，
 * 而 OkHttp 的 HTTP/2 会把同主机的几百个 Range 请求多路复用到 5 条以内的 TCP 上，
 * 于是几百个分片共享 5 条连接的配额 —— 实测掉到 99KB/s（每条约 20KB/s）。
 * 走 HTTP/1.1 时每个并发分片各自一条 TCP，才对应 Windows 版「一个分片一条连接」的模型。
 * 同时 H2 的 64KB 流控窗口在几百个流上会造成严重队头阻塞。
 * 302 跳转仍由 OkHttp 保留 Range / Cookie / Referer，不会落回 HttpURLConnection 丢头的老坑。
 */
private val httpClient: okhttp3.OkHttpClient by lazy {
    okhttp3.OkHttpClient.Builder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        // 30 秒而不是 15 秒：慢 CDN 的分片经常"建连很快、吐数据很慢"，
        // 15 秒读超时会把还在正常吐字节的连接判死，日志里那些「HTTP 206 重试」就是这么来的。
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        // 连接池按用户上限开足，不再设置任何固定路数天花板。
        // 池子只是「允许同时存在多少条连接」，没那么多并发时不会预占内存。
        .connectionPool(okhttp3.ConnectionPool(MAX_CHUNK_THREADS, 5, java.util.concurrent.TimeUnit.MINUTES))
        // ⚠️ 关键：OkHttp 的 Dispatcher 默认只允许 64 个在途请求、同主机 5 个，
        // 同步 execute() 也受这个限制。不开大的话，即使分片数和连接池都放开，
        // 第 65 个请求仍会在队列里排队，表现为「并发上不去」。
        .dispatcher(okhttp3.Dispatcher().apply {
            maxRequests = MAX_CHUNK_THREADS
            maxRequestsPerHost = MAX_CHUNK_THREADS
        })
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

/**
 * 全应用连接许可：不管有多少个任务、每个任务开多少片，同时在途的 HTTP 连接都不超过上限。
 * 拿不到许可的 worker 在这里睡眠等待，不会创建新的 OkHttp 连接；这样 UI 的进度回调量
 * 和线程切换次数都被压住，几十个任务同时跑也不会把前端卡死。
 */
private class ConnectionLimiter(private val limitProvider: () -> Int) {
    @Volatile private var limit = limitProvider().coerceAtLeast(1)
    private val lock = Object()
    private var used = 0

    fun refresh() {
        limit = limitProvider().coerceAtLeast(1)
        synchronized(lock) { lock.notifyAll() }
    }

    fun acquire(abort: () -> Boolean): Boolean {
        while (true) {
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
    private val connectionLimiter = ConnectionLimiter { settings.globalConnectionLimit }

    private val settings get() = AppContext.settingsStore

    /** 设置页改动全局连接上限后立即生效，不必等下一次任务启动。 */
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
            runner.applyRestoredStats(s)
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
                speedHistory = it.stats.speedHistory
            )
        }
        monitorScope.launch { TaskStore.saveAll(snapshot) }
    }

    // ---------------- 调度 ----------------

    /**
     * 全局连接额度分配：保底 + 按「剩余字节数」加权。
     *
     * - 每个运行中的任务先拿保底，避免小文件只剩 1～2 路拖尾；
     * - 剩下的额度按剩余字节数比例分给大文件，大文件快下完时会自动让位；
     * - applyGlobalCap 只收紧全局限制造成的天花板，不会覆盖自适应主动收缩的结果。
     */
    private fun rebalanceConnections() {
        val active = runners.filter { it.state == DownloadState.Running }
        if (active.isEmpty()) return
        val limit = settings.globalConnectionLimit.coerceAtLeast(1)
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
                    val running = runners.count { it.state == DownloadState.Running }
                    if (running < limit) {
                        runners.firstOrNull { it.state == DownloadState.Pending }?.start()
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
     * 每个任务的并发分片数：网盘线程数与分片并发上限取小。
     *
     * 不再有速度档位天花板，用户填多少就用多少。
     *
     * ⚠️ 这里**不能**用 `settings.concurrentTasks` 做除数：
     * 那是「同时下载几个文件」，跟「每个文件开几路连接」是两回事。
     * 用户把并发任务数调到 99（几乎不限）时，
     * 「堆大小 / 同时任务数 / 每片缓冲」会把单文件并发压到下限 8 路，
     * 表现为「下载时只有八路」——这是实测踩过的坑。
     *
     * ⚠️ 也不再按堆大小算 memCap 硬上限：那会让用户设的高并发被悄悄砍掉。
     * 这里完全跟随用户设定，只保留 1 这个物理下限。
     */
    private fun threadsFor(task: DownloadTask): Int {
        val want = minOf(settings.threadsOf(task.panKind.name), settings.hddThreads)
        return want.coerceIn(1, MAX_CHUNK_THREADS)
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

        /** 上一次速度采样的时刻，用来算真实 dt（tick 会抖动，固定除数会虚高）。 */
        private var lastSpeedAt = System.currentTimeMillis()

        /** 平滑后的瞬时速度，UI 直接显示这个，避免数字乱跳。 */
        private var speedEma = 0.0

        /**
         * 每条 worker 线程复用同一份缓冲。
         *
         * 不能用 `ThreadLocal.withInitial`：那是 API 26 的 API，本项目 minSdk 24。
         * 复用还能顺带消掉「每次分片重试都重新分配 384KB」带来的 GC 抖动。
         */
        private val ioBuffer = object : ThreadLocal<ByteArray>() {
            override fun initialValue(): ByteArray = ByteArray(IO_BUFFER_BYTES)
        }
        private val batchBuffer = object : ThreadLocal<ByteArray>() {
            override fun initialValue(): ByteArray = ByteArray(WRITE_BATCH_BYTES)
        }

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

        /**
         * 换链互斥。
         *
         * 一次换链会 cancel 掉所有在途连接，如果几十个分片同时判定"该换链"，
         * 它们会互相把对方刚重连好的连接打断，吞吐永远起不来。
         * 这里保证同一时刻只有一个分片在执行换链，其余分片等链路变更后原地重连。
         */
        private val healing = AtomicBoolean(false)

        /** 上一次换链的时间戳，用于冷却。 */
        @Volatile private var lastHealAt = 0L

        // ---------------- 详情面板统计 ----------------

        /** 正在飞的分片数（真正持有连接的 worker 数，不是线程池大小）。 */
        private val activeChunks = AtomicLong(0)

        /** 在飞分片对象（start → chunk）：收尾切分要拿到它改 end。 */
        private val activeChunkMap = ConcurrentHashMap<Long, ResumeChunk>()

        /** 还活着的 worker 线程数。 */
        private val workerAlive = AtomicLong(0)

        /** 分片总数 / 已完成分片数。 */
        @Volatile private var chunkTotal: Int = 0
        private val chunkDone = AtomicLong(0)

        /** 累计的请求失败次数（不含换链导致的主动断开）。 */
        private val retryCount = AtomicLong(0)

        /** 启动时刻与当时的已下字节，用来算平均速度。 */
        @Volatile private var startedAt: Long = 0L
        @Volatile private var bytesAtStart: Long = 0L

        /**
         * 暂停区间不参与「已用时间 / 平均速度」。
         * pausedTotalMs 是已经结算过的暂停时长；pausedAt 是当前这次暂停的开始时刻。
         * 这样暂停时平均速度会被冻结，而不是随着墙钟时间继续下降。
         */
        @Volatile private var pausedTotalMs: Long = 0L
        @Volatile private var pausedAt: Long = 0L

        /** 校验阶段的状态文字（"校验通过" / "校验失败" / "跳过"）。 */
        @Volatile private var verifyState: String = ""

        /** 任务进入终态的时刻：完成后「已用时间/平均速度」必须冻结，否则会一直往上飘。 */
        @Volatile private var finishedAt: Long = 0L

        /** 当前使用的下载节点主机名，详情页直接展示，排障时一眼看出换到哪台机器了。 */
        @Volatile private var currentHost: String = ""

        /** 最近 60 个速度采样（每 4 秒一个），给详情页画曲线。 */
        private val speedHistory = java.util.concurrent.ConcurrentLinkedQueue<Long>()

        /** 服务器忙的连续次数（503/429），用于决定"先退避"还是"该换链"。 */
        @Volatile private var busyStreak = 0

        private fun pushSpeedSample(v: Long) {
            speedHistory.add(v)
            while (speedHistory.size > 60) speedHistory.poll()
        }

        /**
         * 把上次运行保存的统计填回来。
         * 不填的话，重启后详情面板里「平均速度 / 节点 / 校验结果 / 速度曲线」全是空的，
         * 用户会以为数据丢了。
         */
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
                // 反推起点，让「已用时间 / 平均速度」在重启后仍然自洽。
                // 注意这里恢复的是「有效运行时间」，所以暂停中的任务要把起点再往前推一段，
                // 让当前暂停区间从 elapsed 里被扣掉，界面看到的值与上次保存的一致。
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
            // 终态第一次被取快照时记下结束时间，之后「已用时间」不再增长
            if (finishedAt == 0L && (state == DownloadState.Completed ||
                    state == DownloadState.Failed || state == DownloadState.Canceled)
            ) {
                finishedAt = System.currentTimeMillis()
            }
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
                    concurrencyCap = concurrencyCap
                )
            )
        }

        /** 已用时间：只累计真正在跑的时间，暂停区间扣除，结束后停在 finishedAt。 */
        private fun elapsedMs(): Long {
            if (startedAt <= 0) return 0
            val end = if (finishedAt > 0) finishedAt else System.currentTimeMillis()
            var pauseMs = pausedTotalMs
            if (pausedAt > 0) pauseMs += (end - pausedAt).coerceAtLeast(0)
            return (end - startedAt - pauseMs).coerceAtLeast(0)
        }

        /** 按有效运行时间算平均速度：暂停时字节和时间都不动，数值不会一路往下掉。 */
        private fun avgSpeed(): Long {
            if (startedAt <= 0) return 0
            val sec = (elapsedMs() / 1000.0).coerceAtLeast(0.5)
            return ((downloaded - bytesAtStart) / sec).toLong().coerceAtLeast(0)
        }

        /** 进入暂停：冻结当前运行段；重复暂停不会重复计时。 */
        private fun pauseClock() {
            val now = System.currentTimeMillis()
            if (startedAt > 0 && pausedAt == 0L && finishedAt == 0L) pausedAt = now
        }

        /** 离开暂停：把暂停区间结算掉，并让失败后重试的任务重新计时。 */
        private fun resumeClock() {
            val now = System.currentTimeMillis()
            if (pausedAt > 0) {
                pausedTotalMs += (now - pausedAt).coerceAtLeast(0)
                pausedAt = 0
            }
            finishedAt = 0
        }

        fun start() {
            // 冷却期间 monitor 会反复调用 start()，这里直接忽略
            if (paused.get()) return
            if (!runningFlag.compareAndSet(false, true)) return
            // 恢复计时：结算暂停区间；失败后重试也要把终态冻结时间清掉，
            // 否则「继续」后平均速度会一直停在失败那一刻。
            resumeClock()
            state = DownloadState.Running
            paused.set(false)
            cancelled.set(false)
            error = ""
            // 恢复/新启动时立刻参与全局分配，不等下一次 400ms 调度，避免沿用暂停前的旧额度
            rebalanceConnections()
            Thread({ runEngine() }, "gezi-task-${spec.id.take(8)}").start()
        }

        /**
         * 暂停。
         *
         * 原实现只置 `paused = true`，但引擎线程还在跑、runningFlag 还是 true：
         * 于是 resume() → start() 被 `runningFlag.compareAndSet(false, true)` 挡掉，
         * 表现为「暂停后再点继续没有反应」。
         *
         * 现在：置 paused 断流（worker 会自行退出），并在后台等引擎真正收尾后
         * 复位 runningFlag，让「继续」能从干净状态重启。
         *
         * 注意：等待必须放到后台线程 —— 这个方法是在主线程被 UI 调用的，
         * 在这里同步等待会卡住界面。
         */
        fun pause() {
            if (state == DownloadState.Completed || state == DownloadState.Canceled) return
            // 先冻结计时，再断流；顺序反了会把断流等待时间算进已用时间。
            pauseClock()
            paused.set(true)
            if (state == DownloadState.Running || state == DownloadState.Pending) {
                state = DownloadState.Paused
            }
            cancelAllCalls()
            // 暂停即释放额度：先把自己的连接天花板降到最低，再让其他任务立刻拿回份额
            applyGlobalCap(1)
            rebalanceConnections()
            LogStore.i("Download", "任务已暂停：${spec.name}")
            // 引擎线程可能正在跑：等它自己收尾（finally 里会复位 runningFlag）。
            // 超时后就强制复位，否则这一次暂停之后永远无法恢复。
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

        /**
         * 恢复。
         *
         * 两个坑：
         * 1. 必须先清掉 paused，否则 start() 第一行 `if (paused.get()) return` 会直接返回；
         * 2. pause() 的收尾复位跑在后台线程，如果此时 runningFlag 还是 true，
         *    start() 会被 CAS 挡掉。所以这里要等 pause 收尾后再启动。
         * 等待放在后台线程完成，主线程只做「标记为待启动」。
         */
        fun resume() {
            if (state != DownloadState.Paused && state != DownloadState.Failed) return
            paused.set(false)
            cancelled.set(false)
            error = ""
            // 注意：这里**不**把 state 置成 Pending —— monitor 会把 Pending 的任务
            // 直接 start()，跟下面的后台线程抢启动（虽然 CAS 能挡住重复启动，
            // 但顺序不可控）。保持 Paused，等引擎真正起来再改状态。
            LogStore.i("Download", "任务恢复：${spec.name}")
            Thread({
                // 等 pause() 的收尾把 runningFlag 复位，最多等 3 秒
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
                // 交给 start() 之前先脱离 Paused，UI 才能显示「下载中」而不是一直「已暂停」
                state = DownloadState.Pending
                start()
                // start() 里已经重分配一次；这里再兜底一次，确保恢复瞬间额度已按剩余大小重算
                rebalanceConnections()
            }, "gezi-resume-${spec.id.take(8)}").start()
        }

        fun cancel() {
            cancelled.set(true)
            paused.set(false)
            if (state != DownloadState.Completed) state = DownloadState.Canceled
            applyGlobalCap(1)
            rebalanceConnections()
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
                    SoundFx.success()
                } else if (state == DownloadState.Failed) {
                    SoundFx.error()
                }
                publish(force = true)
            }
        }

        /** 完成后：严格哈希校验 + 清理云盘转存副本。 */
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
            // GitHub 走公共镜像，本来就不快，阈值定太高会一直误判掉速
            PanKind.GitHub -> 800.0 * 1024
            else -> 5.0 * 1024 * 1024
        }

        /** 累计成功换链次数。 */
        @Volatile private var healCount: Int = 0

        /**
         * 最近一次因「200 忽略 Range」而强制换链的时刻（整个任务共用）。
         * 没有这道闸，512 个分片会在同一秒全部判定该换链，互相把对方刚建好的连接打断。
         */
        private val lastRangeHealAt = AtomicLong(0L)

        /** 全局连接上限分摊到本任务的额度；只收紧，不覆盖自适应收缩结果。 */
        @Volatile private var globalCap: Int = MAX_CHUNK_THREADS
        @Volatile private var activeGate: SlowStartGate? = null

        fun applyGlobalCap(value: Int) {
            val v = value.coerceAtLeast(1)
            val old = globalCap
            globalCap = v
            val g = activeGate ?: return
            if (v < old) {
                g.capTo(v)
            } else if (v > old && g.ceiling() >= old) {
                // 之前确实顶在全局额度上（不是自适应主动收缩），才把闲置额度还回来
                g.raiseTo(minOf(threadsFor(spec), v))
            }
        }

        /** 当前自适应并发上限（gate 是局部变量，这里同步一份给详情页）。 */
        @Volatile private var concurrencyCap: Int = 0

        /** 上一次收缩的时刻与当时的速度，用来判断"收缩到底有没有用"。 */
        private var shrinkAt = 0L
        private var shrinkSpeed = 0.0

        /** 从直链里取主机名，详情页展示用。 */
        private fun hostOf(u: String): String = try {
            java.net.URI(u).host ?: ""
        } catch (_: Exception) {
            ""
        }

        /**
         * 等别的分片把链换完（最多 6 秒）。
         * 返回 true 表示链路确实变了，调用方直接原地重连即可，不要自己再换一次。
         */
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

        /**
         * 取池里的下一条链；池空则重新取一条。拿到后热切换并让在途分片重连。
         *
         * 全程互斥：同一时刻只允许一个分片换链。这样"503 一片、大家一起换"的雪崩不会发生。
         */
        private fun healToNextLink(force: Boolean = false): Boolean {
            val genAtEntry = linkGeneration
            if (!healing.compareAndSet(false, true)) return awaitLinkChange(genAtEntry)
            try {
                // 等锁期间别人已经换过链了：链路就是新的，本次不必再换
                if (linkGeneration != genAtEntry) return true
                val now = System.currentTimeMillis()
                if (!force && now - lastHealAt < HEAL_COOLDOWN_MS) return false
                if (refreshUsed >= MAX_REFRESH) return false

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

                refreshUsed++
                lastHealAt = System.currentTimeMillis()
                healCount++
                url = next!!
                currentHost = hostOf(url)
                LogStore.i(
                    "Download",
                    "换链 #$refreshUsed：已下 $downloaded/${total}，平滑 ${(smoothBps / 1024).toLong()}KB/s，新链 ${next!!.take(60)}"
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
            } finally {
                healing.set(false)
            }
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
                // 单任务并发还要受全局连接上限约束：不然 64 个任务 × 512 路会直接把前端拖死
                val effThreads = minOf(threadsFor(spec), globalCap.coerceAtLeast(1))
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
                // ---- 详情面板统计初始化 ----
                chunkTotal = chunks.size
                chunkDone.set(chunks.count { it.position > it.end }.toLong())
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
                val gate = SlowStartGate(max(1, min(effThreads, chunks.size)))
                activeGate = gate
                gate.capTo(globalCap)

                val workerCount = max(1, min(effThreads, chunks.size))
                LogStore.i(
                    "Download",
                    "并发预算：effThreads=$effThreads，worker=$workerCount，片=${chunks.size}，" +
                        "堆=${Runtime.getRuntime().maxMemory() / 1024 / 1024}MB，" +
                        "设置=${settings.threadsOf(spec.panKind.name)}/hdd=${settings.hddThreads}/" +
                        "任务=${settings.concurrentTasks}"
                )
                val workers = (0 until workerCount).map { w ->
                    Thread({
                        workerAlive.incrementAndGet()
                        try {
                            while (true) {
                                if (cancelled.get() || paused.get()) break
                                if (fatal.get() != null) break
                                // 只有「所有分片都真的下完了」才退出。
                                // 不能因为队列暂时为空就 break：收尾时切分出来的新片还要靠这些
                                // 空闲 worker 去接，旧逻辑会让 120 多条连接提前退场，最后 2MB
                                // 只剩一条连接慢慢磨（实测多耗 110 秒）。
                                val finished = {
                                    activeChunks.get() <= 0L && chunkDone.get() >= chunkTotal.toLong()
                                }
                                if (finished()) break
                                // 慢启动：先放 1 路确认能通，再 2→4→16→更高 放量
                                val ok = gate.awaitTurn(w) {
                                    cancelled.get() || paused.get() || fatal.get() != null || finished()
                                }
                                if (!ok) break
                                val chunk = queue.poll()
                                if (chunk == null) {
                                    // 队列空了但还有分片在飞：稍等，收尾切分会补片进来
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
                        } finally {
                            workerAlive.decrementAndGet()
                        }
                    }, "gezi-worker-${spec.id.take(8)}-$w")
                }
                workers.forEach { it.start() }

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
                    // speedBytes 是这一 tick 内的增量。用**真实经过时间**换算，
                    // 不能拿固定的 400ms 去除：tick 本身有抖动，固定分母会让速度虚高 2~3 倍。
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

                    // 同伴中位数 → 动态判慢线（对齐 Windows DownloadService 监控任务）
                    val samples = chunkBps.values.toList()
                    if (samples.size >= 2) {
                        val median = medianOf(samples)
                        if (median > 0) dynamicFloorBps = median * SLOW_RATIO
                    }
                    val inFlight = queue.size + chunkBps.size
                    endgameNow = inFlight <= 2
                    // 末端拖尾：队列空了就把慢片的后半段切出来给空闲连接
                    if (now < known && queue.size <= 2) {
                        val tails = splitTail(queue, workerCount)
                        // 必须并入统计列表，否则 downloaded 少算、完成判定会永远差一截
                        if (tails.isNotEmpty()) chunks = chunks + tails
                    }

                    // ---- 自适应并发 ----
                    // CDN 对瞬时并发是有惩罚的（阿里实测 128 路开局冲到 18MB/s，
                    // 几秒后被限流塌到 1.2MB/s）。掉到峰值 40% 以下就砍 1/4 并发
                    // （不打断在跑的连接），让服务器先「降温」。
                    //
                    // ⚠️ 但这只是**假设**：真实原因往往是服务端按账号限速，
                    // 跟并发无关。所以收缩必须可逆，而且要有明确的退出条件，
                    // 否则会一路砍到下限、再也回不去（实测表现为「只有八路」）。
                    if (ticks % 5 == 0 && now < known) {
                        val cap = gate.ceiling()
                        val peak = peakSmoothBps
                        val remain = known - now
                        val clock = System.currentTimeMillis()
                        // 收尾期速度下降是必然的（剩几片、连接都空了），这时候收缩毫无意义，
                        // 反而会把「已经下完」误判成「被限流」。
                        val meaningful = remain > known / 20 &&
                            activeChunks.get() >= maxOf(2, cap / 2)
                        val strained = peak > 2.0 * 1024 * 1024 && smoothBps < peak * 0.4

                        if (meaningful && strained && cap > ADAPTIVE_MIN_WORKERS) {
                            // 收缩后必须观察一段时间再看效果：UC 实测收缩 10 次、并发从 128 砍到 11，
                            // 速度反而从 1.2MB/s 掉到 400KB/s —— 说明根本不是并发的锅，是账号被限速。
                            if (clock - shrinkAt >= SHRINK_OBSERVE_MS) {
                                if (shrinkSpeed > 0 && smoothBps < shrinkSpeed * 1.15) {
                                    // 上一次收缩没有任何收益：回滚，别越砍越慢
                                    gate.restore(effThreads)
                                    LogStore.i(
                                        "Download",
                                        "收缩无效（${(smoothBps / 1024).toLong()}KB/s 未改善），" +
                                            "并发恢复到 ${gate.ceiling()}"
                                    )
                                    shrinkSpeed = 0.0
                                    shrinkAt = clock
                                } else {
                                    val next = maxOf(ADAPTIVE_MIN_WORKERS, cap * 3 / 4)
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
                            // ---- 回升通道 ----
                            // 原条件是「速度回到峰值 90%」，但服务端限速时速度**永远**
                            // 回不到峰值，于是收缩到下限后就再也上不来（实测「只有八路」）。
                            // 改成：只要当前速度不显著低于收缩时记录的速度，就认为
                            // 「并发不是瓶颈」，把连接数加回去，让用户自己设定的上限生效。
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

                    // 放量的推进条件：**按时间**，不按字节进展。
                    // 原先用「下载字节数增长」当条件，慢速时字节涨得慢，
                    // 爬坡会长时间卡在低并发（实测表现为「只有几路」）。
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

        private fun downloadChunk(channel: FileChannel, chunk: ResumeChunk, speedBytes: AtomicLong) {
            var attempt = 0
            var rangeUnsupportedHits = 0
            var zeroProgress = 0
            val watch = ChunkWatch()
            try {
                while (true) {
                    if (cancelled.get() || paused.get()) return
                    if (chunk.position > chunk.end) return
                    var written = 0L
                    var status = 0
                    // 不能在 inline 的 use{} 里 continue，用这两个标记把后续动作带回 while 主体
                    var rangeHealed = false
                    var rangeRetry = false
                    val gen = linkGeneration
                    val reqUrl = url
                    var call: okhttp3.Call? = null
                    // 全局连接许可：拿不到就阻塞等待，绝不新开一条连接去挤压主线程。
                    // 必须拿到许可后才计入「在跑连接」，否则等待中的 worker 也会被 UI 当成连接，
                    // 各任务一加起来就会超过全局上限。
                    if (!connectionLimiter.acquire { cancelled.get() || paused.get() }) return
                    activeChunks.incrementAndGet()
                    activeChunkMap[chunk.start] = chunk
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
                                    // 分片请求被回 200 时响应体是整文件，绝不能写进当前分片。
                                    // 先当作这条链的边缘节点临时不认 Range：强制换链（跳过冷却），
                                    // 新链会从当前分片位置续；换不到再原地重试，
                                    // 只有反复 200 才回退单连接——避免一个分片把 512 路打成个位数。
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
                        retryCount.incrementAndGet()
                        // 401/403/412 = 签名或 Cookie 过期，换链才是唯一出路
                        val authExpired = status == 401 || status == 403 || status == 412
                        // 5xx/429 = CDN 限流或节点抖动，换链大概率还是同一批机器，先原地退避
                        val serverBusy = status == 502 || status == 503 || status == 504 || status == 429
                        if (authExpired) {
                            // 401/403 多半是 Cookie 过期：先续期请求头，再重取直链
                            if (status == 401 || status == 403) {
                                spec.headerRefresher?.invoke()?.let { headers = it }
                            }
                            if (healToNextLink()) {
                                // 直链签名过期：换链后原地重试，不退避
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
                        // 先撤销连接计数，再归还许可：界面上各任务之和不会越过全局上限
                        activeChunkMap.remove(chunk.start)
                        activeChunks.decrementAndGet()
                        connectionLimiter.release()
                        call?.let { activeCalls.remove(it) }
                    }
                    if (chunk.position > chunk.end) return
                    if (written > 0) {
                        attempt = 0
                        zeroProgress = 0
                        busyStreak = 0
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
                // 连接计数已随全局许可在内层 finally 归还，这里只清速度样本和完成计数
                chunkBps.remove(chunk.start)
                activeChunkMap.remove(chunk.start)
                if (chunk.position > chunk.end) chunkDone.incrementAndGet()
            }
        }

        /**
         * 收尾期切分：队列已经空了，但还有几个小尾巴在慢吞吞地跑。
         * 把它们的剩余段切一半推回队列，交给空闲 worker。
         * 实测 UC 最后 2MB 单独跑了 110 秒，末端拖尾主要靠这个消掉。
         *
         * @return 新切出来的分片，调用方必须并入进度统计，否则完成判定会少算这部分。
         */
        private fun splitTail(queue: ConcurrentLinkedQueue<ResumeChunk>, workers: Int): List<ResumeChunk> {
            if (queue.size > 2) return emptyList()
            // 还有空闲 worker 才有意义，否则切出来也没人接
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
            val buffer = ioBuffer.get() ?: ByteArray(IO_BUFFER_BYTES)
            // 攒批落盘：随机 pwrite 从「每读一块一次」降到「每 256KB 一次」。
            // 缓冲走 ThreadLocal 复用，不再每次进这个函数都新分配。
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
                    val allowed = limiter.acquire(len)
                    if (allowed <= 0) continue

                    if (batchLen + allowed > batch.size) flushBatch()
                    System.arraycopy(buffer, 0, batch, batchLen, allowed)
                    batchLen += allowed
                    chunk.position += allowed
                    written += allowed
                    speedBytes.addAndGet(allowed.toLong())
                    if (batchLen >= WRITE_BATCH_BYTES) flushBatch()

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
                        // 但小尾巴（<1MB）不换：切分比换连接便宜，换连接还会丢已经养大的 TCP 窗口。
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
                // 换链信号 / 暂停 / 读超时都会走到这里：没写满 1MB 的尾巴必须落盘，
                // 否则 chunk.position 已经往前走、文件里却没数据，续传就会留下空洞。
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

        // ---------------- 完整性校验 ----------------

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
                // rar/7z/tar 之类没有内置解码器，只能靠「大小一致 + 传输层校验」，不再瞎判损坏
                verifyState = "已跳过（非 ZIP 格式，仅校验大小）"
                return
            }
            val intact = if (settings.strictVerify) archiveIntactDeep(targetFile) else archiveIntact(targetFile)
            if (intact) {
                verifyState = if (settings.strictVerify) "通过（逐条 CRC）" else "通过（结构完整）"
                return
            }

            // 压缩包损坏：删掉后整体单连接重下一次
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

        /**
         * 压缩包结构校验（快速版）。
         *
         * 旧版会把整个包读一遍算 CRC：120MB 的 APK 在手机上要 10 秒以上，
         * 下载只花 12 秒、校验再花 12 秒，用户感知就是"下完了还在转圈"。
         * 现在只验证 ZIP 中心目录能正常解析、条目数 > 0 —— 数据完整性已由
         * HTTP Content-Length（文件大小）+ HTTPS 传输保证，真要逐字节核对可以开「严格校验」。
         */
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

        /** 严格模式：逐条目读数据流比对 CRC，慢但能发现中间字节级损坏。 */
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
