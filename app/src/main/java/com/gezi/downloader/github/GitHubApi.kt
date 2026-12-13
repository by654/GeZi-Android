package com.gezi.downloader.github

import com.gezi.downloader.core.HttpClient
import com.gezi.downloader.core.JsonUtil
import com.gezi.downloader.core.PanApiException
import org.json.JSONObject

/** 仓库基础信息。 */
data class GitHubRepo(
    val owner: String,
    val name: String,
    val fullName: String,
    val description: String,
    val stars: Int,
    val forks: Int,
    val defaultBranch: String,
    val htmlUrl: String,
    val archived: Boolean
)

/** 一个 Release 附件。 */
data class GitHubAsset(
    val id: Long,
    val name: String,
    val size: Long,
    /** 浏览器直链（会 302 到 objects.githubusercontent.com） */
    val url: String,
    /** 形如 `sha256:abcd…`，GitHub 2025 起为 Release 资产提供 */
    val digest: String,
    val contentType: String,
    val downloadCount: Int
) {
    val sha256: String
        get() = if (digest.startsWith("sha256:", ignoreCase = true)) digest.substring(7) else ""

    val abi: String get() = AbiTag.of(name)

    /** 明显不是手机端的资产（源码包、校验文件、桌面安装包）。 */
    val phoneNoise: Boolean get() = AbiTag.isNoiseForPhone(name)
}

/** 一个版本。 */
data class GitHubRelease(
    val id: Long,
    val tag: String,
    val name: String,
    val body: String,
    val prerelease: Boolean,
    val publishedAt: String,
    val assets: List<GitHubAsset>
) {
    val title: String get() = if (name.isNotEmpty()) name else tag
}

/**
 * GitHub REST API 客户端。
 *
 * 只依赖公开接口，未登录也能用（限额 60 次/小时），
 * 填 Personal Access Token 后限额 5000 次/小时，且能访问私有仓库。
 *
 * 请求顺序：上次成功的基址 → api.github.com → 镜像前置。
 * 之所以要「上次成功的基址」，是因为部分网络下 api.github.com 不可达，
 * 走镜像虽然慢，但至少能拿到数据。
 */
object GitHubApi {

    private const val OFFICIAL = "https://api.github.com"
    private const val UA = "GeZi-Downloader-Android"

    /** 结果缓存：仓库信息与版本列表变动不频繁，5 分钟内复用，省下限额。 */
    private const val TTL_MS = 5 * 60 * 1000L
    private val cache = HashMap<String, Pair<Long, String>>()

    /** 上次成功的基址。 */
    @Volatile
    private var base: String? = null

    fun resetBase() {
        base = null
    }

    fun clearCache() {
        cache.clear()
    }

    private fun headers(token: String): Map<String, String> {
        val h = linkedMapOf(
            "Accept" to "application/vnd.github+json",
            "X-GitHub-Api-Version" to "2022-11-28",
            "User-Agent" to UA
        )
        if (token.isNotBlank()) h["Authorization"] = "Bearer ${token.trim()}"
        return h
    }

    private suspend fun get(path: String, token: String): String {
        val candidates = buildList {
            base?.let { add(it) }
            add(OFFICIAL)
            add("https://ghfast.top/$OFFICIAL")
        }.distinct()

        var last: Exception? = null
        for (b in candidates) {
            val url = b + path
            val hit = cache[url]
            if (hit != null && System.currentTimeMillis() - hit.first < TTL_MS) return hit.second
            try {
                val resp = HttpClient.request("GET", url, headers(token), null, 20, 1)
                when {
                    resp.status in 200..299 -> {
                        base = b
                        cache[url] = System.currentTimeMillis() to resp.body
                        return resp.body
                    }
                    resp.status == 404 -> throw PanApiException(
                        "仓库或版本不存在。私有仓库需要在「GitHub → 设置」里填入 Token。",
                        httpStatus = 404
                    )
                    resp.status == 401 -> throw PanApiException(
                        "Token 无效或已过期，请重新填写。", httpStatus = 401
                    )
                    resp.status == 403 || resp.status == 429 -> {
                        val limited = resp.body.contains("rate limit", true) ||
                            resp.headers.keys.any { it.equals("X-RateLimit-Remaining", true) }
                        throw PanApiException(
                            if (limited)
                                "GitHub API 限额已用尽（未登录 60 次/小时）。填入 Personal Access Token 可提升到 5000 次/小时。"
                            else "GitHub 拒绝了这次请求（HTTP ${resp.status}）。",
                            httpStatus = resp.status
                        )
                    }
                    else -> last = PanApiException("GitHub 接口返回 HTTP ${resp.status}")
                }
            } catch (e: PanApiException) {
                val code = e.httpStatus
                if (code == 401 || code == 403 || code == 404 || code == 429) throw e
                last = e
            } catch (e: Exception) {
                last = e
            }
        }
        throw PanApiException("连不上 GitHub API（${last?.message ?: "网络不可达"}）。可尝试在设置里换用加速节点。")
    }

