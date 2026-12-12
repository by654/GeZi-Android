package com.gezi.downloader.core

/** 直链质量评估：本地启发式打分排序候选直链。 */
object LinkQuality {
    const val SHORT_LIFETIME_SECONDS = 600L

    private const val MIN_EXPIRES_UNIX = 946684800L
    private const val MAX_EXPIRES_UNIX = 7258118400L
    private val expireKeys = arrayOf("Expires=", "expire=", "x-oss-expires=")

    fun score(url: String?): Int {
        if (url.isNullOrEmpty() || url.length <= 20) return -1
        var score = 0

        if (url.startsWith("https://", ignoreCase = true)) score += 100
        if (url.contains("auth_key=", ignoreCase = true)) score += 30
        if (url.contains("Expires=", ignoreCase = true)) score += 15
        if (url.contains("Signature=", ignoreCase = true)) score += 15
        if (url.contains(".quark.cn", ignoreCase = true)) score += 10
        if (url.contains(".uc.cn", ignoreCase = true)) score += 6
        if (url.contains("cdn", ignoreCase = true)) score += 5

        val rem = remainingSeconds(url)
        if (rem != null) {
            when {
                rem <= 0 -> score -= 300
                rem < SHORT_LIFETIME_SECONDS -> score -= 60
                rem < 3600 -> {}
                rem < 21600 -> score += 15
                else -> score += 25
            }
        }

        if (url.contains("error", ignoreCase = true) ||
            url.contains("denied", ignoreCase = true) ||
            url.contains("forbidden", ignoreCase = true)
        ) score -= 200

        if (url.length < 60) score -= 20
        return score
    }

    fun expiresUnix(url: String?): Long? {
        if (url.isNullOrEmpty()) return null
        for (key in expireKeys) {
            val i = url.indexOf(key, ignoreCase = true)
            if (i < 0) continue
            var start = i + key.length
            var end = start
            while (end < url.length && url[end] != '&' && url[end] != '#') end++
            if (end - start < 6) continue
            val raw = url.substring(start, end)
            var v = raw.toLongOrNull()
            if (v == null) {
                v = raw.toLongOrNull(16)
            }
            if (v == null) continue
            if (v > 100000000000L) v /= 1000
            if (v in MIN_EXPIRES_UNIX..MAX_EXPIRES_UNIX) return v
        }
        return null
    }

    fun remainingSeconds(url: String?): Long? {
        val exp = expiresUnix(url) ?: return null
        return exp - (System.currentTimeMillis() / 1000)
    }

    fun hasAdequateLifetime(url: String?): Boolean {
        val rem = remainingSeconds(url)
        return rem == null || rem >= SHORT_LIFETIME_SECONDS
    }
}
