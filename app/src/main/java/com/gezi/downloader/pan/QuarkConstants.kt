package com.gezi.downloader.pan

/** 夸克网盘端点与常量。 */
object QuarkConstants {
    const val API_BASE = "https://drive-pc.quark.cn"
    const val ACCOUNT_URL = "https://pan.quark.cn/account/info"
    const val CONFIG_URL = "https://drive-pc.quark.cn/1/clouddrive/config?pr=ucpro&fr=pc"
    const val REFERER = "https://pan.quark.cn/"
    const val ORIGIN = "https://pan.quark.cn"
    const val DEFAULT_FOLDER = "GeZi"
    const val LOGIN_COOKIE_KEY = "__puus"
    const val DOWNLOAD_THREADS = 64

    // 扫码登录
    const val QR_LOGIN_GET_TOKEN = "https://uop.quark.cn/cas/ajax/getTokenForQrcodeLogin"
    const val QR_LOGIN_GET_TICKET = "https://uop.quark.cn/cas/ajax/getServiceTicketByQrcodeToken"
    const val CAS_LOGIN_URL = "https://uop.quark.cn/cas/login"

    const val QR_STATUS_WAITING_SCAN = 50004001L
    const val QR_STATUS_TOKEN_NOT_FOUND = 50004002L
    const val QR_STATUS_TOKEN_EXPIRED = 50004003L

    /** 夸克错误码。 */
    object Code {
        const val PASSCODE_REQUIRED = -9103L
        const val SHARE_SAVE_CAPACITY_INSUFFICIENT = 23017L
        const val SHARE_SAVE_CAPACITY_INSUFFICIENT_ALT = 23018L
        const val CAPACITY_INSUFFICIENT = 32003L
        const val TASK_STATUS_SUCCESS = 2L
    }
}
