package it.micheledg.materialious.network

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/**
 * Argon2id as libsodium's `crypto_pwhash` computes it (version 1.3, one lane). A phone uses the
 * native libsodium, whose memory is outside the Java heap; the JVM tests use [BouncyArgon2].
 */
fun interface Argon2 {
    /** [memoryKiB] in kibibytes, like libsodium's `memlimit / 1024`. */
    fun hash(password: ByteArray, salt: ByteArray, passes: Int, memoryKiB: Int, length: Int): ByteArray
}

object BouncyArgon2 : Argon2 {
    override fun hash(password: ByteArray, salt: ByteArray, passes: Int, memoryKiB: Int, length: Int): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(passes)
            .withMemoryAsKB(memoryKiB)
            .withParallelism(1)
            .withSalt(salt)
            .build()
        val generator = Argon2BytesGenerator()
        generator.init(params)
        val out = ByteArray(length)
        generator.generateBytes(password, out)
        return out
    }
}

/**
 * The two key derivations of a password account, ported from `src/lib/workers/derivePassword.ts`
 * and `deriveDecryptionKey` in `src/lib/api/backend/index.ts`:
 *
 * - the login hash: `OPSLIMIT_SENSITIVE` (4 passes) and `MEMLIMIT_SENSITIVE` (1 GiB), 32 bytes;
 * - the decryption key: `OPSLIMIT_INTERACTIVE` (2 passes) and `MEMLIMIT_INTERACTIVE` (64 MiB), 32 bytes.
 *
 * Both parameter sets are part of every account's stored data and cannot change without a server
 * migration.
 */
object LoginCrypto {
    const val OPS_LIMIT_SENSITIVE = 4
    const val MEM_LIMIT_SENSITIVE_KIB = 1024 * 1024
    const val OPS_LIMIT_INTERACTIVE = 2
    const val MEM_LIMIT_INTERACTIVE_KIB = 64 * 1024
    const val HASH_BYTES = 32

    fun derivePasswordHash(
        password: CharArray,
        salt: ByteArray,
        iterations: Int = OPS_LIMIT_SENSITIVE,
        memoryKiB: Int = MEM_LIMIT_SENSITIVE_KIB,
        argon: Argon2 = BouncyArgon2,
    ): ByteArray = withPassword(password) { argon.hash(it, salt, iterations, memoryKiB, HASH_BYTES) }

    fun deriveDecryptionKey(password: CharArray, salt: ByteArray, argon: Argon2 = BouncyArgon2): ByteArray =
        derivePasswordHash(password, salt, OPS_LIMIT_INTERACTIVE, MEM_LIMIT_INTERACTIVE_KIB, argon)

    private inline fun <T> withPassword(password: CharArray, block: (ByteArray) -> T): T {
        val pw = String(password).toByteArray(Charsets.UTF_8)
        try {
            return block(pw)
        } finally {
            pw.fill(0)
        }
    }
}
