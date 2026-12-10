package it.micheledg.materialious.data

import it.micheledg.materialious.network.Sodium
import it.micheledg.materialious.network.SodiumBase64

/**
 * The account's field cipher, the way the web client does it (`encryption.ts`): `crypto_secretbox_easy` with a
 * fresh 24-byte nonce per field, and `crypto_generichash(32, value, masterKey)` for row ids; every binary
 * value is URL-safe base64 without padding.
 */
class MasterKeyCipher(private val masterKey: ByteArray) : FieldCipher {
    override fun seal(text: String): Sealed {
        val nonce = Sodium.randomBytes(24)
        val box = Sodium.secretBox(text.toByteArray(Charsets.UTF_8), nonce, masterKey)
        return Sealed(SodiumBase64.encode(box), SodiumBase64.encode(nonce))
    }

    override fun open(cipher: String, nonce: String): String? = runCatching {
        Sodium.secretBoxOpen(SodiumBase64.decode(cipher), SodiumBase64.decode(nonce), masterKey)?.toString(Charsets.UTF_8)
    }.getOrNull()

    override fun rowKey(value: String): String =
        SodiumBase64.encode(Sodium.genericHash(value.toByteArray(Charsets.UTF_8), masterKey))
}
