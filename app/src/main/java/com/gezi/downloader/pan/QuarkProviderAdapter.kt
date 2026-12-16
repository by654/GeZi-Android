package com.gezi.downloader.pan

import com.gezi.downloader.core.*
import com.gezi.downloader.util.LogStore

class QuarkProviderAdapter(
    val inner: QuarkClient
) : PanProvider, SessionCookieProvider {
    constructor(cookie: String) : this(QuarkClient(cookie, PanKind.Quark))

    private val storedCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    override fun currentCookie(): String = inner.cookieStr

    override val kind: PanKind = PanKind.Quark
    override val displayName: String = "夸克网盘"
    override val capabilities = PanCapabilities(
        transferFree = true, needsCaptcha = false, needsSignature = false,
        supportsPasscode = true, supportsSubFolder = true, requiresLogin = true,
        note = "本项目的主力网盘，取链链路已长期验证。"
    )
    override val isLoggedIn: Boolean get() = inner.cookieStr.isNotEmpty()
    override var accountName: String = ""
        private set
    override val accountId: String = ""
    override val avatarUrl: String get() = inner.avatarUrl
    override val lastError: String = ""

    private suspend fun stokenOf(shareRef: PanShareRef): String {
        val cached = shareRef.stoken
        if (cached.isNotEmpty()) return cached
        val fresh = inner.getStoken(shareRef.shareId, shareRef.passcode)
        if (fresh.isNotEmpty()) shareRef.stoken = fresh
        return fresh
    }

    override suspend fun listShare(shareRef: PanShareRef, parentFid: String): List<PanFileEntry> {
        inner.ensureFreshSession()
        val stoken = stokenOf(shareRef)
        if (stoken.isEmpty()) throw PanApiException("分享链接无效或提取码错误（未取到分享凭证）。")
        val pdir = parentFid.ifEmpty { "0" }
        return inner.shareDetail(shareRef.shareId, stoken, pdir).map {
            PanFileEntry(fid = it.fid, name = it.name, size = it.size, isDir = it.isDir, token = it.token)
        }
    }

    override suspend fun getShareDownloadLinks(
        shareRef: PanShareRef, files: List<PanFileEntry>
    ): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        inner.ensureFreshSession()

        val cachedFids = files.map { storedCache[it.fid] }
        if (cachedFids.all { it != null }) {
            val own = inner.getDownload(cachedFids.filterNotNull())
            if (own.any { it.downloadUrl.isNotEmpty() }) {
                return own.mapIndexed { i, link ->
                    link.copy(
                        name = files.getOrNull(i)?.name?.ifEmpty { link.name } ?: link.name,
                        storedId = cachedFids.getOrNull(i) ?: ""
                    )
                }
            }
        }

        val stoken = stokenOf(shareRef)
        if (stoken.isEmpty()) throw PanApiException("分享链接无效或提取码错误（未取到分享凭证）。")

        val direct = runCatching {
            inner.getShareDownload(
                files.map { it.fid }, files.map { it.token }, shareRef.shareId, stoken
            )
        }.getOrNull()
        if (!direct.isNullOrEmpty() && direct.all { it.downloadUrl.isNotEmpty() }) return direct

        LogStore.i("Quark", "分享直链被拒，改为转存后下载：${files.size} 个文件")
        val savedFids = inner.saveShareAndGetFids(
            files.map { it.fid }, files.map { it.token }, "0", shareRef.shareId, stoken
        )
        if (savedFids.isEmpty()) throw PanApiException("转存失败：没有拿到转存后的文件")
        files.forEachIndexed { i, e -> savedFids.getOrNull(i)?.let { storedCache[e.fid] = it } }

        val ownLinks = inner.getDownload(savedFids)
        if (ownLinks.isEmpty()) throw PanApiException("转存后取链失败，请稍后重试")
        LogStore.i("Quark", "转存后取链成功：${ownLinks.size} 条直链")
        return ownLinks.mapIndexed { i, link ->
            link.copy(
                name = files.getOrNull(i)?.name?.ifEmpty { link.name } ?: link.name,
                storedId = savedFids.getOrNull(i) ?: ""
            )
        }
    }

    override suspend fun getOwnDownloadLinks(files: List<PanFileEntry>): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        inner.ensureFreshSession()
        return inner.getDownload(files.map { it.fid })
    }

    suspend fun allOwnLinks(files: List<PanFileEntry>): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        inner.ensureFreshSession()
        return inner.getDownloadCollectAll(files.map { it.fid })
    }

    suspend fun allShareLinks(shareRef: PanShareRef, files: List<PanFileEntry>): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        inner.ensureFreshSession()
        val cached = files.map { storedCache[it.fid] }
        if (cached.all { it != null }) {
            val links = runCatching { inner.getDownloadCollectAll(cached.filterNotNull()) }
                .getOrDefault(emptyList())
            if (links.isNotEmpty()) return links
        }
        val stoken = stokenOf(shareRef)
        if (stoken.isEmpty()) return emptyList()
        return inner.getShareDownloadCollectAll(
            files.map { it.fid }, files.map { it.token }, shareRef.shareId, stoken
        )
    }

    override suspend fun cleanupStored(storedIds: List<String>) {
        val ids = storedIds.filter { it.isNotEmpty() }
        if (ids.isEmpty()) return
        try {
            inner.delete(ids)
            LogStore.i("Quark", "已清理转存副本：${ids.size} 个")
        } catch (e: Exception) {
            LogStore.w("Quark", "清理转存副本失败：${e.message}")
        }
    }

    override suspend fun deleteFiles(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        inner.delete(fileIds)
    }

    override suspend fun validate(): Pair<Boolean, String> {
        inner.ensureFreshSession()
        val (ok, nick) = inner.validate()
        if (ok && nick.isNotEmpty()) accountName = nick
        return ok to nick
    }

    override suspend fun listOwnDir(parentId: String): List<QuarkFileEntry> {
        inner.ensureFreshSession()
        return inner.listDir(parentId.ifEmpty { "0" })
    }

    override suspend fun getSpace(): PanSpaceInfo {
        val (total, used) = inner.getCapacity()
        return PanSpaceInfo(total, used)
    }

    override suspend fun probeShare(shareRef: PanShareRef): ShareProbeResult {
        if (shareRef.shareId.isEmpty())
            return ShareProbeResult(ShareProbeStatus.Unknown, "分享 ID 为空")
        return try {
            val stoken = inner.getStoken(shareRef.shareId, shareRef.passcode)
            if (stoken.isEmpty())
                ShareProbeResult(ShareProbeStatus.Unknown, "夸克云盘暂时判断不了（换不到分享凭证），过会儿再试")
            else ShareProbeResult(ShareProbeStatus.Alive)
        } catch (ex: PanApiException) {
            ShareProbeClassifier.fromApiException(ex, "夸克云盘")
        } catch (_: Exception) {
            ShareProbeResult(ShareProbeStatus.Unknown, "网络没通，暂时判断不了")
        }
    }
}
