package com.gezi.downloader.core

object PanClientProfile {

    data class Profile(
        val kind: PanKind,
        val apiUserAgent: String,
        val downloadUserAgent: String,
        val referer: String,
        val origin: String,
        val query: Map<String, String>,
        val commonHeaders: Map<String, String>,
        val forbiddenHeaders: Set<String>,
        val useOpenSsl: Boolean
    )

    private val map: Map<PanKind, Profile> = build()

    fun forKind(kind: PanKind): Profile = map[kind] ?: map.getValue(PanKind.Quark)

    private fun common(secChUa: String?): Map<String, String> {
        val d = linkedMapOf(
            "Accept" to "application/json, text/plain, */*",
            "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
            "Cache-Control" to "no-cache",
            "Pragma" to "no-cache",
            "Sec-Fetch-Dest" to "empty",
            "Sec-Fetch-Mode" to "cors",
            "Sec-Fetch-Site" to "same-site"
        )
        if (!secChUa.isNullOrEmpty()) d["Sec-Ch-Ua"] = secChUa
        return d
    }

    private fun build(): Map<PanKind, Profile> {
        val quarkUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) quark-cloud-drive/3.14.2 Chrome/112.0.5615.165 " +
            "Electron/24.1.3.8 Safari/537.36 Channel/pckk_other_ch"

        val ucUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) uc-cloud-drive/2.5.20 Chrome/100.0.4896.160 " +
            "Electron/18.3.5.4-b478491100 Safari/537.36 Channel/ucpan_other_ch"
        val ucSecChUa = "\"Not=A?Brand\";v=\"99\", \"Chromium\";v=\"100\", \"Google Chrome\";v=\"100\""

        val aliUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        val xlUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        return mapOf(
            PanKind.Quark to Profile(
                PanKind.Quark, quarkUa, quarkUa,
                "https://pan.quark.cn/", "https://pan.quark.cn",
                mapOf("pr" to "ucpro", "fr" to "pc", "sys" to "win32", "ve" to "3.14.2"),
                common(null), emptySet(), false
            ),
            PanKind.Uc to Profile(
                PanKind.Uc, ucUa, ucUa,
                "https://drive.uc.cn/", "https://drive.uc.cn",
                mapOf("pr" to "UCBrowser", "fr" to "pc", "sys" to "win32", "ve" to "1.8.8"),
                common(ucSecChUa), emptySet(), true
            ),
            PanKind.Aliyun to Profile(
                PanKind.Aliyun, aliUa, aliUa,
                "https://www.aliyundrive.com/", "https://www.aliyundrive.com",
                emptyMap(), common(null), emptySet(), false
            ),
            PanKind.Xunlei to Profile(
                PanKind.Xunlei, xlUa, xlUa,
                "https://pan.xunlei.com/", "https://pan.xunlei.com",
                emptyMap(), common(null),
                setOf("Sec-Ch-Ua", "Sec-Ch-Ua-Mobile", "Sec-Ch-Ua-Platform"), false
            ),
            PanKind.GitHub to Profile(
                PanKind.GitHub, aliUa, aliUa,
                "https://github.com/", "https://github.com",
                emptyMap(), emptyMap(), emptySet(), false
            ),
            PanKind.Direct to Profile(
                PanKind.Direct, aliUa, aliUa,
                "", "",
                emptyMap(), emptyMap(), emptySet(), false
            ),
            PanKind.Ftp to Profile(
                PanKind.Ftp, aliUa, aliUa,
                "", "",
                emptyMap(), emptyMap(), emptySet(), false
            ),
            PanKind.Sftp to Profile(
                PanKind.Sftp, aliUa, aliUa,
                "", "",
                emptyMap(), emptyMap(), emptySet(), false
            )
        )
    }
}
