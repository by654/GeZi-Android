package com.gezi.downloader.download

import com.gezi.downloader.AppContext
import com.gezi.downloader.core.DownloadHeaders
import com.gezi.downloader.core.PanFileEntry
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.core.PanShareRef
import com.gezi.downloader.pan.PanProviderRegistry
import com.gezi.downloader.pan.QuarkProviderAdapter
import com.gezi.downloader.util.LogStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object TaskStore {

    private const val TAG = "TaskStore"

    data class SavedChunk(
        val start: Long,
        val end: Long,
        val position: Long
    )

    data class Snapshot(
        val task: DownloadTask,
        val state: DownloadState,
        val downloaded: Long,
        val savedPath: String = "",
        val elapsedMs: Long = 0,
        val avgSpeed: Long = 0,
        val peakSpeed: Long = 0,
        val chunkTotal: Int = 0,
        val chunkDone: Int = 0,
        val host: String = "",
        val verifyState: String = "",
        val healCount: Int = 0,
        val retryCount: Long = 0,
        val speedHistory: List<Long> = emptyList(),
        val chunks: List<SavedChunk> = emptyList()
    )

    private fun file(): File = File(AppContext.app.filesDir, "tasks.json")

    fun saveAll(list: List<Snapshot>) {
        try {
            val arr = JSONArray()
            for (s in list) {
                val t = s.task
                val o = JSONObject()
                    .put("id", t.id)
                        .put("name", t.name)
                        .put("url", t.url)
                        .put("referer", t.referer)
                        .put("size", t.size)
                        .put("pan", t.panKind.name)
                        .put("storedId", t.storedId)
                        .put("md5", t.md5)
                        .put("sha1", t.sha1)
                        .put("sha256", t.sha256)
                        .put("fid", t.fid)
                        .put("fromShare", t.fromShare)
                        .put("pwdId", t.pwdId)
                        .put("stoken", t.stoken)
                        .put("passcode", t.passcode)
                        .put("token", t.token)
                        .put("priority", t.priority)
                        .put("maxSpeedKB", t.maxSpeedKB)
                        .put("relativeDir", t.relativeDir)
                        .put("segmentView", t.segmentView)
                        .put("resumable", t.resumable)
                        .put("threadsOverride", t.threadsOverride)
                        .put("connectionsOverride", t.connectionsOverride)
                        .put("downloadDirOverride", t.downloadDirOverride)
                        .put("autoClassifyOverride", t.autoClassifyOverride)
                        .put("classifyCategoriesOverride", t.classifyCategoriesOverride)
                        .put("batchGroup", t.batchGroup)
                        .put("batchConcurrent", t.batchConcurrent)
                        .put("state", s.state.name)
                        .put("downloaded", s.downloaded)
                        .put("savedPath", s.savedPath)
                        .put("elapsedMs", s.elapsedMs)
                        .put("avgSpeed", s.avgSpeed)
                        .put("peakSpeed", s.peakSpeed)
                        .put("chunkTotal", s.chunkTotal)
                        .put("chunkDone", s.chunkDone)
                        .put("host", s.host)
                        .put("verifyState", s.verifyState)
                        .put("healCount", s.healCount)
                        .put("retryCount", s.retryCount)
                        .put("speedHistory", JSONArray(s.speedHistory))
                        .put("headers", JSONObject(t.headers))
                        .put("urls", JSONArray(t.urls))
                if (s.chunks.isNotEmpty()) {
                    val carr = JSONArray()
                    s.chunks.forEach { c ->
                        carr.put(JSONArray().put(c.start).put(c.end).put(c.position))
                    }
                    o.put("chunks", carr)
                }
                arr.put(o)
            }
            file().writeText(arr.toString())
        } catch (e: Exception) {
            LogStore.w(TAG, "保存任务列表失败：${e.message}")
        }
    }

    fun loadAll(): List<Snapshot> {
        val f = file()
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val kind = runCatching { PanKind.valueOf(o.optString("pan", "Quark")) }
                    .getOrDefault(PanKind.Quark)
                val headers = mutableMapOf<String, String>()
                o.optJSONObject("headers")?.let { h ->
                    h.keys().forEach { k -> headers[k] = h.optString(k) }
                }
                val urls = mutableListOf<String>()
                o.optJSONArray("urls")?.let { a ->
                    for (j in 0 until a.length()) urls.add(a.optString(j))
                }
                val task = DownloadTask(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    url = o.optString("url"),
                    referer = o.optString("referer"),
                    size = o.optLong("size"),
                    panKind = kind,
                    storedId = o.optString("storedId"),
                    md5 = o.optString("md5"),
                    sha1 = o.optString("sha1"),
                    sha256 = o.optString("sha256"),
                    fid = o.optString("fid"),
                    headers = headers,
                    urls = urls,
                    fromShare = o.optBoolean("fromShare"),
                    pwdId = o.optString("pwdId"),
                    stoken = o.optString("stoken"),
                    passcode = o.optString("passcode"),
                    token = o.optString("token"),
                    priority = o.optInt("priority", 0),
                    maxSpeedKB = o.optInt("maxSpeedKB", 0),
                    relativeDir = o.optString("relativeDir"),
                    segmentView = o.optBoolean("segmentView", false),
                    resumable = o.optBoolean("resumable", true),
                    threadsOverride = o.optInt("threadsOverride", 0),
                    connectionsOverride = o.optInt("connectionsOverride", 0),
                    downloadDirOverride = o.optString("downloadDirOverride"),
                    autoClassifyOverride = o.optInt("autoClassifyOverride", -1),
                    classifyCategoriesOverride = o.optString("classifyCategoriesOverride"),
                    batchGroup = o.optString("batchGroup"),
                    batchConcurrent = o.optInt("batchConcurrent", 0)
                )
                val state = runCatching { DownloadState.valueOf(o.optString("state", "Paused")) }
                    .getOrDefault(DownloadState.Paused)
                val history = mutableListOf<Long>()
                o.optJSONArray("speedHistory")?.let { a ->
                    for (j in 0 until a.length()) history.add(a.optLong(j))
                }
                val savedChunks = mutableListOf<SavedChunk>()
                o.optJSONArray("chunks")?.let { a ->
                    for (j in 0 until a.length()) {
                        val c = a.optJSONArray(j) ?: continue
                        if (c.length() >= 3) {
                            savedChunks.add(SavedChunk(c.optLong(0), c.optLong(1), c.optLong(2)))
                        }
                    }
                }
                Snapshot(
                    task = task,
                    state = state,
                    downloaded = o.optLong("downloaded"),
                    savedPath = o.optString("savedPath"),
                    elapsedMs = o.optLong("elapsedMs"),
                    avgSpeed = o.optLong("avgSpeed"),
                    peakSpeed = o.optLong("peakSpeed"),
                    chunkTotal = o.optInt("chunkTotal"),
                    chunkDone = o.optInt("chunkDone"),
                    host = o.optString("host"),
                    verifyState = o.optString("verifyState"),
                    healCount = o.optInt("healCount"),
                    retryCount = o.optLong("retryCount"),
                    speedHistory = history,
                    chunks = savedChunks
                )
            }
        } catch (e: Exception) {
            LogStore.w(TAG, "读取任务列表失败：${e.message}")
            emptyList()
        }
    }

    fun clear() {
        try {
            file().delete()
        } catch (_: Exception) {
        }
    }

    fun revive(snapshot: Snapshot): DownloadTask {
        val t = snapshot.task
        val kind = t.panKind
        val headers = DownloadHeaders.rebuild(kind, t.headers)

        if (kind == com.gezi.downloader.core.PanKind.Direct ||
            kind == com.gezi.downloader.core.PanKind.Ftp ||
            kind == com.gezi.downloader.core.PanKind.Sftp
        ) {
            return t.copy(
                headers = headers,
                headerRefresher = { DownloadHeaders.forKind(kind) }
            )
        }

        if (kind == com.gezi.downloader.core.PanKind.GitHub) {
            val origin = t.fid.ifEmpty { t.url }
            return t.copy(
                referer = "https://github.com/",
                headers = headers,
                headerRefresher = { DownloadHeaders.forKind(kind) },
                refresher = {
                    runCatching {
                        com.gezi.downloader.github.GitHubCenter.candidates(origin).firstOrNull()
                    }.getOrNull()
                }
            )
        }

        val withHeaders = t.copy(
            referer = if (t.referer.isNotEmpty()) t.referer else DownloadHeaders.refererFor(kind),
            headers = headers,
            headerRefresher = { DownloadHeaders.forKind(kind) },
            refresher = { refreshLink(t) }
        )
        return withHeaders
    }

    private suspend fun refreshLink(t: DownloadTask): String? {
        return try {
            val account = AppContext.accountStore.byKind(t.panKind)
            val provider = PanProviderRegistry.create(t.panKind, account?.credential ?: "")
            if (t.fromShare) {
                if (t.storedId.isNotEmpty()) {
                    val own = runCatching {
                        provider.getOwnDownloadLinks(
                            listOf(PanFileEntry(fid = t.storedId, name = t.name, size = t.size))
                        )
                    }.getOrNull()?.firstOrNull()?.downloadUrl
                    if (!own.isNullOrEmpty()) return own
                }
                val adapter = provider as? QuarkProviderAdapter ?: return null
                val ref = PanShareRef(
                    kind = t.panKind,
                    shareId = t.pwdId,
                    passcode = t.passcode,
                    startFid = "0",
                    rawUrl = "https://pan.quark.cn/s/${t.pwdId}",
                    stoken = t.stoken
                )
                val entry = PanFileEntry(
                    fid = t.fid, name = t.name, size = t.size, isDir = false, token = t.token
                )
                val link = runCatching { adapter.getShareDownloadLinks(ref, listOf(entry)) }
                    .getOrNull()?.firstOrNull()?.downloadUrl
                LogStore.i("TaskStore", "分享任务重新取链：${t.name} -> ${if (link.isNullOrEmpty()) "失败" else "成功"}")
                link
            } else {
                val entry = PanFileEntry(
                    fid = t.fid, name = t.name, size = t.size, isDir = false, token = t.token
                )
                val link = provider.getOwnDownloadLinks(listOf(entry)).firstOrNull()?.downloadUrl
                LogStore.i("TaskStore", "网盘任务重新取链：${t.name} -> ${if (link.isNullOrEmpty()) "失败" else "成功"}")
                link
            }
        } catch (e: Exception) {
            LogStore.w("TaskStore", "重新取链异常：${t.name} ${e.message}")
            null
        }
    }
}
