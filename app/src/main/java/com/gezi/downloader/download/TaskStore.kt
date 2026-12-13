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

/**
 * 任务持久化：把任务列表写到 files/tasks.json，重启后重新入队。
 *
 * 只存**数据**（URL、大小、来源上下文、状态），不存闭包；
 * 恢复时按 [fromShare] / [fid] 重新拼出取链回调，配合 ResumeStore 的分片快照实现断点续传。
 */
object TaskStore {

    private const val TAG = "TaskStore"

    data class Snapshot(
        val task: DownloadTask,
        val state: DownloadState,
        val downloaded: Long,
        // ---- 详情面板统计：不落盘的话，重启后「平均速度/节点/校验结果」全是空的 ----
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
        val speedHistory: List<Long> = emptyList()
    )

    private fun file(): File = File(AppContext.app.filesDir, "tasks.json")

    fun saveAll(list: List<Snapshot>) {
        try {
            val arr = JSONArray()
            for (s in list) {
                val t = s.task
                arr.put(
                    JSONObject()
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
                )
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
                    token = o.optString("token")
                )
                val state = runCatching { DownloadState.valueOf(o.optString("state", "Paused")) }
                    .getOrDefault(DownloadState.Paused)
                val history = mutableListOf<Long>()
                o.optJSONArray("speedHistory")?.let { a ->
                    for (j in 0 until a.length()) history.add(a.optLong(j))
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
                    speedHistory = history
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

    /**
     * 恢复任务：重建下载头 / 取链回调。
     *
     * 分享任务在 stoken 过期时会重新 `getStoken` 再取链，
     * 避免「重启后接着下」的第一条请求就是 401。
     */
    fun revive(snapshot: Snapshot): DownloadTask {
        val t = snapshot.task
        val kind = t.panKind
        val headers = DownloadHeaders.rebuild(kind, t.headers)

        // GitHub 没有账号也没有取链接口：重新算一遍可用节点即可。
        // 原始 github.com 直链存在 fid 里，task.url 可能是某个镜像地址（会失效）。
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
                // 已转存过（storedId 有值）：直接按自己网盘的 fid 取链，避免重启后重复转存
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
                // getShareDownloadLinks 内部会重新 getStoken，过期也能自愈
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
