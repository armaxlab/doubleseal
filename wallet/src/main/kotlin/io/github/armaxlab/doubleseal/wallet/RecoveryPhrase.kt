package io.github.armaxlab.doubleseal.wallet

import com.soneso.stellar.sdk.KeyPair
import com.soneso.stellar.sdk.sep.sep05.Mnemonic
import com.soneso.stellar.sdk.sep.sep05.MnemonicLanguage
import io.github.armaxlab.doubleseal.signer.MlDsaSigner
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The two keys of a [DoubleSealAccount], able to sign. */
class WalletKeys(val ed25519: KeyPair, val mlDsa: MlDsaSigner)

/** The 24 BIP-39 words that both keys of an account come from. */
object RecoveryPhrase {
    private const val WORDS = 24
    private val mlDsaInfo = "doubleseal/ml-dsa-65/v1".encodeToByteArray()

    suspend fun generate(): String = Mnemonic.generate24WordsMnemonic()

    /** [text] as typed by a person, in the form the other functions expect. */
    fun normalize(text: String): String = text.trim().lowercase().split(Regex("\\s+")).joinToString(" ")

    suspend fun isValid(phrase: String): Boolean =
        phrase.split(' ').size == WORDS && Mnemonic.validate(phrase, MnemonicLanguage.ENGLISH)

    /**
     * The keys of [phrase]. Ed25519 is the first account of SEP-5, as in other
     * Stellar wallets. The ML-DSA seed is HKDF-SHA-256 of the BIP-39 seed: there
     * is no standard path for ML-DSA yet, and neither key reveals the other.
     */
    suspend fun keys(phrase: String, mlDsa: (seed: ByteArray) -> MlDsaSigner): WalletKeys {
        require(isValid(phrase)) { "Not a valid 24-word recovery phrase" }
        return Mnemonic.from(phrase, MnemonicLanguage.ENGLISH).use {
            WalletKeys(it.getKeyPair(), mlDsa(hkdfSha256(it.getBip39Seed(), salt = ByteArray(32), mlDsaInfo)))
        }
    }

    /** The first 32 bytes of HKDF-SHA-256 (RFC 5869). */
    internal fun hkdfSha256(input: ByteArray, salt: ByteArray, info: ByteArray): ByteArray =
        hmac(key = hmac(salt, input), info + 1)

    private fun hmac(key: ByteArray, message: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(message)
}
