package com.gezi.downloader.github

import android.content.Context
import com.gezi.downloader.AppContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.HttpURLConnection
import java.net.URL

/** 一个加速节点：把原始 GitHub 地址前面拼上 prefix，空串表示直连。 */
data class MirrorNode(
    val id: String,
    val label: String,
    val prefix: String,
    val builtin: Boolean = true
)

/** 一次探测的结果。 */
data class MirrorProbe(
    val node: MirrorNode,
    val ok: Boolean,
    val latencyMs: Long
)

/**
 * GitHub 加速节点池。
 *
 * 这里不做「猜」：每个节点都必须**实测通过**才会被用于下载，判据是
 * - 返回 206 且带 `Content-Range`（镜像正确透传了 Range），或
 * - 返回 200 且 `Content-Type` 不是 HTML/JSON（排除「200 但内容是错误页」这个最坑的情况）。
 *
 * 公共镜像站域名换得很勤，所以节点表是「内置若干 + 用户可增删」，
 * 统计（成功/失败/延迟）本地持久化，排序时优先用实测延迟。
 */
object GitHubMirrors {

    private const val PREFS = "gezi_github"
    private const val PROBE_TIMEOUT_MS = 5000
    private const val RANK_TTL_MS = 10 * 60 * 1000L

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** 直连。相对其它节点 id 固定为 "direct"。 */
    val DIRECT = MirrorNode("direct", "直连 GitHub", "")

    private val builtin = listOf(
        DIRECT,
        MirrorNode("ghfast", "ghfast.top", "https://ghfast.top/"),
        MirrorNode("ghproxy", "gh-proxy.com", "https://gh-proxy.com/"),
        MirrorNode("ghproxynet", "gh-proxy.net", "https://gh-proxy.net/"),
        MirrorNode("gitproxy", "gitproxy.click", "https://gitproxy.click/")
    )

    private fun prefs(): android.content.SharedPreferences =
        AppContext.app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------- 节点表 ----------------

    /** 内置 + 用户自定义节点。 */
    fun nodes(): List<MirrorNode> {
        val custom = prefs().getStringSet("custom_nodes", emptySet()).orEmpty()
            .mapNotNull { raw ->
                val parts = raw.split('|')
                if (parts.size < 2) null
                else MirrorNode(
                    id = "u_" + parts[0].hashCode().toString(16),
                    label = parts[0],
                    prefix = parts[1].let { if (it.endsWith("/")) it else "$it/" },
                    builtin = false
                )
            }
            .sortedBy { it.label }
        return builtin + custom
    }

    fun addCustom(label: String, prefix: String): Boolean {
        val l = label.trim().ifEmpty { prefix.trim() }
        val p = prefix.trim()
        if (p.isEmpty() || (!p.startsWith("http://") && !p.startsWith("https://"))) return false
        val cur = prefs().getStringSet("custom_nodes", emptySet()).orEmpty().toMutableSet()
        if (cur.any { it.substringAfter('|') == p }) return false
        cur.add("$l|$p")
        prefs().edit().putStringSet("custom_nodes", cur).apply()
        return true
    }

    fun removeCustom(node: MirrorNode) {
        val cur = prefs().getStringSet("custom_nodes", emptySet()).orEmpty().toMutableSet()
        cur.removeAll { it.substringBefore('|') == node.label && it.substringAfter('|') == node.prefix }
        prefs().edit().putStringSet("custom_nodes", cur).apply()
    }

    /** 某个节点是否是用户自己加的（可删）。 */
    fun isCustom(node: MirrorNode): Boolean = !node.builtin

    // ---------------- 统计 ----------------

    fun successCount(id: String): Int = prefs().getInt("ok_$id", 0)
    fun failCount(id: String): Int = prefs().getInt("fail_$id", 0)
    fun lastLatency(id: String): Long = prefs().getLong("ms_$id", 0L)

    fun record(id: String, ok: Boolean, ms: Long) {
        val p = prefs()
        val e = p.edit()
        if (ok) {
            e.putInt("ok_$id", p.getInt("ok_$id", 0) + 1)
            if (ms > 0) e.putLong("ms_$id", ms)
        } else {
            e.putInt("fail_$id", p.getInt("fail_$id", 0) + 1)
        }
        e.apply()
    }

    fun resetStats() {
        val p = prefs()
        val e = p.edit()
        nodes().forEach { n ->
            e.remove("ok_${n.id}")
            e.remove("fail_${n.id}")
            e.remove("ms_${n.id}")
        }
        e.apply()
    }

