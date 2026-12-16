package com.gezi.downloader.github

import android.os.Build

enum class GitHubTarget {
    Repo,
    Releases,
    ReleaseTag,
    Asset,
    Raw,
    Archive,
    Gist
}

data class GitHubRef(
    val target: GitHubTarget,
    val owner: String = "",
    val repo: String = "",
    val tag: String = "",
    val path: String = "",
    val fileName: String = "",
    val directUrl: String = "",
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

object GitHubLinkParser {

    private val urlRegex =
        Regex("https?://[^\\s\"'<>，。；、）】\\]]+", RegexOption.IGNORE_CASE)
    private val bareRegex = Regex(
        "(?:www\\.)?(?:github\\.com|raw\\.githubusercontent\\.com|gist\\.github\\.com|codeload\\.github\\.com)/[^\\s\"'<>，。；、）】\\]]+",
        RegexOption.IGNORE_CASE
    )
    private val shorthand = Regex("^([A-Za-z0-9_.-]{1,64})/([A-Za-z0-9_.-]{1,100})$")

    fun parse(text: String?): GitHubRef? {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return null

        firstUrl(raw)?.let { return parseUrl(it) }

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
            else -> GitHubRef(GitHubTarget.Repo, owner, repo)
        }
    }
}

object AbiTag {

    fun current(): String =
        Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"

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

    fun matches(fileName: String): Boolean {
        val tag = of(fileName)
        if (tag.isEmpty() || tag == "universal") return true
        val mine = current()
        if (mine == tag) return true
        return mine == "arm64-v8a" && tag == "armeabi-v7a"
    }

    fun isNoiseForPhone(fileName: String): Boolean {
        val n = fileName.lowercase()
        val noiseExt = listOf(
            ".sha256", ".sha512", ".md5", ".sig", ".asc", ".txt", ".json", ".yml", ".yaml"
        )
        if (noiseExt.any { n.endsWith(it) }) return true
        if (n.startsWith("source") && (n.endsWith(".zip") || n.endsWith(".tar.gz"))) return true
        val desktop = listOf(
            "windows", "win64", "win32", "linux", "macos", "darwin", "osx", "amd64",
            "setup.exe", ".msi", ".deb", ".rpm", ".dmg", ".appimage"
        )
        return desktop.any { n.contains(it) }
    }
}
