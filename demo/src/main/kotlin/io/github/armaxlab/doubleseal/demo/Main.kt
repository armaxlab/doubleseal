package io.github.armaxlab.doubleseal.demo

import com.soneso.stellar.sdk.scval.Scv
import io.github.armaxlab.doubleseal.signer.MlDsaAuth
import io.github.armaxlab.doubleseal.signer.MlDsaSigner
import io.github.armaxlab.doubleseal.wallet.DoubleSealAccount
import io.github.armaxlab.doubleseal.wallet.PaymentResult
import io.github.armaxlab.doubleseal.wallet.RecoveryPhrase
import io.github.armaxlab.doubleseal.wallet.Seal
import io.github.armaxlab.doubleseal.wallet.StellarTestnet
import io.github.armaxlab.doubleseal.wallet.WalletKeys
import io.github.armaxlab.doubleseal.wallet.Xlm
import kotlinx.coroutines.runBlocking

private const val EXPLORER = "https://stellar.expert/explorer/testnet"

/** `ml_dsa_account` from stellar/soroban-examples, uploaded to testnet. */
private const val ML_DSA_ACCOUNT_WASM = "d702844d5e4aea117526e169f2d34cd2c80ec3a87c0fe44eebf33e788c46b4c4"

/** Runs on testnet with new keys. The argument `ml-dsa-account` picks the single-key account instead. */
fun main(args: Array<String>): Unit = runBlocking {
    val phrase = RecoveryPhrase.generate()
    val keys = RecoveryPhrase.keys(phrase, ::BouncyCastleSigner)
    StellarTestnet(keys.ed25519.getAccountId()).use { testnet ->
        println("Funding a new fee payer from Friendbot")
        testnet.fundFeePayer()
        if ("ml-dsa-account" in args) singleKeyAccount(testnet, keys) else doubleSealAccount(testnet, keys, phrase)
    }
}

private suspend fun doubleSealAccount(testnet: StellarTestnet, keys: WalletKeys, phrase: String) {
    val account = DoubleSealAccount.of(testnet, keys.mlDsa.publicKey)

    println("Creating an account that needs an Ed25519 and an ML-DSA-65 signature")
    account.create(keys)
    println("  $EXPLORER/contract/${account.address}")
    testnet.deposit(account.address, 5 * Xlm.STROOPS_PER_XLM, keys.ed25519)
    println("  balance ${Xlm.format(account.balance())} XLM")

    println("Paying 1 XLM without the right signatures")
    val stranger = RecoveryPhrase.keys(RecoveryPhrase.generate(), ::BouncyCastleSigner)
    val attempts = listOf(
        "Ed25519 signature only" to suspend { account.payOne(keys, setOf(Seal.ED25519)) },
        "ML-DSA signature only" to suspend { account.payOne(keys, setOf(Seal.ML_DSA)) },
        "ML-DSA signature with one bit changed" to
            suspend { account.payOne(WalletKeys(keys.ed25519, FlippedBit(keys.mlDsa))) },
        "ML-DSA signature by another key" to
            suspend { account.payOne(WalletKeys(keys.ed25519, WrongKey(keys.mlDsa, stranger.mlDsa))) },
    )
    for ((name, attempt) in attempts) {
        check(attempt() == PaymentResult.Refused) { "Accepted: $name" }
        println("  refused: $name")
    }

    println("Paying 1 XLM with both signatures")
    printPayment(account.payOne(keys))

    println("Restoring the account from its 24 words, as on a new phone, and paying 1 XLM")
    val restored = RecoveryPhrase.keys(phrase, ::BouncyCastleSigner)
    val sameAccount = DoubleSealAccount.of(testnet, restored.mlDsa.publicKey)
    check(sameAccount.address == account.address) { "The words lead to another account" }
    printPayment(sameAccount.payOne(restored))

    val left = account.balance()
    check(left == 3 * Xlm.STROOPS_PER_XLM) { "Expected 3 XLM, found $left stroops" }
    println("Balance ${Xlm.format(left)} XLM: only the payments with both signatures went through")
}

private suspend fun DoubleSealAccount.payOne(keys: WalletKeys, seals: Set<Seal> = Seal.entries.toSet()) =
    pay(keys.ed25519.getAccountId(), Xlm.STROOPS_PER_XLM, seals) { keys }

private fun printPayment(result: PaymentResult) {
    val receipt = (result as PaymentResult.Paid).receipt
    println("  $EXPLORER/tx/${receipt.hash}")
    println("  fee ${Xlm.format(receipt.feeCharged)} XLM, transaction size ${receipt.envelopeBytes} bytes")
}

private suspend fun singleKeyAccount(testnet: StellarTestnet, keys: WalletKeys) {
    println("Creating ml_dsa_account, owned by one ML-DSA-65 key")
    val account =
        testnet.deploy(ML_DSA_ACCOUNT_WASM, listOf(Scv.toBytes(keys.mlDsa.publicKey)), ByteArray(32), keys.ed25519)
    println("  $EXPLORER/contract/$account")
    testnet.deposit(account, 5 * Xlm.STROOPS_PER_XLM, keys.ed25519)

    val call = testnet.transfer(account, testnet.feePayer, Xlm.STROOPS_PER_XLM)
    val signed = testnet.authorizations(call).map {
        MlDsaAuth.signAccountEntry(it, keys.mlDsa, testnet.expirationLedger(), testnet.network)
    }
    println("  paid 1 XLM: $EXPLORER/tx/${testnet.send(call, signed, keys.ed25519).hash}")
}

private class FlippedBit(private val inner: MlDsaSigner) : MlDsaSigner by inner {
    override suspend fun sign(message: ByteArray, context: ByteArray): ByteArray =
        inner.sign(message, context).also { it[0] = (it[0].toInt() xor 1).toByte() }
}

private class WrongKey(private val claimed: MlDsaSigner, actual: MlDsaSigner) : MlDsaSigner by actual {
    override val publicKey: ByteArray get() = claimed.publicKey
}
