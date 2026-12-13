package com.gezi.downloader.pan

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/** 阿里云盘设备签名的结果。 */
data class AliyunSignatureResult(
    val signature: String,
    val publicKey: String
)

/**
 * 阿里云盘网页版「设备会话」签名（secp256k1）。
 * 摘要 = sha256("{appId}:{deviceId}:{userId}:{nonce}")，
 * 紧凑签名 = r(64 hex) + s(64 hex) + recovery(2 hex)。
 */
object AliyunSignature {
    const val APP_ID = "5dde4e1bdf9e4966b387ba58f4b3fdc3"

    private val P = hexToBigInt("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F")
    private val N = hexToBigInt("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141")
    private val GX = hexToBigInt("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798")
    private val GY = hexToBigInt("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8")
    private val HALF_N = N.shiftRight(1)
    private val random = SecureRandom()

    private data class Point(val x: BigInteger, val y: BigInteger, val infinity: Boolean = false)

    private fun infinity(): Point = Point(BigInteger.ZERO, BigInteger.ZERO, true)
    private fun basePoint(): Point = Point(GX, GY)

    private fun mod(v: BigInteger, m: BigInteger): BigInteger {
        val r = v.mod(m)
        return if (r.signum() < 0) r.add(m) else r
    }

    private fun double(p: Point): Point {
        if (p.infinity) return p
        if (p.y.signum() == 0) return infinity()
        // a = 0 -> lambda = 3x^2 / 2y
        val lambda = mod(mod(BigInteger.valueOf(3).multiply(p.x).multiply(p.x), P)
            .multiply(modInverse(mod(BigInteger.valueOf(2).multiply(p.y), P), P)), P)
        val x3 = mod(lambda.multiply(lambda).subtract(BigInteger.valueOf(2).multiply(p.x)), P)
        val y3 = mod(lambda.multiply(p.x.subtract(x3)).subtract(p.y), P)
        return Point(x3, y3)
    }

    private fun add(p: Point, q: Point): Point {
        if (p.infinity) return q
        if (q.infinity) return p
        if (p.x == q.x) {
            if (mod(p.y.add(q.y), P).signum() == 0) return infinity()
            return double(p)
        }
        val lambda = mod(mod(q.y.subtract(p.y), P).multiply(modInverse(mod(q.x.subtract(p.x), P), P)), P)
        val x3 = mod(lambda.multiply(lambda).subtract(p.x).subtract(q.x), P)
        val y3 = mod(lambda.multiply(p.x.subtract(x3)).subtract(p.y), P)
        return Point(x3, y3)
    }

    private fun multiply(k0: BigInteger, p: Point): Point {
        if (p.infinity || k0.signum() == 0) return infinity()
        var k = mod(k0, N)
        if (k.signum() == 0) return infinity()
        var result = infinity()
        var addend = p
        while (k.signum() > 0) {
            if (k.testBit(0)) result = add(result, addend)
            addend = double(addend)
            k = k.shiftRight(1)
        }
        return result
    }

    private fun modInverse(value0: BigInteger, m: BigInteger): BigInteger {
        val a = mod(value0, m)
        if (a.signum() == 0) throw IllegalStateException("模逆不存在：被除数为 0。")
        var oldR = a
        var r = m
        var oldS = BigInteger.ONE
        var s = BigInteger.ZERO
        while (r.signum() != 0) {
            val q = oldR.divide(r)
            var tmp = oldR.subtract(q.multiply(r)); oldR = r; r = tmp
            tmp = oldS.subtract(q.multiply(s)); oldS = s; s = tmp
        }
        if (oldR != BigInteger.ONE) throw IllegalStateException("模逆不存在：两数不互素。")
        return mod(oldS, m)
    }

    private fun hexToBigInt(hex: String): BigInteger {
        var h = hex
        if (h.length % 2 == 1) h = "0$h"
        return BigInteger(h, 16)
    }

    private fun toBigEndian(value: BigInteger, length: Int): ByteArray {
        // BigInteger.toByteArray() 为大端序，最高位为 1 时会多出一个 0x00 符号字节，
        // 需从头部剔除（而不是从尾部），再取低 length 字节。
        val be = value.toByteArray()
        var offset = 0
        while (offset < be.size - 1 && be[offset].toInt() == 0) offset++
        val count = be.size - offset
        if (count > length) throw IllegalArgumentException("数值超出目标字节长度。")
        val out = ByteArray(length)
        System.arraycopy(be, offset, out, length - count, count)
        return out
    }

