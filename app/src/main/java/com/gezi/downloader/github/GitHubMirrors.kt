package com.gezi.downloader.github

import android.content.Context
import com.gezi.downloader.AppContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.HttpURLConnection
import java.net.URL

data class MirrorNode(
    val id: String,
    val label: String,
    val prefix: String,
    val builtin: Boolean = true
)

data class MirrorProbe(
    val node: MirrorNode,
    val ok: Boolean,
    val latencyMs: Long
)

object GitHubMirrors {

    private const val PREFS = "gezi_github"
    private const val PROBE_TIMEOUT_MS = 5000
    private const val RANK_TTL_MS = 10 * 60 * 1000L

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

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

    fun isCustom(node: MirrorNode): Boolean = !node.builtin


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

    fun blacklist(id: String, minutes: Long = 30) {
        prefs().edit().putLong("block_$id", System.currentTimeMillis() + minutes * 60_000L).apply()
    }

    fun isBlocked(id: String): Boolean = prefs().getLong("block_$id", 0L) > System.currentTimeMillis()

    fun unblock(id: String) {
        prefs().edit().remove("block_$id").apply()
    }

    fun unblockAll() {
        nodes().forEach { unblock(it.id) }
    }

    fun blockedNodes(): List<String> = nodes().filter { isBlocked(it.id) }.map { it.label }


    fun mapUrl(node: MirrorNode, original: String): String =
        if (node.prefix.isEmpty()) original else node.prefix + original


    fun probe(url: String, timeoutMs: Int = PROBE_TIMEOUT_MS): Long = inspect(url, timeoutMs).latencyMs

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
            val chunked = conn.getHeaderField("Transfer-Encoding")?.contains("chunked", true) == true
            val total = if (contentRange.contains('/')) {
                contentRange.substringAfterLast('/').toLongOrNull() ?: 0L
            } else length
            val ok = when {
                code == 206 && contentRange.isNotEmpty() -> true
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
        list.forEach { probe ->
            if (probe.ok) unblock(probe.node.id) else blacklist(probe.node.id, 30)
        }
        val sorted = list.sortedWith(
            compareBy<MirrorProbe> { isBlocked(it.node.id) }
                .thenByDescending { it.ok }
                .thenBy { if (it.ok) it.latencyMs else Long.MAX_VALUE }
                .thenByDescending { successCount(it.node.id) }
        )
        sorted.forEach { record(it.node.id, it.ok, it.latencyMs) }
        cachedRank = System.currentTimeMillis() to sorted
        return sorted
    }

    fun cachedNodes(): List<MirrorProbe> = cachedRank?.second ?: emptyList()

    suspend fun candidates(url: String, sampleUrl: String = url, force: Boolean = false): List<String> {
        val ranked = rank(sampleUrl, force)
        return ranked.map { mapUrl(it.node, url) }.distinct()
    }

    fun fallbackCandidates(url: String): List<String> =
        nodes().map { mapUrl(it, url) }.distinct()

    fun describeRank(ranked: List<MirrorProbe>): String {
        val okList = ranked.filter { it.ok }
        if (okList.isEmpty()) return "全部节点都不可用（已尝试 ${ranked.size} 个）"
        val best = okList.first()
        return "${best.node.label} · ${best.latencyMs}ms" +
            if (okList.size > 1) "（${okList.size} 个可用）" else "（仅此 1 个可用）"
    }
}
