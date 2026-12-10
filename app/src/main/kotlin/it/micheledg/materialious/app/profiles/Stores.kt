package it.micheledg.materialious.app.profiles

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The registry as one JSON file, replaced atomically. */
class FileRegistryStorage(private val file: File) : RegistryStorage {
    override fun read(): String? = file.takeIf { it.exists() }?.readText()

    override fun write(text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        check(tmp.renameTo(file) || run { file.delete(); tmp.renameTo(file) }) { "Could not write ${file.name}" }
    }
}

/**
 * Each profile's secrets sealed with its own AES-GCM key in the Android Keystore (alias per profile),
 * the ciphertext in a file of its own. Removing a profile deletes both, so nothing of it stays readable.
 */
class KeystoreSecretStore(context: Context) : SecretStore {
    private val dir = File(context.filesDir, "secrets").also { it.mkdirs() }
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun alias(id: String) = "materialious-profile-$id"
    private fun file(id: String) = File(dir, "$id.bin")

    private fun key(id: String): SecretKey {
        (keyStore.getKey(alias(id), null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias(id), KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    override fun put(profileId: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(profileId))
        file(profileId).writeBytes(cipher.iv + cipher.doFinal(value.toByteArray()))
    }

    override fun get(profileId: String): String? {
        val f = file(profileId).takeIf { it.exists() } ?: return null
        return runCatching {
            val bytes = f.readBytes()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(profileId), GCMParameterSpec(128, bytes, 0, 12))
            String(cipher.doFinal(bytes, 12, bytes.size - 12))
        }.getOrNull()
    }

    override fun delete(profileId: String) {
        file(profileId).delete()
        runCatching { keyStore.deleteEntry(alias(profileId)) }
    }
}
