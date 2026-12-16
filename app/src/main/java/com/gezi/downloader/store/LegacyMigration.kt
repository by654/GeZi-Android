package com.gezi.downloader.store

import android.content.Context
import com.gezi.downloader.AppContext
import com.gezi.downloader.core.PanKind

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
