package com.gezi.downloader.pan

import com.gezi.downloader.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/** 阿里云盘客户端（含免转存取直链，OAuth refresh_token + 设备会话签名）。 */
class AliyunClient(
    private var refreshToken: String = "",
    private var accessToken: String = "",
    var deviceId: String = "",
    var devicePrivateKey: String = ""
) : PanProvider {

    private var domainId: String = ""
    private var driveId: String = ""
    private var resourceDriveId: String = ""
    private var driveNote: String = ""
    private var accessTokenExpiresAt: Long = 0
    private var userId: String = ""
    private var deviceSignature: String = ""
    private var deviceSessionExpiresAt: Long = 0
    private val shareTokens = mutableMapOf<String, String>()
    private var lastSaveError: String = ""
    private var rootFolderCacheName: String = ""
    private var rootFolderCacheId: String = ""
    private val random = SecureRandom()

    override val kind: PanKind = PanKind.Aliyun
    override val displayName: String = "阿里云盘"
    override val capabilities = PanCapabilities(
        transferFree = true, needsCaptcha = false, needsSignature = false,
        supportsPasscode = true, supportsSubFolder = true, requiresLogin = true,
        note = "用 refresh_token 鉴权；免转存走 get_share_link_download_url。受账号等级限制。"
    )
    override val isLoggedIn: Boolean get() = refreshToken.isNotEmpty() || accessToken.isNotEmpty()
    override var accountName: String = ""
    override val accountId: String get() = userId
    override var avatarUrl: String = ""
    override var lastError: String = ""

    private val ownDriveId: String get() = resourceDriveId.ifEmpty { driveId }

    // ---------------- 鉴权 ----------------

    suspend fun ensureAccessToken() {
        if (accessToken.isNotEmpty() && System.currentTimeMillis() < accessTokenExpiresAt) return
        if (refreshToken.isEmpty()) {
            throw PanApiException("阿里云盘未登录：缺少 refresh_token。")
        }

        var res: Any? = null
        var lastErr: String? = null

        // 1) 新版 OAuth 端点
        try {
            val body = JSONObject()
                .put("client_id", AliyunConstants.WEB_CLIENT_ID)
                .put("grant_type", "refresh_token")
                .put("refresh_token", refreshToken)
            res = postJson(AliyunConstants.OPEN_AUTH_BASE + "/oauth/access_token", body, null, allowTokenRefresh = false)
            if (JsonUtil.asString(JsonUtil.get(res, "access_token")).isNullOrEmpty()) res = null
        } catch (ex: Exception) {
            lastErr = ex.message
            res = null
        }

        // 2) 旧端点回退
        if (res == null) {
            try {
                val body = JSONObject()
                    .put("refresh_token", refreshToken)
                    .put("grant_type", "refresh_token")
                res = postJson(AliyunConstants.AUTH_BASE + "/v2/account/token", body, null, allowTokenRefresh = false)
                if (JsonUtil.asString(JsonUtil.get(res, "access_token")).isNullOrEmpty()) res = null
            } catch (ex: Exception) {
                lastErr = ex.message
                res = null
            }
        }

        val newAccess = JsonUtil.asString(JsonUtil.get(res, "access_token"))
        if (newAccess.isNullOrEmpty()) {
            val msg = if (res == null) (lastErr ?: "换 token 请求失败")
            else (JsonUtil.asString(JsonUtil.get(res, "message"))
                ?: JsonUtil.asString(JsonUtil.get(res, "error_description")) ?: "未知错误")
            val errCode = if (res == null) null
            else (JsonUtil.asString(JsonUtil.get(res, "code")) ?: JsonUtil.asString(JsonUtil.get(res, "error")))
            throw PanApiException("阿里云盘刷新登录态失败：$msg（refresh_token 可能已过期，需重新登录）。", code = null)
        }

        accessToken = newAccess
        JsonUtil.asString(JsonUtil.get(res, "refresh_token"))?.takeIf { it.isNotEmpty() }?.let { refreshToken = it }
        JsonUtil.asString(JsonUtil.get(res, "default_drive_id"))?.takeIf { it.isNotEmpty() }?.let { driveId = it }

        val expiresIn = JsonUtil.asLong(JsonUtil.get(res, "expires_in"))
        accessTokenExpiresAt = if (expiresIn > 300) System.currentTimeMillis() + (expiresIn - 300) * 1000
        else System.currentTimeMillis() + 60_000
    }

    override suspend fun validate(): Pair<Boolean, String> {
        lastError = ""
        return try {
            ensureAccessToken()
            driveNote = ""
            val res = postJson(AliyunConstants.API_BASE + "/v2/user/get", JSONObject(), accessToken)

            val nick = JsonUtil.asString(JsonUtil.get(res, "nick_name"))
                ?: JsonUtil.asString(JsonUtil.get(res, "name")) ?: ""
            accountName = nick
            avatarUrl = JsonUtil.asString(JsonUtil.get(res, "avatar"))
                ?: JsonUtil.asString(JsonUtil.get(res, "avatar_url"))
                ?: JsonUtil.asString(JsonUtil.get(res, "avatarUrl"))
                ?: JsonUtil.asString(JsonUtil.get(res, "icon")) ?: ""

            JsonUtil.asString(JsonUtil.get(res, "user_id"))?.takeIf { it.isNotEmpty() }?.let { userId = it }
            JsonUtil.asString(JsonUtil.get(res, "default_drive_id"))?.takeIf { it.isNotEmpty() }?.let { driveId = it }
            JsonUtil.asString(JsonUtil.get(res, "domain_id"))?.takeIf { it.isNotEmpty() }?.let { domainId = it }

            var rid = JsonUtil.asString(JsonUtil.get(res, "resource_drive_id")) ?: ""
            if (rid.isEmpty()) {
                try {
                    val mig = postJson(
                        AliyunConstants.USER_BASE + AliyunConstants.DRIVE_MIGRATE_PATH,
                        JSONObject(), accessToken
                    )
                    rid = JsonUtil.asString(JsonUtil.get(mig, "resource_drive_id")) ?: ""
                    JsonUtil.asString(JsonUtil.get(mig, "backup_drive_id"))?.takeIf { it.isNotEmpty() }?.let { driveId = it }
                } catch (ex: Exception) {
                    driveNote = "资源盘 id 未取到：${ex.message}"
                }
            }
            if (rid.isNotEmpty()) resourceDriveId = rid

            try {
                ensureDeviceSession()
            } catch (_: Exception) {
            }

            true to nick
        } catch (ex: Exception) {
            lastError = ex.message ?: ""
            false to ""
        }
    }

    private suspend fun ensureDeviceSession() {
        if (deviceSignature.isNotEmpty() && System.currentTimeMillis() < deviceSessionExpiresAt - 60_000) return
        ensureAccessToken()

        if (devicePrivateKey.isEmpty()) devicePrivateKey = AliyunSignature.newPrivateKeyHex()
        if (deviceId.isEmpty()) deviceId = newHexId()

        if (userId.isEmpty()) {
            val me = postJson(AliyunConstants.API_BASE + "/v2/user/get", JSONObject(), accessToken)
            userId = JsonUtil.asString(JsonUtil.get(me, "user_id")) ?: ""
            if (userId.isEmpty()) throw PanApiException("阿里云盘未返回账号标识（user_id），无法建立设备会话，请重新登录。")
            JsonUtil.asString(JsonUtil.get(me, "default_drive_id"))?.takeIf { it.isNotEmpty() }?.let { driveId = it }
            JsonUtil.asString(JsonUtil.get(me, "domain_id"))?.takeIf { it.isNotEmpty() }?.let { domainId = it }
        }

        // 资源盘 id 只有在 driveMigrate 里才返回；缺了它会去列备份盘（通常是空的）。
        if (resourceDriveId.isEmpty()) {
            try {
                val mig = postJson(
                    AliyunConstants.USER_BASE + AliyunConstants.DRIVE_MIGRATE_PATH,
                    JSONObject(), accessToken
                )
                JsonUtil.asString(JsonUtil.get(mig, "resource_drive_id"))
                    ?.takeIf { it.isNotEmpty() }?.let { resourceDriveId = it }
                JsonUtil.asString(JsonUtil.get(mig, "backup_drive_id"))
                    ?.takeIf { it.isNotEmpty() }?.let { driveId = it }
            } catch (_: Exception) {
            }
        }

        val signed = AliyunSignature.sign(devicePrivateKey, deviceId, userId, 0)
        val body = JSONObject()
            .put("deviceName", AliyunConstants.DEVICE_NAME)
            .put("modelName", AliyunConstants.DEVICE_MODEL)
            .put("pubKey", signed.publicKey)

        // 服务端目前对 create_session 恒返回 result=false，但不影响带签名的正常请求，
        // 因此这里不再中断流程：签名照样复用，列目录/取直链都能成功。
        postJson(
            AliyunConstants.API_BASE + AliyunConstants.DEVICE_SESSION_PATH,
            body, accessToken, null, deviceId, signed.signature
        )
        deviceSignature = signed.signature
        deviceSessionExpiresAt = System.currentTimeMillis() + AliyunConstants.DEVICE_SESSION_MINUTES * 60_000L
    }

    private fun newHexId(): String {
        val buf = ByteArray(16)
        random.nextBytes(buf)
        return buf.joinToString("") { String.format("%02x", it) }
    }

    // ---------------- 分享 ----------------

    private suspend fun getShareToken(shareId: String, passcode: String): String {
        if (shareId.isEmpty()) throw PanApiException("阿里云盘分享 ID 为空。")
        shareTokens[shareId]?.takeIf { it.isNotEmpty() }?.let { return it }

        val body = JSONObject().put("share_id", shareId).put("share_pwd", passcode ?: "")
        val res = postJson(AliyunConstants.API_BASE + "/v2/share_link/get_share_token", body, null)
        val token = JsonUtil.asString(JsonUtil.get(res, "share_token"))
        if (token.isNullOrEmpty()) {
            val msg = JsonUtil.asString(JsonUtil.get(res, "message")) ?: "未返回 share_token"
            val code = JsonUtil.asString(JsonUtil.get(res, "code")) ?: ""
            var hint: String? = null
            if (code.contains("NotFound.ShareLink", true)) hint = "分享链接已失效、被取消，或 share_id 抄错了。"
            else if (msg.contains("password", true) || msg.contains("密码")) hint = "提取码不正确。"
            throw PanApiException("阿里云盘获取分享凭证失败：$msg" + (hint?.let { "（$it）" } ?: ""))
        }
        shareTokens[shareId] = token
        return token
    }

    private fun normalizeShareParent(parentFid: String): String =
        if (parentFid.isEmpty() || parentFid == "0") "root" else parentFid

    override suspend fun listShare(shareRef: PanShareRef, parentFid: String): List<PanFileEntry> {
        val shareToken = getShareToken(shareRef.shareId, shareRef.passcode)
        val merged = mutableListOf<PanFileEntry>()
        var marker = ""
        val parent = normalizeShareParent(parentFid)

        for (page in 0 until 100) {
            val body = JSONObject()
                .put("share_id", shareRef.shareId)
                .put("parent_file_id", parent)
                .put("limit", AliyunConstants.PAGE_SIZE)
                .put("marker", marker)
                .put("all", false)
                .put("fields", "*")
                .put("url_expire_sec", 14400)
                .put("order_by", "name")
                .put("order_direction", "ASC")
            val res = postJson(AliyunConstants.API_BASE + "/adrive/v2/file/list_by_share", body, null, shareToken)
            val items = JsonUtil.arr(JsonUtil.get(res, "items"))
            if (items == null || items.length() == 0) break
            for (i in 0 until items.length()) merged.add(normalizeEntry(items.opt(i)))
            marker = JsonUtil.asString(JsonUtil.get(res, "next_marker")) ?: ""
            if (marker.isEmpty()) break
        }
        return merged
    }

    private fun normalizeEntry(it: Any?): PanFileEntry {
        val d = JsonUtil.obj(it) ?: return PanFileEntry()
        val type = JsonUtil.asString(JsonUtil.get(d, "type")) ?: ""
        return PanFileEntry(
            fid = JsonUtil.asString(JsonUtil.get(d, "file_id")) ?: "",
            name = JsonUtil.asString(JsonUtil.get(d, "name")) ?: "",
            size = JsonUtil.asLong(JsonUtil.get(d, "size")),
            isDir = type.equals("folder", true),
            token = JsonUtil.asString(JsonUtil.get(d, "file_id")) ?: "",
            sha1 = JsonUtil.asString(JsonUtil.get(d, "content_hash")) ?: ""
        )
    }

    // ---------------- 取直链 ----------------

    override suspend fun getShareDownloadLinks(
        shareRef: PanShareRef, files: List<PanFileEntry>
    ): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        val shareToken = getShareToken(shareRef.shareId, shareRef.passcode)
        val result = mutableListOf<DownloadLink>()
        var lastErr: String? = null

        for (f in files) {
            var storedFolder: String? = null
            try {
                val saved = saveShareFile(shareRef, f, shareToken)
                var url = saved.first
                storedFolder = saved.second

                if (url.isEmpty()) {
                    // 兜底：免转存
                    var res: Any? = null
                    try {
                        res = postJson(
                            AliyunConstants.API_BASE + "/v2/file/get_share_link_download_url",
                            JSONObject().put("share_id", shareRef.shareId)
                                .put("file_id", f.fid)
                                .put("expire_sec", AliyunConstants.DOWNLOAD_URL_EXPIRE_SEC),
                            null, shareToken
                        )
                    } catch (_: PanApiException) {
                        res = null
                    }
                    url = if (res == null) "" else
                        (JsonUtil.asString(JsonUtil.get(res, "url"))
                            ?: JsonUtil.asString(JsonUtil.get(res, "download_url")) ?: "")
                }

                if (url.isEmpty()) url = tryOwnDriveDownloadUrl(f.fid)

                if (url.isEmpty()) {
                    if (storedFolder != null) {
                        try { cleanupStored(listOf(storedFolder)) } catch (_: Exception) {}
                    }
                    val msg = JsonUtil.asString(JsonUtil.get(null, "message")) ?: "未返回下载地址"
                    val finalMsg = if (lastSaveError.isNotEmpty()) "$lastSaveError；免转存也失败：$msg" else msg
                    lastErr = "「${f.name}」取直链失败：$finalMsg"
                    continue
                }

                result.add(
                    DownloadLink(
                        fid = f.fid, downloadUrl = url, name = f.name, size = f.size,
                        md5 = f.md5, sha1 = f.sha1.ifEmpty { JsonUtil.asString(JsonUtil.get(null, "content_hash")) ?: "" },
                        sha256 = f.sha256, storedId = storedFolder ?: ""
                    )
                )
            } catch (ex: Exception) {
                if (storedFolder != null) {
                    try { cleanupStored(listOf(storedFolder)) } catch (_: Exception) {}
                }
                lastErr = "「${f.name}」取直链失败：${ex.message}"
            }
        }
        if (result.isEmpty() && !lastErr.isNullOrEmpty()) throw PanApiException(lastErr)
        return result
    }

    private suspend fun tryOwnDriveDownloadUrl(fileId: String): String {
        if (refreshToken.isEmpty()) return ""
        return try {
            ensureAccessToken()
            val body = JSONObject()
                .put("drive_id", ownDriveId)
                .put("file_id", fileId)
                .put("expire_sec", AliyunConstants.DOWNLOAD_URL_EXPIRE_SEC)
            val res = postJson(AliyunConstants.API_BASE + "/v2/file/get_download_url", body, accessToken)
            JsonUtil.asString(JsonUtil.get(res, "url")) ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private suspend fun saveShareFile(
        shareRef: PanShareRef, file: PanFileEntry, shareToken: String
    ): Pair<String, String> {
        var folderId: String? = null
        lastSaveError = ""
        return try {
            ensureAccessToken()
            if (ownDriveId.isEmpty()) {
                try { validate() } catch (_: Exception) {}
            }
            if (ownDriveId.isEmpty()) {
                lastSaveError = "阿里没有取到 drive_id，无法转存。"
                return "" to ""
            }

            val parentFid = ensureRootFolder()
            if (parentFid.isEmpty()) {
                lastSaveError = "阿里无法创建 GeZi 中转文件夹（根目录无写权限？）"
                return "" to ""
            }

            val folderName = "t_" + randomHex(12)
            val mkRes = postJson(
                AliyunConstants.API_BASE + AliyunConstants.FILE_CREATE_PATH,
                JSONObject().put("drive_id", ownDriveId).put("parent_file_id", parentFid)
                    .put("name", folderName).put("type", "folder").put("check_name_mode", "refuse"),
                accessToken, null, deviceId, deviceSignature
            )
            folderId = JsonUtil.asString(JsonUtil.get(mkRes, "file_id"))
            if (folderId.isNullOrEmpty()) {
                lastSaveError = "阿里建临时目录失败"
                return "" to ""
            }

            val cpBody = JSONObject()
                .put("share_id", shareRef.shareId)
                .put("file_id", file.fid)
                .put("to_drive_id", ownDriveId)
                .put("to_parent_file_id", folderId)
                .put("auto_rename", true)
            postBatch(AliyunConstants.FILE_COPY_PATH, cpBody, shareToken)

            // 轮询等待转存完成
            var finalId: String? = null
            var pollDelayMs = 120
            var firstPoll = true
            val start = System.currentTimeMillis()
            while (finalId.isNullOrEmpty() && System.currentTimeMillis() - start < 15000) {
                if (!firstPoll) kotlinx.coroutines.delay(pollDelayMs.toLong())
                firstPoll = false
                val entries = listOwnDir(folderId)
                for (e in entries) {
                    if (e.isDir) continue
                    if (e.name == file.name) { finalId = e.fid; break }
                }
                pollDelayMs = if (pollDelayMs < 1000) (pollDelayMs * 2).coerceAtMost(1000) else 1000
            }

            if (finalId.isNullOrEmpty()) {
                lastSaveError = "阿里转存没成功：中转目录里没有出现与源文件同名的新文件"
                return "" to folderId!!
            }

            val url = fetchOwnDownloadUrl(finalId)
            url to folderId!!
        } catch (ex: Exception) {
            lastSaveError = "阿里转存异常：${ex.message}"
            "" to (folderId ?: "")
        }
    }

    private suspend fun ensureRootFolder(): String {
        val name = AliyunConstants.TRANSIT_FOLDER_NAME
        if (name == rootFolderCacheName && rootFolderCacheId.isNotEmpty()) return rootFolderCacheId
        return try {
            val found = findRootFolder(name)
            if (found.isNotEmpty()) {
                rootFolderCacheName = name; rootFolderCacheId = found
                return found
            }
            val mkRes = postJson(
                AliyunConstants.API_BASE + AliyunConstants.FILE_CREATE_PATH,
                JSONObject().put("drive_id", ownDriveId).put("parent_file_id", "root")
                    .put("name", name).put("type", "folder").put("check_name_mode", "refuse"),
                accessToken, null, deviceId, deviceSignature
            )
            val fid = JsonUtil.asString(JsonUtil.get(mkRes, "file_id"))
            if (!fid.isNullOrEmpty()) {
                rootFolderCacheName = name; rootFolderCacheId = fid
                fid
            } else {
                val again = findRootFolder(name)
                if (again.isNotEmpty()) { rootFolderCacheName = name; rootFolderCacheId = again }
                again
            }
        } catch (ex: Exception) {
            lastSaveError = "阿里创建中转文件夹失败：${ex.message}"
            ""
        }
    }

    private suspend fun findRootFolder(name: String): String {
        return try {
            val res = postJson(
                AliyunConstants.API_BASE + "/adrive/v3/file/list",
                JSONObject().put("drive_id", ownDriveId).put("parent_file_id", "root")
                    .put("limit", 100).put("order_by", "name").put("order_direction", "ASC"),
                accessToken, null, deviceId, deviceSignature
            )
            val items = JsonUtil.arr(JsonUtil.get(res, "items")) ?: return ""
            var result = ""
            for (i in 0 until items.length()) {
                val it = items.opt(i)
                val n = JsonUtil.asString(JsonUtil.get(it, "name"))
                val t = JsonUtil.asString(JsonUtil.get(it, "type"))
                if (n == name && t.equals("folder", true)) {
                    result = JsonUtil.asString(JsonUtil.get(it, "file_id")) ?: ""
                    break
                }
            }
            result
        } catch (_: Exception) {
            ""
        }
    }

    private suspend fun postBatch(innerPath: String, innerBody: JSONObject, shareToken: String): Any? {
        val request = JSONObject()
            .put("id", "0").put("method", "POST").put("url", innerPath)
            .put("headers", JSONObject().put("Content-Type", "application/json"))
            .put("body", innerBody)
        val batchBody = JSONObject().put("resource", "file").put("requests", JSONArray().put(request))

        val batchRes = postJson(
            AliyunConstants.API_BASE + AliyunConstants.BATCH_PATH, batchBody,
            accessToken, shareToken, deviceId, deviceSignature
        )
        val replies = JsonUtil.arr(JsonUtil.get(batchRes, "responses"))
        if (replies == null || replies.length() == 0) throw PanApiException("阿里批量接口没有返回 responses")
        val reply = replies.opt(0)
        val status = JsonUtil.asInt(JsonUtil.get(reply, "status"))
        val body = JsonUtil.get(reply, "body")
        if (status !in 200..299) throw PanApiException("阿里批量操作失败（HTTP $status）")
        return body
    }

    private fun pickDownloadUrl(res: Any?): String {
        JsonUtil.asString(JsonUtil.get(res, "cdn_url"))?.takeIf { it.isNotEmpty() }?.let { return it }
        JsonUtil.asString(JsonUtil.get(res, "url"))?.takeIf { it.isNotEmpty() }?.let { return it }
        return JsonUtil.asString(JsonUtil.get(res, "internal_url")) ?: ""
    }

    private suspend fun fetchOwnDownloadUrl(fileId: String): String {
        // 取直链的 provider 往往是新建实例，drive_id / domain_id 都需要先补齐。
        ensureDeviceSession()
        val body = JSONObject()
            .put("drive_id", ownDriveId)
            .put("file_id", fileId)
            .put("expire_sec", AliyunConstants.DOWNLOAD_URL_EXPIRE_SEC)

        var lastErr: String? = null
        try {
            val res = postJson(AliyunConstants.API_BASE + AliyunConstants.OWN_DOWNLOAD_URL_PATH, body,
                accessToken, null, deviceId, deviceSignature)
            val url = pickDownloadUrl(res)
            if (url.isNotEmpty()) return url
            lastErr = url
        } catch (ex: Exception) { lastErr = ex.message }

        try {
            if (domainId.isNotEmpty()) {
                val pds = "https://$domainId.api.aliyunpds.com/v2/file/get_download_url"
                val res = postJson(pds, body, accessToken, null, deviceId, deviceSignature)
                val url = pickDownloadUrl(res)
                if (url.isNotEmpty()) return url
            }
        } catch (_: Exception) {}

        try {
            val res = postJson(AliyunConstants.API_BASE + "/adrive/v1.0/openFile/getDownloadUrl", body,
                accessToken, null, deviceId, deviceSignature)
            val url = pickDownloadUrl(res)
            if (url.isNotEmpty()) return url
        } catch (_: Exception) {}

        lastSaveError = "阿里三种取链接口都没返回直链（file_id $fileId）：${lastErr ?: "空响应"}"
        return ""
    }

    override suspend fun getOwnDownloadLinks(files: List<PanFileEntry>): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        ensureAccessToken()
        val result = mutableListOf<DownloadLink>()
        for (f in files) {
            try {
                val url = fetchOwnDownloadUrl(f.fid)
                if (url.isNotEmpty()) {
                    result.add(DownloadLink(fid = f.fid, downloadUrl = url, name = f.name, size = f.size,
                        md5 = f.md5, sha1 = f.sha1, sha256 = f.sha256))
                }
            } catch (_: Exception) {
            }
        }
        return result
    }

    // ---------------- 自有网盘 ----------------

    override suspend fun listOwnDir(parentId: String): List<QuarkFileEntry> {
        ensureDeviceSession()
        if (ownDriveId.isEmpty()) throw PanApiException("阿里云盘未取到 drive_id，无法列目录。")
        val result = mutableListOf<QuarkFileEntry>()
        var marker = ""
        for (page in 0 until 200) {
            val body = JSONObject()
                .put("drive_id", ownDriveId)
                .put("parent_file_id", if (parentId.isEmpty() || parentId == "0") "root" else parentId)
                .put("limit", AliyunConstants.OWN_PAGE_SIZE)
                .put("all", false).put("fields", "*")
                .put("url_expire_sec", AliyunConstants.DOWNLOAD_URL_EXPIRE_SEC)
                .put("order_by", "name").put("order_direction", "ASC")
            if (marker.isNotEmpty()) body.put("marker", marker)

            val res = postJson(AliyunConstants.API_BASE + AliyunConstants.OWN_FILE_LIST_PATH, body,
                accessToken, null, deviceId, deviceSignature)
            val items = JsonUtil.arr(JsonUtil.get(res, "items"))
            if (items != null) {
                for (i in 0 until items.length()) {
                    val it = items.opt(i)
                    val type = JsonUtil.asString(JsonUtil.get(it, "type")) ?: ""
                    result.add(QuarkFileEntry(
                        fid = JsonUtil.asString(JsonUtil.get(it, "file_id")) ?: "",
                        name = JsonUtil.asString(JsonUtil.get(it, "name")) ?: "",
                        size = JsonUtil.asLong(JsonUtil.get(it, "size")),
                        isDir = type.equals("folder", true)
                    ))
                }
            }
            marker = JsonUtil.asString(JsonUtil.get(res, "next_marker")) ?: ""
            if (marker.isEmpty()) break
        }
        return result
    }

    override suspend fun getSpace(): PanSpaceInfo {
        return try {
            ensureDeviceSession()
            val res = postJson(AliyunConstants.API_BASE + AliyunConstants.SPACE_INFO_PATH, JSONObject(),
                accessToken, null, deviceId, deviceSignature)
            val space = JsonUtil.get(res, "personal_space_info") ?: res
            val info = PanSpaceInfo(
                used = JsonUtil.asLong(JsonUtil.get(space, "used_size")),
                total = JsonUtil.asLong(JsonUtil.get(space, "total_size"))
            )
            if (info.total > 0) lastError = "" else lastError = "阿里云盘容量接口未返回数据"
            info
        } catch (ex: Exception) {
            lastError = "容量获取失败：${ex.message}"
            PanSpaceInfo()
        }
    }

    // ---------------- 删除 / 清理 ----------------

    override suspend fun deleteFiles(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        ensureAccessToken()
        val failed = mutableListOf<String>()
        var firstError: String? = null
        for (id in fileIds) {
            if (id.isEmpty() || id == "root") continue
            try {
                postJson(
                    AliyunConstants.API_BASE + AliyunConstants.RECYCLEBIN_TRASH_PATH,
                    JSONObject().put("drive_id", ownDriveId).put("file_id", id),
                    accessToken, null, deviceId, deviceSignature
                )
            } catch (ex: Exception) {
                failed.add(id)
                if (firstError == null) firstError = ex.message
            }
        }
        if (failed.isNotEmpty()) throw PanApiException("删除失败 ${failed.size}/${fileIds.size} 项：${firstError ?: "未知原因"}")
    }

    override suspend fun cleanupStored(storedIds: List<String>) {
        if (storedIds.isEmpty()) return
        try {
            ensureAccessToken()
            for (id in storedIds) {
                if (id.isEmpty() || id == "root") continue
                postJson(
                    AliyunConstants.API_BASE + AliyunConstants.RECYCLEBIN_TRASH_PATH,
                    JSONObject().put("drive_id", ownDriveId).put("file_id", id),
                    accessToken, null, deviceId, deviceSignature
                )
            }
        } catch (ex: Exception) {
            lastError = "清理转存临时文件失败：${ex.message}"
        }
    }

    override suspend fun probeShare(shareRef: PanShareRef): ShareProbeResult {
        if (shareRef.shareId.isEmpty())
            return ShareProbeResult(ShareProbeStatus.Unknown, "分享 ID 为空")
        return try {
            val token = getShareToken(shareRef.shareId, shareRef.passcode)
            if (token.isEmpty())
                ShareProbeResult(ShareProbeStatus.Unknown, "阿里云盘暂时判断不了（换不到分享凭证），过会儿再试")
            else ShareProbeResult(ShareProbeStatus.Alive)
        } catch (ex: PanApiException) {
            ShareProbeClassifier.fromApiException(ex, "阿里云盘")
        } catch (_: Exception) {
            ShareProbeResult(ShareProbeStatus.Unknown, "网络没通，暂时判断不了")
        }
    }

    // ---------------- HTTP ----------------

    private suspend fun postJson(
        url: String, body: JSONObject, authToken: String?,
        shareToken: String? = null, deviceIdParam: String? = null, signature: String? = null,
        allowTokenRefresh: Boolean = true
    ): Any? {
        var token = authToken
        var refreshedOnce = false
        val maxAttempts = 4

        for (attempt in 1..maxAttempts) {
            val headers = mutableMapOf(
                "User-Agent" to AliyunConstants.API_UA,
                "Accept" to "application/json, text/plain, */*",
                "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
                "Referer" to AliyunConstants.REFERER,
                "Origin" to AliyunConstants.ORIGIN
            )
            if (!token.isNullOrEmpty()) headers["Authorization"] = "Bearer $token"
            if (!shareToken.isNullOrEmpty()) headers[AliyunConstants.SHARE_TOKEN_HEADER] = shareToken
            if (!deviceIdParam.isNullOrEmpty()) {
                headers["X-Device-Id"] = deviceIdParam
                headers["X-Canary"] = AliyunConstants.CANARY
                if (!signature.isNullOrEmpty()) headers["X-Signature"] = signature
            }

            val resp = try {
                HttpClient.request("POST", url, headers, body.toString(), 60, maxAttempts = 1)
            } catch (ex: Exception) {
                if (attempt < maxAttempts) {
                    kotlinx.coroutines.delay((600 * Math.pow(2.2, (attempt - 1).toDouble())).toLong())
                    continue
                }
                throw ex
            }

            if (resp.status !in 200..299) {
                val err = JsonUtil.parse(resp.body)
                val emsg = JsonUtil.asString(JsonUtil.get(err, "message"))
                val ecode = JsonUtil.asString(JsonUtil.get(err, "code")) ?: ""

                val tokenRejected = resp.status == 401 || (resp.status == 403 && ecode.contains("token", true))
                if (tokenRejected && !refreshedOnce && allowTokenRefresh && !token.isNullOrEmpty()) {
                    refreshedOnce = true
                    accessToken = ""
                    accessTokenExpiresAt = 0
                    try {
                        ensureAccessToken()
                        token = accessToken
                        continue
                    } catch (_: PanApiException) {
                    }
                }

                val retriable = resp.status == 429 || resp.status >= 500 || ecode.contains("BlockException", true)
                if (retriable && attempt < maxAttempts) {
                    kotlinx.coroutines.delay((1000L shl (attempt - 1)).toLong())
                    continue
                }
                throw PanApiException(
                    if (!emsg.isNullOrEmpty()) "阿里云盘返回错误（$ecode）：$emsg"
                    else "阿里云盘接口返回 HTTP ${resp.status}",
                    httpStatus = resp.status
                )
            }

            val obj = JsonUtil.parse(resp.body) ?: throw PanApiException("阿里云盘接口返回无法解析")
            return obj
        }
        throw PanApiException("阿里云盘请求失败")
    }

    private fun randomHex(len: Int): String {
        val bytes = ByteArray(len / 2)
        random.nextBytes(bytes)
        return bytes.joinToString("") { String.format("%02x", it) }
    }
}
