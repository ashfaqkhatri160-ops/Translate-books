package com.example.engine

import java.math.BigInteger
import java.security.SecureRandom
import java.util.Base64

/**
 * Dependency-free, standards-compliant pure-Kotlin implementation of libsodium's
 * `crypto_box_seal` (X25519 + BLAKE2b-24 nonce + HSalsa20 + XSalsa20-Poly1305)
 * required by GitHub Actions Secrets REST API v3.
 *
 * Output wire format: `ephemeralPublicKey (32B) || Poly1305Tag (16B) || ciphertext (N B)`
 * encoded with standard Base64 (no wrap).
 */
object GitHubSealedBox {

    private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24 = BigInteger.valueOf(121665)
    private val BASE_POINT = ByteArray(32).apply { this[0] = 9 }
    private val SIGMA = "expand 32-byte k".toByteArray(Charsets.US_ASCII)

    private val BLAKE2B_IV = longArrayOf(
        0x6a09e667f3bcc908L, -0x4498517a7b3558c5L, 0x3c6ef372fe94f82bL, -0x5ab00ac5a0e2c90fL,
        0x510e527fade682d1L, -0x64fa9773d4c193e1L, 0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L,
    )

    private val BLAKE2B_SIGMA = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
        intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
        intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
        intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
        intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
        intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
        intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
        intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
        intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
    )

    private val P1305_MOD = BigInteger.ONE.shiftLeft(130).subtract(BigInteger.valueOf(5))
    private val P1305_MASK_128 = BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE)

    /**
     * Encrypts [secretValue] with the GitHub repository's Base64-encoded 32-byte X25519 public key.
     */
    fun sealToBase64(secretValue: String, recipientPublicKeyBase64: String): String {
        val pk = Base64.getDecoder().decode(recipientPublicKeyBase64.trim())
        val sealed = sealBytes(secretValue.toByteArray(Charsets.UTF_8), pk)
        return Base64.getEncoder().encodeToString(sealed)
    }

    /**
     * Pure libsodium `crypto_box_seal` byte transform.
     */
    fun sealBytes(
        message: ByteArray,
        recipientPublicKey: ByteArray,
        ephemeralSecretSeed: ByteArray? = null,
    ): ByteArray {
        require(recipientPublicKey.size == 32) { "X25519 public key must be 32 bytes (got ${recipientPublicKey.size})." }
        val ephSk = ephemeralSecretSeed?.copyOf(32) ?: ByteArray(32).also { SecureRandom().nextBytes(it) }
        val ephPk = x25519(ephSk, BASE_POINT)
        val nonce = blake2b24(ephPk + recipientPublicKey)
        val shared = x25519(ephSk, recipientPublicKey)
        val boxKey = hsalsa20(shared, ByteArray(16))
        val boxCipher = secretboxSeal(message, nonce, boxKey)
        return ephPk + boxCipher
    }

    /**
     * Inverse of [sealBytes] — primarily used to mathematically verify round-trip correctness.
     */
    internal fun openBytes(
        sealedBox: ByteArray,
        recipientPublicKey: ByteArray,
        recipientSecretKey: ByteArray,
    ): ByteArray {
        require(sealedBox.size >= 48) { "Sealed box is too short (${sealedBox.size} bytes)." }
        require(recipientPublicKey.size == 32 && recipientSecretKey.size == 32)
        val ephPk = sealedBox.copyOfRange(0, 32)
        val boxCipher = sealedBox.copyOfRange(32, sealedBox.size)
        val nonce = blake2b24(ephPk + recipientPublicKey)
        val shared = x25519(recipientSecretKey, ephPk)
        val boxKey = hsalsa20(shared, ByteArray(16))
        return secretboxOpen(boxCipher, nonce, boxKey)
    }

    internal fun publicKeyFromSecret(secretKey: ByteArray): ByteArray = x25519(secretKey, BASE_POINT)

    // --- RFC 7748 X25519 ---

    private fun x25519(scalarBytes: ByteArray, uBytes: ByteArray): ByteArray {
        val k = clampScalar(scalarBytes)
        val u = decodeUCoordinate(uBytes)
        var x1 = u
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = u
        var z3 = BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val kt = if (k.testBit(t)) 1 else 0
            swap = swap xor kt
            if (swap != 0) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = kt

            val a = modP(x2.add(z2))
            val aa = modP(a.multiply(a))
            val b = modP(x2.subtract(z2))
            val bb = modP(b.multiply(b))
            val e = modP(aa.subtract(bb))
            val c = modP(x3.add(z3))
            val d = modP(x3.subtract(z3))
            val da = modP(d.multiply(a))
            val cb = modP(c.multiply(b))
            val daPlusCb = modP(da.add(cb))
            val daMinusCb = modP(da.subtract(cb))
            x3 = modP(daPlusCb.multiply(daPlusCb))
            z3 = modP(x1.multiply(modP(daMinusCb.multiply(daMinusCb))))
            x2 = modP(aa.multiply(bb))
            z2 = modP(e.multiply(modP(aa.add(modP(A24.multiply(e))))))
        }

        if (swap != 0) {
            val tx = x2; x2 = x3; x3 = tx
            val tz = z2; z2 = z3; z3 = tz
        }

        val res = modP(x2.multiply(z2.modInverse(P)))
        return encodeLittleEndian(res, 32)
    }

    private fun clampScalar(bytes: ByteArray): BigInteger {
        val c = bytes.copyOf(32)
        c[0] = (c[0].toInt() and 248).toByte()
        c[31] = ((c[31].toInt() and 127) or 64).toByte()
        return decodeLittleEndian(c)
    }

    private fun decodeUCoordinate(bytes: ByteArray): BigInteger {
        val c = bytes.copyOf(32)
        c[31] = (c[31].toInt() and 127).toByte()
        return modP(decodeLittleEndian(c))
    }

    private fun modP(v: BigInteger): BigInteger {
        val r = v.mod(P)
        return if (r.signum() < 0) r.add(P) else r
    }

    private fun decodeLittleEndian(bytes: ByteArray): BigInteger {
        val rev = ByteArray(bytes.size)
        for (i in bytes.indices) rev[bytes.size - 1 - i] = bytes[i]
        return BigInteger(1, rev)
    }

    private fun encodeLittleEndian(value: BigInteger, size: Int): ByteArray {
        val out = ByteArray(size)
        var v = value
        for (i in 0 until size) {
            out[i] = v.and(BigInteger.valueOf(0xFF)).toByte()
            v = v.shiftRight(8)
        }
        return out
    }

    // --- RFC 7693 BLAKE2b (24-byte digest for crypto_box_seal nonce) ---

    private fun blake2b24(input: ByteArray): ByteArray {
        val outLen = 24
        val h = BLAKE2B_IV.copyOf()
        h[0] = h[0] xor (0x01010000L or outLen.toLong())

        val paddedLen = if (input.isEmpty()) 128 else ((input.size + 127) / 128) * 128
        val padded = input.copyOf(paddedLen)
        val numBlocks = paddedLen / 128

        for (b in 0 until numBlocks) {
            val isLast = b == numBlocks - 1
            val offset = if (isLast) input.size.toLong() else (b + 1L) * 128L
            val m = LongArray(16) { i -> loadLe64(padded, b * 128 + i * 8) }
            blake2bCompress(h, m, offset, isLast)
        }

        val full = ByteArray(64)
        for (i in 0 until 8) storeLe64(full, i * 8, h[i])
        return full.copyOf(outLen)
    }

    private fun blake2bCompress(h: LongArray, m: LongArray, t0: Long, last: Boolean) {
        val v = LongArray(16)
        for (i in 0 until 8) {
            v[i] = h[i]
            v[i + 8] = BLAKE2B_IV[i]
        }
        v[12] = v[12] xor t0
        if (last) v[14] = v[14].inv()

        fun g(a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
            v[a] = v[a] + v[b] + x
            v[d] = (v[d] xor v[a]).rotateRight(32)
            v[c] = v[c] + v[d]
            v[b] = (v[b] xor v[c]).rotateRight(24)
            v[a] = v[a] + v[b] + y
            v[d] = (v[d] xor v[a]).rotateRight(16)
            v[c] = v[c] + v[d]
            v[b] = (v[b] xor v[c]).rotateRight(63)
        }

        for (r in 0 until 12) {
            val s = BLAKE2B_SIGMA[r]
            g(0, 4, 8, 12, m[s[0]], m[s[1]])
            g(1, 5, 9, 13, m[s[2]], m[s[3]])
            g(2, 6, 10, 14, m[s[4]], m[s[5]])
            g(3, 7, 11, 15, m[s[6]], m[s[7]])
            g(0, 5, 10, 15, m[s[8]], m[s[9]])
            g(1, 6, 11, 12, m[s[10]], m[s[11]])
            g(2, 7, 8, 13, m[s[12]], m[s[13]])
            g(3, 4, 9, 14, m[s[14]], m[s[15]])
        }
        for (i in 0 until 8) h[i] = h[i] xor v[i] xor v[i + 8]
    }

    // --- HSalsa20 & XSalsa20 ---

    private fun salsa20Core(input: IntArray, addInput: Boolean): IntArray {
        val x = input.copyOf()
        fun qr(a: Int, b: Int, c: Int, d: Int) {
            x[b] = x[b] xor (x[a] + x[d]).rotateLeft(7)
            x[c] = x[c] xor (x[b] + x[a]).rotateLeft(9)
            x[d] = x[d] xor (x[c] + x[b]).rotateLeft(13)
            x[a] = x[a] xor (x[d] + x[c]).rotateLeft(18)
        }
        repeat(10) {
            qr(0, 4, 8, 12)
            qr(5, 9, 13, 1)
            qr(10, 14, 2, 6)
            qr(15, 3, 7, 11)
            qr(0, 1, 2, 3)
            qr(5, 6, 7, 4)
            qr(10, 11, 8, 9)
            qr(15, 12, 13, 14)
        }
        if (addInput) {
            for (i in 0 until 16) x[i] += input[i]
        }
        return x
    }

    private fun hsalsa20(key32: ByteArray, in16: ByteArray): ByteArray {
        val state = IntArray(16)
        state[0] = loadLe32(SIGMA, 0)
        state[1] = loadLe32(key32, 0)
        state[2] = loadLe32(key32, 4)
        state[3] = loadLe32(key32, 8)
        state[4] = loadLe32(key32, 12)
        state[5] = loadLe32(SIGMA, 4)
        state[6] = loadLe32(in16, 0)
        state[7] = loadLe32(in16, 4)
        state[8] = loadLe32(in16, 8)
        state[9] = loadLe32(in16, 12)
        state[10] = loadLe32(SIGMA, 8)
        state[11] = loadLe32(key32, 16)
        state[12] = loadLe32(key32, 20)
        state[13] = loadLe32(key32, 24)
        state[14] = loadLe32(key32, 28)
        state[15] = loadLe32(SIGMA, 12)
        val out = salsa20Core(state, addInput = false)
        val bytes = ByteArray(32)
        val pick = intArrayOf(0, 5, 10, 15, 6, 7, 8, 9)
        for (i in pick.indices) storeLe32(bytes, i * 4, out[pick[i]])
        return bytes
    }

    private fun xsalsa20Xor(input: ByteArray, nonce24: ByteArray, key32: ByteArray): ByteArray {
        val subKey = hsalsa20(key32, nonce24.copyOfRange(0, 16))
        val out = ByteArray(input.size)
        val state = IntArray(16)
        state[0] = loadLe32(SIGMA, 0)
        state[1] = loadLe32(subKey, 0)
        state[2] = loadLe32(subKey, 4)
        state[3] = loadLe32(subKey, 8)
        state[4] = loadLe32(subKey, 12)
        state[5] = loadLe32(SIGMA, 4)
        state[6] = loadLe32(nonce24, 16)
        state[7] = loadLe32(nonce24, 20)
        state[10] = loadLe32(SIGMA, 8)
        state[11] = loadLe32(subKey, 16)
        state[12] = loadLe32(subKey, 20)
        state[13] = loadLe32(subKey, 24)
        state[14] = loadLe32(subKey, 28)
        state[15] = loadLe32(SIGMA, 12)

        var counter = 0L
        var offset = 0
        val block = ByteArray(64)
        while (offset < input.size) {
            state[8] = (counter and 0xFFFFFFFFL).toInt()
            state[9] = ((counter ushr 32) and 0xFFFFFFFFL).toInt()
            val stream = salsa20Core(state, addInput = true)
            for (i in 0 until 16) storeLe32(block, i * 4, stream[i])
            val len = minOf(64, input.size - offset)
            for (i in 0 until len) out[offset + i] = (input[offset + i].toInt() xor block[i].toInt()).toByte()
            offset += len
            counter++
        }
        return out
    }

    // --- NaCl crypto_secretbox (XSalsa20-Poly1305) ---

    private fun secretboxSeal(message: ByteArray, nonce24: ByteArray, key32: ByteArray): ByteArray {
        val padded = ByteArray(32 + message.size)
        System.arraycopy(message, 0, padded, 32, message.size)
        val xored = xsalsa20Xor(padded, nonce24, key32)
        val polyKey = xored.copyOfRange(0, 32)
        val cipher = xored.copyOfRange(32, xored.size)
        val tag = poly1305Mac(cipher, polyKey)
        return tag + cipher
    }

    private fun secretboxOpen(tagAndCipher: ByteArray, nonce24: ByteArray, key32: ByteArray): ByteArray {
        require(tagAndCipher.size >= 16) { "Ciphertext too short." }
        val tag = tagAndCipher.copyOfRange(0, 16)
        val cipher = tagAndCipher.copyOfRange(16, tagAndCipher.size)
        val zeroBlock = xsalsa20Xor(ByteArray(32), nonce24, key32)
        val expected = poly1305Mac(cipher, zeroBlock)
        var diff = 0
        for (i in 0 until 16) diff = diff or (tag[i].toInt() xor expected[i].toInt())
        require(diff == 0) { "Poly1305 authentication tag mismatch." }
        val padded = ByteArray(32 + cipher.size)
        System.arraycopy(cipher, 0, padded, 32, cipher.size)
        return xsalsa20Xor(padded, nonce24, key32).copyOfRange(32, padded.size)
    }

    private fun poly1305Mac(msg: ByteArray, key32: ByteArray): ByteArray {
        val rBytes = key32.copyOfRange(0, 16)
        rBytes[3] = (rBytes[3].toInt() and 15).toByte()
        rBytes[7] = (rBytes[7].toInt() and 15).toByte()
        rBytes[11] = (rBytes[11].toInt() and 15).toByte()
        rBytes[15] = (rBytes[15].toInt() and 15).toByte()
        rBytes[4] = (rBytes[4].toInt() and 252).toByte()
        rBytes[8] = (rBytes[8].toInt() and 252).toByte()
        rBytes[12] = (rBytes[12].toInt() and 252).toByte()

        val r = decodeLittleEndian(rBytes)
        val s = decodeLittleEndian(key32.copyOfRange(16, 32))
        var acc = BigInteger.ZERO
        var offset = 0
        while (offset < msg.size) {
            val len = minOf(16, msg.size - offset)
            val block = ByteArray(len + 1)
            System.arraycopy(msg, offset, block, 0, len)
            block[len] = 1
            acc = acc.add(decodeLittleEndian(block)).multiply(r).mod(P1305_MOD)
            offset += len
        }
        val tag = acc.add(s).and(P1305_MASK_128)
        return encodeLittleEndian(tag, 16)
    }

    // --- Little-endian word helpers ---

    private fun loadLe32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun storeLe32(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
        b[o + 2] = ((v ushr 16) and 0xFF).toByte()
        b[o + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun loadLe64(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFFL) or
            ((b[o + 1].toLong() and 0xFFL) shl 8) or
            ((b[o + 2].toLong() and 0xFFL) shl 16) or
            ((b[o + 3].toLong() and 0xFFL) shl 24) or
            ((b[o + 4].toLong() and 0xFFL) shl 32) or
            ((b[o + 5].toLong() and 0xFFL) shl 40) or
            ((b[o + 6].toLong() and 0xFFL) shl 48) or
            ((b[o + 7].toLong() and 0xFFL) shl 56)

    private fun storeLe64(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 8) b[o + i] = ((v ushr (i * 8)) and 0xFFL).toByte()
    }

    private fun Int.rotateLeft(n: Int): Int = (this shl n) or (this ushr (32 - n))
    private fun Long.rotateRight(n: Int): Long = (this ushr n) or (this shl (64 - n))
}
