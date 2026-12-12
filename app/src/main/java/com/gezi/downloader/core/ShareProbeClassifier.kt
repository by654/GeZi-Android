package com.gezi.downloader.core

/** 把探测分享时抛出的异常翻译成三态结论。 */
object ShareProbeClassifier {

    fun isTransientException(ex: PanApiException?): Boolean {
        if (ex == null) return false
        val status = ex.httpStatus ?: 0
        if (status == 408 || status == 429 || (status in 500..599)) return true
        if (status == 401 || status == 403) return !looksInvalidByWording(ex.message ?: "")

        val msg = ex.message ?: ""
        if (msg.isEmpty()) return true
        if (looksLikeAccountIssue(msg)) return true
        if (msg.contains("超时") || msg.contains("timeout", true) ||
            msg.contains("网络") || msg.contains("限流") ||
            msg.contains("请求过于频繁") || msg.contains("稍后")
        ) return true
        return false
    }

    fun looksLikeAccountIssue(message: String): Boolean {
        if (message.isEmpty()) return false
        val markers = arrayOf("登录", "账号", "账户", "未登录", "重新登录", "凭证", "授权", "session", "unauthorized")
        for (m in markers) if (message.contains(m, true)) return true
        return message.contains("token", true)
    }

    fun looksInvalidByWording(message: String): Boolean {
        if (message.isEmpty()) return false
        if (looksLikeAccountIssue(message)) return false
        if (looksPasscodeError(message)) return true
        val markers = arrayOf("已失效", "失效", "已取消", "取消分享", "不存在", "已删除", "invalid", "not found", "not exist", "deleted")
        for (m in markers) if (message.contains(m, true)) return true
        return false
    }

    fun looksPasscodeError(message: String): Boolean {
        if (message.isEmpty()) return false
        val mentions = arrayOf("提取码", "passcode", "pass_code", "密码", "password")
        val mentioned = mentions.any { message.contains(it, true) }
        if (!mentioned) return false

        val missing = arrayOf("需要", "请输入", "未填", "为空", "缺少", "required", "missing", "empty", "need", "please input", "please enter")
        for (m in missing) if (message.contains(m, true)) return false

        val negative = arrayOf("错误", "不对", "无效", "不正确", "有误", "incorrect", "invalid", "wrong", "mismatch", "error")
        for (m in negative) if (message.contains(m, true)) return true
        return false
    }

    fun fromApiException(ex: PanApiException?, panName: String): ShareProbeResult {
        val who = panName.ifEmpty { "服务端" }
        if (isTransientException(ex)) {
            if (looksLikeAccountIssue(ex?.message ?: "")) {
                return ShareProbeResult(ShareProbeStatus.Unknown, "${who}暂时判断不了（登录态或账号权限问题），请重新登录后再试")
            }
            val status = ex?.httpStatus ?: 0
            val why = when {
                status == 429 || status == 408 -> "被限流或超时"
                status >= 500 -> "服务端临时故障"
                else -> "网络没通"
            }
            return ShareProbeResult(ShareProbeStatus.Unknown, "${who}暂时判断不了（$why），过会儿再试")
        }
        if (looksInvalidByWording(ex?.message ?: "")) {
            return ShareProbeResult(ShareProbeStatus.Invalid, "链接已失效，或提取码不对")
        }
        return ShareProbeResult(ShareProbeStatus.Unknown, "${who}给了个说不清的错误，暂时判断不了")
    }
}
