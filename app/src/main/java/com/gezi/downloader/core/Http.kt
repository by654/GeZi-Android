package com.gezi.downloader.core

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 简单 HTTP 响应。 */
data class HttpResponse(
    val status: Int,
    val body: String,
    val headers: Map<String, List<String>> = emptyMap(),
    val setCookies: Map<String, String> = emptyMap()
)

/**
 * 基于 HttpURLConnection 的轻量 HTTP 客户端。
 * 支持 JSON GET/POST、自定义请求头、指数退避重试。
 */
object HttpClient {

    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        timeoutSeconds: Int = 30,
        maxAttempts: Int = 3
    ): HttpResponse = withContext(Dispatchers.IO) {
        var lastEx: Exception? = null
        for (attempt in 0 until maxAttempts) {
            try {
                return@withContext doRequest(method, url, headers, body, timeoutSeconds)
            } catch (e: Exception) {
                lastEx = e
                // 只对可重试的传输错误退避
                val retriable = e !is PanApiException
                if (retriable && attempt < maxAttempts - 1) {
                    val ms = (600 * Math.pow(2.2, attempt.toDouble()) * (0.6 + 0.8 * Math.random())).toInt()
                        .coerceAtMost(15000)
                    kotlinx.coroutines.delay(ms.toLong())
                } else if (!retriable && attempt < maxAttempts - 1 && (e as? PanApiException)?.httpStatus?.let { it == 429 || it >= 500 } == true) {
                    val ms = (600 * Math.pow(2.2, attempt.toDouble())).toInt().coerceAtMost(15000)
                    kotlinx.coroutines.delay(ms.toLong())
                } else {
                    throw e
                }
            }
        }
        throw lastEx ?: PanApiException("网络请求失败")
    }

    private fun doRequest(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        timeoutSeconds: Int
    ): HttpResponse {
        val useProxy = try {
            com.gezi.downloader.AppContext.settingsStore.useSystemProxy
        } catch (_: Exception) {
            true
        }
        val conn = (if (useProxy) URL(url).openConnection()
        else URL(url).openConnection(java.net.Proxy.NO_PROXY)) as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = timeoutSeconds * 1000
            conn.readTimeout = timeoutSeconds * 1000
            conn.instanceFollowRedirects = true
            for ((k, v) in headers) {
                conn.setRequestProperty(k, v)
            }
            if (body != null) {
                conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8")
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }

            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""

            // 解析 Set-Cookie
            val cookies = mutableMapOf<String, String>()
            val rawHeaders = conn.headerFields
            rawHeaders?.entries?.forEach { (k, values) ->
                if (k != null && k.equals("Set-Cookie", ignoreCase = true)) {
                    values?.forEach { v ->
                        val eq = v.indexOf('=')
                        if (eq > 0) {
                            val name = v.substring(0, eq).trim()
                            val value = v.substring(eq + 1).substringBefore(';').trim()
                            if (name.isNotEmpty() && value.isNotEmpty()) cookies[name] = value
                        }
                    }
                }
            }

            return HttpResponse(status, text, rawHeaders ?: emptyMap(), cookies)
        } finally {
            conn.disconnect()
        }
    }
}

/** 把 Map 转成 JSONObject（用于请求体）。 */
fun mapToJson(map: Map<String, Any?>): JSONObject {
    val o = JSONObject()
    for ((k, v) in map) o.put(k, v)
    return o
}
