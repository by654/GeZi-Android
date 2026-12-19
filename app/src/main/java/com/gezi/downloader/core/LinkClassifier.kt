package com.gezi.downloader.core

enum class LinkKind { Pan, GitHub, Direct, None }

object LinkClassifier {
    private val panHosts = listOf(
        "pan.quark.cn", "drive.uc.cn", "fast.uc.cn", "pan.uc.cn",
        "alipan.com", "aliyundrive.com", "pan.xunlei.com", "pan.baidu.com"
    )

    fun classify(raw: String): LinkKind {
        val text = raw.trim()
        if (text.isEmpty()) return LinkKind.None
        val lower = text.lowercase()
        if (panHosts.any { lower.contains(it) }) return LinkKind.Pan
        if (lower.contains("pan.quark.cn") || lower.contains("drive.uc.cn") ||
            lower.contains("alipan.com") || lower.contains("pan.xunlei.com")
        ) return LinkKind.Pan
        if (lower.contains("github.com") || lower.contains("githubusercontent.com") ||
            lower.contains("github.io") || Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(text)
        ) return LinkKind.GitHub
        if (lower.startsWith("ftp://") || lower.startsWith("sftp://")) return LinkKind.Direct
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            val host = lower.substringAfter("://").substringBefore('/').substringBefore('?')
            return if (host.contains('.') && !host.contains(' ')) LinkKind.Direct else LinkKind.None
        }
        return LinkKind.None
    }

    fun allowed(raw: String, enabled: Boolean, all: Boolean, pan: Boolean, github: Boolean, direct: Boolean): Boolean {
        if (!enabled) return false
        val kind = classify(raw)
        if (kind == LinkKind.None) return false
        if (all) return true
        return when (kind) {
            LinkKind.Pan -> pan
            LinkKind.GitHub -> github
            LinkKind.Direct -> direct
            LinkKind.None -> false
        }
    }
}
