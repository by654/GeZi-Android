package com.gezi.downloader.pan

import com.gezi.downloader.core.*
import org.json.JSONArray
import org.json.JSONObject

/**
 * 夸克 / UC 网页端公开接口客户端。两者同属 ucpro 后端，仅域名、pr、UA 不同。
 */
class QuarkClient(
    private var cookie: String,
    val kind: PanKind = PanKind.Quark
) {
    private val uc = kind == PanKind.Uc
    private val apiBase = if (uc) UcConstants.API_BASE else QuarkConstants.API_BASE
    private val pr = if (uc) UcConstants.PR else "ucpro"
    private val accountUrl = if (uc) UcConstants.ACCOUNT_INFO_URL else QuarkConstants.ACCOUNT_URL
    private val profile = PanClientProfile.forKind(kind)

    var loginState: LoginState = LoginState.Unknown("尚未校验登录态")
        private set
    var avatarUrl: String = ""
        private set
    private var accountSig: String = ""

    val cookieStr: String get() = cookie

    val hasLoginCredential: Boolean
        get() = parseCookies(cookie).let {
            !it["__pus"].isNullOrEmpty() || !it["__puus"].isNullOrEmpty()
        }

    // ---------------- Cookie ----------------

    private fun parseCookies(s: String): Map<String, String> {
        val d = linkedMapOf<String, String>()
        if (s.isEmpty()) return d
        for (part in s.split(";")) {
            val p = part.trim()
            if (p.isEmpty()) continue
            val eq = p.indexOf('=')
            if (eq <= 0) continue
            val k = p.substring(0, eq).trim()
            val v = p.substring(eq + 1).trim()
            if (k.isNotEmpty()) d[k] = v
        }
        return d
    }

    private fun setCookie(name: String, value: String) {
        val map = parseCookies(cookie).toMutableMap()
        map[name] = value
        cookie = map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun stripCookie(name: String): String {
        val parts = mutableListOf<String>()
        for (raw in cookie.split(";")) {
            val p = raw.trim()
            if (p.isEmpty()) continue
            if (p.startsWith("$name=", ignoreCase = true)) continue
            parts.add(p)
        }
        return parts.joinToString("; ")
    }

    // ---------------- 请求头 ----------------

    private fun downloadQuery(vararg extra: String): MutableMap<String, String> {
        val d = profile.query.toMutableMap()
        var i = 0
        while (i + 1 < extra.size) {
            if (extra[i + 1] == null) d.remove(extra[i]) else d[extra[i]] = extra[i + 1]
            i += 2
        }
        return d
    }

    private fun baseHeaders(url: String, api: Boolean = true): MutableMap<String, String> {
        val d = mutableMapOf<String, String>()
        val isUcWeb = url.contains("drive.uc.cn", ignoreCase = true)
        val ua = if (isUcWeb && api) UcConstants.WEB_UA else profile.apiUserAgent
        d["User-Agent"] = ua
        d["Accept"] = if (api) "application/json, text/plain, */*"
        else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        d["Referer"] = profile.referer
        d["Origin"] = profile.origin
        d["DNT"] = "1"
        d["Connection"] = "keep-alive"
        for ((k, v) in profile.commonHeaders) {
            if (k in profile.forbiddenHeaders) continue
            if (isUcWeb && k.equals("Sec-Ch-Ua", true)) continue
            d[k] = v
        }
        if (cookie.isNotEmpty()) d["Cookie"] = cookie
        return d
    }

    // ---------------- 请求 ----------------

    private fun buildUrl(url: String, query: Map<String, String>?): String {
        if (query.isNullOrEmpty()) return url
        val sb = StringBuilder(url)
        var sep = if (url.contains('?')) '&' else '?'
        for ((k, v) in query) {
            sb.append(sep).append(java.net.URLEncoder.encode(k, "UTF-8"))
                .append('=').append(java.net.URLEncoder.encode(v ?: "", "UTF-8"))
            sep = '&'
        }
        return sb.toString()
    }

    private suspend fun request(
        method: String,
        url: String,
        query: Map<String, String>? = null,
        body: JSONObject? = null,
        timeoutSeconds: Int = 30,
        maxAuthRetry: Int = 1
    ): Any? {
        var authRetry = 0
        while (true) {
            try {
                return requestCore(method, url, query, body, timeoutSeconds)
            } catch (ex: PanApiException) {
                // 403 也要刷新 __puus：转存等"写"接口对 __puus 的新鲜度比读取更敏感，
                // 旧值会让 download 仍可用、sharepage/save 直接 403。
                if ((ex.httpStatus == 401 || ex.httpStatus == 412 || ex.httpStatus == 403) &&
                    authRetry < maxAuthRetry
                ) {
                    authRetry++
                    kotlinx.coroutines.delay((2000 + (0..2000).random()).toLong())
                    refreshPuus()
                    if (!quickValidate()) {
                        throw PanApiException(
                            when (ex.httpStatus) {
                                401 -> "登录态已失效(401)，请重新登录"
                                403 -> "访问被拒绝(403)，登录态可能已失效，请重新登录"
                                else -> "请求被拦截(412)，登录态可能已失效，请重新登录"
                            },
                            ex.code, ex.status, ex.httpStatus
                        )
                    }
                    continue
                }
                throw ex
            }
        }
    }

    private suspend fun requestCore(
        method: String,
        url: String,
        query: Map<String, String>?,
        body: JSONObject?,
        timeoutSeconds: Int
    ): Any? {
        val full = buildUrl(url, query)
        val headers = baseHeaders(full)
        val bodyStr = body?.toString()
        val resp = HttpClient.request(method, full, headers, bodyStr, timeoutSeconds)

        // 合并 Set-Cookie
        for ((k, v) in resp.setCookies) setCookie(k, v)

        if (resp.status !in 200..299) {
            // 带上响应体摘要：403/412 时服务端会给出具体原因，光看状态码没法排查
            val detail = resp.body.replace("\n", " ").replace("\r", " ").take(300)
            val msg = (authHint(resp.status) ?: "HTTP ${resp.status}") +
                if (detail.isNotEmpty()) " · $detail" else ""
            throw PanApiException(msg, httpStatus = resp.status)
        }
        val parsed = JsonUtil.parse(resp.body)
        return parsed ?: throw PanApiException("HTTP ${resp.status}（响应解析失败）", httpStatus = resp.status)
    }

    private suspend fun quickValidate(): Boolean {
        return try {
            requestCore("GET", accountUrl, mapOf("fr" to "pc", "platform" to "pc"), null, 10)
            true
        } catch (ex: PanApiException) {
            if (ex.httpStatus == 401 || ex.httpStatus == 412) false else {
                // 网络波动时交叉验证
                try {
                    requestCore("GET", "$apiBase/1/clouddrive/file/sort",
                        mapOf("pr" to pr, "fr" to "pc", "pdir_fid" to "0", "_page" to "1", "_size" to "1"), null, 10)
                    true
                } catch (ex2: PanApiException) {
                    !(ex2.httpStatus == 401 || ex2.httpStatus == 412)
                } catch (_: Exception) {
                    true
                }
            }
        }
    }

    private fun authHint(code: Int): String? = when (code) {
        401 -> "登录态已失效(401)，请重新登录"
        403 -> "访问被拒绝(403)，可能是登录态失效或该操作需要更高权限"
        412 -> "请求被拦截(412)，请稍后重试；若持续出现请重新登录"
        429 -> "请求过于频繁(429)，已自动退避，请稍后再试"
        else -> null
    }

    // ---------------- 响应校验 ----------------

    private fun check(res: Any?, what: String = "接口"): Any? {
        val d = JsonUtil.obj(res)
        if (d != null) {
            val status = JsonUtil.asLong(JsonUtil.get(d, "status"))
            val code = JsonUtil.asLong(JsonUtil.get(d, "code"))
            if (status == 200L && code == 0L) return res
            var msg = JsonUtil.asString(JsonUtil.get(d, "message")) ?: ""
            if (msg.isEmpty()) msg = d.toString()
            if (msg.length > 200) msg = msg.substring(0, 200)
            val c = JsonUtil.get(d, "code")
            val st = JsonUtil.get(d, "status")
            if (code == QuarkConstants.Code.PASSCODE_REQUIRED || msg.contains("提取码")) {
                val data = JsonUtil.obj(JsonUtil.get(d, "data"))
                val title = JsonUtil.asString(JsonUtil.get(data, "title")) ?: ""
                throw PasscodeRequiredException("该分享需要提取码", title, code, status)
            }
            if (msg.contains("user NOT real name"))
                throw PanApiException("账号未实名无法分享，请前往夸克官方进行实名", code, status)
            if (isCapacityMessage(msg) || isCapacityCode(code))
                throw PanApiException("网盘容量不足，无法完成转存（请清理网盘空间或减少选择文件）", code, status)
            throw PanApiException("[$what] $msg", code, status)
        }
        throw PanApiException("[$what] 接口返回异常")
    }

    private fun isCapacityMessage(msg: String): Boolean {
        val m = msg.lowercase()
        return msg.contains("容量") || m.contains("capacity") || m.contains("storage is full") ||
            m.contains("not enough space") || m.contains("space limit")
    }

    private fun isCapacityCode(code: Long): Boolean =
        code == QuarkConstants.Code.SHARE_SAVE_CAPACITY_INSUFFICIENT ||
            code == QuarkConstants.Code.SHARE_SAVE_CAPACITY_INSUFFICIENT_ALT ||
            code == QuarkConstants.Code.CAPACITY_INSUFFICIENT

    // ---------------- 账号 ----------------

    suspend fun validate(): Pair<Boolean, String> {
        loginState = LoginState.Unknown("正在校验登录态")

        val first = tryAccountInfo()
        if (first != null) {
            loginState = LoginState.Ok(first)
            return true to first
        }

        if (refreshPuus()) {
            val second = tryAccountInfo()
            if (second != null) {
                loginState = LoginState.Ok(second)
                return true to second
            }
        }

        return try {
            listDir("0", 1)
            loginState = LoginState.Ok("已登录用户")
            true to "已登录用户"
        } catch (ex: PanApiException) {
            loginState = classify(ex)
            false to ex.message.orEmpty()
        }
    }

    private suspend fun tryAccountInfo(): String? {
        return try {
            val res = request("GET", accountUrl, mapOf("fr" to "pc", "platform" to "pc"))
            val data = JsonUtil.obj(JsonUtil.get(JsonUtil.obj(res), "data"))
            if (data == null || data.length() == 0) return null
            val nick = JsonUtil.asString(JsonUtil.get(data, "nickname")) ?: "已登录用户"
            val sig = JsonUtil.asString(JsonUtil.get(data, "id"))
                ?: JsonUtil.asString(JsonUtil.get(data, "account_id"))
                ?: JsonUtil.asString(JsonUtil.get(data, "uid"))
                ?: JsonUtil.asString(JsonUtil.get(data, "user_id"))
                ?: nick
            accountSig = sig
            pickAvatarUrl(data)?.let { avatarUrl = it }
            nick
        } catch (_: Exception) {
            null
        }
    }

    private fun pickAvatarUrl(data: JSONObject): String? {
        val keys = arrayOf(
            "avatarUri", "avatar_uri", "avatar", "avatar_url", "avatarUrl", "avatarurl",
            "headimg", "head_img", "headimgurl", "head_url", "headimg_url",
            "pic", "pic_url", "picurl", "icon", "icon_url"
        )
        for (k in keys) {
            val v = JsonUtil.asString(JsonUtil.get(data, k))
            if (!v.isNullOrEmpty() && v.startsWith("http")) return v
        }
        return null
    }

    suspend fun getCapacity(): Pair<Long, Long> {
        return try {
            val res = request("GET", "$apiBase/1/clouddrive/member", mapOf("pr" to pr, "fr" to "pc"))
            check(res, "查询网盘容量")
            val data = JsonUtil.obj(JsonUtil.get(JsonUtil.obj(res), "data"))
            val total = pick(data, "total_capacity", "secret_total_capacity", "total")
            val used = pick(data, "use_capacity", "secret_use_capacity", "used_capacity", "used")
            if (total > 0) total to used else 0L to 0L
        } catch (_: Exception) {
            0L to 0L
        }
    }

    private fun pick(data: JSONObject?, vararg keys: String): Long {
        if (data == null) return 0
        for (k in keys) {
            val n = JsonUtil.asLong(JsonUtil.get(data, k))
            if (n > 0) return n
        }
        return 0
    }

    // ---------------- 分享 ----------------

    suspend fun getStoken(pwdId: String, passcode: String = ""): String {
        val res = request(
            "POST", "$apiBase/1/clouddrive/share/sharepage/token",
            mapOf("pr" to pr, "fr" to "pc"),
            JSONObject().put("pwd_id", pwdId).put("passcode", passcode)
        )
        check(res, "获取分享凭证")
        return JsonUtil.asString(JsonUtil.getPath(res, "data", "stoken")) ?: ""
    }

    suspend fun shareDetail(pwdId: String, stoken: String, pdirFid: String): List<QuarkFileEntry> {
        val merged = mutableListOf<QuarkFileEntry>()
        var page = 1
        while (page <= 200) {
            val query = mapOf(
                "pr" to pr, "fr" to "pc",
                "pwd_id" to pwdId, "stoken" to stoken, "pdir_fid" to pdirFid,
                "force" to "0", "_page" to page.toString(), "_size" to "50",
                "_fetch_banner" to "0", "_fetch_share" to "0", "_fetch_total" to "1",
                "_sort" to "file_type:asc,updated_at:desc",
                "ver" to "2", "fetch_share_full_path" to "0"
            )
            val res = request("GET", "$apiBase/1/clouddrive/share/sharepage/detail", query)
            check(res, "读取分享列表")
            val dataNode = JsonUtil.obj(JsonUtil.get(JsonUtil.obj(res), "data"))
            val list = JsonUtil.arr(JsonUtil.get(dataNode, "list"))
            var added = 0
            if (list != null) {
                for (i in 0 until list.length()) {
                    merged.add(normalize(list.opt(i), share = true))
                    added++
                }
            }
            val total = JsonUtil.asLong(JsonUtil.get(JsonUtil.obj(JsonUtil.get(JsonUtil.obj(res), "metadata")), "_total"))
            if (added == 0 || (total > 0 && merged.size >= total)) break
            page++
        }
        return merged
    }

    /** UC 分享列表走 POST /share/sharepage/v2/detail。 */
    suspend fun shareDetailV2(pwdId: String, stoken: String, pdirFid: String): List<QuarkFileEntry> {
        val merged = mutableListOf<QuarkFileEntry>()
        var page = 1
        while (page <= 200) {
            val query = mapOf(
                "pr" to pr, "fr" to "pc",
                "pwd_id" to pwdId, "stoken" to stoken,
                "pdir_fid" to pdirFid.ifEmpty { "0" },
                "force" to "0", "_page" to page.toString(),
                "_size" to UcConstants.PAGE_SIZE.toString(),
                "_fetch_banner" to "0", "_fetch_share" to "0", "_fetch_total" to "1",
                "_sort" to "file_type:asc,updated_at:desc",
                "ver" to "2", "fetch_share_full_path" to "0"
            )
            val body = JSONObject()
                .put("pwd_id", pwdId).put("stoken", stoken)
                .put("pdir_fid", pdirFid.ifEmpty { "0" })
                .put("force", "0").put("_page", page).put("_size", UcConstants.PAGE_SIZE)
                .put("_fetch_banner", "0").put("_fetch_share", "0").put("_fetch_total", "1")
                .put("_sort", "file_type:asc,updated_at:desc")
                .put("ver", "2").put("fetch_share_full_path", "0")
            val res = request("POST", "$apiBase/1/clouddrive/share/sharepage/v2/detail", query, body)
            check(res, "读取分享列表")
            val list = JsonUtil.arr(JsonUtil.getPath(res, "data", "list"))
            var added = 0
            if (list != null) {
                for (i in 0 until list.length()) {
                    merged.add(normalize(list.opt(i), share = true))
                    added++
                }
            }
            val total = JsonUtil.asLong(JsonUtil.getPath(res, "metadata", "_total"))
            if (added == 0 || (total > 0 && merged.size >= total)) break
            page++
        }
        return merged
    }

    suspend fun listDir(pdirFid: String, maxPages: Int = 40): List<QuarkFileEntry> {
        val merged = mutableListOf<QuarkFileEntry>()
        var page = 1
        while (page <= maxPages) {
            val query = mapOf(
                "pr" to pr, "fr" to "pc", "uc_param_str" to "",
                "pdir_fid" to pdirFid, "_page" to page.toString(), "_size" to "50",
                "_fetch_total" to "1", "_fetch_sub_dirs" to "0",
                "_sort" to "file_type:asc,updated_at:desc",
                "_fetch_full_path" to "0", "fetch_all_file" to "1", "fetch_risk_file_name" to "1"
            )
            val res = request("GET", "$apiBase/1/clouddrive/file/sort", query)
            check(res, "读取网盘列表")
            val list = JsonUtil.arr(JsonUtil.get(JsonUtil.obj(JsonUtil.get(JsonUtil.obj(res), "data")), "list"))
            var added = 0
            if (list != null) {
                for (i in 0 until list.length()) {
                    merged.add(normalize(list.opt(i), share = false))
                    added++
                }
            }
            val total = JsonUtil.asLong(JsonUtil.get(JsonUtil.obj(JsonUtil.get(JsonUtil.obj(res), "metadata")), "_total"))
            if (added == 0 || (total > 0 && merged.size >= total)) break
            page++
        }
        return merged
    }

    suspend fun saveShare(
        fidList: List<String>, tokenList: List<String>,
        toPdirFid: String, pwdId: String, stoken: String
    ): String {
        val query = mapOf(
            "pr" to pr, "fr" to "pc", "uc_param_str" to "", "app" to "clouddrive",
            "__dt" to (60000..300000).random().toString(),
            "__t" to System.currentTimeMillis().toString()
        )
        val body = JSONObject()
            .put("fid_list", JSONArray(fidList))
            .put("fid_token_list", JSONArray(tokenList))
            .put("to_pdir_fid", toPdirFid)
            .put("pwd_id", pwdId)
            .put("stoken", stoken)
            .put("pdir_fid", "0")
            .put("scene", "link")
        val res = request("POST", "$apiBase/1/clouddrive/share/sharepage/save", query, body)
        check(res, "转存")
        val taskId = JsonUtil.asString(JsonUtil.getPath(res, "data", "task_id"))
        if (taskId.isNullOrEmpty()) throw PanApiException("转存接口未返回任务ID")
        return taskId
    }

    suspend fun queryTask(taskId: String, timeoutSeconds: Int = 300): Any? {
        var retry = 0
        val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            val query = mapOf(
                "pr" to pr, "fr" to "pc", "uc_param_str" to "",
                "task_id" to taskId, "retry_index" to retry.toString(),
                "__dt" to (60000..300000).random().toString(),
                "__t" to System.currentTimeMillis().toString()
            )
            val res = request("GET", "$apiBase/1/clouddrive/task", query)
            check(res, "查询转存任务")
            val data = JsonUtil.obj(JsonUtil.get(JsonUtil.obj(res), "data"))
            val status = JsonUtil.asLong(JsonUtil.get(data, "status"))
            if (status == QuarkConstants.Code.TASK_STATUS_SUCCESS) return data

            val failedCode = JsonUtil.asLong(JsonUtil.get(data, "failed_code"))
            if (failedCode != 0L || status < 0) {
                if (failedCode == QuarkConstants.Code.CAPACITY_INSUFFICIENT ||
                    isCapacityCode(failedCode) ||
                    isCapacityMessage(JsonUtil.asString(JsonUtil.get(data, "message")) ?: "")
                ) {
                    throw PanApiException("网盘容量不足，无法完成转存（请清理网盘空间或减少选择文件）", failedCode, status)
                }
                throw PanApiException("转存任务失败（code=$failedCode, status=$status）", failedCode, status)
            }

            retry++
            val backoff = intArrayOf(0, 150, 250, 400, 600, 900)
            val waitMs = if (retry < backoff.size) backoff[retry] else 1500
            kotlinx.coroutines.delay(waitMs.toLong())
        }
        throw PanApiException("转存任务超时")
    }

    suspend fun saveShareAndGetFids(
        fidList: List<String>, tokenList: List<String>,
        toPdirFid: String, pwdId: String, stoken: String
    ): List<String> {
        val taskId = saveShare(fidList, tokenList, toPdirFid, pwdId, stoken)
        val data = queryTask(taskId)
        val fids = mutableListOf<String>()
        val saveAs = JsonUtil.obj(JsonUtil.get(JsonUtil.obj(data), "save_as"))
        val arr = JsonUtil.arr(JsonUtil.get(saveAs, "save_as_top_fids"))
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val f = arr.opt(i)
                if (f is String && f.isNotEmpty()) fids.add(f)
            }
        }
        return fids
    }

    // ---------------- 取直链 ----------------

    suspend fun getDownload(fids: List<String>): List<DownloadLink> {
        val attempts = listOf(
            downloadQuery("uc_param_str", ""),
            downloadQuery("uc_param_str", "", "entry", "ft"),
            downloadQuery("uc_param_str", "", "fr", "android")
        )
        var best: List<DownloadLink>? = null
        var lastErr: String? = null
        var lastRes: Any? = null

        for ((ai, q) in attempts.withIndex()) {
            try {
                val res = request(
                    "POST", "$apiBase/1/clouddrive/file/download", q,
                    JSONObject().put("fids", JSONArray(fids))
                )
                check(res, "获取直链")
                val list = parseDownloadData(JsonUtil.get(JsonUtil.obj(res), "data"))
                if (isUsable(list)) {
                    lastRes = res
                    if (best == null || totalScore(list) > totalScore(best!!)) best = list
                    if (ai == 0 && avgScore(list) >= FAST_PATH_SCORE && freshEnough(list)) return list
                } else {
                    lastRes = res
                }
            } catch (ex: PanApiException) {
                lastErr = ex.message
            }
        }
        if (best != null) return best
        if (lastRes != null) return parseDownloadData(JsonUtil.get(JsonUtil.obj(lastRes), "data"))
        throw PanApiException(lastErr ?: "获取直链失败")
    }

    suspend fun getShareDownload(
        fids: List<String>, tokens: List<String>,
        pwdId: String, stoken: String
    ): List<DownloadLink> {
        val attempts = listOf(
            downloadQuery("entry", "ft"),
            downloadQuery("uc_param_str", ""),
            downloadQuery("uc_param_str", "", "fr", "android")
        )
        var best: List<DownloadLink>? = null
        var lastErr: String? = null
        var lastRes: Any? = null

        for ((ai, q) in attempts.withIndex()) {
            try {
                val body = JSONObject()
                    .put("fids", JSONArray(fids))
                    .put("fids_token", JSONArray(tokens))
                    .put("pwd_id", pwdId)
                    .put("stoken", stoken)
                val res = request("POST", "$apiBase/1/clouddrive/file/download", q, body)
                check(res, "获取分享直链")
                val list = parseDownloadData(JsonUtil.get(JsonUtil.obj(res), "data"))
                if (isUsable(list)) {
                    lastRes = res
                    if (best == null || totalScore(list) > totalScore(best!!)) best = list
                    if (ai == 0 && avgScore(list) >= FAST_PATH_SCORE && freshEnough(list)) return list
                } else {
                    lastRes = res
                }
            } catch (ex: PanApiException) {
                lastErr = ex.message
            }
        }
        if (best != null) return best
        if (lastRes != null) return parseDownloadData(JsonUtil.get(JsonUtil.obj(lastRes), "data"))
        throw PanApiException(lastErr ?: "获取分享直链失败")
    }

    /**
     * 收集多入口的全部直链（对应 Windows 的 GetDownloadCollectAll）：
     * 三个入口往往落在不同 CDN 主机，下载时分流可以绕开单主机限速。
     */
    suspend fun getDownloadCollectAll(fids: List<String>): List<DownloadLink> {
        val attempts = listOf(
            downloadQuery("uc_param_str", ""),
            downloadQuery("uc_param_str", "", "entry", "ft"),
            downloadQuery("uc_param_str", "", "fr", "android")
        )
        val collected = collectLinks(attempts) { q ->
            val body = JSONObject().put("fids", JSONArray(fids))
            request("POST", "$apiBase/1/clouddrive/file/download", q, body)
        }
        return collected.ifEmpty { getDownload(fids) }
    }

    suspend fun getShareDownloadCollectAll(
        fids: List<String>, tokens: List<String>, pwdId: String, stoken: String
    ): List<DownloadLink> {
        val attempts = listOf(
            downloadQuery("entry", "ft"),
            downloadQuery("uc_param_str", ""),
            downloadQuery("uc_param_str", "", "fr", "android")
        )
        val collected = collectLinks(attempts) { q ->
            val body = JSONObject()
                .put("fids", JSONArray(fids))
                .put("fids_token", JSONArray(tokens))
                .put("pwd_id", pwdId)
                .put("stoken", stoken)
            request("POST", "$apiBase/1/clouddrive/file/download", q, body)
        }
        return collected.ifEmpty { getShareDownload(fids, tokens, pwdId, stoken) }
    }

    private suspend fun collectLinks(
        attempts: List<Map<String, String>>,
        call: suspend (Map<String, String>) -> Any?
    ): List<DownloadLink> {
        val all = mutableListOf<DownloadLink>()
        val seen = mutableSetOf<String>()
        for (q in attempts) {
            try {
                val res = call(q)
                check(res, "获取直链")
                for (l in parseDownloadData(JsonUtil.get(JsonUtil.obj(res), "data"))) {
                    if (l.downloadUrl.isEmpty()) continue
                    if (!seen.add(l.downloadUrl)) continue
                    all.add(l)
                    if (all.size >= 24) return all
                }
            } catch (_: Exception) {
            }
        }
        return all
    }

    private val FAST_PATH_SCORE = 130

    private fun avgScore(list: List<DownloadLink>): Double =
        if (list.isEmpty()) -1.0 else totalScore(list).toDouble() / list.size

    private fun totalScore(list: List<DownloadLink>): Long =
        list.sumOf { val s = LinkQuality.score(it.downloadUrl); if (s < 0) 0 else s.toLong() }

    private fun freshEnough(list: List<DownloadLink>): Boolean =
        list.all { LinkQuality.hasAdequateLifetime(it.downloadUrl) }

    private fun isUsable(list: List<DownloadLink>): Boolean =
        list.any { !it.downloadUrl.isNullOrEmpty() && it.downloadUrl.length > 20 }

    private fun parseDownloadData(data: Any?): List<DownloadLink> {
        val result = mutableListOf<DownloadLink>()
        val arr = JsonUtil.arr(data)
        if (arr != null) {
            for (i in 0 until arr.length()) result.add(normalizeDownload(arr.opt(i)))
            return result
        }
        val d = JsonUtil.obj(data)
        if (d != null) {
            val list = JsonUtil.arr(JsonUtil.get(d, "list"))
            if (list != null) {
                for (i in 0 until list.length()) result.add(normalizeDownload(list.opt(i)))
            } else {
                val files = JsonUtil.arr(JsonUtil.get(d, "files"))
                if (files != null) {
                    for (i in 0 until files.length()) result.add(normalizeDownload(files.opt(i)))
                } else {
                    result.add(normalizeDownload(d))
                }
            }
        }
        return result
    }

    private fun normalizeDownload(it: Any?): DownloadLink {
        val d = JsonUtil.obj(it) ?: return DownloadLink()
        return DownloadLink(
            fid = JsonUtil.asString(JsonUtil.get(d, "fid")) ?: "",
            downloadUrl = JsonUtil.asString(JsonUtil.get(d, "download_url")) ?: "",
            name = JsonUtil.asString(JsonUtil.get(d, "file_name")) ?: "",
            size = JsonUtil.asLong(JsonUtil.get(d, "size")),
            md5 = JsonUtil.asString(JsonUtil.get(d, "md5")) ?: JsonUtil.asString(JsonUtil.get(d, "file_md5")) ?: "",
            sha1 = JsonUtil.asString(JsonUtil.get(d, "sha1")) ?: JsonUtil.asString(JsonUtil.get(d, "file_sha1")) ?: "",
            sha256 = JsonUtil.asString(JsonUtil.get(d, "sha256")) ?: JsonUtil.asString(JsonUtil.get(d, "file_sha256")) ?: ""
        )
    }

    // ---------------- 删除 ----------------

    suspend fun delete(fids: List<String>) {
        val res = request(
            "POST", "$apiBase/1/clouddrive/file/delete",
            mapOf("pr" to pr, "fr" to "pc", "uc_param_str" to ""),
            JSONObject().put("action_type", 2).put("filelist", JSONArray(fids)).put("exclude_fids", JSONArray())
        )
        check(res, "删除文件")
    }

    // ---------------- 归一化 ----------------

    private fun normalize(it: Any?, share: Boolean): QuarkFileEntry {
        val d = JsonUtil.obj(it) ?: return QuarkFileEntry()
        return QuarkFileEntry(
            fid = JsonUtil.asString(JsonUtil.get(d, "fid")) ?: "",
            name = JsonUtil.asString(JsonUtil.get(d, "file_name")) ?: "",
            size = JsonUtil.asLong(JsonUtil.get(d, "size")),
            isDir = JsonUtil.asBool(JsonUtil.get(d, "dir")),
            token = if (share) JsonUtil.asString(JsonUtil.get(d, "share_fid_token")) ?: "" else ""
        )
    }

    // ---------------- 续期 ----------------

    private fun classify(ex: PanApiException): LoginState {
        return when (ex.httpStatus) {
            401, 412 -> LoginState.Expired(ex.message.orEmpty())
            else -> LoginState.Unknown(ex.message.orEmpty())
        }
    }

    private var lastEnsureAt = 0L

    /**
     * 取链前确保会话新鲜。
     * __puus 过期后接口仍能返回直链，但该直链在 CDN 侧会直接 412（Tengine Precondition Failed），
     * 因此必须先用 __pus 换一个新的 __puus 再取链。
     */
    suspend fun ensureFreshSession() {
        val now = System.currentTimeMillis()
        if (now - lastEnsureAt < 8 * 60 * 1000L) return
        lastEnsureAt = now
        try {
            refreshPuus()
        } catch (_: Exception) {
        }
    }

    suspend fun refreshPuus(): Boolean {        if (cookie.isEmpty()) return false
        val parsed = parseCookies(cookie)
        val pus = parsed["__pus"] ?: return false
        if (pus.isEmpty()) return false
        val stripped = stripCookie("__puus")
        if (stripped.isEmpty()) return false
        val configUrl = if (uc) UcConstants.CONFIG_URL else QuarkConstants.CONFIG_URL

        return try {
            val headers = baseHeaders(configUrl).toMutableMap()
            headers["Cookie"] = stripped
            val resp = HttpClient.request("GET", configUrl, headers, null, 20, maxAttempts = 2)
            var fresh: String? = null
            for ((k, v) in resp.setCookies) {
                if (k.equals("__puus", true)) fresh = v
                else if (k.equals("__pus", true)) setCookie("__pus", v)
            }
            if (fresh.isNullOrEmpty()) false
            else {
                setCookie("__puus", fresh)
                true
            }
        } catch (_: Exception) {
            false
        }
    }
}
