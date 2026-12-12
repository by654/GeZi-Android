package com.gezi.downloader.store

import android.content.Context
import com.gezi.downloader.core.PanKind
import org.json.JSONArray
import org.json.JSONObject

/** 账号档案。同一网盘可以保存多个账号，其中一个为当前使用账号。 */
data class Account(
    val kind: PanKind,
    val credential: String,
    val nickname: String = "",
    val avatarUrl: String = "",
    val accountId: String = "",
    val key: String = ""
) {
    val displayName: String get() = nickname.ifEmpty { "已登录用户" }
    val stableKey: String
        get() = key.ifEmpty {
            kind.name + "|" + (accountId.ifEmpty { credential.takeLast(16) })
        }
}

/** 账号持久化存储（凭证经 Keystore 加密，支持多账号与切换）。 */
class AccountStore(context: Context) {
    private val prefs = context.getSharedPreferences("gezi_accounts", Context.MODE_PRIVATE)

    fun all(): List<Account> {
        val raw = prefs.getString("account_list", "") ?: ""
        if (raw.isNotEmpty()) {
            return try {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    Account(
                        kind = runCatching { PanKind.valueOf(o.optString("kind")) }
                            .getOrDefault(PanKind.Quark),
                        credential = CredentialCipher.decrypt(o.optString("credential")),
                        nickname = o.optString("nickname"),
                        avatarUrl = o.optString("avatar_url"),
                        accountId = o.optString("account_id"),
                        key = o.optString("key")
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
        return migrateLegacy()
    }

    /** 每个网盘的当前账号。 */
    fun byKind(kind: PanKind): Account? {
        val activeKey = activeKeys()[kind.name]
        val list = all().filter { it.kind == kind }
        if (list.isEmpty()) return null
        if (activeKey != null) list.firstOrNull { it.stableKey == activeKey }?.let { return it }
        return list.first()
    }

    fun accountsOf(kind: PanKind): List<Account> = all().filter { it.kind == kind }

    fun isActive(account: Account): Boolean = byKind(account.kind)?.stableKey == account.stableKey

    /** 新增或更新账号，并设为该网盘的当前账号。 */
    fun save(account: Account) {
        val list = all().filterNot { it.stableKey == account.stableKey }.toMutableList()
        val merged = account.copy(key = account.stableKey)
        list.add(merged)
        persist(list)
        setActive(merged)
    }

    fun remove(account: Account) {
        val list = all().filterNot { it.stableKey == account.stableKey }
        persist(list)
        val active = activeKeys().toMutableMap()
        if (active[account.kind.name] == account.stableKey) {
            val fallback = list.firstOrNull { it.kind == account.kind }
            if (fallback == null) active.remove(account.kind.name)
            else active[account.kind.name] = fallback.stableKey
            saveActiveKeys(active)
        }
    }

    fun setActive(account: Account) {
        val active = activeKeys().toMutableMap()
        active[account.kind.name] = account.stableKey
        saveActiveKeys(active)
    }

    private fun saveActiveKeys(active: Map<String, String>) {
        val json = JSONObject()
        for ((k, v) in active) json.put(k, v)
        prefs.edit().putString("active_keys", json.toString()).apply()
    }

    private fun activeKeys(): Map<String, String> {
        val raw = prefs.getString("active_keys", "") ?: ""
        if (raw.isEmpty()) return emptyMap()
        return try {
            val json = JSONObject(raw)
            json.keys().asSequence().associateWith { json.optString(it) }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun persist(list: List<Account>) {
        val arr = JSONArray()
        for (a in list) {
            arr.put(
                JSONObject()
                    .put("kind", a.kind.name)
                    .put("credential", CredentialCipher.encrypt(a.credential))
                    .put("nickname", a.nickname)
                    .put("avatar_url", a.avatarUrl)
                    .put("account_id", a.accountId)
                    .put("key", a.stableKey)
            )
        }
        prefs.edit().putString("account_list", arr.toString()).apply()
    }

    /** 旧版单账号结构迁移。 */
    private fun migrateLegacy(): List<Account> {
        val raw = prefs.getString("accounts", "") ?: ""
        if (raw.isEmpty()) return emptyList()
        val list = try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.optJSONObject(i)
                Account(
                    kind = runCatching { PanKind.valueOf(o.optString("kind")) }
                        .getOrDefault(PanKind.Quark),
                    credential = o.optString("credential"),
                    nickname = o.optString("nickname"),
                    avatarUrl = o.optString("avatar_url"),
                    accountId = o.optString("account_id")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
        if (list.isNotEmpty()) persist(list)
        prefs.edit().remove("accounts").apply()
        return list
    }
}
