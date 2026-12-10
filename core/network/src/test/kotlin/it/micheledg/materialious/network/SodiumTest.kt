package it.micheledg.materialious.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Vectors made by `libsodium-wrappers-sumo`, the library the web client uses. */
class SodiumTest {
    private val golden = Json.parseToJsonElement(
        javaClass.getResourceAsStream("/sodium-golden.json")!!.readBytes().toString(Charsets.UTF_8),
    ).jsonObject

    private fun field(group: String, name: String) = golden.getValue(group).jsonObject.getValue(name).jsonPrimitive.content
    private fun bytes(group: String, name: String) = SodiumBase64.decode(field(group, name))

    @Test
    fun `opens a sealed box made by libsodium`() {
        val plain = Sodium.sealOpen(bytes("sealed", "cipher"), bytes("sealed", "publicKey"), bytes("sealed", "privateKey"))!!
        assertEquals(field("sealed", "plain"), plain.toString(Charsets.UTF_8))
    }

    @Test
    fun `a sealed box for another key does not open`() {
        val other = Sodium.boxKeyPair()
        assertNull(Sodium.sealOpen(bytes("sealed", "cipher"), other.publicKey, other.privateKey))
    }

    @Test
    fun `seal then open round trips`() {
        val pair = Sodium.boxKeyPair()
        val sealed = Sodium.sealBox("hello".toByteArray(), pair.publicKey)
        assertEquals("hello", Sodium.sealOpen(sealed, pair.publicKey, pair.privateKey)!!.toString(Charsets.UTF_8))
    }

    @Test
    fun `opens a secretbox made by libsodium and makes the same bytes`() {
        val key = bytes("secretbox", "key")
        val nonce = bytes("secretbox", "nonce")
        val cipher = bytes("secretbox", "cipher")
        assertEquals(field("secretbox", "plain"), Sodium.secretBoxOpen(cipher, nonce, key)!!.toString(Charsets.UTF_8))
        assertArrayEquals(cipher, Sodium.secretBox(field("secretbox", "plain").toByteArray(), nonce, key))
    }

    @Test
    fun `a tampered secretbox is refused`() {
        val cipher = bytes("secretbox", "cipher").also { it[20] = (it[20].toInt() xor 1).toByte() }
        assertNull(Sodium.secretBoxOpen(cipher, bytes("secretbox", "nonce"), bytes("secretbox", "key")))
    }
}
