package it.micheledg.materialious.data

import it.micheledg.materialious.network.SodiumBase64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MasterKeyCipherTest {
    private val key = ByteArray(32) { it.toByte() }
    private val cipher = MasterKeyCipher(key)

    @Test fun sealThenOpenRoundTripsWithAFreshNonceEachTime() {
        val a = cipher.seal("héllo")
        val b = cipher.seal("héllo")
        assertNotEquals(a.nonce, b.nonce)
        assertEquals("héllo", cipher.open(a.cipher, a.nonce))
    }

    @Test fun aWrongKeyOrATamperedFieldDoesNotOpen() {
        val sealed = cipher.seal("secret")
        assertNull(MasterKeyCipher(ByteArray(32) { 9 }).open(sealed.cipher, sealed.nonce))
        assertNull(cipher.open("not base64 !!", sealed.nonce))
    }

    /** Made with BLAKE2b (key 0..31, 32 bytes out), which is what libsodium's keyed `crypto_generichash` computes. */
    @Test fun rowKeysAreKeyedBlake2b() {
        assertEquals("j95XYIjSW3h-g2J8jDbRXTD2CQEI2_qgjHx5KXHUEV8", cipher.rowKey("UCuAXFkgsw1L7xaCfnd5JJOw"))
        assertEquals(43, SodiumBase64.encode(ByteArray(32)).length)
    }
}
