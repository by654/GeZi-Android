package com.gezi.downloader.store

import android.content.Context
import com.gezi.downloader.core.PanKind

/** 设置页「全局限速」的合法档位（KB/s），0 = 不限速。 */
private val VALID_SPEED_LIMITS = setOf(0L, 1024L, 2048L, 5120L, 10240L, 20480L, 51200L)

/** 应用设置。键名与原版 Settings 一一对应。 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("gezi_settings", Context.MODE_PRIVATE)

    /** 主题：0 浅色 / 1 深色 / 2 跟随系统 */
    var themeMode: Int
        get() = prefs.getInt("theme_mode", 2)
        set(v) = prefs.edit().putInt("theme_mode", v).apply()

    var darkMode: Boolean
        get() = prefs.getBoolean("dark_mode", false)
        set(v) = prefs.edit().putBoolean("dark_mode", v).apply()

    var followSystemTheme: Boolean
        get() = prefs.getBoolean("follow_system_theme", true)
        set(v) = prefs.edit().putBoolean("follow_system_theme", v).apply()

    /**
     * 速度档位：0 标准(≤512) / 1 输出(≤1024) / 2 超载(≤2048)，语义是**连接数天花板**。
     * 档位越高，单文件并发上限与同时下载任务数上限一起抬高（见 [SpeedTier]）。
     */
    var speedTier: Int
        get() = SpeedTier.normalize(prefs.getInt("speed_tier", 0))
        set(v) = prefs.edit().putInt("speed_tier", SpeedTier.normalize(v)).apply()

    /** 同时下载任务数，上限随速度档位提高（标准 3 / 输出 5 / 超载 8）。 */
    var concurrentTasks: Int
        get() = prefs.getInt("concurrent_tasks", 2)
            .coerceIn(1, SpeedTier.concurrentLimit(speedTier))
        set(v) = prefs.edit()
            .putInt("concurrent_tasks", v.coerceIn(1, SpeedTier.concurrentLimit(speedTier)))
            .apply()

    /** 单文件分片并发上限（Android 上取代原版的「机械盘连接上限」），可手输任意值，按档位夹取。 */
    var hddThreads: Int
        get() = prefs.getInt("hdd_threads", 128)
            .coerceIn(1, SpeedTier.ceiling(speedTier))
        set(v) = prefs.edit()
            .putInt("hdd_threads", v.coerceIn(1, SpeedTier.ceiling(speedTier)))
            .apply()

    /** 全局总速上限（KB/s），0 表示不限速。 */
    var globalSpeedLimitKB: Long
        get() = prefs.getLong("speed_limit_kb", 0)
        set(v) = prefs.edit().putLong("speed_limit_kb", v).apply()

    /**
     * 全局限速（KB/s），0 = 不限速。
     * 旧版本存过 512 这类不在选项里的值，读出来界面会显示「不限速」实际却卡在 512KB/s，
     * 所以非法值统一按不限速处理。
     */
    var maxTotalSpeedKB: Long
        get() {
            val v = prefs.getLong("max_total_speed_kb", 0)
            return if (v in VALID_SPEED_LIMITS) v else 0L
        }
        set(v) = prefs.edit().putLong("max_total_speed_kb", v).apply()

    /** 是否使用系统代理（Android 跟随 Wi‑Fi / 流量网络的代理设置）。 */
    var useSystemProxy: Boolean
        get() = prefs.getBoolean("use_system_proxy", true)
        set(v) = prefs.edit().putBoolean("use_system_proxy", v).apply()

    /** 链接池换链加速：下载掉速时自动换新直链（默认开）。 */
    var linkPool: Boolean
        get() {
            if (!prefs.contains("link_pool_v2")) {
                prefs.edit().putBoolean("link_pool_v2", true).apply()
                return true
            }
            return prefs.getBoolean("link_pool_v2", true)
        }
        set(v) = prefs.edit().putBoolean("link_pool_v2", v).apply()

    /** 下载完成后自动清理云盘转存文件。 */
    var autoClean: Boolean
        get() = prefs.getBoolean("auto_clean", true)
        set(v) = prefs.edit().putBoolean("auto_clean", v).apply()

    /** 下载完成后全量哈希校验。 */
    var strictVerify: Boolean
        get() = prefs.getBoolean("strict_verify", false)
        set(v) = prefs.edit().putBoolean("strict_verify", v).apply()

    /** 复制分享链接时自动解析。 */
    var clipboardAutoParse: Boolean
        get() = prefs.getBoolean("clipboard_auto_parse", false)
        set(v) = prefs.edit().putBoolean("clipboard_auto_parse", v).apply()

    /** 后台下载（前台服务保活）。 */
    var backgroundDownload: Boolean
        get() = prefs.getBoolean("background_download", true)
        set(v) = prefs.edit().putBoolean("background_download", v).apply()

    /** 边下边播。 */
    var playerEnabled: Boolean
        get() = prefs.getBoolean("player_enabled", true)
        set(v) = prefs.edit().putBoolean("player_enabled", v).apply()

    /** 自定义下载目录，空表示用应用默认目录。 */
    var downloadDir: String
        get() = prefs.getString("download_dir", "") ?: ""
        set(v) = prefs.edit().putString("download_dir", v).apply()

    /** 完成后保存到公共下载目录 Download/GeZi（Android 10+ 无需任何存储权限）。 */
    var publicDownloads: Boolean
        get() = prefs.getBoolean("public_downloads", true)
        set(v) = prefs.edit().putBoolean("public_downloads", v).apply()

    /** 用户选择「不再提示」的版本号。 */
    var ignoredVersion: String
        get() = prefs.getString("ignored_version", "") ?: ""
        set(v) = prefs.edit().putString("ignored_version", v).apply()

    // ---------------- 单网盘连接数 ----------------

    var quarkThreads: Int
        get() = prefs.getInt("quark_threads_v2", 128)
        set(v) = prefs.edit().putInt("quark_threads_v2", v).apply()

    var ucThreads: Int
        get() = prefs.getInt("uc_threads_v2", 128)
        set(v) = prefs.edit().putInt("uc_threads_v2", v).apply()

    var aliyunThreads: Int
        get() = prefs.getInt("aliyun_threads_v2", 128)
        set(v) = prefs.edit().putInt("aliyun_threads_v2", v).apply()

    var xunleiThreads: Int
        get() = prefs.getInt("xunlei_threads_v2", 32)
        set(v) = prefs.edit().putInt("xunlei_threads_v2", v).apply()

    fun threadsOf(kindName: String): Int = when (kindName) {
        "Quark" -> quarkThreads
        "Uc" -> ucThreads
        "Aliyun" -> aliyunThreads
        "Xunlei" -> xunleiThreads
        else -> 32
    }

    fun setThreadsOf(kindName: String, value: Int) {
        when (kindName) {
            "Quark" -> quarkThreads = value
            "Uc" -> ucThreads = value
            "Aliyun" -> aliyunThreads = value
            "Xunlei" -> xunleiThreads = value
        }
    }
}

