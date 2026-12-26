package io.github.armaxlab.doubleseal.app

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What the wallet needs to find its account and show the balance. */
class PublicKeys(val feePayer: String, val mlDsa: ByteArray)

/**
 * Keeps the recovery phrase encrypted under an AES key that never leaves the
 * Android Keystore.
 *
 * If the phone has a screen lock, the Keystore uses that key only within
 * [UNLOCK_SECONDS] after the lock was confirmed. Android deletes the key for good
 * when the screen lock is removed; the phrase on paper is then the only way back.
 */
class KeyVault(context: Context, private val name: String = "wallet") {
    private val phraseFile = File(context.noBackupFilesDir, "$name.phrase")
    private val publicFile = File(context.noBackupFilesDir, "$name.public")
    private val keyguard = context.getSystemService(KeyguardManager::class.java)

    val isEmpty: Boolean get() = !phraseFile.exists()

    val hasScreenLock: Boolean get() = keyguard.isDeviceSecure

    fun store(phrase: String, keys: PublicKeys, requireUnlock: Boolean = hasScreenLock) {
        check(isEmpty) { "There are keys on this phone already" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, newKey(requireUnlock))
        val sealed = cipher.iv + cipher.doFinal(phrase.encodeToByteArray())
        // The phrase goes last: once it is there, the vault counts as filled.
        write(publicFile, keys.feePayer.encodeToByteArray() + keys.mlDsa)
        write(phraseFile, sealed)
    }

    fun publicKeys(): PublicKeys {
        val bytes = publicFile.readBytes()
        return PublicKeys(bytes.decodeToString(0, ACCOUNT_ID_LENGTH), bytes.copyOfRange(ACCOUNT_ID_LENGTH, bytes.size))
    }

    fun phrase(): String {
        val sealed = phraseFile.readBytes()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // Newer Android versions delete the key instead of keeping it as invalidated.
        val key = keyStore().getKey(name, null) as SecretKey? ?: throw KeyPermanentlyInvalidatedException()
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, IV_LENGTH))
        return cipher.doFinal(sealed, IV_LENGTH, sealed.size - IV_LENGTH).decodeToString()
    }

    fun clear() {
        phraseFile.delete()
        publicFile.delete()
        keyStore().deleteEntry(name)
    }

    private fun write(file: File, bytes: ByteArray) {
        // Renamed into place, so a crash cannot leave half a file behind.
        val temporary = File(file.path + ".tmp")
        temporary.writeBytes(bytes)
        check(temporary.renameTo(file)) { "Could not write ${file.name}" }
    }

    private fun keyStore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun newKey(requireUnlock: Boolean): SecretKey {
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val spec = KeyGenParameterSpec.Builder(name, purposes)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        if (requireUnlock) {
            spec.setUserAuthenticationRequired(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val unlocks = KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
                spec.setUserAuthenticationParameters(UNLOCK_SECONDS, unlocks)
            } else {
                @Suppress("DEPRECATION")
                spec.setUserAuthenticationValidityDurationSeconds(UNLOCK_SECONDS)
            }
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            .apply { init(spec.build()) }
            .generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val ACCOUNT_ID_LENGTH = 56
        const val UNLOCK_SECONDS = 15
    }
}
