package io.github.armaxlab.doubleseal.app

import android.app.Application
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.UserNotAuthenticatedException
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.armaxlab.doubleseal.wallet.DoubleSealAccount
import io.github.armaxlab.doubleseal.wallet.Payment
import io.github.armaxlab.doubleseal.wallet.PaymentResult
import io.github.armaxlab.doubleseal.wallet.RecoveryPhrase
import io.github.armaxlab.doubleseal.wallet.Seal
import io.github.armaxlab.doubleseal.wallet.StellarTestnet
import io.github.armaxlab.doubleseal.wallet.WalletKeys
import io.github.armaxlab.doubleseal.wallet.Xlm
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val address: String? = null,
    val balance: Long = 0,
    @param:StringRes val working: Int? = null,
    val question: Question? = null,
    val outcome: Outcome? = null,
)

/** Something the person has to answer with yes or no before the work goes on. */
sealed interface Question {
    data class Approve(val payment: Payment, val seals: Set<Seal>) : Question
    data class WriteDown(val words: List<String>, val isNew: Boolean) : Question
    data object Unlock : Question
}

sealed interface Outcome {
    data class Paid(val hash: String, val fee: Long) : Outcome
    data object Refused : Outcome
    data class Problem(@param:StringRes val text: Int) : Outcome
    data class Failed(val message: String) : Outcome
}

class WalletViewModel(application: Application) : AndroidViewModel(application) {
    private val vault = KeyVault(application)
    private var testnet: StellarTestnet? = null
    private var account: DoubleSealAccount? = null
    private var answer: CompletableDeferred<Boolean>? = null

    var state by mutableStateOf(UiState())
        private set

    val hasKeys: Boolean get() = !vault.isEmpty
    val hasScreenLock: Boolean get() = vault.hasScreenLock

    init {
        if (hasKeys) open()
    }

    fun open() = work(R.string.working_open) { openAccount(keys = null) }

    fun create() = work(R.string.working_keys) {
        if (confirmScreenLock()) {
            val phrase = RecoveryPhrase.generate()
            val keys = store(phrase)
            ask(Question.WriteDown(phrase.split(' '), isNew = true))
            openAccount(keys)
        }
    }

    fun restore(typed: String) = work(R.string.working_keys) {
        val phrase = RecoveryPhrase.normalize(typed)
        if (!RecoveryPhrase.isValid(phrase)) {
            update { it.copy(outcome = Outcome.Problem(R.string.problem_phrase)) }
        } else if (confirmScreenLock()) {
            openAccount(store(phrase))
        }
    }

    fun showPhrase() = work(R.string.working_keys) {
        if (confirmScreenLock()) ask(Question.WriteDown(vault.phrase().split(' '), isNew = false))
    }

    fun addTestXlm() = work(R.string.working_fund) {
        val keys = unlockKeys() ?: return@work
        val network = checkNotNull(testnet)
        network.fundFeePayer()
        network.deposit(checkNotNull(account).address, STARTING_BALANCE, keys.ed25519)
        refresh()
    }

    fun pay(to: String, stroops: Long) = pay(to, stroops, Seal.entries.toSet())

    /** Pays 1 XLM back to the fee payer with one signature, which the account must refuse. */
    fun payWithOnly(seal: Seal) = pay(checkNotNull(testnet).feePayer, Xlm.STROOPS_PER_XLM, setOf(seal))

    private fun pay(to: String, stroops: Long, seals: Set<Seal>) = work(R.string.working_prepare) {
        val result = checkNotNull(account).pay(to, stroops, seals) { payment ->
            if (ask(Question.Approve(payment, seals))) unlockKeys().also { show(R.string.working_send) } else null
        }
        when (result) {
            is PaymentResult.Paid -> {
                refresh()
                update { it.copy(outcome = Outcome.Paid(result.receipt.hash, result.receipt.feeCharged)) }
            }
            PaymentResult.Refused -> update { it.copy(outcome = Outcome.Refused) }
            PaymentResult.Declined -> Unit
        }
    }

    fun answer(yes: Boolean) {
        answer?.complete(yes)
    }

    fun dismissOutcome() {
        state = state.copy(outcome = null)
    }

    /** Opens the account of the stored keys and creates it on the network if it is not there. */
    private suspend fun openAccount(keys: WalletKeys?) {
        val public = vault.publicKeys()
        val network = testnet ?: StellarTestnet(public.feePayer).also { testnet = it }
        val wallet = DoubleSealAccount.of(network, public.mlDsa)
        if (!wallet.exists()) {
            val signing = keys ?: unlockKeys() ?: return
            show(R.string.working_fund)
            network.fundFeePayer()
            show(R.string.working_create)
            wallet.create(signing)
            network.deposit(wallet.address, STARTING_BALANCE, signing.ed25519)
        }
        account = wallet
        refresh()
    }

    private suspend fun store(phrase: String): WalletKeys {
        val keys = RecoveryPhrase.keys(phrase, ::PqMobileSigner)
        vault.store(phrase, PublicKeys(keys.ed25519.getAccountId(), keys.mlDsa.publicKey))
        return keys
    }

    private suspend fun unlockKeys(): WalletKeys? =
        if (confirmScreenLock()) RecoveryPhrase.keys(vault.phrase(), ::PqMobileSigner) else null

    private suspend fun confirmScreenLock(): Boolean = !hasScreenLock || ask(Question.Unlock)

    private suspend fun ask(question: Question): Boolean {
        val pending = CompletableDeferred<Boolean>()
        answer = pending
        update { it.copy(question = question) }
        return try {
            pending.await()
        } finally {
            answer = null
            update { it.copy(question = null) }
        }
    }

    private suspend fun refresh() {
        val wallet = checkNotNull(account)
        val balance = wallet.balance()
        update { it.copy(address = wallet.address, balance = balance) }
    }

    private suspend fun show(@StringRes label: Int) = update { it.copy(working = label) }

    private suspend fun update(change: (UiState) -> UiState) = withContext(Dispatchers.Main) { state = change(state) }

    /** Runs one job at a time and turns its failure into an [Outcome]. */
    private fun work(@StringRes label: Int, job: suspend () -> Unit) {
        if (state.working != null) return
        state = state.copy(working = label, outcome = null)
        viewModelScope.launch {
            val failure = try {
                withContext(Dispatchers.IO) { job() }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                Outcome.Problem(R.string.problem_offline)
            } catch (_: UserNotAuthenticatedException) {
                Outcome.Problem(R.string.problem_locked)
            } catch (_: KeyPermanentlyInvalidatedException) {
                forgetAccount()
                Outcome.Problem(R.string.problem_keys_lost)
            } catch (e: Exception) {
                Outcome.Failed(e.message ?: e.javaClass.simpleName)
            }
            state = state.copy(working = null, outcome = failure ?: state.outcome)
        }
    }

    /** The phrase can no longer be decrypted, so nothing is lost by deleting it. */
    private fun forgetAccount() {
        vault.clear()
        testnet?.close()
        testnet = null
        account = null
        state = state.copy(address = null, balance = 0)
    }

    override fun onCleared() {
        testnet?.close()
    }

    private companion object {
        const val STARTING_BALANCE = 100 * Xlm.STROOPS_PER_XLM
    }
}
