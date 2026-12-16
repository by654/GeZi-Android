package com.gezi.downloader.github

import com.gezi.downloader.AppContext

import com.gezi.downloader.core.PanApiException

data class GitHubBoard(
    val repo: GitHubRepo? = null,
    val releases: List<GitHubRelease> = emptyList(),
    val releaseIndex: Int = 0,
    val single: GitHubRef? = null,
    val nodeLabel: String = "",
    val sizeHint: Long = 0L
) {
    val release: GitHubRelease? get() = releases.getOrNull(releaseIndex)

    val assets: List<GitHubAsset> get() = release?.assets ?: emptyList()

    val emptyReleases: Boolean get() = repo != null && releases.isEmpty()
}

object GitHubCenter {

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

    suspend fun candidates(assetUrl: String, useMirrors: Boolean = true): List<String> {
        if (!useMirrors) return listOf(assetUrl)
        val ranked = GitHubMirrors.rank(assetUrl)
        val ok = ranked.filter { it.ok }.map { GitHubMirrors.mapUrl(it.node, assetUrl) }
        val rest = ranked.filter { !it.ok }.map { GitHubMirrors.mapUrl(it.node, assetUrl) }
        val all = (ok + rest).distinct()
        val best = runCatching { AppContext.settingsStore.bestGithubNodePrefix }.getOrDefault("")
        if (best.isNotEmpty()) {
            val blockedPrefixes = runCatching {
                GitHubMirrors.nodes()
                    .filter { GitHubMirrors.isBlocked(it.id) && it.prefix.isNotEmpty() }
                    .map { it.prefix }
            }.getOrDefault(emptyList())
            val preferred = all.filter { u ->
                u.startsWith(best) && blockedPrefixes.none { b -> u.startsWith(b) }
            }
            if (preferred.isNotEmpty()) return (preferred + all).distinct()
        }
        return all
    }

    suspend fun refreshUrl(current: String): String? {
        return try {
            candidates(current).firstOrNull()
        } catch (_: Exception) {
            null
        }
    }

    suspend fun probeNodes(sampleUrl: String): List<MirrorProbe> =
        GitHubMirrors.rank(sampleUrl, force = true)
}
