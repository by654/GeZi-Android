package com.gezi.downloader.store

import android.content.Context
import com.gezi.downloader.AppContext
import com.gezi.downloader.core.PanKind

/**
 * 旧版安卓应用的账号迁移。
 * 旧版把夸克/UC 的 Cookie 存在 gezi_settings 的 cookie / uc_cookie 键里，
 * 新版改为加密账号表，这里做一次无缝接管，避免用户重新登录。
 */
object LegacyMigration {
    fun run(context: Context) {
        try {
            val store = AppContext.accountStore
            if (store.all().isNotEmpty()) return
            val prefs = context.getSharedPreferences("gezi_settings", Context.MODE_PRIVATE)

            val quark = (prefs.getString("cookie", "") ?: "").trim()
            if (quark.contains("__pus") || quark.contains("__puus")) {
                store.save(
                    Account(
                        kind = PanKind.Quark,
                        credential = quark,
                        nickname = prefs.getString("acct_nick_0", "") ?: "",
                        avatarUrl = prefs.getString("acct_avatar_0", "") ?: ""
                    )
                )
            }

            val uc = (prefs.getString("uc_cookie", "") ?: "").trim()
            if (uc.contains("__pus") || uc.contains("__puus")) {
                store.save(
                    Account(
                        kind = PanKind.Uc,
                        credential = uc,
                        nickname = prefs.getString("uc_nick_0", "") ?: ""
                    )
                )
            }
        } catch (_: Exception) {
        }
    }
}
