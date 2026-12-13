package com.gezi.downloader.github

import android.os.Build

/** 一条 GitHub 链接到底指向什么。 */
enum class GitHubTarget {
    /** 仓库首页：列出仓库信息 + Release 列表 */
    Repo,
    /** /releases：全部版本 */
    Releases,
    /** /releases/tag/x.y.z：指定版本 */
    ReleaseTag,
    /** /releases/download/tag/file：已知直链 */
    Asset,
    /** raw.githubusercontent.com 或 /blob/：单个源文件 */
    Raw,
    /** archive 或 codeload：源码包 */
    Archive,
    /** gist：片段文件 */
    Gist
}

/** 解析结果。 */
data class GitHubRef(
    val target: GitHubTarget,
    val owner: String = "",
    val repo: String = "",
    val tag: String = "",
    val path: String = "",
    val fileName: String = "",
    val directUrl: String = "",
    /** 分支 / 版本引用（raw、archive 用） */
    val ref: String = ""
) {
    val isRepoLevel: Boolean
        get() = target == GitHubTarget.Repo ||
            target == GitHubTarget.Releases ||
            target == GitHubTarget.ReleaseTag

    val display: String
        get() = when {
            owner.isEmpty() -> directUrl.substringAfterLast('/')
            repo.isEmpty() -> owner
            tag.isEmpty() -> "$owner/$repo"
            else -> "$owner/$repo@$tag"
        }
}

/**
 * GitHub 链接识别。
 *
 * 支持：
 * - `github.com/o/r`、`/releases`、`/releases/tag/v1`、`/releases/download/v1/a.apk`
 * - `github.com/o/r/blob/branch/path`（转成 raw 直链）
 * - `raw.githubusercontent.com/o/r/ref/path`
 * - `codeload.github.com/...`、`github.com/o/r/archive/refs/heads/main.zip`
 * - `gist.github.com/user/id`
 * - 以及手输的 `owner/repo` 简写
 */
object GitHubLinkParser {

    private val urlRegex =
        Regex("https?://[^\\s\"'<>，。；、）】\\]]+", RegexOption.IGNORE_CASE)
    private val bareRegex = Regex(
        "(?:www\\.)?(?:github\\.com|raw\\.githubusercontent\\.com|gist\\.github\\.com|codeload\\.github\\.com)/[^\\s\"'<>，。；、）】\\]]+",
        RegexOption.IGNORE_CASE
    )
    private val shorthand = Regex("^([A-Za-z0-9_.-]{1,64})/([A-Za-z0-9_.-]{1,100})$")

    /** 从一段文本里抽出第一条 GitHub 链接；纯 `owner/repo` 也能识别。 */
    fun parse(text: String?): GitHubRef? {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return null

        firstUrl(raw)?.let { return parseUrl(it) }

        // 允许直接粘贴 owner/repo
        shorthand.find(raw)?.let { m ->
            if (m.groupValues[1].equals("github.com", true)) return null
            return GitHubRef(GitHubTarget.Repo, m.groupValues[1], m.groupValues[2])
        }
        return null
    }

    fun firstUrl(text: String): String? {
        urlRegex.find(text)?.let { return trimTail(it.value) }
        bareRegex.find(text)?.let { return trimTail("https://" + it.value) }
        return null
    }

    private fun trimTail(s: String): String =
        s.trimEnd('.', ',', ';', ')', ']', '}', '。', '，', '；', '）')

    fun parseUrl(raw: String): GitHubRef? {
        val uri = try {
            java.net.URI(raw)
        } catch (_: Exception) {
            return null
        }
        val host = (uri.host ?: return null).lowercase().removePrefix("www.")
        val segs = (uri.path ?: "").trim('/').split('/').filter { it.isNotEmpty() }

        return when {
            host == "github.com" -> parseGithub(segs)
            host == "raw.githubusercontent.com" -> {
                if (segs.size < 4) null else GitHubRef(
                    GitHubTarget.Raw,
                    owner = segs[0],
                    repo = segs[1],
                    ref = segs[2],
                    path = segs.drop(3).joinToString("/"),
                    fileName = segs.last(),
                    directUrl = "https://raw.githubusercontent.com/" +
                        "${segs[0]}/${segs[1]}/${segs[2]}/" + segs.drop(3).joinToString("/")
                )
            }
            host == "codeload.github.com" -> {
                if (segs.size < 3) null else GitHubRef(
                    GitHubTarget.Archive,
                    owner = segs[0],
                    repo = segs[1],
                    fileName = "${segs[1]}-${segs.last()}.${segs.getOrElse(2) { "zip" }}",
                    directUrl = raw
                )
            }
            host == "gist.github.com" || host == "gist.githubusercontent.com" -> {
                if (segs.size < 2) null else GitHubRef(
                    GitHubTarget.Gist,
                    owner = segs[0],
                    repo = segs[1],
                    fileName = segs.last(),
                    directUrl = raw
                )
            }
            // objects.githubusercontent.com / release-assets.githubusercontent.com：已是 CDN 直链
            host.endsWith("githubusercontent.com") -> GitHubRef(
                GitHubTarget.Asset,
                fileName = segs.lastOrNull() ?: "github.bin",
                directUrl = raw
            )
            else -> null
        }
    }

