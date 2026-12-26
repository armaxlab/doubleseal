package io.github.armaxlab.doubleseal.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.armaxlab.doubleseal.wallet.DoubleSealAccount
import io.github.armaxlab.doubleseal.wallet.PaymentResult
import io.github.armaxlab.doubleseal.wallet.RecoveryPhrase
import io.github.armaxlab.doubleseal.wallet.Seal
import io.github.armaxlab.doubleseal.wallet.StellarTestnet
import io.github.armaxlab.doubleseal.wallet.Xlm
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SigningTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val vault = KeyVault(context, "test")

    @After
    fun deleteTestKeys() = vault.clear()

    /** The expected key was derived with Python and Bouncy Castle. */
    @Test
    fun phraseGivesTheSameKeysAsOtherImplementations() = runBlocking {
        val keys = RecoveryPhrase.keys(SEP5_PHRASE, ::PqMobileSigner)
        assertEquals("GC3MMSXBWHL6CPOAVERSJITX7BH76YU252WGLUOM5CJX3E7UCYZBTPJQ", keys.ed25519.getAccountId())
        assertEquals(
            "f15315033f170240b24417addb91a3373b4e27519df6d9e2c2f5ce74525e31da",
            MessageDigest.getInstance("SHA-256").digest(keys.mlDsa.publicKey).joinToString("") { "%02x".format(it) },
        )
    }

    @Test
    fun phraseSurvivesReopeningTheVault() {
        vault.store(SEP5_PHRASE, PublicKeys("G".repeat(56), byteArrayOf(1, 2, 3)), requireUnlock = false)

        val reopened = KeyVault(context, "test")
        assertEquals(SEP5_PHRASE, reopened.phrase())
        assertEquals("G".repeat(56), reopened.publicKeys().feePayer)
        assertArrayEquals(byteArrayOf(1, 2, 3), reopened.publicKeys().mlDsa)
    }

    /** Needs the internet: creates an account on testnet. */
    @Test
    fun accountPaysOnlyWithBothSignatures() = runBlocking {
        val keys = RecoveryPhrase.keys(RecoveryPhrase.generate(), ::PqMobileSigner)
        val to = keys.ed25519.getAccountId()
        StellarTestnet(to).use { testnet ->
            testnet.fundFeePayer()
            val account = DoubleSealAccount.of(testnet, keys.mlDsa.publicKey)
            account.create(keys)
            testnet.deposit(account.address, 2 * Xlm.STROOPS_PER_XLM, keys.ed25519)

            for (seal in Seal.entries) {
                assertEquals(PaymentResult.Refused, account.pay(to, Xlm.STROOPS_PER_XLM, setOf(seal)) { keys })
            }
            assertEquals(PaymentResult.Declined, account.pay(to, Xlm.STROOPS_PER_XLM) { null })
            assertTrue(account.pay(to, Xlm.STROOPS_PER_XLM) { keys } is PaymentResult.Paid)
            assertEquals(Xlm.STROOPS_PER_XLM, account.balance())
        }
    }

    private companion object {
        /** Test 3 of SEP-5. */
        const val SEP5_PHRASE = "bench hurt jump file august wise shallow faculty impulse spring exact slush " +
            "thunder author capable act festival slice deposit sauce coconut afford frown better"
    }
}
