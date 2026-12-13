package com.gezi.downloader.pan

/** 迅雷云盘端点与常量。 */
object XunleiConstants {
    const val API_BASE = "https://api-pan.xunlei.com"
    const val REFERER = "https://pan.xunlei.com/"
    const val ORIGIN = "https://pan.xunlei.com"
    const val API_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    const val CLIENT_VERSION = "8.31.0.9726"
    const val CAPTCHA_TOKEN_HEADER = "x-captcha-token"
    const val AUTHORIZATION_HEADER = "Authorization"
    const val PAGE_SIZE = 100
    const val SHARE_ROOT_PATH = "/drive/v1/share"
    const val SHARE_DETAIL_PATH = "/drive/v1/share/detail"
    const val SHARE_RESTORE_PATH = "/drive/v1/share/restore"
    const val FILES_PATH = "/drive/v1/files"
    const val BATCH_DELETE_PATH = "/drive/v1/files:batchDelete"
    const val NOT_TRASHED_FILTER = "{\"trashed\":{\"eq\":false}}"
    const val TEMP_FOLDER_NAME = "GeZi"
    const val DEVICE_ID_PARAM = "device_id"
    const val CLIENT_ID_PARAM = "client_id"
    const val CLIENT_ID = "Xqp0kJBXWhwaTpB6"

    const val AUTH_BASE = "https://xluser-ssl.xunlei.com"
    const val APP_CLIENT_ID = "Xp6vsxz_7IYVw2BB"
    const val APP_CLIENT_SECRET = "Xp6vsy4tN9toTVdMSpomVdXpRmES"
    const val APP_VERSION = "8.31.0.9726"
    const val APP_PACKAGE_NAME = "com.xunlei.downloadprovider"
    const val DEVICE_SIGN_SALT = "4034a062aaa22f906fca4fefe9fb3a3021"

    /** 网页版 OAuth 客户端（与 [CLIENT_ID] 同值），网页 refresh_token 必须用它刷新。 */
    const val WEB_CLIENT_ID = "Xqp0kJBXWhwaTpB6"

    /** 刷新网页令牌必须用桌面 UA + 配套 client hints，否则服务端按移动端拒绝。 */
    const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val DESKTOP_SEC_CH_UA =
        "\"Google Chrome\";v=\"131\", \"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\""
    const val APP_UA = "ANDROID-com.xunlei.downloadprovider/8.31.0.9726 netWorkType/5G appid/40 " +
        "deviceName/Xiaomi_M2004j7ac deviceModel/M2004J7AC OSVersion/12 " +
        "protocolVersion/301 platformVersion/10 sdkVersion/512000 Oauth2Client/0.9 (JAVA 0)"

    val CAPTCHA_SALTS = arrayOf(
        "9uJNVj/wLmdwKrJaVj/omlQ",
        "Oz64Lp0GigmChHMf/6TNfxx7O9PyopcczMsnf",
        "Eb+L7Ce+Ej48u",
        "jKY0",
        "ASr0zCl6v8W4aidjPK5KHd1Lq3t+vBFf41dqv5+fnOd",
        "wQlozdg6r1qxh0eRmt3QgNXOvSZO6q/GXK",
        "gmirk+ciAvIgA/cxUUCema47jr/YToixTT+Q6O",
        "5IiCoM9B1/788ntB",
        "P07JH0h6qoM6TSUAK2aL9T5s2QBVeY9JWvalf",
        "+oK0AN"
    )
}
