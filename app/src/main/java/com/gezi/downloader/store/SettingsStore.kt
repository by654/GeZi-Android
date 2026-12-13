package com.gezi.downloader.store

import android.content.Context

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

    /** 同时下载任务数：不再按档位夹取，用户填多少跑多少（仅留一个防手滑的硬边界）。 */
    var concurrentTasks: Int
        get() = prefs.getInt("concurrent_tasks", 2).coerceIn(1, MAX_CONCURRENT_TASKS)
        set(v) = prefs.edit()
            .putInt("concurrent_tasks", v.coerceIn(1, MAX_CONCURRENT_TASKS))
            .apply()

    /** 单文件分片并发上限（取代原版的「机械盘连接上限」），无档位天花板。 */
    var hddThreads: Int
        get() = prefs.getInt("hdd_threads", 128).coerceIn(1, MAX_CHUNK_THREADS)
        set(v) = prefs.edit()
            .putInt("hdd_threads", v.coerceIn(1, MAX_CHUNK_THREADS))
            .apply()

    /**
     * 全应用同时存在的下载连接总数上限。
     * 单文件并发 × 同时任务数很容易冲到几千条，线程切换 + 进度回调会把界面拖死；
     * 默认值 512 足够跑满家用宽带，又不会让 Compose 状态更新压垮主线程。
     */
    var globalConnectionLimit: Int
        get() = prefs.getInt("global_connection_limit", 512).coerceIn(1, MAX_CHUNK_THREADS)
        set(v) = prefs.edit()
            .putInt("global_connection_limit", v.coerceIn(1, MAX_CHUNK_THREADS))
            .apply()

    /** 界面音效（按钮点击、任务完成/失败提示音）。 */
    var uiSound: Boolean
        get() = prefs.getBoolean("ui_sound", true)
        set(v) = prefs.edit().putBoolean("ui_sound", v).apply()

    /** 迅雷登录用的设备标识（32 位 hex），持久化复用，避免每次登录都被当成新设备。 */
    val xunleiDeviceId: String
        get() {
            val saved = prefs.getString("xunlei_device_id", "") ?: ""
            if (saved.length == 32) return saved
            val fresh = com.gezi.downloader.pan.XunleiProtocol.newIdentifier()
            prefs.edit().putString("xunlei_device_id", fresh).apply()
            return fresh
        }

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

    // ---------------- GitHub ----------------

    /**
     * GitHub Personal Access Token（可选）。
     * 未登录时 API 限额 60 次/小时（按出口 IP），填了之后 5000 次/小时，还能访问私有仓库。
     * 与网盘凭证一样用 Keystore 加密后再落盘，不存明文。
     */
    var githubToken: String
        get() {
            val stored = prefs.getString("github_token_enc", "") ?: ""
            return if (stored.isEmpty()) "" else CredentialCipher.decrypt(stored)
        }
        set(v) {
            val enc = if (v.isBlank()) "" else CredentialCipher.encrypt(v.trim())
            prefs.edit().putString("github_token_enc", enc).apply()
        }

    /** GitHub 是否走加速节点（关闭后只用直连，适合能直连的网络）。 */
    var githubAccel: Boolean
        get() = prefs.getBoolean("github_accel", true)
        set(v) = prefs.edit().putBoolean("github_accel", v).apply()

    /** GitHub 资产默认只勾选匹配本机 ABI 的文件。 */
    var githubAbiFilter: Boolean
        get() = prefs.getBoolean("github_abi_filter", true)
        set(v) = prefs.edit().putBoolean("github_abi_filter", v).apply()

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

    /**
     * GitHub 单文件并发。
     * 公共镜像对单 IP 的并发很敏感，32 条会把节点压出「206 但流被掐断」，
     * 所以默认只开 16 条；能直连且想跑满的用户可自行调高。
     */
    var githubThreads: Int
        get() = prefs.getInt("github_threads_v2", 16)
        set(v) = prefs.edit().putInt("github_threads_v2", v.coerceIn(1, MAX_CHUNK_THREADS)).apply()

    fun threadsOf(kindName: String): Int = when (kindName) {
        "Quark" -> quarkThreads
        "Uc" -> ucThreads
        "Aliyun" -> aliyunThreads
        "Xunlei" -> xunleiThreads
        "GitHub" -> githubThreads
        else -> 32
    }

    fun setThreadsOf(kindName: String, value: Int) {
        val v = value.coerceIn(1, MAX_CHUNK_THREADS)
        when (kindName) {
            "Quark" -> quarkThreads = v
            "Uc" -> ucThreads = v
            "Aliyun" -> aliyunThreads = v
            "Xunlei" -> xunleiThreads = v
            "GitHub" -> githubThreads = v
        }
    }
}

/** 同时下载任务数的手滑边界。 */
const val MAX_CONCURRENT_TASKS = 64

/** 单文件并发连接数 / 分片数的手滑边界。 */
const val MAX_CHUNK_THREADS = 4096

