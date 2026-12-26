package io.github.armaxlab.doubleseal.wallet

import io.github.armaxlab.doubleseal.signer.MlDsaParameterSet
import io.github.armaxlab.doubleseal.signer.MlDsaSigner
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** Test 3 of SEP-5. */
private const val PHRASE = "bench hurt jump file august wise shallow faculty impulse spring exact slush " +
    "thunder author capable act festival slice deposit sauce coconut afford frown better"

class RecoveryPhraseTest {
    @Test
    fun `keys are the same as in other implementations`() = runBlocking {
        var seed = byteArrayOf()
        val keys = RecoveryPhrase.keys(PHRASE) {
            seed = it
            NoSigner
        }
        assertEquals("GC3MMSXBWHL6CPOAVERSJITX7BH76YU252WGLUOM5CJX3E7UCYZBTPJQ", keys.ed25519.getAccountId())
        // From Python: hashlib.pbkdf2_hmac, then HKDF with hmac.
        assertContentEquals("f2268d41d8198ea34b87705893d09f545fc4789441de8f45b59113f60e0d063a".hexToByteArray(), seed)
    }

    @Test
    fun `HKDF matches RFC 5869 test case 1`() {
        val output = RecoveryPhrase.hkdfSha256(
            input = ByteArray(22) { 0x0b },
            salt = "000102030405060708090a0b0c".hexToByteArray(),
            info = "f0f1f2f3f4f5f6f7f8f9".hexToByteArray(),
        )
        assertContentEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf".hexToByteArray(), output)
    }

    @Test
    fun `accepts only 24 words with a valid checksum`() = runBlocking {
        assertTrue(RecoveryPhrase.isValid(PHRASE))
        assertTrue(RecoveryPhrase.isValid(RecoveryPhrase.generate()))
        val words = PHRASE.split(' ')
        val refused = listOf(
            "",
            "illness spike retreat truth genius clock brain pass fit cave bargain toe",
            (words.drop(1) + words.first()).joinToString(" "),
            (words.dropLast(1) + "stellarr").joinToString(" "),
        )
        for (phrase in refused) {
            assertFalse(RecoveryPhrase.isValid(phrase), phrase)
            assertFailsWith<IllegalArgumentException> { RecoveryPhrase.keys(phrase) { NoSigner } }
        }
    }

    @Test
    fun `typed text is normalized`() {
        assertEquals("bench hurt jump", RecoveryPhrase.normalize("  Bench\nhurt   JUMP "))
    }
}

private object NoSigner : MlDsaSigner {
    override val parameterSet = MlDsaParameterSet.ML_DSA_65
    override val publicKey = byteArrayOf()

    override suspend fun sign(message: ByteArray, context: ByteArray) = error("not used")
}