    suspend fun repo(owner: String, name: String, token: String): GitHubRepo {
        val o = JsonUtil.obj(JsonUtil.parse(get("/repos/$owner/$name", token)))
            ?: throw PanApiException("GitHub 返回内容无法解析")
        return GitHubRepo(
            owner = JsonUtil.asString(JsonUtil.getPath(o, "owner", "login")) ?: owner,
            name = JsonUtil.asString(JsonUtil.get(o, "name")) ?: name,
            fullName = JsonUtil.asString(JsonUtil.get(o, "full_name")) ?: "$owner/$name",
            description = JsonUtil.asString(JsonUtil.get(o, "description")) ?: "",
            stars = JsonUtil.asInt(JsonUtil.get(o, "stargazers_count")),
            forks = JsonUtil.asInt(JsonUtil.get(o, "forks_count")),
            defaultBranch = JsonUtil.asString(JsonUtil.get(o, "default_branch")) ?: "main",
            htmlUrl = JsonUtil.asString(JsonUtil.get(o, "html_url")) ?: "https://github.com/$owner/$name",
            archived = JsonUtil.asBool(JsonUtil.get(o, "archived"))
        )
    }

    /** 版本列表（含预发布），按发布时间倒序。 */
    suspend fun releases(owner: String, name: String, token: String, perPage: Int = 20): List<GitHubRelease> {
        val arr = JsonUtil.arr(JsonUtil.parse(get("/repos/$owner/$name/releases?per_page=$perPage", token)))
            ?: return emptyList()
        val out = ArrayList<GitHubRelease>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(parseRelease(o, owner, name, token))
        }
        return out
    }

    /** 按 tag 取单个版本。 */
    suspend fun releaseByTag(owner: String, name: String, tag: String, token: String): GitHubRelease? {
        val o = JsonUtil.obj(JsonUtil.parse(get("/repos/$owner/$name/releases/tags/$tag", token)))
            ?: return null
        return parseRelease(o, owner, name, token)
    }

    /** 最新正式版；仓库没有任何 Release 时返回 null。 */
    suspend fun latest(owner: String, name: String, token: String): GitHubRelease? {
        return try {
            val o = JsonUtil.obj(JsonUtil.parse(get("/repos/$owner/$name/releases/latest", token)))
                ?: return null
            parseRelease(o, owner, name, token)
        } catch (e: PanApiException) {
            if (e.httpStatus == 404) null else throw e
        }
    }

    private suspend fun parseRelease(
        o: JSONObject,
        owner: String,
        name: String,
        token: String
    ): GitHubRelease {
        val id = o.optLong("id")
        val tag = o.optString("tag_name")
        val embedded = o.optJSONArray("assets")
        val assets: List<GitHubAsset> = if (embedded != null && embedded.length() > 0) {
            (0 until embedded.length()).mapNotNull { i ->
                embedded.optJSONObject(i)?.let { parseAsset(it) }
            }
        } else if (id > 0) {
            // 附件多于 30 个时 Release 对象里只嵌了一部分，单独再取一次
            fetchAssets(owner, name, id, token)
        } else {
            emptyList()
        }
        return GitHubRelease(
            id = id,
            tag = tag,
            name = o.optString("name"),
            body = o.optString("body"),
            prerelease = o.optBoolean("prerelease"),
            publishedAt = o.optString("published_at"),
            assets = assets
        )
    }

    private suspend fun fetchAssets(owner: String, name: String, id: Long, token: String): List<GitHubAsset> {
        val arr = JsonUtil.arr(
            JsonUtil.parse(get("/repos/$owner/$name/releases/$id/assets?per_page=100", token))
        ) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parseAsset(it) } }
    }

    private fun parseAsset(o: JSONObject): GitHubAsset = GitHubAsset(
        id = o.optLong("id"),
        name = o.optString("name"),
        size = o.optLong("size"),
        url = o.optString("browser_download_url"),
        digest = o.optString("digest"),
        contentType = o.optString("content_type"),
        downloadCount = o.optInt("download_count")
    )
}
