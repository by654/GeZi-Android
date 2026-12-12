package com.gezi.downloader.core

/**
 * 会续期会话 Cookie 的 provider（夸克 / UC）。
 * 取链或下载后把续期结果写回账号表，避免下一次新建客户端时又用回过期的 __puus。
 */
interface SessionCookieProvider {
    fun currentCookie(): String
}
