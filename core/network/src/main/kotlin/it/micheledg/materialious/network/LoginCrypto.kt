package it.micheledg.materialious.network

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/**
 * The login hash: libsodium `crypto_pwhash` with its default algorithm (Argon2id, version 1.3),
 * 32 bytes, `OPSLIMIT_SENSITIVE` (4 passes) and `MEMLIMIT_SENSITIVE` (1 GiB), one lane.
 * Port of `src/lib/workers/derivePassword.ts`.
 *
 * The 1 GiB memory cost is a property of every account's stored hash and cannot change without
 * a server migration; on a phone it is the sign-in's main risk (a spike of its own).
 */
object LoginCrypto {
    const val OPS_LIMIT_SENSITIVE = 4
    const val MEM_LIMIT_SENSITIVE_KIB = 1024 * 1024
    const val HASH_BYTES = 32

    fun derivePasswordHash(
        password: CharArray,
        salt: ByteArray,
        iterations: Int = OPS_LIMIT_SENSITIVE,
        memoryKiB: Int = MEM_LIMIT_SENSITIVE_KIB,
    ): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(iterations)
            .withMemoryAsKB(memoryKiB)
            .withParallelism(1)
            .withSalt(salt)
            .build()
        val generator = Argon2BytesGenerator()
        generator.init(params)
        val out = ByteArray(HASH_BYTES)
        val pw = String(password).toByteArray(Charsets.UTF_8)
        try {
            generator.generateBytes(pw, out)
        } finally {
            pw.fill(0)
        }
        return out
    }
}
