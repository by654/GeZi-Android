package com.gezi.downloader.download

import java.io.BufferedReader
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.Writer
import java.net.InetSocketAddress
import java.net.Socket

object FtpRemote {
    private const val TIMEOUT_MS = 20_000
    private const val CTRL_TIMEOUT_MS = 15_000

    fun size(raw: String): Long? = try {
        val ep = RemoteUrl.parse(raw) ?: return null
        val s = FtpSession(ep)
        s.use {
            it.connect()
            it.login()
            it.size(ep.path)
        }
    } catch (_: Exception) {
        null
    }

    fun openStream(raw: String, offset: Long): InputStream {
        val ep = RemoteUrl.parse(raw) ?: throw IOException("FTP 地址无效")
        val s = FtpSession(ep)
        try {
            s.connect()
            s.login()
            return s.retrieve(ep.path, offset)
        } catch (e: Exception) {
            try { s.close() } catch (_: Exception) {}
            throw e
        }
    }

    private class FtpSession(private val ep: RemoteUrl.Endpoint) : Closeable {
        private val ctrl = Socket()
        private lateinit var reader: BufferedReader
        private lateinit var writer: Writer
        private var dataSocket: Socket? = null

        fun connect() {
            ctrl.connect(InetSocketAddress(ep.host, ep.port), CTRL_TIMEOUT_MS)
            ctrl.soTimeout = CTRL_TIMEOUT_MS
            reader = BufferedReader(InputStreamReader(ctrl.getInputStream(), Charsets.UTF_8))
            writer = OutputStreamWriter(ctrl.getOutputStream(), Charsets.UTF_8)
            val (code, msg) = readReply()
            if (code != 220) throw IOException("FTP 连接失败：$code $msg")
        }

        private fun send(cmd: String) {
            writer.write(cmd + "\r\n")
            writer.flush()
        }

        private fun readReply(): Pair<Int, String> {
            val first = reader.readLine() ?: throw IOException("FTP 服务器断开连接")
            val code = first.take(3).toIntOrNull() ?: throw IOException("FTP 响应异常：$first")
            val sb = StringBuilder(first)
            if (first.length > 3 && first[3] == '-') {
                while (true) {
                    val line = reader.readLine() ?: break
                    sb.append('\n').append(line)
                    if (line.length > 3 && line.startsWith("$code ")) break
                }
            }
            return code to sb.toString()
        }

        private fun expect(codes: Set<Int>, what: String): String {
            val (code, msg) = readReply()
            if (code !in codes) throw IOException("FTP $what 失败：$code $msg")
            return msg
        }

        fun login() {
            send("USER ${ep.user.ifEmpty { "anonymous" }}")
            val first = readReply().first
            if (first == 331) {
                send("PASS ${ep.pass}")
                val code = readReply().first
                if (code != 230 && code != 202) throw IOException("FTP 登录失败（$code），请检查账号密码")
            } else if (first != 230 && first != 202) {
                throw IOException("FTP 登录失败（$first）")
            }
            try {
                send("OPTS UTF8 ON")
                readReply()
            } catch (_: Exception) {
            }
            send("TYPE I")
            expect(setOf(200), "TYPE I")
        }

        fun size(path: String): Long? {
            send("SIZE $path")
            val (code, msg) = readReply()
            if (code != 213) return null
            return msg.lineSequence().first().substringAfter("213").trim().toLongOrNull()
        }

        private fun enterPassive(): Socket {
            send("PASV")
            val msg = expect(setOf(227), "PASV")
            val m = Regex("\\((\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)\\)").find(msg)
                ?: throw IOException("FTP PASV 响应异常：$msg")
            val g = m.groupValues
            val retHost = "${g[1]}.${g[2]}.${g[3]}.${g[4]}"
            val port = g[5].toInt() * 256 + g[6].toInt()
            val host = if (retHost.startsWith("0.") || retHost.startsWith("10.") ||
                retHost.startsWith("127.") || retHost.startsWith("192.168.") ||
                retHost.startsWith("172.") || retHost.startsWith("169.254.")
            ) ep.host else retHost
            val s = Socket()
            s.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            s.soTimeout = TIMEOUT_MS
            dataSocket = s
            return s
        }

        fun retrieve(path: String, offset: Long): InputStream {
            if (offset > 0) {
                send("REST $offset")
                val (code, msg) = readReply()
                if (code != 350) throw IOException("FTP 不支持断点续传（REST $offset -> $code $msg）")
            }
            val ds = enterPassive()
            send("RETR $path")
            val (code, msg) = readReply()
            if (code != 150 && code != 125) throw IOException("FTP RETR 失败：$code $msg")
            val inner = ds.getInputStream()
            return object : InputStream() {
                override fun read(): Int = inner.read()

                override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len)

                override fun close() {
                    try { inner.close() } catch (_: Exception) {}
                    try { ds.close() } catch (_: Exception) {}
                    try { closeSession() } catch (_: Exception) {}
                }
            }
        }

        private fun closeSession() {
            try { send("QUIT") } catch (_: Exception) {}
            try { ctrl.close() } catch (_: Exception) {}
        }

        override fun close() {
            try { dataSocket?.close() } catch (_: Exception) {}
            closeSession()
        }
    }
}
