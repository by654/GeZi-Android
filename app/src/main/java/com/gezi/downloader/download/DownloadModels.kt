package com.gezi.downloader.download

import com.gezi.downloader.core.PanKind

enum class DownloadState { Pending, Running, Paused, Completed, Failed, Canceled }

enum class ChunkStatus { Waiting, Downloading, Completed, Error }

data class ChunkUi(
    val index: Int,
    val start: Long,
    val end: Long,
    val position: Long,
    val status: ChunkStatus,
    val error: String = ""
)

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
    val fid: String = "",
    val headers: Map<String, String> = emptyMap(),
    val urls: List<String> = emptyList(),
    val headerRefresher: (() -> Map<String, String>?)? = null,
    val refresher: (suspend () -> String?)? = null,
    val fromShare: Boolean = false,
    val pwdId: String = "",
    val stoken: String = "",
    val passcode: String = "",
    val token: String = "",
    val forceVerify: Boolean = false,
    val priority: Int = 0,
    val maxSpeedKB: Int = 0,
    val relativeDir: String = "",
    val segmentView: Boolean = false,
    val resumable: Boolean = true,
    val threadsOverride: Int = 0,
    val connectionsOverride: Int = 0,
    val downloadDirOverride: String = "",
    val autoClassifyOverride: Int = -1,
    val classifyCategoriesOverride: String = "",
    val batchGroup: String = "",
    val batchConcurrent: Int = 0
)

data class DownloadProgress(
    val downloaded: Long = 0,
    val total: Long = 0,
    val speed: Long = 0,
    val state: DownloadState = DownloadState.Pending,
    val error: String = ""
)

data class TaskStats(
    val activeChunks: Int = 0,
    val chunkTotal: Int = 0,
    val chunkDone: Int = 0,
    val retryCount: Long = 0,
    val healCount: Int = 0,
    val avgSpeed: Long = 0,
    val peakSpeed: Long = 0,
    val elapsedMs: Long = 0,
    val host: String = "",
    val verifyState: String = "",
    val speedHistory: List<Long> = emptyList(),
    val linkPoolSize: Int = 0,
    val concurrencyCap: Int = 0,
    val chunks: List<ChunkUi> = emptyList()
)

data class TaskInfo(
    val task: DownloadTask,
    val progress: DownloadProgress,
    val filePath: String = "",
    val stats: TaskStats = TaskStats()
)
