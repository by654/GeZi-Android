package com.gezi.downloader.download

import java.net.URLDecoder
import java.net.URLEncoder

object RemoteUrl {
    data class Endpoint(
        val scheme: String,
        val host: String,
        val port: Int,
        val user: String,
        val pass: String,
        val path: String
    )

    fun parse(raw: String): Endpoint? {
        val url = raw.trim()
        val idx = url.indexOf("://")
        if (idx <= 0) return null
        val scheme = url.substring(0, idx).lowercase()
        if (scheme != "ftp" && scheme != "sftp") return null
        val rest = url.substring(idx + 3)
        if (rest.isEmpty()) return null
        val slash = rest.indexOf('/')
        val authority = if (slash >= 0) rest.substring(0, slash) else rest
        val path = if (slash >= 0) rest.substring(slash) else "/"
        val at = authority.lastIndexOf('@')
        var user = ""
        var pass = ""
        var hostPort = authority
        if (at >= 0) {
            hostPort = authority.substring(at + 1)
            val info = authority.substring(0, at)
            val ci = info.indexOf(':')
            if (ci >= 0) {
                user = decode(info.substring(0, ci))
                pass = decode(info.substring(ci + 1))
            } else {
                user = decode(info)
            }
        }
        if (hostPort.isEmpty()) return null
        val defaultPort = if (scheme == "sftp") 22 else 21
        var host: String
        var port = defaultPort
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close < 0) return null
            host = hostPort.substring(1, close)
            val tail = hostPort.substring(close + 1)
            if (tail.startsWith(":") && tail.length > 1) port = tail.substring(1).toIntOrNull() ?: defaultPort
        } else {
            val ci = hostPort.lastIndexOf(':')
            if (ci >= 0 && hostPort.indexOf(':') == ci) {
                host = hostPort.substring(0, ci)
                port = hostPort.substring(ci + 1).toIntOrNull() ?: defaultPort
            } else {
                host = hostPort
            }
        }
        if (host.isEmpty()) return null
        val decodedPath = path.split('/').joinToString("/") { if (it.isEmpty()) it else decode(it) }
        return Endpoint(scheme, host, port, user, pass, decodedPath.ifEmpty { "/" })
    }

    fun withCredentials(raw: String, user: String, pass: String): String {
        val ep = parse(raw) ?: return raw.trim()
        var u = user.ifEmpty { ep.user }
        val p = if (user.isNotEmpty() || pass.isNotEmpty()) pass else ep.pass
        if (u.isEmpty() && p.isNotEmpty()) u = "anonymous"
        val hasPass = p.isNotEmpty() || pass.isNotEmpty() || ep.pass.isNotEmpty()
        val uPart = if (u.isNotEmpty()) encode(u) + if (hasPass) ":" + encode(p) else "" else ""
        val auth = if (uPart.isNotEmpty()) uPart + "@" else ""
        val hostPart = if (ep.host.contains(':')) "[${ep.host}]" else ep.host
        val pathPart = ep.path.split('/').joinToString("/") { if (it.isEmpty()) it else encode(it) }
        return "${ep.scheme}://$auth$hostPart:${ep.port}$pathPart"
    }

    private fun decode(s: String): String =
        runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    private fun encode(s: String): String =
        URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
