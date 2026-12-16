package com.gezi.downloader.store

import android.content.Context
import com.gezi.downloader.core.PanKind
import org.json.JSONArray
import org.json.JSONObject

data class HistoryItem(
    val url: String,
    val title: String,
    val kind: PanKind,
    val timestamp: Long
)

class HistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("gezi_history", Context.MODE_PRIVATE)

    fun history(): List<HistoryItem> = readList("history")

    fun favorites(): List<HistoryItem> = readList("favorites")

    fun addHistory(item: HistoryItem) {
        val list = (history().filterNot { it.url == item.url } + item)
            .sortedByDescending { it.timestamp }.take(100)
        writeList("history", list)
    }

    fun addFavorite(item: HistoryItem) {
        val list = favorites().filterNot { it.url == item.url } + item
        writeList("favorites", list)
    }

    fun removeFavorite(url: String) {
        writeList("favorites", favorites().filterNot { it.url == url })
    }

    fun clearHistory() {
        writeList("history", emptyList())
    }

    fun clearFavorites() {
        writeList("favorites", emptyList())
    }

    private fun readList(key: String): List<HistoryItem> {
        val raw = prefs.getString(key, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.optJSONObject(i)
                HistoryItem(
                    url = o.optString("url"),
                    title = o.optString("title"),
                    kind = PanKind.valueOf(o.optString("kind")),
                    timestamp = o.optLong("timestamp")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeList(key: String, list: List<HistoryItem>) {
        val arr = JSONArray()
        for (h in list) {
            arr.put(JSONObject()
                .put("url", h.url)
                .put("title", h.title)
                .put("kind", h.kind.name)
                .put("timestamp", h.timestamp))
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }
}
