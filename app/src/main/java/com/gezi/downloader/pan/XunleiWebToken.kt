package com.gezi.downloader.pan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 用网页登录拿到的 refresh_token 换业务 access_token（移植自 Windows 版 RefreshWebAsync）。
 *
 * 网页 token 与客户端 token 不是同一套 OAuth 客户端：
 * 这条路径是 JSON body + 桌面 UA + Origin/Referer + client hints，而且**不能带 client_secret**。
 */
object XunleiWebToken {

    data class Tokens(val access: String, val refresh: String, val sub: String)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** 是否是网页登录的 refresh_token（a1. 开头）。 */
    fun looksLikeWebRefresh(token: String): Boolean {
        val t = token.trim()
        return t.startsWith("a1.") && t.length > 20
    }

    suspend fun exchange(refreshToken: String, deviceId: String): Tokens? = withContext(Dispatchers.IO) {
        val token = refreshToken.trim()
        if (token.isEmpty()) return@withContext null
        val body = JSONObject()
            .put("grant_type", "refresh_token")
            .put("client_id", XunleiConstants.WEB_CLIENT_ID)
            .put("refresh_token", token)
            .toString()
        val builder = Request.Builder()
            .url(XunleiConstants.AUTH_BASE + "/v1/auth/token")
            .post(body.toRequestBody("application/json".toMediaType()))
            .header("User-Agent", XunleiConstants.DESKTOP_UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Origin", "https://pan.xunlei.com")
            .header("Referer", "https://pan.xunlei.com/")
            .header("X-Client-Id", XunleiConstants.WEB_CLIENT_ID)
            .header("Sec-Ch-Ua", XunleiConstants.DESKTOP_SEC_CH_UA)
            .header("Sec-Ch-Ua-Mobile", "?0")
            .header("Sec-Ch-Ua-Platform", "\"Windows\"")
        if (deviceId.isNotEmpty()) builder.header("X-Device-Id", deviceId)
        return@withContext try {
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    com.gezi.downloader.util.LogStore.w(
                        "Xunlei",
                        "网页令牌换取失败 HTTP ${resp.code}：${safeReason(text)}"
                    )
                    return@withContext null
                }
                val obj = JSONObject(text)
                val access = obj.optString("access_token").ifEmpty { obj.optString("accessToken") }
                if (access.isEmpty()) {
                    com.gezi.downloader.util.LogStore.w(
                        "Xunlei",
                        "网页令牌换取未返回 access_token：${safeReason(text)}"
                    )
                    return@withContext null
                }
                val refresh = obj.optString("refresh_token").ifEmpty {
                    obj.optString("refreshToken").ifEmpty { token }
                }
                Tokens(access, refresh, subjectOf(access))
            }
        } catch (e: Exception) {
            com.gezi.downloader.util.LogStore.w("Xunlei", "网页令牌换取异常：${e.message}")
            null
        }
    }

    /** 只取错误字段，绝不回吐响应体（响应里可能带令牌）。 */
    private fun safeReason(text: String): String {
        return try {
            val o = JSONObject(text)
            o.optString("error_description").ifEmpty {
                o.optString("error").ifEmpty {
                    o.optString("message").ifEmpty { "服务端未给出原因" }
                }
            }
        } catch (_: Exception) {
            "响应无法解析"
        }
    }

    /** 从 access_token（JWT）里解出 sub，即迅雷账号 id。 */
    fun subjectOf(accessToken: String): String {
        return try {
            val parts = accessToken.split(".")
            if (parts.size < 2) return ""
            val bytes = android.util.Base64.decode(
                parts[1],
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP
            )
            JSONObject(String(bytes)).optString("sub")
        } catch (_: Exception) {
            ""
        }
    }

    /** 组装 App 使用的凭证记录：xlrec:access|refresh|sub|deviceId|captcha */
    fun buildCredential(tokens: Tokens, deviceId: String): String =
        XunleiProtocol.buildRecord(tokens.access, tokens.refresh, tokens.sub, deviceId, "")
}