    private fun toHex(value: BigInteger, bytes: Int): String {
        val be = toBigEndian(value, bytes)
        val sb = StringBuilder(bytes * 2)
        for (b in be) sb.append(String.format("%02x", b))
        return sb.toString()
    }

    private fun newBigIntFromBigEndian(buf: ByteArray, offset: Int, count: Int): BigInteger {
        val be = ByteArray(count)
        System.arraycopy(buf, offset, be, 0, count)
        return BigInteger(1, be)
    }

    fun newPrivateKeyHex(): String {
        val buf = ByteArray(32)
        while (true) {
            random.nextBytes(buf)
            val d = BigInteger(1, buf)
            if (d.signum() > 0 && d < N) return toHex(d, 32)
        }
    }

    fun derivePublicKeyHex(privateKeyHex: String): String {
        val d = requirePrivateKey(privateKeyHex)
        val pub = multiply(d, basePoint())
        if (pub.infinity) throw IllegalStateException("阿里设备公钥推导失败。")
        return "04" + toHex(pub.x, 32) + toHex(pub.y, 32)
    }

    private fun requirePrivateKey(privateKeyHex: String): BigInteger {
        if (privateKeyHex.length != 64 || !privateKeyHex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' })
            throw IllegalArgumentException("阿里设备私钥格式无效（需 64 位十六进制）。")
        val d = hexToBigInt(privateKeyHex)
        if (d.signum() <= 0 || d >= N) throw IllegalArgumentException("阿里设备私钥超出曲线阶范围。")
        return d
    }

    private fun digest(deviceId: String, userId: String, nonce: Int): ByteArray {
        val message = "$APP_ID:$deviceId:$userId:$nonce"
        return MessageDigest.getInstance("SHA-256").digest(message.toByteArray(Charsets.UTF_8))
    }

    fun sign(privateKeyHex: String, deviceId: String, userId: String, nonce: Int = 0): AliyunSignatureResult {
        val d = requirePrivateKey(privateKeyHex)
        if (deviceId.isEmpty()) throw IllegalArgumentException("阿里设备 ID 不能为空。")
        if (userId.isEmpty()) throw IllegalArgumentException("阿里账号 user_id 不能为空。")

        val pub = multiply(d, basePoint())
        if (pub.infinity) throw IllegalStateException("阿里设备公钥推导失败。")

        val digestBytes = digest(deviceId, userId, nonce)
        val e = BigInteger(1, digestBytes)

        // 手动 ECDSA 签名（secp256k1）
        val r: BigInteger
        val s0: BigInteger
        while (true) {
            val kBuf = ByteArray(32)
            var k: BigInteger
            do {
                random.nextBytes(kBuf)
                k = BigInteger(1, kBuf)
            } while (k.signum() == 0 || k >= N)

            val rPoint = multiply(k, basePoint())
            if (rPoint.infinity) continue
            val rr = mod(rPoint.x, N)
            if (rr.signum() == 0) continue
            val ss = mod(modInverse(k, N).multiply(e.add(rr.multiply(d))), N)
            if (ss.signum() == 0) continue
            r = rr
            s0 = ss
            break
        }

        var s = s0
        if (s > HALF_N) s = N.subtract(s)

        val recovery = computeRecovery(r, s, digestBytes, pub)
        return AliyunSignatureResult(
            signature = toHex(r, 32) + toHex(s, 32) + String.format("%02x", recovery),
            publicKey = "04" + toHex(pub.x, 32) + toHex(pub.y, 32)
        )
    }

    private fun computeRecovery(r: BigInteger, s: BigInteger, digestBytes: ByteArray, pub: Point): Int {
        val e = BigInteger(1, digestBytes)
        val w = modInverse(s, N)
        val u1 = mod(e.multiply(w), N)
        val u2 = mod(r.multiply(w), N)
        val point = add(multiply(u1, basePoint()), multiply(u2, pub))
        if (point.infinity) return 0
        var bit = if (point.y.testBit(0)) 1 else 0
        if (point.x >= N) bit = bit or 2
        return bit
    }
}
