package com.gezi.downloader.store

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object BackupCodec {
    private const val MAGIC = "GZBK1"
    private val KEY = "GeZi-Android-Backup-v1-2026".toByteArray(Charsets.UTF_8)

    fun encode(plain: ByteArray): ByteArray {
        val gz = ByteArrayOutputStream()
        GZIPOutputStream(gz).use { it.write(plain) }
        val body = gz.toByteArray()
        val mac = hmac(body)
        val raw = ByteArrayOutputStream()
        raw.write(MAGIC.toByteArray(Charsets.US_ASCII))
        raw.write(mac)
        raw.write(body)
        val xor = raw.toByteArray()
        val salt = (System.currentTimeMillis() ushr 8).toInt().toByte()
        val masked = ByteArray(xor.size)
        for (i in xor.indices) masked[i] = (xor[i].toInt() xor keystream(i, salt)).toByte()
        val text = Base64.encodeToString(byteArrayOf(salt) + masked, Base64.NO_WRAP)
        return ("GEZI-BACKUP-1\n" + text.chunked(76).joinToString("\n")).toByteArray(Charsets.UTF_8)
    }

    fun decode(file: ByteArray): ByteArray? {
        return try {
            val raw = String(file, Charsets.UTF_8).trim()
            if (!raw.startsWith("GEZI-BACKUP-1")) return null
            val b64 = raw.removePrefix("GEZI-BACKUP-1").replace("\n", "").replace("\r", "").trim()
            val data = Base64.decode(b64, Base64.NO_WRAP)
            if (data.size < 50) return null
            val salt = data[0]
            val body = ByteArray(data.size - 1)
            for (i in body.indices) body[i] = (data[i + 1].toInt() xor keystream(i, salt)).toByte()
            if (body.size < 38 || String(body, 0, 5, Charsets.US_ASCII) != MAGIC) return null
            val mac = body.copyOfRange(5, 37)
            val gz = body.copyOfRange(37, body.size)
            if (!MessageDigest.isEqual(mac, hmac(gz))) return null
            GZIPInputStream(ByteArrayInputStream(gz)).use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
    }

    private fun hmac(data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(KEY, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun keystream(i: Int, salt: Byte): Int {
        var x = i * 1103515245 + 12345 + (salt.toInt() and 0xff) * 7919
        x = x xor (x ushr 13)
        x *= 1274126177
        x = x xor (x ushr 16)
        return x and 0xff
    }
}

object DataBackup {
    private const val SETTINGS = "gezi_settings"
    private const val ACCOUNTS = "gezi_accounts"
    private const val HISTORY = "gezi_history"

    fun exportBundle(): ByteArray {
        val app = com.gezi.downloader.AppContext.app
        val root = JSONObject()
        root.put("format", 1)
        root.put("createdAt", System.currentTimeMillis())
        root.put("appVersion", com.gezi.downloader.BuildConfig.VERSION_NAME)
        root.put("settings", dumpPrefs(app.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)))
        root.put("githubToken", com.gezi.downloader.AppContext.settingsStore.githubToken)
        root.put("history", dumpPrefs(app.getSharedPreferences(HISTORY, Context.MODE_PRIVATE)))
        val accounts = JSONArray()
        com.gezi.downloader.AppContext.accountStore.all().forEach { a ->
            accounts.put(
                JSONObject()
                    .put("kind", a.kind.name)
                    .put("credential", a.credential)
                    .put("nickname", a.nickname)
                    .put("avatarUrl", a.avatarUrl)
                    .put("accountId", a.accountId)
                    .put("key", a.stableKey)
            )
        }
        root.put("accountsPlain", accounts)
        return BackupCodec.encode(root.toString().toByteArray(Charsets.UTF_8))
    }

    fun restoreBundle(file: ByteArray): Int {
        val plain = BackupCodec.decode(file) ?: return -1
        val root = runCatching { JSONObject(String(plain, Charsets.UTF_8)) }.getOrNull() ?: return -1
        val app = com.gezi.downloader.AppContext.app
        var count = 0
        fun restore(name: String, obj: JSONObject?) {
            if (obj == null) return
            val prefs = app.getSharedPreferences(name, Context.MODE_PRIVATE)
            val e = prefs.edit().clear()
            obj.keys().forEach { key ->
                val v = obj.opt(key) ?: return@forEach
                when (v) {
                    is Boolean -> e.putBoolean(key, v)
                    is Int -> e.putInt(key, v)
                    is Long -> e.putLong(key, v)
                    is Double -> e.putLong(key, v.toLong())
                    is String -> e.putString(key, v)
                    is JSONObject -> {
                        val inner = v.optJSONArray("set")
                        if (inner != null) {
                            val set = mutableSetOf<String>()
                            for (i in 0 until inner.length()) set.add(inner.optString(i))
                            e.putStringSet(key, set)
                        }
                    }
                }
                count++
            }
            e.commit()
        }
        restore(SETTINGS, root.optJSONObject("settings"))
        val ghToken = root.optString("githubToken", "")
        if (ghToken.isNotEmpty()) com.gezi.downloader.AppContext.settingsStore.githubToken = ghToken
        restore(HISTORY, root.optJSONObject("history"))
        val accounts = root.optJSONArray("accountsPlain")
        if (accounts != null) {
            val list = mutableListOf<Account>()
            for (i in 0 until accounts.length()) {
                val o = accounts.optJSONObject(i) ?: continue
                val kind = runCatching { com.gezi.downloader.core.PanKind.valueOf(o.optString("kind")) }
                    .getOrDefault(com.gezi.downloader.core.PanKind.Quark)
                list.add(
                    Account(
                        kind = kind,
                        credential = o.optString("credential"),
                        nickname = o.optString("nickname"),
                        avatarUrl = o.optString("avatarUrl"),
                        accountId = o.optString("accountId"),
                        key = o.optString("key")
                    )
                )
            }
            val accountPrefs = app.getSharedPreferences(ACCOUNTS, Context.MODE_PRIVATE)
            accountPrefs.edit().clear().commit()
            for (a in list) {
                com.gezi.downloader.AppContext.accountStore.save(a)
                count++
            }
        }
        return count
    }

    private fun dumpPrefs(prefs: android.content.SharedPreferences): JSONObject {
        val obj = JSONObject()
        prefs.all.forEach { (k, v) ->
            when (v) {
                is Boolean, is Int, is Long, is Double, is String -> obj.put(k, v)
                is Float -> obj.put(k, v.toDouble())
                is Set<*> -> obj.put(k, JSONObject().put("set", JSONArray(v.toList())))
            }
        }
        return obj
    }
}
