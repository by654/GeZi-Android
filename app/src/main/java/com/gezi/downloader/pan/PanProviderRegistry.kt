package com.gezi.downloader.pan

import com.gezi.downloader.core.*
import org.json.JSONObject

/** 按网盘类型 + 凭证串创建 provider。 */
object PanProviderRegistry {

    fun create(kind: PanKind, credential: String): PanProvider = when (kind) {
        // GitHub 走独立链路（无账号、无取链接口），不经过网盘 provider
        PanKind.GitHub -> throw PanApiException("GitHub 下载无需账号，请在「GitHub」页操作")
        PanKind.Quark -> QuarkProviderAdapter(credential)
        PanKind.Uc -> UcDriveClient(credential)
        PanKind.Aliyun -> {
            val (refresh, access, deviceId, privKey) = parseAliyun(credential)
            AliyunClient(refresh, access, deviceId, privKey)
        }
        PanKind.Xunlei -> {
            val (panToken, captcha, deviceId, refresh, sub) = parseXunlei(credential)
            XunleiClient(panToken, captcha, refresh).also { c ->
                if (deviceId.isNotEmpty()) c.deviceId = deviceId
                c.sub = sub
            }
        }
    }

    fun buildAliyunCredential(refreshToken: String, accessToken: String, deviceId: String, devicePrivateKey: String): String =
        JSONObject()
            .put("refresh_token", refreshToken)
            .put("access_token", accessToken)
            .put("device_id", deviceId)
            .put("device_private_key", devicePrivateKey)
            .toString()

    private fun parseAliyun(credential: String): AliyunTuple {
        return try {
            val o = JSONObject(credential)
            AliyunTuple(
                o.optString("refresh_token"),
                o.optString("access_token"),
                o.optString("device_id"),
                o.optString("device_private_key")
            )
        } catch (_: Exception) {
            // 裸 refresh_token
            AliyunTuple(credential, "", "", "")
        }
    }

    private fun parseXunlei(credential: String): XunleiTuple {
        val parts = XunleiProtocol.tryParseRecord(credential)
        return if (parts != null) {
            XunleiTuple(
                parts.getOrElse(0) { "" },
                parts.getOrElse(4) { "" },
                parts.getOrElse(3) { "" },
                parts.getOrElse(1) { "" },
                parts.getOrElse(2) { "" }
            )
        } else {
            // 裸 pan_token
            XunleiTuple(credential, "", "", "", "")
        }
    }

    private data class AliyunTuple(val refresh: String, val access: String, val deviceId: String, val privKey: String)
    private data class XunleiTuple(
        val panToken: String,
        val captcha: String,
        val deviceId: String,
        val refresh: String,
        val sub: String
    )
}
