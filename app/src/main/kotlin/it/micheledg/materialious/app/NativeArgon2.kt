package it.micheledg.materialious.app

import com.goterl.lazysodium.LazySodiumAndroid
import com.goterl.lazysodium.SodiumAndroid
import com.goterl.lazysodium.interfaces.PwHash
import com.sun.jna.NativeLong
import it.micheledg.materialious.network.Argon2

/**
 * The login hash on the phone's own libsodium: its 1 GiB of Argon2id memory is a native allocation,
 * which a Java-heap implementation (the JVM tests' [it.micheledg.materialious.network.BouncyArgon2])
 * cannot get on a device. The bytes are libsodium's `crypto_pwhash`, as the web client computes them.
 */
class NativeArgon2 : Argon2 {
    private val sodium by lazy { LazySodiumAndroid(SodiumAndroid()) }

    override fun hash(password: ByteArray, salt: ByteArray, passes: Int, memoryKiB: Int, length: Int): ByteArray {
        val out = ByteArray(length)
        val ok = sodium.cryptoPwHash(
            out, length, password, password.size, salt,
            passes.toLong(), NativeLong(memoryKiB * 1024L), PwHash.Alg.PWHASH_ALG_ARGON2ID13,
        )
        check(ok) { "libsodium could not allocate the Argon2id memory" }
        return out
    }
}
