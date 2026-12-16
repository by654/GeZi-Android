package com.gezi.downloader.core

import java.net.URLEncoder

object SearchEngines {
    data class Engine(val id: String, val label: String, val template: String)

    const val CUSTOM = "custom"

    val builtin = listOf(
        Engine("baidu", "百度", "https://www.baidu.com/s?wd=%s"),
        Engine("bing", "必应", "https://www.bing.com/search?q=%s"),
        Engine("sogou", "搜狗", "https://www.sogou.com/web?query=%s"),
        Engine("360", "360", "https://www.so.com/s?q=%s"),
        Engine("ddg", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
        Engine("github", "GitHub", "https://github.com/search?q=%s")
    )

    fun normalizeTemplate(raw: String): String? {
        val t = raw.trim()
        if (!t.startsWith("http://", true) && !t.startsWith("https://", true)) return null
        if (!t.contains("%s")) return null
        return t
    }

    fun labelOf(id: String, customTemplate: String): String {
        if (id == CUSTOM) return "自定义"
        return builtin.firstOrNull { it.id == id }?.label ?: "百度"
    }

    fun templateOf(id: String, customTemplate: String): String {
        if (id == CUSTOM) {
            return normalizeTemplate(customTemplate) ?: builtin[0].template
        }
        return builtin.firstOrNull { it.id == id }?.template ?: builtin[0].template
    }

    fun searchUrl(id: String, customTemplate: String, query: String): String {
        val enc = URLEncoder.encode(query, "UTF-8")
        val tpl = templateOf(id, customTemplate)
        return if (tpl.contains("%s")) tpl.replace("%s", enc) else tpl + enc
    }
}
