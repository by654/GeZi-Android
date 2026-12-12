package com.gezi.downloader.pan

import com.gezi.downloader.core.*
import com.gezi.downloader.util.LogStore

/** 把 QuarkClient 适配成统一的 PanProvider。 */
class QuarkProviderAdapter(
    val inner: QuarkClient
) : PanProvider, SessionCookieProvider {
    constructor(cookie: String) : this(QuarkClient(cookie, PanKind.Quark))

    /**
     * 分享 fid → 转存后 fid 的进程内缓存。
     * 夸克对**未转存**的分享文件调用 file/download 会直接返回 401（登录态已失效），
     * 但自己的网盘文件能正常取链 —— 所以分享下载改为「转存到自己的网盘再取链」，
     * 这也是原版「转存清理」选项的由来。缓存避免每次刷新直链都重新转存。
     */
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

    /** 复用本次分享会话的 stoken：文件 token 与它绑定，换一份就会 41020 token 校验异常。 */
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

        // 1) 已经转存过：直接按自己网盘的文件取链，不再碰分享接口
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

        // 2) 先试直接取链：少数分享允许匿名直链
        val direct = runCatching {
            inner.getShareDownload(
                files.map { it.fid }, files.map { it.token }, shareRef.shareId, stoken
            )
        }.getOrNull()
        if (!direct.isNullOrEmpty() && direct.all { it.downloadUrl.isNotEmpty() }) return direct

        // 3) 被拒（未转存的分享文件会 401）→ 转存到自己的网盘再取链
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

    /** 多 CDN 主机直链（链接池分流用）。 */
    suspend fun allOwnLinks(files: List<PanFileEntry>): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        inner.ensureFreshSession()
        return inner.getDownloadCollectAll(files.map { it.fid })
    }

    suspend fun allShareLinks(shareRef: PanShareRef, files: List<PanFileEntry>): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        inner.ensureFreshSession()
        // 已转存的直接按网盘文件收多入口直链，省掉一次分享接口调用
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

    /** 转存清理：下载完成后删掉转存到自己网盘的那份副本。 */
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
