package com.gezi.downloader.pan

import com.gezi.downloader.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64

/** 迅雷云盘客户端（免转存取直链）。 */
class XunleiClient(
    private var panToken: String = "",
    private var captchaToken: String = "",
    private var refreshToken: String = ""
) : PanProvider {

    var deviceId: String = ""
        set(value) {
            // 统一收敛成 32 位 hex：网页给的是 wdi10.<64 位>，直接送会判「设备不匹配」
            field = XunleiProtocol.shortDeviceId(value)
        }
    var sub: String = ""
    /** 一次会话内只自动续期一次，避免令牌真失效时把接口打成死循环。 */
    private var renewTried: Boolean = false
    /** captcha 落盘节流时间戳。 */
    private var lastCaptchaPersist: Long = 0L
    /** 建临时目录已被验证码拒过一次就不再试，避免每个文件都白跑两轮请求。 */
    private var tempFolderUnavailable: Boolean = false
    private var lastCaptchaError: String = ""
    private var clientId: String = ""
    private var userId: String = ""
    private val sharePassCodeTokens = mutableMapOf<String, String>()

    override val kind: PanKind = PanKind.Xunlei
    override val displayName: String = "迅雷云盘"
    override val capabilities = PanCapabilities(
        transferFree = true, needsCaptcha = true, needsSignature = false,
        supportsPasscode = true, supportsSubFolder = true, requiresLogin = true,
        note = "验证码 token 由客户端自动申请（captcha/init）。"
    )
    override val isLoggedIn: Boolean get() = panToken.isNotEmpty()
    override var accountName: String = ""
    override val accountId: String = ""
    override var avatarUrl: String = ""
    override var lastError: String = ""

    // ---------------- 分享 ----------------

    override suspend fun listShare(shareRef: PanShareRef, parentFid: String): List<PanFileEntry> {
        val parent = if (parentFid == "0") "" else parentFid
        val isRoot = parent.isEmpty()
        val merged = mutableListOf<PanFileEntry>()
        val seenIds = mutableSetOf<String>()
        var pageToken = ""

        for (page in 0 until 100) {
            val query = mutableMapOf(
                "share_id" to shareRef.shareId,
                "limit" to XunleiConstants.PAGE_SIZE.toString(),
                "page_token" to pageToken,
                XunleiConstants.DEVICE_ID_PARAM to deviceId,
                XunleiConstants.CLIENT_ID_PARAM to resolveClientId()
            )
            val url: String
            if (isRoot) {
                query["pass_code"] = shareRef.passcode
                url = XunleiConstants.API_BASE + XunleiConstants.SHARE_ROOT_PATH
            } else {
                query["parent_id"] = parent
                var pct = sharePassCodeTokens[shareRef.shareId] ?: ""
                if (pct.isEmpty()) {
                    primeSharePassCodeToken(shareRef)
                    pct = sharePassCodeTokens[shareRef.shareId] ?: ""
                }
                query["pass_code_token"] = pct
                url = XunleiConstants.API_BASE + XunleiConstants.SHARE_DETAIL_PATH
            }

            val res = getJson(url, query)

            if (isRoot) {
                val status = JsonUtil.asString(JsonUtil.get(res, "share_status")) ?: ""
                when (status) {
                    "PASS_CODE_EMPTY" -> throw PanApiException("该迅雷分享需要提取码，请在链接后面带上提取码（或填在提取码框）。")
                    "PASS_CODE_NEED" -> throw PanApiException("该迅雷分享需要提取码。")
                    "PASS_CODE_ERROR" -> throw PanApiException("迅雷分享提取码错误。")
                }
                JsonUtil.asString(JsonUtil.get(res, "pass_code_token"))?.takeIf { it.isNotEmpty() }
                    ?.let { sharePassCodeTokens[shareRef.shareId] = it }
            }

            val files = JsonUtil.arr(JsonUtil.get(res, "files")) ?: JsonUtil.arr(JsonUtil.get(res, "list"))
            if (files == null) {
                val msg = JsonUtil.asString(JsonUtil.get(res, "error_description"))
                    ?: JsonUtil.asString(JsonUtil.get(res, "message"))
                    ?: JsonUtil.asString(JsonUtil.get(res, "error")) ?: "未返回文件列表"
                throw PanApiException("迅雷云盘读取分享失败：$msg（分享可能失效，或提取码错误）。")
            }

            var added = 0
            for (i in 0 until files.length()) {
                val e = normalizeEntry(files.opt(i))
                if (e.fid.isNotEmpty() && !seenIds.add(e.fid)) continue
                merged.add(e)
                added++
            }
            pageToken = JsonUtil.asString(JsonUtil.get(res, "next_page_token")) ?: ""
            if (added == 0 || pageToken.isEmpty()) break
        }
        return merged
    }

    private suspend fun primeSharePassCodeToken(shareRef: PanShareRef) {
        try {
            val query = mapOf(
                "share_id" to shareRef.shareId,
                "pass_code" to shareRef.passcode,
                "limit" to "1", "page_token" to "",
                XunleiConstants.DEVICE_ID_PARAM to deviceId,
                XunleiConstants.CLIENT_ID_PARAM to resolveClientId()
            )
            val res = getJson(XunleiConstants.API_BASE + XunleiConstants.SHARE_ROOT_PATH, query)
            JsonUtil.asString(JsonUtil.get(res, "pass_code_token"))?.takeIf { it.isNotEmpty() }
                ?.let { sharePassCodeTokens[shareRef.shareId] = it }
        } catch (_: Exception) {
        }
    }

    override suspend fun getShareDownloadLinks(
        shareRef: PanShareRef, files: List<PanFileEntry>
    ): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()

        var pct = sharePassCodeTokens[shareRef.shareId] ?: ""
        if (pct.isEmpty()) {
            primeSharePassCodeToken(shareRef)
            pct = sharePassCodeTokens[shareRef.shareId] ?: ""
        }

        val result = mutableListOf<DownloadLink>()
        val pending = mutableListOf<PanFileEntry>()

        for (f in files) {
            if (f.directUrl.isNotEmpty() && LinkQuality.hasAdequateLifetime(f.directUrl)) {
                result.add(DownloadLink(fid = f.fid, downloadUrl = f.directUrl, name = f.name,
                    size = f.size, md5 = f.md5, sha1 = f.sha1, sha256 = f.sha256))
            } else {
                pending.add(f)
            }
        }
        if (pending.isEmpty()) return result

        val tempFolderId = ensureTempFolder()
        var lastErr: String? = null

        for (f in pending) {
            var storedId: String? = null
            try {
                storedId = restoreShareFile(shareRef, pct, f, tempFolderId)
                if (storedId.isEmpty()) {
                    lastErr = "「${f.name}」转存后未返回文件 ID"
                    continue
                }
                val res = fetchFileDetail(storedId)
                val url = extractDownloadUrl(res)
                if (url.isEmpty()) {
                    lastErr = "「${f.name}」未返回直链"
                    continue
                }
                result.add(DownloadLink(fid = f.fid, downloadUrl = url, name = f.name,
                    size = if (f.size > 0) f.size else JsonUtil.asLong(JsonUtil.get(res, "size")),
                    md5 = f.md5.ifEmpty { JsonUtil.asString(JsonUtil.get(res, "hash")) ?: "" },
                    sha1 = f.sha1, sha256 = f.sha256, storedId = storedId))
            } catch (ex: Exception) {
                if (storedId != null) {
                    try { batchDelete(listOf(storedId)) } catch (_: Exception) {}
                }
                lastErr = "「${f.name}」取直链失败：${ex.message}"
            }
        }

        if (result.isEmpty() && !lastErr.isNullOrEmpty()) throw PanApiException(lastErr)
        return result
    }

    /**
     * 转存用的临时目录。
     *
     * 建目录（`POST /drive/v1/files`）现在会被验证码挡住——同一枚按
     * `post:/drive/v1/files` 申请的 captcha，转存/批量删除都能过，唯独建目录回
     * `captcha_invalid`（2026-12 实测）。所以这里**不再把建目录当硬前置**：
     * 建不出来就返回空串，由调用方转存到根目录——转存响应里的
     * `params.trace_file_ids` 会给出新文件 id，取链和事后删除都不依赖临时目录。
     */
    private suspend fun ensureTempFolder(): String {
        if (tempFolderUnavailable) return ""
        val existing = findRootFolder(XunleiConstants.TEMP_FOLDER_NAME)
        if (existing.isNotEmpty()) return existing

        return try {
            val body = JSONObject()
                .put("name", XunleiConstants.TEMP_FOLDER_NAME)
                .put("parent_id", "")
                .put("kind", "drive#folder")
            val res = postJson(XunleiConstants.FILES_PATH, body)
            val node = JsonUtil.get(JsonUtil.obj(res), "file") ?: res
            JsonUtil.asString(JsonUtil.get(node, "id")) ?: ""
        } catch (ex: Exception) {
            tempFolderUnavailable = true
            com.gezi.downloader.util.LogStore.w(
                "Xunlei", "建临时目录失败（${ex.message}），改为转存到根目录"
            )
            ""
        }
    }

    private suspend fun findRootFolder(name: String): String {
        return try {
            val query = mapOf(
                "parent_id" to "", "limit" to "100", "page_token" to "",
                XunleiConstants.DEVICE_ID_PARAM to deviceId,
                XunleiConstants.CLIENT_ID_PARAM to resolveClientId()
            )
            val res = getJson(XunleiConstants.API_BASE + XunleiConstants.FILES_PATH, query)
            val files = JsonUtil.arr(JsonUtil.get(JsonUtil.obj(res), "files")) ?: return ""
            var result = ""
            for (i in 0 until files.length()) {
                val one = files.opt(i)
                val n = JsonUtil.asString(JsonUtil.get(one, "name"))
                val k = JsonUtil.asString(JsonUtil.get(one, "kind")) ?: ""
                if (n == name && k.contains("folder", true)) {
                    result = JsonUtil.asString(JsonUtil.get(one, "id")) ?: ""
                    break
                }
            }
            result
        } catch (_: Exception) {
            ""
        }
    }

    private suspend fun restoreShareFile(
        shareRef: PanShareRef, passCodeToken: String, file: PanFileEntry, parentId: String
    ): String {
        val body = JSONObject()
            .put("share_id", shareRef.shareId)
            .put("pass_code", shareRef.passcode)
            .put("pass_code_token", passCodeToken)
            .put("parent_id", parentId)
            .put("ancestor_ids", JSONArray())
            .put("file_ids", JSONArray().put(file.fid))
            .put("specify_parent_id", true)
        val res = postJson(XunleiConstants.SHARE_RESTORE_PATH, body)
        val root = JsonUtil.obj(res)

        val trace = JsonUtil.asString(JsonUtil.getPath(root, "params", "trace_file_ids"))
        if (!trace.isNullOrEmpty()) {
            try {
                val map = JsonUtil.obj(JsonUtil.parse(trace))
                val mapped = JsonUtil.asString(JsonUtil.get(map, file.fid))
                if (!mapped.isNullOrEmpty()) return mapped
            } catch (_: Exception) {
            }
        }
        for (key in arrayOf("recycle_files", "restore_files", "files")) {
            val arr = JsonUtil.arr(JsonUtil.get(root, key))
            if (arr != null && arr.length() > 0) {
                val id = JsonUtil.asString(JsonUtil.get(arr.opt(0), "id"))
                if (!id.isNullOrEmpty()) return id
            }
        }
        return JsonUtil.asString(JsonUtil.get(root, "file_id")) ?: ""
    }

    private suspend fun fetchFileDetail(fid: String): Any? {
        val url = XunleiConstants.API_BASE + "/drive/v1/files/" + URLEncoder.encode(fid, "UTF-8")
        val res = getJson(url, fileDetailQuery())
        if (extractDownloadUrl(res).isNotEmpty()) return res
        return getJson(url, fileQuery())
    }

    private fun extractDownloadUrl(res: Any?): String {
        JsonUtil.asString(JsonUtil.get(res, "web_content_link"))?.takeIf { it.isNotEmpty() }?.let { return it }
        val links = JsonUtil.get(res, "links")
        if (links != null) {
            JsonUtil.asString(JsonUtil.getPath(links, "application/octet-stream", "url"))
                ?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val medias = JsonUtil.arr(JsonUtil.get(res, "medias"))
        if (medias != null) {
            for (i in 0 until medias.length()) {
                JsonUtil.asString(JsonUtil.getPath(medias.opt(i), "link", "url"))
                    ?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return JsonUtil.asString(JsonUtil.get(res, "download_url")) ?: ""
    }

    override suspend fun getOwnDownloadLinks(files: List<PanFileEntry>): List<DownloadLink> {
        if (files.isEmpty()) return emptyList()
        val result = mutableListOf<DownloadLink>()
        for (f in files) {
            try {
                val res = fetchFileDetail(f.fid)
                val url = extractDownloadUrl(res)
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

    override suspend fun validate(): Pair<Boolean, String> {
        if (panToken.isEmpty()) {
            lastError = "缺少 pan_token（网页里没读到，或粘贴为空）"
            return false to ""
        }
        return try {
            val res = getJson(XunleiConstants.API_BASE + "/drive/v1/about", fileQuery())
            val name = JsonUtil.asString(JsonUtil.get(res, "name"))
                ?: JsonUtil.asString(JsonUtil.get(res, "nick_name"))
                ?: JsonUtil.asString(JsonUtil.get(res, "user_name")) ?: ""
            val err = JsonUtil.asString(JsonUtil.get(res, "error_description"))
                ?: JsonUtil.asString(JsonUtil.get(res, "error"))
            if (!err.isNullOrEmpty() && name.isEmpty()) {
                lastError = err
                return false to ""
            }
            accountName = name
            avatarUrl = JsonUtil.asString(JsonUtil.get(res, "icon"))
                ?: JsonUtil.asString(JsonUtil.get(res, "avatar"))
                ?: JsonUtil.asString(JsonUtil.get(res, "avatar_url"))
                ?: JsonUtil.asString(JsonUtil.get(res, "portrait")) ?: ""
            lastError = ""
            val display = name.ifEmpty { "迅雷用户" }
            true to display
        } catch (ex: Exception) {
            val msg = ex.message ?: ""
            if (msg.contains("captcha", true) || msg.contains("验证码")) {
                // 验证码失败不等于令牌失效，改用列根目录判定
                try {
                    listOwnDir("")
                    lastError = ""
                    if (accountName.isEmpty()) accountName = "迅雷用户"
                    return true to accountName
                } catch (_: Exception) {
                    lastError = "验证码申请失败，且列目录也不通"
                    return false to ""
                }
            }
            lastError = msg
            false to ""
        }
    }

    override suspend fun listOwnDir(parentId: String): List<QuarkFileEntry> {
        if (panToken.isEmpty()) throw PanApiException("迅雷云盘未登录：缺少 pan_token。")
        val result = mutableListOf<QuarkFileEntry>()
        var offset = 0L
        var pageToken = ""
        for (page in 0 until 200) {
            val query = fileQuery().toMutableMap()
            query["parent_id"] = if (parentId.isEmpty() || parentId == "0") "" else parentId
            query["limit"] = XunleiConstants.PAGE_SIZE.toString()
            query["with_audit"] = "true"
            query["filters"] = XunleiConstants.NOT_TRASHED_FILTER
            if (pageToken.isNotEmpty()) query["page_token"] = pageToken
            else query["offset"] = offset.toString()

            val res = getJson(XunleiConstants.API_BASE + "/drive/v1/files", query)
            val files = JsonUtil.arr(JsonUtil.get(res, "files")) ?: JsonUtil.arr(JsonUtil.get(res, "list"))
            if (files == null) {
                if (page == 0) {
                    val msg = JsonUtil.asString(JsonUtil.get(res, "error_description"))
                        ?: JsonUtil.asString(JsonUtil.get(res, "message")) ?: "未返回文件列表"
                    throw PanApiException("迅雷云盘列目录失败：$msg")
                }
                break
            }
            for (i in 0 until files.length()) {
                val e = normalizeEntry(files.opt(i))
                result.add(QuarkFileEntry(fid = e.fid, name = e.name, size = e.size, isDir = e.isDir))
            }
            val next = JsonUtil.asString(JsonUtil.get(res, "next_page_token")) ?: ""
            if (next.isNotEmpty()) {
                pageToken = next
                continue
            }
            if (files.length() < XunleiConstants.PAGE_SIZE) break
            pageToken = ""
            offset += files.length()
        }
        return result
    }

    override suspend fun getSpace(): PanSpaceInfo {
        return try {
            if (panToken.isEmpty()) return PanSpaceInfo()
            val res = getJson(XunleiConstants.API_BASE + "/drive/v1/about", fileQuery())
            var total = JsonUtil.asLong(JsonUtil.getPath(res, "quota", "limit"))
            var used = JsonUtil.asLong(JsonUtil.getPath(res, "quota", "usage"))
            if (total <= 0) total = JsonUtil.asLong(JsonUtil.get(res, "space"))
            if (used <= 0) used = JsonUtil.asLong(JsonUtil.get(res, "space_used"))
            PanSpaceInfo(total, used)
        } catch (ex: Exception) {
            lastError = "容量获取失败：${ex.message}"
            PanSpaceInfo()
        }
    }

    // ---------------- 删除 / 清理 ----------------

    private suspend fun batchDelete(ids: List<String>) {
        if (ids.isEmpty()) return
        val body = JSONObject().put("ids", JSONArray(ids)).put("space", "")
        postJson(XunleiConstants.BATCH_DELETE_PATH, body)
    }

    override suspend fun deleteFiles(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        if (panToken.isEmpty()) throw PanApiException("迅雷云盘未登录：缺少 pan_token。")
        batchDelete(fileIds)
    }

    override suspend fun cleanupStored(storedIds: List<String>) {
        if (storedIds.isEmpty()) return
        try {
            batchDelete(storedIds)
        } catch (ex: Exception) {
            lastError = "清理转存临时文件失败：${ex.message}"
        }
    }

    override suspend fun probeShare(shareRef: PanShareRef): ShareProbeResult {
        if (shareRef.shareId.isEmpty())
            return ShareProbeResult(ShareProbeStatus.Unknown, "分享 ID 为空")
        return try {
            val query = mapOf(
                "share_id" to shareRef.shareId,
                "pass_code" to shareRef.passcode,
                "limit" to "1", "page_token" to "",
                XunleiConstants.DEVICE_ID_PARAM to deviceId,
                XunleiConstants.CLIENT_ID_PARAM to resolveClientId()
            )
            val res = getJson(XunleiConstants.API_BASE + XunleiConstants.SHARE_ROOT_PATH, query)
            val status = JsonUtil.asString(JsonUtil.get(res, "share_status")) ?: ""
            when {
                status == "PASS_CODE_ERROR" ->
                    ShareProbeResult(ShareProbeStatus.Invalid, "提取码不对")
                status == "PASS_CODE_EMPTY" || status == "PASS_CODE_NEED" ->
                    ShareProbeResult(ShareProbeStatus.Unknown, "需要提取码才能判断")
                else -> ShareProbeResult(ShareProbeStatus.Alive)
            }
        } catch (ex: PanApiException) {
            ShareProbeClassifier.fromApiException(ex, "迅雷云盘")
        } catch (_: Exception) {
            ShareProbeResult(ShareProbeStatus.Unknown, "网络没通，暂时判断不了")
        }
    }

    // ---------------- HTTP ----------------

    private fun fileQuery(): Map<String, String> = mapOf(
        XunleiConstants.DEVICE_ID_PARAM to deviceId,
        XunleiConstants.CLIENT_ID_PARAM to resolveClientId()
    )

    private fun fileDetailQuery(): Map<String, String> {
        val q = fileQuery().toMutableMap()
        q["_magic"] = "2021"
        q["usage"] = "PLAY"
        q["thumbnail_size"] = "SIZE_LARGE"
        q["with"] = "[\"hdr10\",\"subtitle_files\",\"task\",\"public_share_tag\"]"
        return q
    }

    private suspend fun getJson(url: String, query: Map<String, String>): Any? =
        sendWithCaptcha(url, query, "GET", null)

    private suspend fun postJson(path: String, body: JSONObject): Any? =
        sendWithCaptcha(XunleiConstants.API_BASE + path, null, "POST", body.toString())

    private suspend fun sendWithCaptcha(
        url: String, query: Map<String, String>?, method: String, jsonBody: String?
    ): Any? {
        val full = buildUrl(url, query)

        // 令牌过期（401 / invalid token）时先静默续期再重放一次：
        // 迅雷 access_token 约两小时寿命，续期成功用户完全无感，不该逼他重新登录。
        val first = try {
            sendOnce(full, method, jsonBody)
        } catch (ex: PanApiException) {
            if (!looksExpired(ex) || !renewCredential()) throw ex
            sendOnce(full, method, jsonBody)
        }
        if (!first.needsCaptcha) return first.payload

        // 自动申请 captcha：action 必须与网页一致（小写方法 + 完整路径）
        val action = method.lowercase() + ":" + urlPathOf(url)
        val fresh = initCaptcha(action)
        if (fresh.isEmpty()) {
            throw PanApiException("迅雷云盘要求验证码，但自动申请 captcha_token 失败（$lastCaptchaError）")
        }
        captchaToken = fresh
        persistCaptcha(fresh)
        val second = sendOnce(full, method, jsonBody)
        if (!second.needsCaptcha) return second.payload
        com.gezi.downloader.util.LogStore.w(
            "Xunlei", "验证码重试仍失败：action=$action ${second.errorText.take(160)}"
        )
        throw PanApiException("迅雷云盘验证码刷新后仍失败")
    }

    /** 判断异常是不是「令牌过期/无效」，只有这类才值得续期重试。 */
    private fun looksExpired(ex: PanApiException): Boolean {
        val status = ex.httpStatus ?: 0
        if (status == 401 || status == 403) return true
        val text = ex.message ?: ""
        val keys = listOf("invalid_token", "token_expired", "expired", "登录态失效", "unauthorized")
        return keys.any { text.contains(it, ignoreCase = true) }
    }

    /**
     * 用 refresh_token 换新令牌并就地替换；成功后写回账号库，
     * 否则进程重启又会拿着已经轮换掉的旧 refresh_token 去刷新（必然 invalid_grant）。
     */
    private suspend fun renewCredential(): Boolean {
        if (renewTried || refreshToken.isEmpty()) return false
        renewTried = true
        val oldAccess = panToken
        val old = XunleiAuth.Cred(panToken, refreshToken, sub, deviceId, captchaToken)
        val fresh = XunleiAuth.renew(old) ?: run {
            com.gezi.downloader.util.LogStore.w("Xunlei", "自动续期失败，需要重新登录")
            return false
        }
        panToken = fresh.access
        refreshToken = fresh.refresh
        if (fresh.sub.isNotEmpty()) sub = fresh.sub
        lastError = ""
        com.gezi.downloader.util.LogStore.i("Xunlei", "令牌已自动续期")
        persistRenewed(oldAccess, fresh)
        return true
    }

    /**
     * 把新换到的 captcha 写回账号库（限流：最多 5 分钟一次）。
     *
     * 这枚 token 是链式续期的种子，网页登录抓到的那枚迟早会过时效；
     * 不写回的话，进程重启后只能用很久以前的种子去换，成功率会掉。
     */
    private fun persistCaptcha(token: String) {
        if (token.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastCaptchaPersist < 5 * 60_000L) return
        lastCaptchaPersist = now
        try {
            val store = com.gezi.downloader.AppContext.accountStore
            val account = store.byKind(kind) ?: return
            val stored = XunleiAuth.parse(account.credential)
            if (stored.access != panToken) return
            store.save(account.copy(credential = stored.copy(captcha = token, deviceId = deviceId).toRecord()))
        } catch (e: Exception) {
            com.gezi.downloader.util.LogStore.w("Xunlei", "captcha 落盘失败：${e.message}")
        }
    }

    /** 只覆盖「当前账号」，且必须确认库里那条确实是本次用的旧令牌，避免串账号。 */
    private fun persistRenewed(oldAccess: String, fresh: XunleiAuth.Cred) {
        try {
            val store = com.gezi.downloader.AppContext.accountStore
            val account = store.byKind(kind) ?: return
            val stored = XunleiAuth.parse(account.credential)
            if (stored.access != oldAccess) return
            store.save(account.copy(credential = fresh.toRecord()))
        } catch (e: Exception) {
            com.gezi.downloader.util.LogStore.w("Xunlei", "续期结果落盘失败：${e.message}")
        }
    }

    private data class SendOutcome(val payload: Any?, val needsCaptcha: Boolean, val errorText: String = "")

    private suspend fun sendOnce(full: String, method: String, jsonBody: String?): SendOutcome {
        val headers = mutableMapOf(
            "User-Agent" to XunleiConstants.API_UA,
            "Accept" to "application/json, text/plain, */*",
            "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
            "Referer" to XunleiConstants.REFERER,
            "Origin" to XunleiConstants.ORIGIN,
            "Cache-Control" to "no-cache"
        )
        if (deviceId.isNotEmpty()) headers["X-Device-Id"] = deviceId
        // 网页自己每个 pan 请求都带 x-client-id；缺了服务端按「未知客户端」处理
        headers["X-Client-Id"] = resolveClientId()
        headers["X-Client-Version"] = XunleiConstants.CLIENT_VERSION
        if (panToken.isNotEmpty()) headers[XunleiConstants.AUTHORIZATION_HEADER] = "Bearer $panToken"
        if (captchaToken.isNotEmpty()) headers[XunleiConstants.CAPTCHA_TOKEN_HEADER] = captchaToken

        val resp = try {
            HttpClient.request(method, full, headers, jsonBody, 60, maxAttempts = 3)
        } catch (ex: PanApiException) {
            throw ex
        } catch (ex: Exception) {
            throw PanApiException("网络请求失败：${ex.message}")
        }

        val obj = JsonUtil.parse(resp.body)
        val err = JsonUtil.asString(JsonUtil.get(obj, "error")) ?: ""
        if (err == "captcha_required" || err == "captcha_invalid") {
            return SendOutcome(null, true, resp.body)
        }
        if (resp.status !in 200..299) {
            // 只记错误字段，不回吐整段响应（里面可能有令牌）；排查 400 时这段是关键线索
            val detail = listOf("error", "error_description", "detail")
                .mapNotNull { JsonUtil.asString(JsonUtil.get(obj, it))?.takeIf { s -> s.isNotEmpty() } }
                .joinToString(" / ")
            com.gezi.downloader.util.LogStore.w(
                "Xunlei", "HTTP ${resp.status} ${urlPathOf(full)}：${detail.ifEmpty { resp.body.take(160) }}"
            )
            throw PanApiException("迅雷云盘接口返回 HTTP ${resp.status}", httpStatus = resp.status)
        }
        if (obj == null) throw PanApiException("迅雷云盘接口返回无法解析")
        return SendOutcome(obj, false)
    }

    /**
     * 申请当前动作专用的 captcha_token。
     *
     * 2026-12 实测的协议（对照 pan.xunlei.com 网页自己的请求）：
     * - body 只要四个字段：client_id / action / device_id / captcha_token；
     *   `action` 是 **小写方法 + 完整路径**（如 `get:/drive/v1/files`），
     *   `captcha_token` 填**当前那枚**——服务端会链式换新，这就是续期方式；
     * - **不要**带 `meta.captcha_sign`：老的「10 个盐逐轮 md5」算法已经失效，
     *   带上必然 `invalid captcha_sign`；不带反而正常返回；
     * - 头要网页形态（`Content-Type: text/plain` + Origin/Referer），
     *   client_id 用**令牌的 aud**（不是安卓客户端的 Xp6vsxz…，两套不通用）。
     *
     * 每一枚 captcha 只对签发时的 action 有效，换接口必须重新申请，
     * 所以这里按 action 逐个换，而不是"申请一次到处用"。
     */
    private suspend fun initCaptcha(action: String): String {
        lastCaptchaError = ""
        return try {
            val body = JSONObject()
                .put("client_id", resolveClientId())
                .put("action", action)
                .put("device_id", deviceId)
                .put("captcha_token", captchaToken)

            val headers = mapOf(
                "User-Agent" to XunleiConstants.API_UA,
                "Accept" to "application/json, text/plain, */*",
                "Content-Type" to "text/plain;charset=UTF-8",
                "Origin" to XunleiConstants.ORIGIN,
                "Referer" to XunleiConstants.REFERER
            )
            val resp = HttpClient.request("POST", XunleiConstants.AUTH_BASE + "/v1/shield/captcha/init",
                headers, body.toString(), 30, maxAttempts = 1)
            if (resp.status !in 200..299) {
                lastCaptchaError = "HTTP ${resp.status}"
                return ""
            }
            val obj = JsonUtil.parse(resp.body)
            val token = JsonUtil.asString(JsonUtil.get(obj, "captcha_token")) ?: ""
            if (token.isEmpty()) lastCaptchaError = "服务端没有返回 captcha_token"
            token
        } catch (ex: Exception) {
            lastCaptchaError = ex.message ?: "未知错误"
            ""
        }
    }

    private fun resolveUserId(): String {
        if (userId.isNotEmpty()) return userId
        return try {
            val obj = decodeJwtPayload(panToken)
            userId = JsonUtil.asString(JsonUtil.get(obj, "sub"))
                ?: JsonUtil.asString(JsonUtil.get(obj, "user_id")) ?: ""
            userId
        } catch (_: Exception) {
            ""
        }
    }

    private fun resolveClientId(): String {
        if (clientId.isNotEmpty()) return clientId
        return try {
            val obj = decodeJwtPayload(panToken)
            var aud = JsonUtil.asString(JsonUtil.get(obj, "aud"))
            if (aud.isNullOrEmpty()) {
                val arr = JsonUtil.arr(JsonUtil.get(obj, "aud"))
                if (arr != null && arr.length() > 0) aud = JsonUtil.asString(arr.opt(0))
            }
            clientId = aud ?: XunleiConstants.CLIENT_ID
            clientId
        } catch (_: Exception) {
            clientId = XunleiConstants.CLIENT_ID
            clientId
        }
    }

    private fun decodeJwtPayload(token: String): Any? {
        val d1 = token.indexOf('.')
        if (d1 < 0) return null
        val d2 = token.indexOf('.', d1 + 1)
        if (d2 < 0) return null
        var payload = token.substring(d1 + 1, d2).replace('-', '+').replace('_', '/')
        val pad = payload.length % 4
        if (pad == 2) payload += "==" else if (pad == 3) payload += "="
        val json = String(Base64.getDecoder().decode(payload), Charsets.UTF_8)
        return JsonUtil.parse(json)
    }

    private fun buildUrl(baseUrl: String, query: Map<String, String>?): String {
        if (query.isNullOrEmpty()) return baseUrl
        val sb = StringBuilder(baseUrl)
        var sep = if (baseUrl.contains('?')) '&' else '?'
        for ((k, v) in query) {
            if (v.isEmpty()) continue
            sb.append(sep).append(URLEncoder.encode(k, "UTF-8"))
                .append('=').append(URLEncoder.encode(v, "UTF-8"))
            sep = '&'
        }
        return sb.toString()
    }

    private fun urlPathOf(url: String): String {
        return try {
            val i = url.indexOf("://")
            var u = if (i >= 0) {
                val slash = url.indexOf('/', i + 3)
                if (slash < 0) "/" else url.substring(slash)
            } else url
            val q = u.indexOf('?')
            if (q >= 0) u = u.substring(0, q)
            u
        } catch (_: Exception) {
            "/"
        }
    }

    private fun normalizeEntry(it: Any?): PanFileEntry {
        val d = JsonUtil.obj(it) ?: return PanFileEntry()
        val kind = JsonUtil.asString(JsonUtil.get(d, "kind")) ?: ""
        return PanFileEntry(
            fid = JsonUtil.asString(JsonUtil.get(d, "id"))
                ?: JsonUtil.asString(JsonUtil.get(d, "file_id")) ?: "",
            name = JsonUtil.asString(JsonUtil.get(d, "name")) ?: "",
            size = JsonUtil.asLong(JsonUtil.get(d, "size")),
            isDir = kind.equals("drive#folder", true) || kind.equals("folder", true),
            token = JsonUtil.asString(JsonUtil.get(d, "id")) ?: "",
            md5 = JsonUtil.asString(JsonUtil.get(d, "hash")) ?: "",
            directUrl = JsonUtil.asString(JsonUtil.get(d, "web_content_link"))
                ?: JsonUtil.asString(JsonUtil.getPath(d, "link", "url")) ?: ""
        )
    }
}
