package com.gezi.downloader.download

import com.gezi.downloader.core.PanKind

/** 下载任务状态。 */
enum class DownloadState { Pending, Running, Paused, Completed, Failed, Canceled }

/** 一个下载任务。 */
data class DownloadTask(
    val id: String,
    val name: String,
    val url: String,
    val referer: String = "",
    val size: Long = 0,
    val panKind: PanKind = PanKind.Quark,
    val storedId: String = "",
    val md5: String = "",
    val sha1: String = "",
    val sha256: String = "",
    /** 源文件 id，用于直链过期后重新取链。 */
    val fid: String = "",
    /** 下载请求头（UA / Referer / Origin / Cookie），必须与取链时的客户端身份一致，否则 CDN 会返回 412。 */
    val headers: Map<String, String> = emptyMap(),
    /** 多 CDN 主机的直链池（链接池分流），为空时只用 url。 */
    val urls: List<String> = emptyList(),
    /** 重新生成请求头（Cookie 续期后调用），返回 null 表示沿用旧的。 */
    val headerRefresher: (() -> Map<String, String>?)? = null,
    /** 重新取直链：返回新的下载地址，失败返回 null。 */
    val refresher: (suspend () -> String?)? = null,
    /** 任务来源：true = 分享链接，false = 我的网盘。持久化后据此重建取链上下文。 */
    val fromShare: Boolean = false,
    /** 分享 id（pwd_id），fromShare 时用于重新取链。 */
    val pwdId: String = "",
    /** 分享 stoken，过期后由恢复逻辑重新获取。 */
    val stoken: String = "",
    /** 分享提取码。 */
    val passcode: String = "",
    /** 分片 token（fids_token），分享文件取链必需。 */
    val token: String = "",
    /**
     * 强制做哈希校验（不受全局「下载完成后全量哈希校验」开关影响）。
     * GitHub 走公共镜像，镜像返回 200 但内容是错误页的情况很常见，必须校验。
     */
    val forceVerify: Boolean = false
)

/** 进度快照。 */
data class DownloadProgress(
    val downloaded: Long = 0,
    val total: Long = 0,
    val speed: Long = 0,
    val state: DownloadState = DownloadState.Pending,
    val error: String = ""
)

/** 下载任务的运行统计（详情面板用）。 */
data class TaskStats(
    /** 正在跑的分片（真正持有 HTTP 连接的 worker 数）。 */
    val activeChunks: Int = 0,
    val chunkTotal: Int = 0,
    val chunkDone: Int = 0,
    /** 请求失败次数（不含换链导致的主动断开）。 */
    val retryCount: Long = 0,
    /** 换链次数。 */
    val healCount: Int = 0,
    val avgSpeed: Long = 0,
    val peakSpeed: Long = 0,
    val elapsedMs: Long = 0,
    /** 当前下载节点主机。 */
    val host: String = "",
    /** 校验状态：空 = 未开始，"通过" / "失败" / "已跳过"。 */
    val verifyState: String = "",
    /** 最近 60 个速度采样（4 秒一个），用来画曲线。 */
    val speedHistory: List<Long> = emptyList(),
    val linkPoolSize: Int = 0,
    /** 自适应后的并发上限。 */
    val concurrencyCap: Int = 0
)

/** 运行时任务信息（含进度）。 */
data class TaskInfo(
    val task: DownloadTask,
    val progress: DownloadProgress,
    val filePath: String = "",
    val stats: TaskStats = TaskStats()
)
