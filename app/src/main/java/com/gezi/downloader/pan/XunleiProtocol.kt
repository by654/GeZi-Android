package com.gezi.downloader.pan

import java.security.MessageDigest
import java.security.SecureRandom

/** 迅雷账号登录协议里的签名算法。 */
object XunleiProtocol {
    const val RECORD_PREFIX = "xlrec:"

    private val random = SecureRandom()

    fun buildRecord(accessToken: String, refreshToken: String, sub: String, deviceId: String, captchaToken: String): String =
        RECORD_PREFIX + clean(accessToken) + "|" + clean(refreshToken) + "|" + clean(sub) + "|" +
            clean(deviceId) + "|" + clean(captchaToken)

    fun isRecord(text: String): Boolean = text.startsWith(RECORD_PREFIX)

    fun tryParseRecord(text: String): Array<String>? {
        if (!isRecord(text)) return null
        val body = text.substring(RECORD_PREFIX.length)
        return body.split("|").toTypedArray()
    }

    private fun clean(value: String): String =
        value.replace("|", "").replace("\r", "").replace("\n", "").trim()

    fun newIdentifier(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { String.format("%02x", it) }
    }

    fun isIdentifier(value: String): Boolean =
        value.length == 32 && value.all { it in '0'..'9' || it in 'a'..'f' }

    /**
     * 把网页的设备号收敛成接口要的 32 位 hex。
     *
     * 实测（2026-12）：网页 localStorage / cookie 里的 `deviceid` 是 `wdi10.<64 hex>`，
     * 但 `captcha/init` 与 `api-pan` 只认**前 32 位**——
     * 直接送 `wdi10.…` 会得到 `captcha_invalid: no client info found`，
     * 看着像"验证码无效"，其实是设备号格式不对。
     */
    fun shortDeviceId(raw: String): String {
        var v = raw.trim()
        if (v.startsWith("wdi10.", ignoreCase = true)) v = v.substring(6)
        v = v.replace("-", "").lowercase()
        return when {
            v.length >= 32 && v.take(32).all { it in '0'..'9' || it in 'a'..'f' } -> v.take(32)
            isIdentifier(v) -> v
            else -> v
        }
    }

    fun deviceSign(deviceId: String): String {
        val inner = deviceId + XunleiConstants.APP_PACKAGE_NAME + XunleiConstants.DEVICE_SIGN_SALT
        val sha1Hex = sha1Hex(inner)
        return "div101." + deviceId + md5Hex(sha1Hex)
    }

    fun captchaSign(deviceId: String, timestamp: String): String {
        var digest = XunleiConstants.APP_CLIENT_ID + XunleiConstants.APP_VERSION +
            XunleiConstants.APP_PACKAGE_NAME + deviceId + timestamp
        for (salt in XunleiConstants.CAPTCHA_SALTS) {
            digest = md5Hex(digest + salt)
        }
        return "1.$digest"
    }

    fun nowTimestamp(): String = System.currentTimeMillis().toString()

    fun peerIdFor(deviceId: String): String = md5Hex("gezi-peer:${deviceId ?: ""}")

    private fun sha1Hex(value: String): String =
        toHex(MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8)))

    private fun md5Hex(value: String): String =
        toHex(MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8)))

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { String.format("%02x", it) }
}
