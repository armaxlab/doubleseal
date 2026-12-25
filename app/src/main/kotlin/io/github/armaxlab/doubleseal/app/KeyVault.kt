package io.github.armaxlab.doubleseal.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the Ed25519 and ML-DSA seeds in one file, encrypted under an AES key that
 * never leaves the Android Keystore.
 *
 * That protects the file, not the signing: seeds are decrypted into this process
 * for each use. There is no export or recovery, so uninstalling the app loses the
 * account.
 */
class KeyVault(context: Context, private val name: String = "seeds") {
    private val file = File(context.noBackupFilesDir, name)

    val isEmpty: Boolean get() = !file.exists()

    fun <T> withEd25519Seed(block: (ByteArray) -> T): T = withSeed(0, block)

    fun <T> withMlDsaSeed(block: (ByteArray) -> T): T = withSeed(SEED_LENGTH, block)

    @Synchronized
    private fun <T> withSeed(offset: Int, block: (ByteArray) -> T): T {
        val seeds = if (isEmpty) create() else decrypt(file.readBytes())
        val seed = seeds.copyOfRange(offset, offset + SEED_LENGTH)
        try {
            return block(seed)
        } finally {
            seeds.fill(0)
            seed.fill(0)
        }
    }

    private fun create(): ByteArray {
        val seeds = ByteArray(2 * SEED_LENGTH).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, newKey())
        // Renamed into place, so a crash cannot leave half a file behind.
        val temporary = File(file.path + ".tmp")
        temporary.writeBytes(cipher.iv + cipher.doFinal(seeds))
        check(temporary.renameTo(file)) { "Could not store the keys" }
        return seeds
    }

    private fun decrypt(sealed: ByteArray): ByteArray {
        val key = KeyStore.getInstance(KEYSTORE).apply { load(null) }.getKey(name, null) as SecretKey
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, IV_LENGTH))
        return cipher.doFinal(sealed, IV_LENGTH, sealed.size - IV_LENGTH)
    }

    private fun newKey(): SecretKey {
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val spec = KeyGenParameterSpec.Builder(name, purposes)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val SEED_LENGTH = 32
    }
}
