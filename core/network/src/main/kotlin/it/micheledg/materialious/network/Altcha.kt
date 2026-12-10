package it.micheledg.materialious.network

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.params.KeyParameter

data class AltchaSolution(val counter: Long, val derivedKeyHex: String, val timeMs: Long)

/**
 * Solves the sign-in proof of work (`altcha-lib` v2, `PBKDF2/SHA-256`, `uint32` counter mode):
 * the password of attempt `n` is the 16-byte nonce followed by `n` as four big-endian bytes, and
 * the first key whose bytes start with `keyPrefix` is the answer. Attempts are split over threads,
 * each testing every N-th counter, as the web client's workers do.
 */
object Altcha {
    private fun hex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    fun solve(challenge: JsonObject, threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 16), timeoutMs: Long = 240_000): AltchaSolution {
        val p = challenge.getValue("parameters").jsonObject
        val algorithm = p.getValue("algorithm").jsonPrimitive.content
        require(algorithm == "PBKDF2/SHA-256") { "Unsupported captcha algorithm $algorithm" }
        val nonce = hex(p.getValue("nonce").jsonPrimitive.content)
        val salt = hex(p.getValue("salt").jsonPrimitive.content)
        val cost = p.getValue("cost").jsonPrimitive.content.toInt()
        val keyLength = p["keyLength"]?.jsonPrimitive?.contentOrNull?.toInt() ?: 32
        val prefixText = p.getValue("keyPrefix").jsonPrimitive.content.lowercase()
        val started = System.currentTimeMillis()
        val found = AtomicReference<AltchaSolution?>(null)
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val tasks = (0 until threads).map { start ->
                Callable {
                    val password = ByteArray(nonce.size + 4)
                    System.arraycopy(nonce, 0, password, 0, nonce.size)
                    var counter = start.toLong()
                    while (found.get() == null) {
                        if (System.currentTimeMillis() - started > timeoutMs) return@Callable
                        password[nonce.size] = (counter ushr 24).toByte()
                        password[nonce.size + 1] = (counter ushr 16).toByte()
                        password[nonce.size + 2] = (counter ushr 8).toByte()
                        password[nonce.size + 3] = counter.toByte()
                        val gen = PKCS5S2ParametersGenerator(SHA256Digest())
                        gen.init(password, salt, cost)
                        val key = (gen.generateDerivedParameters(keyLength * 8) as KeyParameter).key
                        val keyHex = key.joinToString("") { "%02x".format(it) }
                        if (keyHex.startsWith(prefixText)) {
                            found.compareAndSet(null, AltchaSolution(counter, keyHex, System.currentTimeMillis() - started))
                            return@Callable
                        }
                        counter += threads
                    }
                }
            }
            pool.invokeAll(tasks)
        } finally {
            pool.shutdownNow()
        }
        return found.get() ?: throw BackendException("The sign-in proof of work did not finish in ${timeoutMs / 1000}s")
    }

    /** The `captchaPayload` the login route takes: the solution next to the challenge it answers. */
    fun payload(challenge: JsonObject, solution: AltchaSolution): JsonObject = buildJsonObject {
        put("solution", buildJsonObject {
            put("counter", solution.counter)
            put("derivedKey", solution.derivedKeyHex)
            put("time", solution.timeMs)
        })
        put("challenge", challenge)
    }

}