    private fun parseGithub(segs: List<String>): GitHubRef? {
        if (segs.size < 2) return null
        val owner = segs[0]
        val repo = segs[1].removeSuffix(".git")
        if (segs.size == 2) return GitHubRef(GitHubTarget.Repo, owner, repo)

        return when (segs[2]) {
            "releases" -> when {
                segs.size == 3 -> GitHubRef(GitHubTarget.Releases, owner, repo)
                segs.getOrNull(3) == "tag" && segs.size >= 5 ->
                    GitHubRef(GitHubTarget.ReleaseTag, owner, repo, tag = segs[4])
                segs.getOrNull(3) == "download" && segs.size >= 6 -> {
                    val tag = segs[4]
                    val file = segs.drop(5).joinToString("/")
                    GitHubRef(
                        GitHubTarget.Asset, owner, repo, tag = tag, fileName = file,
                        directUrl = "https://github.com/$owner/$repo/releases/download/$tag/$file"
                    )
                }
                else -> GitHubRef(GitHubTarget.Releases, owner, repo)
            }
            "archive" -> {
                // 两种写法：
                //   /archive/v1.0.0.zip                  → segs[3] 就是文件名
                //   /archive/refs/heads/main.zip         → 真正的文件名在最后
                val tail = segs.drop(3)
                val fileName = tail.lastOrNull()?.takeIf { it.contains('.') } ?: "main.zip"
                val refName = tail
                    .joinToString("/")
                    .removePrefix("refs/heads/")
                    .removePrefix("refs/tags/")
                    .removeSuffix(".zip")
                    .removeSuffix(".tar.gz")
                GitHubRef(
                    GitHubTarget.Archive, owner, repo,
                    ref = refName,
                    fileName = fileName,
                    directUrl = "https://github.com/$owner/$repo/archive/" + tail.joinToString("/")
                )
            }
            "blob", "raw" -> {
                if (segs.size < 5) GitHubRef(GitHubTarget.Repo, owner, repo)
                else {
                    val ref = segs[3]
                    val path = segs.drop(4).joinToString("/")
                    GitHubRef(
                        GitHubTarget.Raw, owner, repo, ref = ref, path = path,
                        fileName = segs.last(),
                        directUrl = "https://raw.githubusercontent.com/$owner/$repo/$ref/$path"
                    )
                }
            }
            // tree / issues / pulls / wiki 等：一律当仓库首页处理，至少能拉 Release 列表
            else -> GitHubRef(GitHubTarget.Repo, owner, repo)
        }
    }
}

/**
 * Release 资产与当前设备的 ABI 匹配。
 *
 * 典型的 Release 会同时挂 arm64-v8a / armeabi-v7a / x86_64 / universal 好几份，
 * 默认只勾选匹配本机的那一个，省掉「下错了重下」的流量。
 */
object AbiTag {

    /** 当前设备的主 ABI，如 `arm64-v8a`。 */
    fun current(): String =
        Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"

    /** 从文件名里推断 ABI 标记，识别不出来返回空串。 */
    fun of(fileName: String): String {
        val n = fileName.lowercase()
        return when {
            n.contains("arm64") || n.contains("aarch64") -> "arm64-v8a"
            n.contains("armeabi") || n.contains("armv7") || Regex("(^|[^a-z])arm([^a-z]|$)")
                .containsMatchIn(n) -> "armeabi-v7a"
            n.contains("x86_64") || n.contains("x64") -> "x86_64"
            n.contains("x86") || n.contains("i686") -> "x86"
            n.contains("universal") || Regex("(^|[^a-z])all([^a-z]|$)").containsMatchIn(n) -> "universal"
            else -> ""
        }
    }

    /** 是否适配本机（识别不出 ABI 的资产视为通用，返回 true）。 */
    fun matches(fileName: String): Boolean {
        val tag = of(fileName)
        if (tag.isEmpty() || tag == "universal") return true
        val mine = current()
        if (mine == tag) return true
        // arm64 设备可以跑 armeabi-v7a；反过来不行
        return mine == "arm64-v8a" && tag == "armeabi-v7a"
    }

    /** 明显不是给手机用的资产（源码包、校验文件、桌面版）。 */
    fun isNoiseForPhone(fileName: String): Boolean {
        val n = fileName.lowercase()
        val noiseExt = listOf(
            ".sha256", ".sha512", ".md5", ".sig", ".asc", ".txt", ".json", ".yml", ".yaml"
        )
        if (noiseExt.any { n.endsWith(it) }) return true
        if (n.startsWith("source") && (n.endsWith(".zip") || n.endsWith(".tar.gz"))) return true
        // 桌面平台一眼可辨
        val desktop = listOf(
            "windows", "win64", "win32", "linux", "macos", "darwin", "osx", "amd64",
            "setup.exe", ".msi", ".deb", ".rpm", ".dmg", ".appimage"
        )
        return desktop.any { n.contains(it) }
    }
}
