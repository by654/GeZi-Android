package com.gezi.downloader.core

/**
 * 解析分享链接 / 分享文案，额外支持整段分享文案与夸克口令识别。
 */
object ShareUrlParser {

    private val shareId = Regex("/s/([A-Za-z0-9]{8,40})")
    private val quarkUcId = Regex("/s/([A-Za-z0-9]{8,24})")
    private val aliyunId = Regex("/s/([A-Za-z0-9]{8,16})")
    private val xunleiId = Regex("/s/([A-Za-z0-9]{16,40})")
    private val passcode = Regex("pwd=([A-Za-z0-9]+)")
    private val passcodeCn = Regex(
        "(?<!/[A-Za-z0-9])(?:提取码|提取碼|密码|密碼|访问码|訪問碼|口令|pwd|PWD|Pwd)\\s*[=:：]?\\s*([A-Za-z0-9]{1,12})"
    )
    private val kouling = Regex("/~([A-Za-z0-9]{4,32})~:?/?")
    private val fid32 = Regex("/([A-Za-z0-9]{32})(?:-[^/?#]*)?")

    data class ShareUrlInfo(
        var pwdId: String = "",
        var passcode: String = "",
        var startFid: String = "0",
        var kouling: String = ""
    ) {
        val isKouling: Boolean get() = kouling.isNotEmpty() && pwdId.isEmpty()
    }

    fun parse(url: String?): ShareUrlInfo {
        val info = ShareUrlInfo()
        if (url.isNullOrEmpty()) return info

        var u = url
        // 连着粘多条链接时，先截断到第一条完整链接
        val secondHttp = u.indexOf("http", 1)
        if (secondHttp > 0) u = u.substring(0, secondHttp)

        val hostLower = u.lowercase()
        val idRegex = when {
            hostLower.contains("quark.cn") || hostLower.contains("drive.uc.cn") -> quarkUcId
            hostLower.contains("aliyundrive.com") || hostLower.contains("alipan.com") -> aliyunId
            hostLower.contains("xunlei.com") -> xunleiId
            else -> shareId
        }

        idRegex.find(u)?.let {
            var id = it.groupValues[1]
            val cut = id.indexOf("http")
            if (cut > 0) id = id.substring(0, cut)
            info.pwdId = id
        }

        passcode.find(u)?.let { info.passcode = it.groupValues[1] }
        if (info.passcode.isEmpty()) {
            passcodeCn.find(u)?.let { info.passcode = it.groupValues[1] }
        }

        kouling.find(u)?.let { info.kouling = it.groupValues[1] }

        for (fm in fid32.findAll(u)) {
            val fid = fm.groupValues[1]
            if (fid != info.pwdId) info.startFid = fid
        }
        return info
    }
}
