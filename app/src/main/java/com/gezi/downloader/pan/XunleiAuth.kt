package com.gezi.downloader.pan

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 迅雷凭证的统一表示 + 自动续期。
 *
 * 为什么需要这一层：
 * - 网页登录拿到的 access_token 只有约两小时寿命，过期后 `api-pan` 一律 401/400。
 *   以前 Android 端没有任何续期逻辑，token 一过期就永远显示「登录态失效」，
 *   用户只能反复扫码，这正是交接文档里那条「迅雷登录态失效」的根因之一。
 * - 续期用的 refresh_token 有两套 OAuth 客户端：
 *   网页登录（`a1.` 开头）走 JSON + 桌面 UA + **不带 client_secret**；
 *   账号登录（客户端）走表单 + 安卓 UA + **带 client_secret**。
 *   两套混用会被服务端判无效，所以这里按令牌前缀分派，失败再换另一套试一次。
 */
object XunleiAuth {

    /** 解析后的迅雷凭证（与 `xlrec:a|r|sub|deviceId|captcha` 一一对应）。 */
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

    /**
     * 把凭证串解析成结构体。
     * 兼容三种输入：`xlrec:` 打包记录、裸 access_token、裸 `a1.` refresh_token。
     */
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

    /** 网页登录签发的 refresh_token（`a1.` 开头）。 */
    fun isWebRefresh(token: String): Boolean = XunleiWebToken.looksLikeWebRefresh(token)

    /**
     * 用 refresh_token 换一套新令牌。先按令牌所属的客户端试，再试另一套。
     * 返回 null 表示两套都失败（只能重新登录）。
     */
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

    /** 网页那套：JSON body + 桌面 UA + Origin/Referer，不带 client_secret。 */
    private suspend fun refreshWeb(refreshToken: String, deviceId: String): Cred? {
        val tokens = XunleiWebToken.exchange(refreshToken, deviceId) ?: return null
        return Cred(access = tokens.access, refresh = tokens.refresh, sub = tokens.sub)
    }

    /** 安卓客户端那套：表单 body + 安卓 UA + client_secret。 */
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

    /** 只取错误字段，绝不回吐响应体（里面可能带令牌）。 */
    private fun reason(text: String): String = try {
        val o = JSONObject(text)
        o.optString("error_description").ifEmpty {
            o.optString("error").ifEmpty { o.optString("message").ifEmpty { "服务端未给出原因" } }
        }
    } catch (_: Exception) {
        "响应无法解析"
    }

    /** 供抓取脚本/粘贴共用：把网页拿到的字段拼成记录。 */
    fun build(access: String, refresh: String, sub: String, deviceId: String, captcha: String): String =
        Cred(access, refresh, sub, deviceId, captcha).toRecord()
}
