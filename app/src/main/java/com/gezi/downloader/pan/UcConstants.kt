package com.gezi.downloader.pan

/** UC 网盘端点与常量。 */
object UcConstants {
    const val API_BASE = "https://pc-api.uc.cn"
    const val WEB_BASE = "https://drive.uc.cn"
    const val REFERER = "https://drive.uc.cn/"
    const val ORIGIN = "https://drive.uc.cn"
    const val PR = "UCBrowser"
    const val ACCOUNT_INFO_URL = "https://drive.uc.cn/account/info"
    const val CONFIG_URL = "https://pc-api.uc.cn/1/clouddrive/config?pr=UCBrowser&fr=pc"
    const val LOGIN_URL = "https://drive.uc.cn/"

    const val COOKIE_PUS = "__pus"
    const val COOKIE_PUUS = "__puus"
    const val PUUS_REFRESH_INTERVAL_MS = 90 * 60 * 1000L

    const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    const val CLIENT_VERSION = "1.8.8"
    const val LOGIN_COOKIE_KEY = "__puus"
    const val CSRF_COOKIE_NAME = "ctoken"
    const val CSRF_TOKEN_HEADER = "x-csrf-token"
    const val PAGE_SIZE = 50
}
