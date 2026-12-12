package com.gezi.downloader.pan

/** 阿里云盘端点与常量。 */
object AliyunConstants {
    const val AUTH_BASE = "https://auth.aliyundrive.com"
    const val OPEN_AUTH_BASE = "https://open.aliyundrive.com"
    const val WEB_CLIENT_ID = "abe7fc1e4df241678bf7d422e0d930da"
    const val API_BASE = "https://api.aliyundrive.com"
    const val REFERER = "https://www.aliyundrive.com/"
    const val ORIGIN = "https://www.aliyundrive.com"
    const val DOWNLOAD_REFERER = "https://www.alipan.com/"
    const val API_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    const val PAGE_SIZE = 100
    const val SHARE_TOKEN_HEADER = "x-share-token"
    const val DOWNLOAD_URL_EXPIRE_SEC = 14400

    const val DEVICE_SESSION_PATH = "/users/v1/users/device/create_session"
    const val OWN_FILE_LIST_PATH = "/adrive/v3/file/list"
    const val SPACE_INFO_PATH = "/v2/databox/get_personal_info"
    const val FILE_COPY_PATH = "/file/copy"
    const val FILE_CREATE_PATH = "/adrive/v2/file/createWithFolders"
    const val TRANSIT_FOLDER_NAME = "GeZi"
    const val BATCH_PATH = "/adrive/v4/batch"
    const val ASYNC_TASK_GET_PATH = "/v2/async_task/get"
    const val OWN_DOWNLOAD_URL_PATH = "/v2/file/get_download_url"
    const val RECYCLEBIN_TRASH_PATH = "/v2/recyclebin/trash"
    const val USER_BASE = "https://user.aliyundrive.com"
    const val DRIVE_MIGRATE_PATH = "/v2/user/driveMigrate"
    const val CANARY = "client=web,app=adrive,version=v6.8.12"
    const val DEVICE_NAME = "GeZi"
    const val DEVICE_MODEL = "Windows网页版"
    const val DEVICE_SESSION_MINUTES = 25
    const val OWN_PAGE_SIZE = 200
}
