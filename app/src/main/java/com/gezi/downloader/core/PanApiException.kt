package com.gezi.downloader.core

open class PanApiException(
    message: String,
    val code: Long? = null,
    val status: Long? = null,
    val httpStatus: Int? = null
) : Exception(message)

class PasscodeRequiredException(
    message: String,
    val title: String = "",
    code: Long? = null,
    status: Long? = null
) : PanApiException(message, code, status)
