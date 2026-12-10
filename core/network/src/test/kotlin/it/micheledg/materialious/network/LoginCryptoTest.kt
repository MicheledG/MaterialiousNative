package it.micheledg.materialious.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The login hash must equal libsodium's `crypto_pwhash` (the web client's `derivePassword.ts`). */
class LoginCryptoTest {
    private val golden = Json.parseToJsonElement(
        javaClass.getResourceAsStream("/argon2-golden.json")!!.readBytes().toString(Charsets.UTF_8),
    ).jsonObject

    private fun hex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    @Test
    fun `Argon2id with libsodium's interactive limits gives libsodium's bytes`() {
        val hash = LoginCrypto.derivePasswordHash(
            golden.getValue("password").jsonPrimitive.content.toCharArray(),
            hex(golden.getValue("saltHex").jsonPrimitive.content),
            iterations = golden.getValue("opslimit").jsonPrimitive.content.toInt(),
            memoryKiB = golden.getValue("memlimit").jsonPrimitive.content.toInt() / 1024,
        )
        assertEquals(golden.getValue("hashHex").jsonPrimitive.content, hash.joinToString("") { "%02x".format(it) })
        assertEquals(golden.getValue("hashB64").jsonPrimitive.content, SodiumBase64.encode(hash))
    }

    @Test
    fun `the sensitive limits are four passes over one gibibyte`() {
        assertEquals(4, LoginCrypto.OPS_LIMIT_SENSITIVE)
        assertEquals(1024 * 1024, LoginCrypto.MEM_LIMIT_SENSITIVE_KIB)
    }
}
