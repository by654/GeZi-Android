package com.gezi.downloader.core

import com.gezi.downloader.AppContext

/**
 * 下载请求头与 Referer 的统一构造（取链、下载、恢复任务共用同一份）。
 *
 * UA / Referer / Origin 必须与取链时的客户端身份一致：
 * 夸克与 UC 的 CDN 会校验 Cookie 与 UA，阿里 OSS 的签名绑定 Referer，
 * 缺任何一个都会出现 401 / 403 / 412。
 */
object DownloadHeaders {

    fun refererFor(kind: PanKind): String = when (kind) {
        PanKind.Quark -> "https://pan.quark.cn/"
        PanKind.Uc -> "https://drive.uc.cn/"
        PanKind.Aliyun -> "https://www.aliyundrive.com/"
        PanKind.Xunlei -> "https://pan.xunlei.com/"
        PanKind.GitHub -> "https://github.com/"
    }

    fun originFor(kind: PanKind): String = PanClientProfile.forKind(kind).origin

    fun userAgentFor(kind: PanKind): String = PanClientProfile.forKind(kind).downloadUserAgent

    /** 指定网盘的完整下载头（含登录 Cookie）。 */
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

    /**
     * 恢复任务时重建下载头：优先沿用任务快照里的 UA / Referer / Origin，
     * 只把 Cookie 换成当前账号最新的一份（否则长任务续传必然 401）。
     */
    fun rebuild(kind: PanKind, snapshot: Map<String, String>): Map<String, String> {
        val fresh = forKind(kind)
        val merged = linkedMapOf<String, String>()
        merged.putAll(fresh)
        // 快照里的非 Cookie 头优先保留，保证与当初取链的身份完全一致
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
