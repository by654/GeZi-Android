package com.gezi.downloader.store

import android.content.Context

private val VALID_SPEED_LIMITS = setOf(0L, 1024L, 2048L, 5120L, 10240L, 20480L, 51200L)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("gezi_settings", Context.MODE_PRIVATE)

    var themeMode: Int
        get() = prefs.getInt("theme_mode", 2)
        set(v) = prefs.edit().putInt("theme_mode", v).apply()

    var darkMode: Boolean
        get() = prefs.getBoolean("dark_mode", false)
        set(v) = prefs.edit().putBoolean("dark_mode", v).apply()

    var followSystemTheme: Boolean
        get() = prefs.getBoolean("follow_system_theme", true)
        set(v) = prefs.edit().putBoolean("follow_system_theme", v).apply()

    var concurrentTasks: Int
        get() = prefs.getInt("concurrent_tasks", 2).coerceIn(1, MAX_CONCURRENT_TASKS)
        set(v) = prefs.edit()
            .putInt("concurrent_tasks", v.coerceIn(1, MAX_CONCURRENT_TASKS))
            .apply()

    var hddThreads: Int
        get() = prefs.getInt("hdd_threads", 128).coerceIn(1, MAX_CHUNK_THREADS)
        set(v) = prefs.edit()
            .putInt("hdd_threads", v.coerceIn(1, MAX_CHUNK_THREADS))
            .apply()

    var globalConnectionLimit: Int
        get() = prefs.getInt("global_connection_limit", 512).coerceIn(1, MAX_CHUNK_THREADS)
        set(v) = prefs.edit()
            .putInt("global_connection_limit", v.coerceIn(1, MAX_CHUNK_THREADS))
            .apply()

    var uiSound: Boolean
        get() = prefs.getBoolean("ui_sound", true)
        set(v) = prefs.edit().putBoolean("ui_sound", v).apply()

    val xunleiDeviceId: String
        get() {
            val saved = prefs.getString("xunlei_device_id", "") ?: ""
            if (saved.length == 32) return saved
            val fresh = com.gezi.downloader.pan.XunleiProtocol.newIdentifier()
            prefs.edit().putString("xunlei_device_id", fresh).apply()
            return fresh
        }

    var globalSpeedLimitKB: Long
        get() = prefs.getLong("speed_limit_kb", 0)
        set(v) = prefs.edit().putLong("speed_limit_kb", v).apply()

    var maxTotalSpeedKB: Long
        get() {
            val v = prefs.getLong("max_total_speed_kb", 0)
            return if (v in VALID_SPEED_LIMITS) v else 0L
        }
        set(v) = prefs.edit().putLong("max_total_speed_kb", v).apply()

    var useSystemProxy: Boolean
        get() = prefs.getBoolean("use_system_proxy", true)
        set(v) = prefs.edit().putBoolean("use_system_proxy", v).apply()

    var linkPool: Boolean
        get() {
            if (!prefs.contains("link_pool_v2")) {
                prefs.edit().putBoolean("link_pool_v2", true).apply()
                return true
            }
            return prefs.getBoolean("link_pool_v2", true)
        }
        set(v) = prefs.edit().putBoolean("link_pool_v2", v).apply()

    var autoClean: Boolean
        get() = prefs.getBoolean("auto_clean", true)
        set(v) = prefs.edit().putBoolean("auto_clean", v).apply()

    var strictVerify: Boolean
        get() = prefs.getBoolean("strict_verify", false)
        set(v) = prefs.edit().putBoolean("strict_verify", v).apply()

    var autoClassify: Boolean
        get() = prefs.getBoolean("auto_classify", false)
        set(v) = prefs.edit().putBoolean("auto_classify", v).apply()

    var conflictPolicy: Int
        get() = prefs.getInt("conflict_policy", 0).coerceIn(0, 2)
        set(v) = prefs.edit().putInt("conflict_policy", v.coerceIn(0, 2)).apply()

    var keepDays: Int
        get() = prefs.getInt("keep_days", 0).coerceIn(0, 3650)
        set(v) = prefs.edit().putInt("keep_days", v.coerceIn(0, 3650)).apply()

    var maskNotification: Boolean
        get() = prefs.getBoolean("mask_notification", false)
        set(v) = prefs.edit().putBoolean("mask_notification", v).apply()

    var appPin: String
        get() = prefs.getString("app_pin", "") ?: ""
        set(v) = prefs.edit().putString("app_pin", v.trim()).apply()

    var appPinHash: String
        get() = prefs.getString("app_pin_hash", "") ?: ""
        set(v) = prefs.edit().putString("app_pin_hash", v).apply()

    fun hasAppPin(): Boolean = appPinHash.isNotEmpty() || appPin.isNotEmpty()

    fun setAppPinSecure(pin: String) {
        val p = pin.trim()
        if (p.isEmpty()) {
            prefs.edit().putString("app_pin", "").putString("app_pin_hash", "").apply()
            return
        }
        val salt = java.security.SecureRandom().let { r ->
            val b = ByteArray(16)
            r.nextBytes(b)
            b.joinToString("") { "%02x".format(it) }
        }
        prefs.edit().putString("app_pin", "").putString("app_pin_hash", salt + ":" + pinHash(salt, p)).apply()
    }

    fun verifyAppPin(pin: String): Boolean {
        val h = appPinHash
        if (h.contains(':')) {
            val salt = h.substringBefore(':')
            return pinHash(salt, pin) == h.substringAfter(':')
        }
        val legacy = appPin
        if (legacy.isEmpty()) return false
        val ok = legacy == pin
        if (ok) setAppPinSecure(pin)
        return ok
    }

    private fun pinHash(salt: String, pin: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val d = md.digest((salt + ":" + pin).toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }
    }

    var subscribedRepos: String
        get() = prefs.getString("subscribed_repos", "") ?: ""
        set(v) = prefs.edit().putString("subscribed_repos", v).apply()

    fun subscribedList(): List<String> =
        subscribedRepos.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    var customRules: String
        get() = prefs.getString("custom_rules", "") ?: ""
        set(v) = prefs.edit().putString("custom_rules", v.trim()).apply()

    var locale: String
        get() = prefs.getString("locale", "zh") ?: "zh"
        set(v) = prefs.edit().putString("locale", v).apply()

    var bestGithubNodePrefix: String
        get() = prefs.getString("best_github_node_prefix", "") ?: ""
        set(v) = prefs.edit().putString("best_github_node_prefix", v).apply()

    var searchEngine: String
        get() = prefs.getString("search_engine", "baidu") ?: "baidu"
        set(v) = prefs.edit().putString("search_engine", v).apply()

    var customSearchUrl: String
        get() = prefs.getString("custom_search_url", "https://search.example.com/search?q=%s")
            ?: "https://search.example.com/search?q=%s"
        set(v) = prefs.edit().putString("custom_search_url", v.trim()).apply()

    var browserDesktopUa: Boolean
        get() = prefs.getBoolean("browser_desktop_ua", false)
        set(v) = prefs.edit().putBoolean("browser_desktop_ua", v).apply()

    var wifiOnlyDownload: Boolean
        get() = prefs.getBoolean("wifi_only_download", false)
        set(v) = prefs.edit().putBoolean("wifi_only_download", v).apply()

    var relockOnBackground: Boolean
        get() = prefs.getBoolean("relock_on_background", false)
        set(v) = prefs.edit().putBoolean("relock_on_background", v).apply()

    var xunleiAutoRetry: Boolean
        get() = prefs.getBoolean("xunlei_auto_retry", true)
        set(v) = prefs.edit().putBoolean("xunlei_auto_retry", v).apply()

    var taskSortMode: Int
        get() = prefs.getInt("task_sort_mode", 0).coerceIn(0, 4)
        set(v) = prefs.edit().putInt("task_sort_mode", v.coerceIn(0, 4)).apply()

    var sizeBase: Int
        get() = prefs.getInt("size_base", 0).coerceIn(0, 2)
        set(v) = prefs.edit().putInt("size_base", v.coerceIn(0, 2)).apply()

    var onboardingVersion: Int
        get() = prefs.getInt("onboarding_version", 0)
        set(v) = prefs.edit().putInt("onboarding_version", v).apply()

    var updateNotice: Boolean
        get() = prefs.getBoolean("update_notice", true)
        set(v) = prefs.edit().putBoolean("update_notice", v).apply()

    var autoResumeOnLaunch: Boolean
        get() = prefs.getBoolean("auto_resume_on_launch", true)
        set(v) = prefs.edit().putBoolean("auto_resume_on_launch", v).apply()

    var classifyCategories: String
        get() = prefs.getString("classify_categories", "视频,音频,图片,文档,安装包,压缩包")
            ?: "视频,音频,图片,文档,安装包,压缩包"
        set(v) = prefs.edit().putString("classify_categories", v).apply()

    var browserBookmarksJson: String
        get() = prefs.getString("browser_bookmarks", "[]") ?: "[]"
        set(v) = prefs.edit().putString("browser_bookmarks", v).apply()

    var browserHistoryJson: String
        get() = prefs.getString("browser_history", "[]") ?: "[]"
        set(v) = prefs.edit().putString("browser_history", v).apply()

    var browserNoImage: Boolean
        get() = prefs.getBoolean("browser_no_image", false)
        set(v) = prefs.edit().putBoolean("browser_no_image", v).apply()

    var browserDarkPages: Boolean
        get() = prefs.getBoolean("browser_dark_pages", false)
        set(v) = prefs.edit().putBoolean("browser_dark_pages", v).apply()

    var batchItemsJson: String
        get() = prefs.getString("batch_items", "[]") ?: "[]"
        set(v) = prefs.edit().putString("batch_items", v).apply()

    var batchConcurrent: Int
        get() = prefs.getInt("batch_concurrent", 0).coerceIn(0, MAX_CONCURRENT_TASKS)
        set(v) = prefs.edit().putInt("batch_concurrent", v.coerceIn(0, MAX_CONCURRENT_TASKS)).apply()

    var batchThreads: Int
        get() = prefs.getInt("batch_threads", 0).coerceIn(0, MAX_CHUNK_THREADS)
        set(v) = prefs.edit().putInt("batch_threads", v.coerceIn(0, MAX_CHUNK_THREADS)).apply()

    var batchConnections: Int
        get() = prefs.getInt("batch_connections", 0).coerceIn(0, MAX_CHUNK_THREADS)
        set(v) = prefs.edit().putInt("batch_connections", v.coerceIn(0, MAX_CHUNK_THREADS)).apply()

    var batchDownloadDir: String
        get() = prefs.getString("batch_download_dir", "") ?: ""
        set(v) = prefs.edit().putString("batch_download_dir", v.trim()).apply()

    var batchAutoClassify: Int
        get() = prefs.getInt("batch_auto_classify", -1).coerceIn(-1, 1)
        set(v) = prefs.edit().putInt("batch_auto_classify", v.coerceIn(-1, 1)).apply()

    var batchCategories: String
        get() = prefs.getString("batch_categories", "") ?: ""
        set(v) = prefs.edit().putString("batch_categories", v.trim()).apply()

    fun classifyCategorySet(): Set<String> =
        classifyCategories.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    var clipPromptEnabled: Boolean
        get() = prefs.getBoolean("clip_prompt_enabled", true)
        set(v) = prefs.edit().putBoolean("clip_prompt_enabled", v).apply()

    var clipPromptPan: Boolean
        get() = prefs.getBoolean("clip_prompt_pan", true)
        set(v) = prefs.edit().putBoolean("clip_prompt_pan", v).apply()

    var clipPromptGitHub: Boolean
        get() = prefs.getBoolean("clip_prompt_github", true)
        set(v) = prefs.edit().putBoolean("clip_prompt_github", v).apply()

    var clipPromptDirect: Boolean
        get() = prefs.getBoolean("clip_prompt_direct", true)
        set(v) = prefs.edit().putBoolean("clip_prompt_direct", v).apply()

    var clipPromptAll: Boolean
        get() = prefs.getBoolean("clip_prompt_all", true)
        set(v) = prefs.edit().putBoolean("clip_prompt_all", v).apply()

    var webdavUser: String
        get() = prefs.getString("webdav_user", "") ?: ""
        set(v) = prefs.edit().putString("webdav_user", v).apply()

    var webdavPass: String
        get() = prefs.getString("webdav_pass", "") ?: ""
        set(v) = prefs.edit().putString("webdav_pass", v).apply()

    var ftpUser: String
        get() = prefs.getString("ftp_user", "") ?: ""
        set(v) = prefs.edit().putString("ftp_user", v).apply()

    var ftpPass: String
        get() = prefs.getString("ftp_pass", "") ?: ""
        set(v) = prefs.edit().putString("ftp_pass", v).apply()

    var sftpUser: String
        get() = prefs.getString("sftp_user", "") ?: ""
        set(v) = prefs.edit().putString("sftp_user", v).apply()

    var sftpPass: String
        get() = prefs.getString("sftp_pass", "") ?: ""
        set(v) = prefs.edit().putString("sftp_pass", v).apply()

    fun remoteUser(scheme: String): String = when (scheme.lowercase()) {
        "webdav", "webdavs", "dav", "davs" -> webdavUser
        "sftp" -> sftpUser
        else -> ftpUser
    }

    fun remotePass(scheme: String): String = when (scheme.lowercase()) {
        "webdav", "webdavs", "dav", "davs" -> webdavPass
        "sftp" -> sftpPass
        else -> ftpPass
    }

    fun setRemoteCredentials(scheme: String, user: String, pass: String) {
        when (scheme.lowercase()) {
            "webdav", "webdavs", "dav", "davs" -> { webdavUser = user; webdavPass = pass }
            "sftp" -> { sftpUser = user; sftpPass = pass }
            else -> { ftpUser = user; ftpPass = pass }
        }
    }

    fun exportJson(): String {
        val obj = org.json.JSONObject()
        prefs.all.forEach { (k, v) ->
            if (k == "app_pin" || k == "app_pin_hash" || k == "github_token_enc") return@forEach
            when (v) {
                is Boolean, is Int, is Long, is Float, is String -> obj.put(k, v)
                is Set<*> -> {
                    val arr = org.json.JSONArray()
                    v.forEach { arr.put(it) }
                    obj.put(k, arr)
                }
            }
        }
        return obj.toString(2)
    }

    fun importJson(raw: String): Int {
        if (raw.isBlank()) return 0
        val obj = org.json.JSONObject(raw)
        val e = prefs.edit()
        var n = 0
        obj.keys().forEach { key ->
            if (key == "app_pin" || key == "app_pin_hash" || key == "github_token_enc") return@forEach
            val v = obj.opt(key) ?: return@forEach
            when (v) {
                is Boolean -> { e.putBoolean(key, v); n++ }
                is Int -> { e.putInt(key, v); n++ }
                is Long -> { e.putLong(key, v); n++ }
                is Double -> { e.putInt(key, v.toInt()); n++ }
                is String -> { e.putString(key, v); n++ }
                is org.json.JSONArray -> {
                    val set = mutableSetOf<String>()
                    for (i in 0 until v.length()) set.add(v.optString(i))
                    e.putStringSet(key, set)
                    n++
                }
            }
        }
        e.apply()
        return n
    }

    fun resetDefaults() {
        prefs.edit().clear().apply()
    }

    var clipboardAutoParse: Boolean
        get() = prefs.getBoolean("clipboard_auto_parse", false)
        set(v) = prefs.edit().putBoolean("clipboard_auto_parse", v).apply()

    var backgroundDownload: Boolean
        get() = prefs.getBoolean("background_download", true)
        set(v) = prefs.edit().putBoolean("background_download", v).apply()

    var playerEnabled: Boolean
        get() = prefs.getBoolean("player_enabled", true)
        set(v) = prefs.edit().putBoolean("player_enabled", v).apply()

    var downloadDir: String
        get() = prefs.getString("download_dir", "") ?: ""
        set(v) = prefs.edit().putString("download_dir", v).apply()

    var publicDownloads: Boolean
        get() = prefs.getBoolean("public_downloads", true)
        set(v) = prefs.edit().putBoolean("public_downloads", v).apply()

    var ignoredVersion: String
        get() = prefs.getString("ignored_version", "") ?: ""
        set(v) = prefs.edit().putString("ignored_version", v).apply()


    var githubToken: String
        get() {
            val stored = prefs.getString("github_token_enc", "") ?: ""
            return if (stored.isEmpty()) "" else CredentialCipher.decrypt(stored)
        }
        set(v) {
            val enc = if (v.isBlank()) "" else CredentialCipher.encrypt(v.trim())
            prefs.edit().putString("github_token_enc", enc).apply()
        }

    var githubAccel: Boolean
        get() = prefs.getBoolean("github_accel", true)
        set(v) = prefs.edit().putBoolean("github_accel", v).apply()

    var githubAbiFilter: Boolean
        get() = prefs.getBoolean("github_abi_filter", true)
        set(v) = prefs.edit().putBoolean("github_abi_filter", v).apply()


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

    var githubThreads: Int
        get() = prefs.getInt("github_threads_v2", 16)
        set(v) = prefs.edit().putInt("github_threads_v2", v.coerceIn(1, MAX_CHUNK_THREADS)).apply()

    var directThreads: Int
        get() = prefs.getInt("direct_threads_v2", 32).coerceIn(1, MAX_CHUNK_THREADS)
        set(v) = prefs.edit().putInt("direct_threads_v2", v.coerceIn(1, MAX_CHUNK_THREADS)).apply()

    fun threadsOf(kindName: String): Int = when (kindName) {
        "Quark" -> quarkThreads
        "Uc" -> ucThreads
        "Aliyun" -> aliyunThreads
        "Xunlei" -> xunleiThreads
        "GitHub" -> githubThreads
        "Direct" -> directThreads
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
            "Direct" -> directThreads = v
        }
    }
}

const val MAX_CONCURRENT_TASKS = 64

const val MAX_CHUNK_THREADS = 4096

