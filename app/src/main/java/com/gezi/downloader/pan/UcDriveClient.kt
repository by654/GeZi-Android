package com.gezi.downloader.pan

import com.gezi.downloader.core.*

/** UC 网盘客户端：与夸克同属 ucpro 后端，复用 QuarkClient(Kind=Uc)。 */
class UcDriveClient(cookie: String) : PanProvider, SessionCookieProvider {
    private val client = QuarkClient(cookie, PanKind.Uc)

    override fun currentCookie(): String = client.cookieStr

    override val kind: PanKind = PanKind.Uc
    override val displayName: String = "UC网盘"
    override val capabilities = PanCapabilities(
        transferFree = true, needsCaptcha = false, needsSignature = false,
        supportsPasscode = true, supportsSubFolder = true, requiresLogin = true,
        note = "与夸克同一套后端；免转存取链只需登录 Cookie（__puus）。"
    )
    override val isLoggedIn: Boolean get() = client.cookieStr.isNotEmpty()
    override var accountName: String = ""
        private set
    override val accountId: String = ""
    override val avatarUrl: String get() = client.avatarUrl
    override var lastError: String = ""
        private set

    val cookieStr: String get() = client.cookieStr

    override suspend fun listShare(shareRef: PanShareRef, parentFid: String): List<PanFileEntry> {
        client.ensureFreshSession()
        val stoken = client.getStoken(shareRef.shareId, shareRef.passcode)
        if (stoken.isEmpty()) throw PanApiException("分享链接无效或提取码错误（未取到分享凭证）。")
        return client.shareDetailV2(shareRef.shareId, stoken, parentFid).map {
            PanFileEntry(fid = it.fid, name = it.name, size = it.size, isDir = it.isDir, token = it.token)
        }
    }

    override suspend fun getShareDownloadLinks(
        shareRef: PanShareRef, files: List<PanFileEntry>
    ): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        client.ensureFreshSession()
        val stoken = client.getStoken(shareRef.shareId, shareRef.passcode)
        if (stoken.isEmpty()) throw PanApiException("分享链接无效或提取码错误（未取到分享凭证）。")
        return client.getShareDownload(files.map { it.fid }, files.map { it.token }, shareRef.shareId, stoken)
    }

    override suspend fun getOwnDownloadLinks(files: List<PanFileEntry>): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        client.ensureFreshSession()
        return client.getDownload(files.map { it.fid })
    }

    override suspend fun cleanupStored(storedIds: List<String>) {}

    override suspend fun deleteFiles(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        client.delete(fileIds)
    }

    override suspend fun validate(): Pair<Boolean, String> {
        val cookie = client.cookieStr
        if (cookie.isBlank()) {
            lastError = "Cookie 为空，本地没有任何登录凭据。"
            return false to ""
        }
        if (!looksLikeCompleteUcCookie(cookie)) {
            lastError = "Cookie 不完整：需要同时包含非空的 __pus 与 __puus。"
            return false to ""
        }
        client.ensureFreshSession()
        val (ok, nick) = client.validate()
        if (ok) {
            accountName = nick.ifEmpty { "UC网盘用户" }
            lastError = ""
        } else {
            lastError = nick
        }
        return ok to accountName
    }

    override suspend fun listOwnDir(parentId: String): List<QuarkFileEntry> {
        client.ensureFreshSession()
        return client.listDir(parentId.ifEmpty { "0" })
    }

    override suspend fun getSpace(): PanSpaceInfo {
        val (total, used) = client.getCapacity()
        return PanSpaceInfo(total, used)
    }

    override suspend fun probeShare(shareRef: PanShareRef): ShareProbeResult {
        if (shareRef.shareId.isEmpty())
            return ShareProbeResult(ShareProbeStatus.Unknown, "分享 ID 为空")
        return try {
            val stoken = client.getStoken(shareRef.shareId, shareRef.passcode)
            if (stoken.isEmpty())
                ShareProbeResult(ShareProbeStatus.Unknown, "UC 网盘暂时判断不了（换不到分享凭证），过会儿再试")
            else ShareProbeResult(ShareProbeStatus.Alive)
        } catch (ex: PanApiException) {
            ShareProbeClassifier.fromApiException(ex, "UC 网盘")
        } catch (_: Exception) {
            ShareProbeResult(ShareProbeStatus.Unknown, "网络没通，暂时判断不了")
        }
    }

    companion object {
        fun looksLikeCompleteUcCookie(cookie: String): Boolean {
            if (cookie.isEmpty()) return false
            var hasPus = false
            var hasPuus = false
            for (part in cookie.split(";")) {
                val p = part.trim()
                val eq = p.indexOf('=')
                if (eq <= 0) continue
                val name = p.substring(0, eq).trim()
                val value = if (eq + 1 < p.length) p.substring(eq + 1).trim() else ""
                if (value.isEmpty()) continue
                if (name.equals("__pus", true)) hasPus = true
                else if (name.equals("__puus", true)) hasPuus = true
            }
            return hasPus && hasPuus
        }
    }
}
