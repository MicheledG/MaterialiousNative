package it.micheledg.materialious.network

import java.security.SecureRandom
import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.engines.XSalsa20Engine
import org.bouncycastle.crypto.macs.Poly1305
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV
import org.bouncycastle.math.ec.rfc7748.X25519

class KeyPair(val publicKey: ByteArray, val privateKey: ByteArray)

/**
 * The libsodium operations the account data uses, on BouncyCastle so they run on the JVM and on a
 * phone with no native library: `crypto_secretbox_easy`, `crypto_box_keypair`, `crypto_box_seal`
 * and `crypto_box_seal_open`. Tested against vectors made by `libsodium-wrappers-sumo`, the web
 * client's own library.
 */
object Sodium {
    private val random = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also(random::nextBytes)

    /** `crypto_generichash` with a key: BLAKE2b, [outLength] bytes (32 by default, libsodium's own default). */
    fun genericHash(message: ByteArray, key: ByteArray, outLength: Int = 32): ByteArray {
        val digest = Blake2bDigest(key, outLength, null, null)
        digest.update(message, 0, message.size)
        return ByteArray(outLength).also { digest.doFinal(it, 0) }
    }

    fun boxKeyPair(): KeyPair {
        val priv = randomBytes(32)
        val pub = ByteArray(32)
        X25519.scalarMultBase(priv, 0, pub, 0)
        return KeyPair(pub, priv)
    }

