package com.gezi.downloader.github

import com.gezi.downloader.core.PanApiException

/** 一次解析出来的 GitHub 面板数据。 */
data class GitHubBoard(
    /** 单文件模式（raw / archive / 直链）时为 null */
    val repo: GitHubRepo? = null,
    val releases: List<GitHubRelease> = emptyList(),
    val releaseIndex: Int = 0,
    /** 单文件模式下的引用 */
    val single: GitHubRef? = null,
    /** 节点状态描述，例如「ghfast.top · 320ms（3 个可用）」 */
    val nodeLabel: String = "",
    /** 单文件模式下探测到的字节数 */
    val sizeHint: Long = 0L
) {
    val release: GitHubRelease? get() = releases.getOrNull(releaseIndex)

    val assets: List<GitHubAsset> get() = release?.assets ?: emptyList()

    /** 没有任何 Release，但仓库存在。 */
    val emptyReleases: Boolean get() = repo != null && releases.isEmpty()
}

/**
 * GitHub 链路的总入口：解析链接 → 拉元数据 → 选定节点 → 生成下载候选链。
 *
 * 设计要点：
 * - **不假设直连可用**。国内网络下 github.com / api.github.com 经常完全不可达，
 *   而 `github.com/.../releases/download/...` 这类下载地址经过镜像还能用。
 * - 元数据（仓库、Release、附件、sha256）全部走 API；拿不到就明确报错，
 *   不让用户对着「解析中」干等。
 * - 单文件链接（raw / archive / 直链）不依赖 API，断网也能加速下载。
 */
object GitHubCenter {

    /** 解析一条链接，返回可渲染的面板数据。 */
    suspend fun load(
        url: String,
        token: String,
        preferTag: String = "",
        useMirrors: Boolean = true
    ): GitHubBoard {
        val ref = GitHubLinkParser.parse(url)
            ?: throw PanApiException("识别不了这条链接，支持 github.com 仓库 / Release / raw / 源码包地址")

        if (!ref.isRepoLevel) {
            return loadSingle(ref, useMirrors)
        }

        val repo = GitHubApi.repo(ref.owner, ref.repo, token)
        var releases = GitHubApi.releases(ref.owner, ref.repo, token)

        // 链接带 tag 但不在最近 20 个版本里（老版本）：单独取一次再插到最前
        val wanted = preferTag.ifEmpty { ref.tag }
        if (wanted.isNotEmpty() && releases.none { it.tag == wanted }) {
            GitHubApi.releaseByTag(ref.owner, ref.repo, wanted, token)?.let { single ->
                releases = listOf(single) + releases
            }
        }

        var index = 0
        if (wanted.isNotEmpty()) {
            val hit = releases.indexOfFirst { it.tag == wanted }
            if (hit >= 0) index = hit
        }

        val sample = releases.getOrNull(index)?.assets?.firstOrNull()?.url
            ?: "https://github.com/${repo.owner}/${repo.name}/archive/refs/heads/${repo.defaultBranch}.zip"
        val nodeLabel = if (useMirrors) {
            GitHubMirrors.describeRank(GitHubMirrors.rank(sample))
        } else {
            "仅直连（未启用加速）"
        }

        return GitHubBoard(
            repo = repo,
            releases = releases,
            releaseIndex = index,
            nodeLabel = nodeLabel
        )
    }

    /** 单文件模式：只需探测大小与可用节点。 */
    private suspend fun loadSingle(ref: GitHubRef, useMirrors: Boolean): GitHubBoard {
        if (ref.directUrl.isEmpty()) throw PanApiException("这条链接里没有可下载的地址")
        var label = "仅直连（未启用加速）"
        var bestUrl = ref.directUrl
        if (useMirrors) {
            val ranked = GitHubMirrors.rank(ref.directUrl)
            label = GitHubMirrors.describeRank(ranked)
            ranked.firstOrNull { it.ok }?.let { bestUrl = GitHubMirrors.mapUrl(it.node, ref.directUrl) }
        }
        val info = GitHubMirrors.inspect(bestUrl)
        return GitHubBoard(single = ref, nodeLabel = label, sizeHint = info.size)
    }

    /**
     * 生成一条文件的候选链（第一条优先用）。
     * 可用的节点排在前面，探测失败的节点仍然留在末尾兜底——
     * 探测会受瞬时抖动影响，多试一条比直接放弃强。
     */
    suspend fun candidates(assetUrl: String, useMirrors: Boolean = true): List<String> {
        if (!useMirrors) return listOf(assetUrl)
        val ranked = GitHubMirrors.rank(assetUrl)
        val ok = ranked.filter { it.ok }.map { GitHubMirrors.mapUrl(it.node, assetUrl) }
        val rest = ranked.filter { !it.ok }.map { GitHubMirrors.mapUrl(it.node, assetUrl) }
        return (ok + rest).distinct()
    }

    /** 任务恢复或直链过期时重新算一份候选链。 */
    suspend fun refreshUrl(current: String): String? {
        return try {
            candidates(current).firstOrNull()
        } catch (_: Exception) {
            null
        }
    }

    /** 节点测速（界面上的「测速」按钮）。 */
    suspend fun probeNodes(sampleUrl: String): List<MirrorProbe> =
        GitHubMirrors.rank(sampleUrl, force = true)
}
