package com.gezi.downloader.core

object PanUrlParser {

    private val quarkHost = Regex("^(?:[\\w-]+\\.)*quark\\.cn$", RegexOption.IGNORE_CASE)
    private val ucHost = Regex("^(?:[\\w-]+\\.)*uc\\.cn$", RegexOption.IGNORE_CASE)
    private val aliyunHost =
        Regex("^(?:[\\w-]+\\.)*(?:aliyundrive\\.com|alipan\\.com)$", RegexOption.IGNORE_CASE)
    private val xunleiHost = Regex("^(?:[\\w-]+\\.)*xunlei\\.com$", RegexOption.IGNORE_CASE)

    private val shareId = Regex("/s/([A-Za-z0-9_-]{4,64})")
    private val startFid = Regex("/s/[A-Za-z0-9_-]{4,64}/([A-Za-z0-9]{16,64})")
    private val passcodeQuery =
        Regex("[?&](?:pwd|password|passcode|code)=([A-Za-z0-9]{1,16})", RegexOption.IGNORE_CASE)
    private val passcodeCn = Regex(
        "(?<!/[A-Za-z0-9])(?:提取码|提取碼|密码|密碼|访问码|訪問碼|分享码|口令)\\s*[=:：]?\\s*([A-Za-z0-9]{1,16})"
    )

    fun parse(text: String?): PanShareRef? {
        if (text.isNullOrBlank()) return null
        val url = extractFirstUrl(text) ?: return null

        val host = try {
            java.net.URI(url).host ?: return null
        } catch (_: Exception) {
            return null
        }

        val kind = detectKind(host) ?: return null

        val m = shareId.find(url) ?: return null
        val result = PanShareRef(
            kind = kind,
            shareId = m.groupValues[1],
            rawUrl = text
        )

        startFid.find(url)?.let { result.startFid = it.groupValues[1] }

        val pm = passcodeQuery.find(url)
        if (pm != null) {
            result.passcode = pm.groupValues[1]
        } else {
            passcodeCn.find(text)?.let { result.passcode = it.groupValues[1] }
        }
        return result
    }

    fun detectKind(host: String?): PanKind? {
        if (host.isNullOrEmpty()) return null
        return when {
            quarkHost.matches(host) -> PanKind.Quark
            ucHost.matches(host) -> PanKind.Uc
            aliyunHost.matches(host) -> PanKind.Aliyun
            xunleiHost.matches(host) -> PanKind.Xunlei
            else -> null
        }
    }

    private fun extractFirstUrl(text: String): String? {
        val m = Regex("https?://[^\\s\"'<>，。；、）】]+", RegexOption.IGNORE_CASE).find(text)
        if (m != null) return m.value.trimEnd('.', ',', ';', ')', ']', '}')

        val bare = Regex(
            "(?:[\\w-]+\\.)*(?:quark\\.cn|uc\\.cn|aliyundrive\\.com|alipan\\.com|xunlei\\.com)/[^\\s\"'<>，。；、）】]+",
            RegexOption.IGNORE_CASE
        ).find(text)
        if (bare != null) return "https://" + bare.value.trimEnd('.', ',', ';', ')', ']', '}')
        return null
    }

    fun displayNameOf(kind: PanKind): String = when (kind) {
        PanKind.Quark -> "夸克网盘"
        PanKind.Uc -> "UC网盘"
        PanKind.Aliyun -> "阿里云盘"
        PanKind.Xunlei -> "迅雷云盘"
        PanKind.GitHub -> "GitHub"
        PanKind.Direct -> "直链"
        PanKind.Ftp -> "FTP"
        PanKind.Sftp -> "SFTP"
    }
}
