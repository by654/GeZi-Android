package com.gezi.downloader.core

/** 网盘返回错误的统一异常。 */
open class PanApiException(
    message: String,
    val code: Long? = null,
    val status: Long? = null,
    val httpStatus: Int? = null
) : Exception(message)

/** 该分享需要提取码（正常业务分支，不是故障）。 */
class PasscodeRequiredException(
    message: String,
    val title: String = "",
    code: Long? = null,
    status: Long? = null
) : PanApiException(message, code, status)
