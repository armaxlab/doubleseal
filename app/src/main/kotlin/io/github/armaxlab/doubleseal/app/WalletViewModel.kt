package io.github.armaxlab.doubleseal.app

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.soneso.stellar.sdk.KeyPair
import io.github.armaxlab.doubleseal.wallet.DoubleSealAccount
import io.github.armaxlab.doubleseal.wallet.Payment
import io.github.armaxlab.doubleseal.wallet.PaymentResult
import io.github.armaxlab.doubleseal.wallet.Seal
import io.github.armaxlab.doubleseal.wallet.StellarTestnet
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
    val approval: Approval? = null,
    val outcome: Outcome? = null,
)

data class Approval(val payment: Payment, val seals: Set<Seal>)

sealed interface Outcome {
    data class Paid(val hash: String, val fee: Long) : Outcome
    data object Refused : Outcome
    data object Offline : Outcome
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

    init {
        if (hasKeys) open()
    }

    /** Opens the account of the stored keys. Creates the keys and the account where they are missing. */
    fun open() = work(R.string.working_open) {
        val network = testnet ?: StellarTestnet(feePayer()).also { testnet = it }
        val wallet = DoubleSealAccount.of(network, PqMobileSigner(vault))
        if (!wallet.exists()) {
            show(R.string.working_fund)
            network.fundFeePayer()
            show(R.string.working_create)
            wallet.create()
            network.deposit(wallet.address, STARTING_BALANCE)
        }
        account = wallet
        refresh()
    }

    fun addTestXlm() = work(R.string.working_fund) {
        val network = checkNotNull(testnet)
        network.fundFeePayer()
        network.deposit(checkNotNull(account).address, STARTING_BALANCE)
        refresh()
    }

    fun pay(to: String, stroops: Long) = pay(to, stroops, Seal.entries.toSet())

    /** Pays 1 XLM back to the fee payer with one signature, which the account must refuse. */
    fun payWithOnly(seal: Seal) =
        pay(checkNotNull(testnet).feePayer.getAccountId(), Xlm.STROOPS_PER_XLM, setOf(seal))

    private fun pay(to: String, stroops: Long, seals: Set<Seal>) = work(R.string.working_prepare) {
        val result = checkNotNull(account).pay(to, stroops, seals) { payment ->
            askForApproval(Approval(payment, seals)).also { approved -> if (approved) show(R.string.working_send) }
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

    fun answerApproval(approved: Boolean) {
        answer?.complete(approved)
    }

    fun dismissOutcome() {
        state = state.copy(outcome = null)
    }

    private suspend fun askForApproval(approval: Approval): Boolean {
        val pending = CompletableDeferred<Boolean>()
        answer = pending
        update { it.copy(approval = approval) }
        return try {
            pending.await()
        } finally {
            answer = null
            update { it.copy(approval = null) }
        }
    }

    private suspend fun feePayer(): KeyPair {
        val seed = vault.withEd25519Seed { it.copyOf() }
        return try {
            KeyPair.fromSecretSeed(seed)
        } finally {
            seed.fill(0)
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
                Outcome.Offline
            } catch (e: Exception) {
                Outcome.Failed(e.message ?: e.javaClass.simpleName)
            }
            state = state.copy(working = null, outcome = failure ?: state.outcome)
        }
    }

    override fun onCleared() {
        testnet?.close()
    }

    private companion object {
        const val STARTING_BALANCE = 100 * Xlm.STROOPS_PER_XLM
    }
}
