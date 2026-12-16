package com.gezi.downloader.download

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpProgressMonitor
import java.io.IOException
import java.io.InputStream
import java.util.Properties

object SftpRemote {
    private const val TIMEOUT_MS = 20_000

    private object NoopMonitor : SftpProgressMonitor {
        override fun init(op: Int, src: String?, dest: String?, max: Long) {}
        override fun count(count: Long): Boolean = true
        override fun end() {}
    }

    private fun connect(ep: RemoteUrl.Endpoint): Pair<Session, ChannelSftp> {
        if (ep.user.isEmpty()) throw IOException("SFTP 需要用户名")
        if (ep.pass.isEmpty()) throw IOException("SFTP 需要密码")
        val jsch = JSch()
        val session = jsch.getSession(ep.user, ep.host, ep.port)
        session.setPassword(ep.pass)
        val cfg = Properties()
        cfg["StrictHostKeyChecking"] = "no"
        cfg["PreferredAuthentications"] = "password,keyboard-interactive"
        session.setConfig(cfg)
        try {
            session.connect(TIMEOUT_MS)
            val ch = session.openChannel("sftp") as ChannelSftp
            try {
                ch.connect(TIMEOUT_MS)
            } catch (e: Exception) {
                try { ch.disconnect() } catch (_: Exception) {}
                throw e
            }
            return session to ch
        } catch (e: Exception) {
            try { session.disconnect() } catch (_: Exception) {}
            throw e
        }
    }

    private fun disconnect(session: Session?, ch: ChannelSftp?) {
        try { ch?.disconnect() } catch (_: Exception) {}
        try { session?.disconnect() } catch (_: Exception) {}
    }

    fun size(raw: String): Long? {
        val ep = RemoteUrl.parse(raw) ?: return null
        var session: Session? = null
        var ch: ChannelSftp? = null
        return try {
            val (s, c) = connect(ep)
            session = s
            ch = c
            val attrs = c.stat(ep.path)
            attrs.size
        } catch (_: Exception) {
            null
        } finally {
            disconnect(session, ch)
        }
    }

    fun openStream(raw: String, offset: Long): InputStream {
        val ep = RemoteUrl.parse(raw) ?: throw IOException("SFTP 地址无效")
        val (session, ch) = connect(ep)
        try {
            val inner = ch.get(ep.path, NoopMonitor, offset)
            return object : InputStream() {
                override fun read(): Int = inner.read()

                override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len)

                override fun close() {
                    try { inner.close() } catch (_: Exception) {}
                    disconnect(session, ch)
                }
            }
        } catch (e: Exception) {
            disconnect(session, ch)
            throw e
        }
    }
}