/**
 * 速度档位对应的连接数天花板（移植自原版 SpeedTier）。
 *
 * 语义是**天花板**而不是预设值：档位只在用户自己设的并发数上再夹一道，
 * 同时抬高「单文件并发上限」和「同时下载任务数上限」。
 */
object SpeedTier {
    const val STANDARD = 0
    const val BOOST = 1
    const val OVERLOAD = 2

    fun normalize(tier: Int): Int = tier.coerceIn(STANDARD, OVERLOAD)

    /** 单文件连接数天花板：标准 512 / 输出 1024 / 超载 2048。 */
    fun ceiling(tier: Int): Int = when (normalize(tier)) {
        BOOST -> 1024
        OVERLOAD -> 2048
        else -> 512
    }

    /** 同时下载任务数上限：标准 3 / 输出 5 / 超载 8。 */
    fun concurrentLimit(tier: Int): Int = when (normalize(tier)) {
        BOOST -> 5
        OVERLOAD -> 8
        else -> 3
    }

    fun clamp(tier: Int, threads: Int): Int = threads.coerceAtMost(ceiling(tier))

    /**
     * 切换档位时，同步套用到「单文件并发连接数」和「分片并发上限」的实际值。
     * 标准 128 / 输出 512 / 超载 1024 —— 档位天花板分别是 512 / 1024 / 2048，
     * 留出一截余量给用户手动微调。
     */
    fun threads(tier: Int): Int = when (normalize(tier)) {
        BOOST -> 512
        OVERLOAD -> 1024
        else -> 128
    }

    /** 某网盘在档位套用值上的额外收敛（迅雷并发一超就 503，不跟着拉到上千）。 */
    fun threadsFor(kind: PanKind, tier: Int): Int {
        val v = threads(tier)
        return when (kind) {
            PanKind.Xunlei -> minOf(v, 64)
            PanKind.Aliyun -> minOf(v, 256)
            else -> v
        }
    }

    fun label(tier: Int): String = when (normalize(tier)) {
        BOOST -> "输出"
        OVERLOAD -> "超载"
        else -> "标准"
    }

    /** 档位说明（带具体上限与切档后的实际值，用户不用翻文档）。 */
    fun hint(tier: Int): String = when (normalize(tier)) {
        BOOST ->
            "输出：单文件并发 512、同时最多 5 个任务（单文件最高可手动调到 1024 条连接）。"
        OVERLOAD ->
            "超载：单文件并发 1024、同时最多 8 个任务（单文件最高可手动调到 2048 条连接）。极限压榨带宽，对手机内存和网盘风控压力最大。"
        else ->
            "标准：单文件并发 128、同时最多 3 个任务（单文件最高可手动调到 512 条连接）。最稳，也最不容易触发网盘限流。"
    }
}
