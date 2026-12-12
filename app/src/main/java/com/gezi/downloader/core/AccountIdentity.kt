package com.gezi.downloader.core

/** 从凭证串里解析「这个账号是谁」。 */
object AccountIdentity {
    private const val XUNLEI_RECORD_PREFIX = "xlrec:"

    fun accountIdFrom(credential: String?): String? {
        if (credential.isNullOrEmpty()) return null
        return try {
            if (credential.startsWith(XUNLEI_RECORD_PREFIX)) {
                val body = credential.substring(XUNLEI_RECORD_PREFIX.length)
                val fromJson = jsonField(body, "user_id") ?: jsonField(body, "sub")
                if (!fromJson.isNullOrEmpty()) return fromJson
                val parts = body.split("|")
                if (parts.size > 2 && parts[2].isNotEmpty()) parts[2].trim()
                else null
            } else {
                var result: String? = null
                for (seg in credential.split(";")) {
                    val s = seg.trim()
                    val eq = s.indexOf('=')
                    if (eq <= 0) continue
                    val k = s.substring(0, eq).trim()
                    val v = s.substring(eq + 1).trim()
                    if (v.isEmpty()) continue
                    if (k.equals("user_id", true) || k.equals("userId", true) ||
                        k.equals("domain_id", true)
                    ) { result = v; break }
                }
                result
            }
        } catch (_: Exception) {
            null
        }
    }

    fun deviceIdFrom(credential: String?): String? {
        if (credential.isNullOrEmpty()) return null
        return try {
            if (credential.startsWith(XUNLEI_RECORD_PREFIX)) {
                val body = credential.substring(XUNLEI_RECORD_PREFIX.length)
                val fromJson = jsonField(body, "device_id")
                if (!fromJson.isNullOrEmpty()) return fromJson
                val parts = body.split("|")
                if (parts.size > 3 && parts[3].isNotEmpty()) parts[3].trim() else null
            } else {
                var result: String? = null
                for (seg in credential.split(";")) {
                    val s = seg.trim()
                    val eq = s.indexOf('=')
                    if (eq <= 0) continue
                    val k = s.substring(0, eq).trim()
                    val v = s.substring(eq + 1).trim()
                    if (v.isEmpty()) continue
                    if (k.equals("device_id", true) || k.equals("deviceId", true) ||
                        k.equals("aliyun_device_id", true)
                    ) { result = v; break }
                }
                result
            }
        } catch (_: Exception) {
            null
        }
    }

    fun fingerprint(credential: String?, accountId: String? = null): String {
        if (!accountId.isNullOrEmpty()) return "aid:$accountId"
        if (credential.isNullOrEmpty()) return ""

        val parsed = accountIdFrom(credential)
        if (!parsed.isNullOrEmpty()) return "aid:$parsed"

        var pus: String? = null
        var uid: String? = null
        var ctoken: String? = null
        for (seg in credential.split(";")) {
            val s = seg.trim()
            val eq = s.indexOf('=')
            if (eq <= 0) continue
            val k = s.substring(0, eq).trim()
            val v = s.substring(eq + 1).trim()
            when (k) {
                "__pus" -> pus = v
                "__uid" -> uid = v
                "ctoken" -> ctoken = v
            }
        }
        if (!uid.isNullOrEmpty()) return "uid:$uid"
        if (!pus.isNullOrEmpty()) return "pus:$pus"
        if (!ctoken.isNullOrEmpty()) return "ctk:$ctoken"

        val deviceId = deviceIdFrom(credential)
        if (!deviceId.isNullOrEmpty()) return "dev:$deviceId"
        return "raw:$credential"
    }

    fun comparable(a: String?, b: String?): Boolean {
        val pa = prefixOf(a)
        val pb = prefixOf(b)
        if (pa.isEmpty() || pa != pb) return false
        return pa == "aid:" || pa == "pus:" || pa == "uid:" || pa == "ctk:"
    }

    private fun prefixOf(tag: String?): String {
        if (tag.isNullOrEmpty()) return ""
        val colon = tag.indexOf(':')
        if (colon <= 0) return ""
        return tag.substring(0, colon + 1)
    }

    private fun jsonField(json: String, field: String): String? {
        val needle = "\"$field\""
        val i = json.indexOf(needle, ignoreCase = true)
        if (i < 0) return null
        val colon = json.indexOf(':', i + needle.length)
        if (colon < 0) return null
        val q1 = json.indexOf('"', colon + 1)
        if (q1 < 0) return null
        val q2 = json.indexOf('"', q1 + 1)
        if (q2 <= q1) return null
        val value = json.substring(q1 + 1, q2)
        return value.ifEmpty { null }
    }
}
