package com.gezi.downloader.core

interface SessionCookieProvider {
    fun currentCookie(): String
}
