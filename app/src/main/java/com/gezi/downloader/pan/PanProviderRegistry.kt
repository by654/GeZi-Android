package com.gezi.downloader.pan

import com.gezi.downloader.core.*
import org.json.JSONObject

object PanProviderRegistry {

    fun create(kind: PanKind, credential: String): PanProvider = when (kind) {
        PanKind.GitHub -> throw PanApiException("GitHub 下载无需账号，请在「GitHub」页操作")
        PanKind.Direct -> throw PanApiException("直链下载无需账号，直接在「下载 → 直链」里粘贴链接")
        PanKind.Ftp -> throw PanApiException("FTP 下载无需账号，直接在「下载 → 直链」里粘贴 ftp:// 地址")
        PanKind.Sftp -> throw PanApiException("SFTP 下载无需账号，直接在「下载 → 直链」里粘贴 sftp:// 地址")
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
