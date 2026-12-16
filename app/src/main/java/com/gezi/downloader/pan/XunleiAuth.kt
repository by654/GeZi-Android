package com.gezi.downloader.pan

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object XunleiAuth {

    data class Cred(
        val access: String = "",
        val refresh: String = "",
        val sub: String = "",
        val deviceId: String = "",
        val captcha: String = ""
    ) {
        fun toRecord(): String = XunleiProtocol.buildRecord(access, refresh, sub, deviceId, captcha)
        val hasRefresh: Boolean get() = refresh.isNotEmpty()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun parse(credential: String): Cred {
        val text = credential.trim()
        val parts = XunleiProtocol.tryParseRecord(text)
        if (parts != null) {
            return Cred(
                access = parts.getOrElse(0) { "" },
                refresh = parts.getOrElse(1) { "" },
                sub = parts.getOrElse(2) { "" },
                deviceId = parts.getOrElse(3) { "" },
                captcha = parts.getOrElse(4) { "" }
            )
        }
        return if (XunleiWebToken.looksLikeWebRefresh(text)) Cred(refresh = text) else Cred(access = text)
    }

    fun isWebRefresh(token: String): Boolean = XunleiWebToken.looksLikeWebRefresh(token)

    suspend fun renew(credential: Cred, deviceIdHint: String = ""): Cred? {
        if (!credential.hasRefresh) return null
        val deviceId = credential.deviceId.ifEmpty { deviceIdHint }
        val web = isWebRefresh(credential.refresh)

        val first = if (web) refreshWeb(credential.refresh, deviceId) else refreshApp(credential.refresh, deviceId)
        if (first != null) return merge(credential, first)
        val second = if (web) refreshApp(credential.refresh, deviceId) else refreshWeb(credential.refresh, deviceId)
        if (second != null) return merge(credential, second)
        return null
    }

    private fun merge(old: Cred, fresh: Cred): Cred = old.copy(
        access = fresh.access.ifEmpty { old.access },
        refresh = fresh.refresh.ifEmpty { old.refresh },
        sub = fresh.sub.ifEmpty { old.sub }
    )

    private suspend fun refreshWeb(refreshToken: String, deviceId: String): Cred? {
        val tokens = XunleiWebToken.exchange(refreshToken, deviceId) ?: return null
        return Cred(access = tokens.access, refresh = tokens.refresh, sub = tokens.sub)
    }

    private suspend fun refreshApp(refreshToken: String, deviceId: String): Cred? {
        val form = FormBody.Builder()
            .add("client_id", XunleiConstants.APP_CLIENT_ID)
            .add("client_secret", XunleiConstants.APP_CLIENT_SECRET)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .build()
        val builder = Request.Builder()
            .url(XunleiConstants.AUTH_BASE + "/v1/auth/token")
            .post(form)
            .header("User-Agent", XunleiConstants.APP_UA)
            .header("Accept", "application/json;charset=UTF-8")
            .header("X-Client-Id", XunleiConstants.APP_CLIENT_ID)
            .header("X-Client-Version", XunleiConstants.APP_VERSION)
        if (deviceId.isNotEmpty()) builder.header("X-Device-Id", deviceId)
        return try {
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    com.gezi.downloader.util.LogStore.w(
                        "Xunlei", "客户端令牌续期失败 HTTP ${resp.code}：${reason(text)}"
                    )
                    return null
                }
                val obj = JSONObject(text)
                val access = obj.optString("access_token").ifEmpty { obj.optString("accessToken") }
                if (access.isEmpty()) {
                    com.gezi.downloader.util.LogStore.w("Xunlei", "客户端令牌续期未返回 access_token")
                    return null
                }
                val refresh = obj.optString("refresh_token").ifEmpty {
                    obj.optString("refreshToken").ifEmpty { refreshToken }
                }
                Cred(access = access, refresh = refresh, sub = XunleiWebToken.subjectOf(access))
            }
        } catch (e: Exception) {
            com.gezi.downloader.util.LogStore.w("Xunlei", "客户端令牌续期异常：${e.message}")
            null
        }
    }

    private fun reason(text: String): String = try {
        val o = JSONObject(text)
        o.optString("error_description").ifEmpty {
            o.optString("error").ifEmpty { o.optString("message").ifEmpty { "服务端未给出原因" } }
        }
    } catch (_: Exception) {
        "响应无法解析"
    }

    fun build(access: String, refresh: String, sub: String, deviceId: String, captcha: String): String =
        Cred(access, refresh, sub, deviceId, captcha).toRecord()
}