    // ---------------- 地址改写 ----------------

    fun mapUrl(node: MirrorNode, original: String): String =
        if (node.prefix.isEmpty()) original else node.prefix + original

    // ---------------- 探测 ----------------

    /**
     * 探测单个地址能否真的下载。
     * @return 成功返回耗时（毫秒），失败返回 -1。
     */
    fun probe(url: String, timeoutMs: Int = PROBE_TIMEOUT_MS): Long = inspect(url, timeoutMs).latencyMs

    /** 探测结果（含文件总大小，单文件直链模式下用来补 size）。 */
    data class ProbeInfo(val ok: Boolean, val latencyMs: Long, val size: Long)

    fun inspect(url: String, timeoutMs: Int = PROBE_TIMEOUT_MS): ProbeInfo {
        var conn: HttpURLConnection? = null
        return try {
            val start = System.currentTimeMillis()
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=0-0")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", UA)
            }
            val code = conn.responseCode
            val type = (conn.contentType ?: "").lowercase()
            val contentRange = conn.getHeaderField("Content-Range") ?: ""
            val length = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: 0L
            // codeload 生成的源码包是边打边发（chunked、无 Content-Length），
            // 但它是真的能下，不能只因为「没有长度」就判死。
            val chunked = conn.getHeaderField("Transfer-Encoding")?.contains("chunked", true) == true
            val total = if (contentRange.contains('/')) {
                contentRange.substringAfterLast('/').toLongOrNull() ?: 0L
            } else length
            val ok = when {
                code == 206 && contentRange.isNotEmpty() -> true
                // 有的节点忽略 Range 直接回全量：只要不是 HTML/JSON 错误页也算能用
                code == 200 && !type.contains("html") && !type.contains("json") &&
                    (length > 0 || chunked) -> true
                else -> false
            }
            val cost = System.currentTimeMillis() - start
            ProbeInfo(ok, if (ok) cost else -1L, if (ok) total else 0L)
        } catch (_: Exception) {
            ProbeInfo(false, -1L, 0L)
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    @Volatile
    private var cachedRank: Pair<Long, List<MirrorProbe>>? = null

    /**
     * 并发探测所有节点，按「能用的按延迟升序、不能用的按历史成功率」排序。
     * 结果缓存 10 分钟——节点是否可用是站点级属性，不必每个文件都测。
     */
    suspend fun rank(sampleUrl: String, force: Boolean = false): List<MirrorProbe> {
        cachedRank?.let { (at, list) ->
            if (!force && System.currentTimeMillis() - at < RANK_TTL_MS) return list
        }
        val list = coroutineScope {
            nodes().map { node ->
                async(Dispatchers.IO) {
                    val ms = probe(mapUrl(node, sampleUrl))
                    MirrorProbe(node, ms >= 0, ms)
                }
            }.awaitAll()
        }
        val sorted = list.sortedWith(
            compareByDescending<MirrorProbe> { it.ok }
                .thenBy { if (it.ok) it.latencyMs else Long.MAX_VALUE }
                .thenByDescending { successCount(it.node.id) }
        )
        sorted.forEach { record(it.node.id, it.ok, it.latencyMs) }
        cachedRank = System.currentTimeMillis() to sorted
        return sorted
    }

    /** 当前可用节点列表（已按实测排序）。 */
    fun cachedNodes(): List<MirrorProbe> = cachedRank?.second ?: emptyList()

    /**
     * 为某个地址生成候选链：可用的在前（按延迟），不可用的按历史成功率为后备。
     * 这样即使全部探测失败，下载器仍会拿到一份「直连 + 常用镜像」的列表去试。
     */
    suspend fun candidates(url: String, sampleUrl: String = url, force: Boolean = false): List<String> {
        val ranked = rank(sampleUrl, force)
        return ranked.map { mapUrl(it.node, url) }.distinct()
    }

    /** 用不上网络状态时的兜底顺序。 */
    fun fallbackCandidates(url: String): List<String> =
        nodes().map { mapUrl(it, url) }.distinct()

    /** 给界面展示的一句话（不带令牌、不带完整 URL）。 */
    fun describeRank(ranked: List<MirrorProbe>): String {
        val okList = ranked.filter { it.ok }
        if (okList.isEmpty()) return "全部节点都不可用（已尝试 ${ranked.size} 个）"
        val best = okList.first()
        return "${best.node.label} · ${best.latencyMs}ms" +
            if (okList.size > 1) "（${okList.size} 个可用）" else "（仅此 1 个可用）"
    }
}
