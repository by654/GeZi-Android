package com.gezi.downloader.core

import com.gezi.downloader.AppContext

object DownloadHeaders {

    fun refererFor(kind: PanKind): String = when (kind) {
        PanKind.Quark -> "https://pan.quark.cn/"
        PanKind.Uc -> "https://drive.uc.cn/"
        PanKind.Aliyun -> "https://www.aliyundrive.com/"
        PanKind.Xunlei -> "https://pan.xunlei.com/"
        PanKind.GitHub -> "https://github.com/"
        PanKind.Direct -> ""
        PanKind.Ftp -> ""
        PanKind.Sftp -> ""
    }

    fun originFor(kind: PanKind): String = PanClientProfile.forKind(kind).origin

    fun userAgentFor(kind: PanKind): String = PanClientProfile.forKind(kind).downloadUserAgent

    fun forKind(kind: PanKind): Map<String, String> {
        val profile = PanClientProfile.forKind(kind)
        val headers = linkedMapOf(
            "User-Agent" to profile.downloadUserAgent,
            "Referer" to profile.referer,
            "Origin" to profile.origin,
            "Accept" to "*/*"
        )
        for ((k, v) in profile.commonHeaders) {
            if (k in profile.forbiddenHeaders) continue
            if (headers.keys.any { it.equals(k, ignoreCase = true) }) continue
            headers[k] = v
        }
        if (kind == PanKind.Quark || kind == PanKind.Uc) {
            val cookie = AppContext.accountStore.byKind(kind)?.credential ?: ""
            if (cookie.contains("__pus") || cookie.contains("__puus")) {
                headers["Cookie"] = cookie
            }
        }
        return headers
    }

    fun rebuild(kind: PanKind, snapshot: Map<String, String>): Map<String, String> {
        val fresh = forKind(kind)
        val merged = linkedMapOf<String, String>()
        merged.putAll(fresh)
        snapshot.forEach { (k, v) ->
            if (k.equals("Cookie", ignoreCase = true)) return@forEach
            if (v.isNotEmpty()) merged[k] = v
        }
        if (merged.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            fresh["Cookie"]?.let { merged["Cookie"] = it }
        }
        return merged
    }
}