    /** `crypto_secretbox_easy`: 16 byte tag, then the ciphertext. */
    fun secretBox(message: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray {
        require(nonce.size == 24 && key.size == 32)
        val engine = XSalsa20Engine()
        engine.init(true, ParametersWithIV(KeyParameter(key), nonce))
        val polyKey = ByteArray(32)
        engine.processBytes(ByteArray(32), 0, 32, polyKey, 0)
        val cipher = ByteArray(message.size)
        engine.processBytes(message, 0, message.size, cipher, 0)
        val mac = Poly1305()
        mac.init(KeyParameter(polyKey))
        mac.update(cipher, 0, cipher.size)
        val tag = ByteArray(16)
        mac.doFinal(tag, 0)
        return tag + cipher
    }

    /** `crypto_secretbox_open_easy`; null when the tag does not match. */
    fun secretBoxOpen(box: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray? {
        require(nonce.size == 24 && key.size == 32)
        if (box.size < 16) return null
        val engine = XSalsa20Engine()
        engine.init(false, ParametersWithIV(KeyParameter(key), nonce))
        val polyKey = ByteArray(32)
        engine.processBytes(ByteArray(32), 0, 32, polyKey, 0)
        val cipher = box.copyOfRange(16, box.size)
        val mac = Poly1305()
        mac.init(KeyParameter(polyKey))
        mac.update(cipher, 0, cipher.size)
        val tag = ByteArray(16)
        mac.doFinal(tag, 0)
        var diff = 0
        for (i in 0 until 16) diff = diff or (tag[i].toInt() xor box[i].toInt())
        if (diff != 0) return null
        val plain = ByteArray(cipher.size)
        engine.processBytes(cipher, 0, cipher.size, plain, 0)
        return plain
    }

    /** `crypto_box_seal`: an anonymous message only the holder of [publicKey]'s private key opens. */
    fun sealBox(message: ByteArray, publicKey: ByteArray): ByteArray {
        val eph = boxKeyPair()
        val nonce = sealNonce(eph.publicKey, publicKey)
        return eph.publicKey + secretBox(message, nonce, boxBeforeNm(publicKey, eph.privateKey))
    }

    /** `crypto_box_seal_open`; null when it is not for this key pair. */
    fun sealOpen(sealed: ByteArray, publicKey: ByteArray, privateKey: ByteArray): ByteArray? {
        if (sealed.size < 32 + 16) return null
        val epk = sealed.copyOfRange(0, 32)
        val nonce = sealNonce(epk, publicKey)
        val shared = runCatching { boxBeforeNm(epk, privateKey) }.getOrNull() ?: return null
        return secretBoxOpen(sealed.copyOfRange(32, sealed.size), nonce, shared)
    }

    private fun sealNonce(epk: ByteArray, pk: ByteArray): ByteArray {
        val digest = Blake2bDigest(24 * 8)
        digest.update(epk, 0, 32)
        digest.update(pk, 0, 32)
        return ByteArray(24).also { digest.doFinal(it, 0) }
    }

    /** `crypto_box_beforenm`: X25519, then HSalsa20 over the shared point. */
    private fun boxBeforeNm(theirPublic: ByteArray, myPrivate: ByteArray): ByteArray {
        val point = ByteArray(32)
        X25519.scalarMult(myPrivate, 0, theirPublic, 0, point, 0)
        check(point.any { it.toInt() != 0 }) { "Low order point" }
        return hsalsa20(point, ByteArray(16))
    }

    private fun rotl(v: Int, c: Int) = (v shl c) or (v ushr (32 - c))

    private fun le(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)

    internal fun hsalsa20(key: ByteArray, input: ByteArray): ByteArray {
        val x = IntArray(16)
        x[0] = 0x61707865; x[5] = 0x3320646e; x[10] = 0x79622d32; x[15] = 0x6b206574
        for (i in 0 until 4) { x[1 + i] = le(key, 4 * i); x[11 + i] = le(key, 16 + 4 * i); x[6 + i] = le(input, 4 * i) }
        repeat(10) {
            x[4] = x[4] xor rotl(x[0] + x[12], 7); x[8] = x[8] xor rotl(x[4] + x[0], 9)
            x[12] = x[12] xor rotl(x[8] + x[4], 13); x[0] = x[0] xor rotl(x[12] + x[8], 18)
            x[9] = x[9] xor rotl(x[5] + x[1], 7); x[13] = x[13] xor rotl(x[9] + x[5], 9)
            x[1] = x[1] xor rotl(x[13] + x[9], 13); x[5] = x[5] xor rotl(x[1] + x[13], 18)
            x[14] = x[14] xor rotl(x[10] + x[6], 7); x[2] = x[2] xor rotl(x[14] + x[10], 9)
            x[6] = x[6] xor rotl(x[2] + x[14], 13); x[10] = x[10] xor rotl(x[6] + x[2], 18)
            x[3] = x[3] xor rotl(x[15] + x[11], 7); x[7] = x[7] xor rotl(x[3] + x[15], 9)
            x[11] = x[11] xor rotl(x[7] + x[3], 13); x[15] = x[15] xor rotl(x[11] + x[7], 18)
            x[1] = x[1] xor rotl(x[0] + x[3], 7); x[2] = x[2] xor rotl(x[1] + x[0], 9)
            x[3] = x[3] xor rotl(x[2] + x[1], 13); x[0] = x[0] xor rotl(x[3] + x[2], 18)
            x[6] = x[6] xor rotl(x[5] + x[4], 7); x[7] = x[7] xor rotl(x[6] + x[5], 9)
            x[4] = x[4] xor rotl(x[7] + x[6], 13); x[5] = x[5] xor rotl(x[4] + x[7], 18)
            x[11] = x[11] xor rotl(x[10] + x[9], 7); x[8] = x[8] xor rotl(x[11] + x[10], 9)
            x[9] = x[9] xor rotl(x[8] + x[11], 13); x[10] = x[10] xor rotl(x[9] + x[8], 18)
            x[12] = x[12] xor rotl(x[15] + x[14], 7); x[13] = x[13] xor rotl(x[12] + x[15], 9)
            x[14] = x[14] xor rotl(x[13] + x[12], 13); x[15] = x[15] xor rotl(x[14] + x[13], 18)
        }
        val out = ByteArray(32)
        val words = intArrayOf(x[0], x[5], x[10], x[15], x[6], x[7], x[8], x[9])
        for (i in 0 until 8) for (j in 0 until 4) out[4 * i + j] = (words[i] ushr (8 * j)).toByte()
        return out
    }
}
