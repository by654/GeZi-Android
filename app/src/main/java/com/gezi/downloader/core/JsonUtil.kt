package com.gezi.downloader.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * 各网盘 JSON 响应的通用取值工具。
 * 网盘接口字段类型经常不一致（size 有时是数字、有时是字符串），
 * 这里全部做「宽容取值」：取不到就返回 null/0，绝不抛异常。
 */
object JsonUtil {

    fun parse(text: String?): Any? {
        if (text.isNullOrBlank()) return null
        return try {
            JSONObject(text)
        } catch (_: Exception) {
            try {
                JSONArray(text)
            } catch (_: Exception) {
                null
            }
        }
    }

    fun obj(o: Any?): JSONObject? = o as? JSONObject

    fun arr(o: Any?): JSONArray? = o as? JSONArray

    fun get(o: Any?, key: String): Any? {
        val d = o as? JSONObject ?: return null
        return if (d.has(key) && !d.isNull(key)) d.opt(key) else null
    }

    fun getPath(root: Any?, vararg path: String): Any? {
        var cur = root
        for (key in path) {
            cur = get(cur, key) ?: return null
        }
        return cur
    }

    fun asString(o: Any?): String? {
        return when (o) {
            null -> null
            is String -> o
            is Boolean -> if (o) "true" else "false"
            else -> o.toString()
        }
    }

    fun asLong(o: Any?): Long {
        return when (o) {
            null -> 0
            is Number -> o.toLong()
            is String -> o.toLongOrNull() ?: 0
            is Boolean -> if (o) 1 else 0
            else -> 0
        }
    }

    fun asInt(o: Any?): Int {
        val v = asLong(o)
        return if (v > Int.MAX_VALUE) Int.MAX_VALUE
        else if (v < Int.MIN_VALUE) Int.MIN_VALUE
        else v.toInt()
    }

    fun asBool(o: Any?): Boolean {
        return when (o) {
            is Boolean -> o
            is String -> o.equals("true", ignoreCase = true) || (o.toLongOrNull() ?: 0) != 0L
            else -> asLong(o) != 0L
        }
    }

    /** 把对象序列化成 JSON 字符串。 */
    fun stringify(o: Any?): String {
        return when (o) {
            is JSONObject -> o.toString()
            is JSONArray -> o.toString()
            is Map<*, *> -> JSONObject(o).toString()
            is List<*> -> JSONArray(o).toString()
            else -> o?.toString() ?: ""
        }
    }
}
