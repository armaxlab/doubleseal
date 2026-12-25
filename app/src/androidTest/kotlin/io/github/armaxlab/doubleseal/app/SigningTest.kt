package io.github.armaxlab.doubleseal.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.soneso.stellar.sdk.KeyPair
import io.github.armaxlab.doubleseal.wallet.DoubleSealAccount
import io.github.armaxlab.doubleseal.wallet.PaymentResult
import io.github.armaxlab.doubleseal.wallet.Seal
import io.github.armaxlab.doubleseal.wallet.StellarTestnet
import io.github.armaxlab.doubleseal.wallet.Xlm
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.pq_mobile_ffi.mldsa65Verify

@RunWith(AndroidJUnit4::class)
class SigningTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val vault = KeyVault(context, "test-seeds")

    @After
    fun deleteTestKeys() {
        File(context.noBackupFilesDir, "test-seeds").delete()
    }

    @Test
    fun keysSurviveReopeningTheVault() = runBlocking {
        val signer = PqMobileSigner(vault)
        val reopened = PqMobileSigner(KeyVault(context, "test-seeds"))
        assertArrayEquals(signer.publicKey, reopened.publicKey)

        val message = "message".encodeToByteArray()
        val domain = "context".encodeToByteArray()
        assertTrue(mldsa65Verify(signer.publicKey, message, domain, reopened.sign(message, domain)))
    }

    /** Needs the internet: creates an account on testnet with the keys of this device. */
    @Test
    fun accountPaysOnlyWithBothSignatures() = runBlocking {
        val feePayer = KeyPair.fromSecretSeed(vault.withEd25519Seed { it.copyOf() })
        StellarTestnet(feePayer).use { testnet ->
            testnet.fundFeePayer()
            val account = DoubleSealAccount.of(testnet, PqMobileSigner(vault))
            account.create()
            testnet.deposit(account.address, 2 * Xlm.STROOPS_PER_XLM)
            val to = feePayer.getAccountId()

            for (seal in Seal.entries) {
                assertEquals(PaymentResult.Refused, account.pay(to, Xlm.STROOPS_PER_XLM, setOf(seal)) { true })
            }
            assertEquals(PaymentResult.Declined, account.pay(to, Xlm.STROOPS_PER_XLM) { false })
            assertTrue(account.pay(to, Xlm.STROOPS_PER_XLM) { true } is PaymentResult.Paid)
            assertEquals(Xlm.STROOPS_PER_XLM, account.balance())
        }
    }
}
