package io.github.armaxlab.doubleseal.demo

import com.soneso.stellar.sdk.KeyPair
import com.soneso.stellar.sdk.scval.Scv
import io.github.armaxlab.doubleseal.signer.MlDsaAuth
import io.github.armaxlab.doubleseal.signer.MlDsaSigner
import io.github.armaxlab.doubleseal.wallet.DoubleSealAccount
import io.github.armaxlab.doubleseal.wallet.PaymentResult
import io.github.armaxlab.doubleseal.wallet.Seal
import io.github.armaxlab.doubleseal.wallet.StellarTestnet
import io.github.armaxlab.doubleseal.wallet.Xlm
import kotlinx.coroutines.runBlocking

private const val EXPLORER = "https://stellar.expert/explorer/testnet"

/** `ml_dsa_account` from stellar/soroban-examples, uploaded to testnet. */
private const val ML_DSA_ACCOUNT_WASM = "d702844d5e4aea117526e169f2d34cd2c80ec3a87c0fe44eebf33e788c46b4c4"

/** Runs on testnet with new keys. The argument `ml-dsa-account` picks the single-key account instead. */
fun main(args: Array<String>): Unit = runBlocking {
    StellarTestnet(KeyPair.random()).use { testnet ->
        println("Funding a new fee payer from Friendbot")
        testnet.fundFeePayer()
        if ("ml-dsa-account" in args) singleKeyAccount(testnet) else doubleSealAccount(testnet)
    }
}

private suspend fun doubleSealAccount(testnet: StellarTestnet) {
    val postQuantum = BouncyCastleSigner()
    val account = DoubleSealAccount.of(testnet, postQuantum)
    val outside = testnet.feePayer.getAccountId()

    println("Creating an account that needs an Ed25519 and an ML-DSA-65 signature")
    account.create()
    println("  $EXPLORER/contract/${account.address}")
    testnet.deposit(account.address, 5 * Xlm.STROOPS_PER_XLM)
    println("  balance ${Xlm.format(account.balance())} XLM")

    val attempts = listOf(
        "Ed25519 signature only" to suspend { account.payOne(outside, setOf(Seal.ED25519)) },
        "ML-DSA signature only" to suspend { account.payOne(outside, setOf(Seal.ML_DSA)) },
        "ML-DSA signature with one bit changed" to
            suspend { DoubleSealAccount.of(testnet, FlippedBit(postQuantum)).payOne(outside) },
        "ML-DSA signature by another key" to
            suspend { DoubleSealAccount.of(testnet, WrongKey(postQuantum)).payOne(outside) },
    )
    println("Paying 1 XLM without the right signatures")
    for ((name, attempt) in attempts) {
        check(attempt() == PaymentResult.Refused) { "Accepted: $name" }
        println("  refused: $name")
    }

    println("Paying 1 XLM with both signatures")
    val paid = account.payOne(outside) as PaymentResult.Paid
    println("  $EXPLORER/tx/${paid.receipt.hash}")
    println("  fee ${Xlm.format(paid.receipt.feeCharged)} XLM, transaction size ${paid.receipt.envelopeBytes} bytes")

    val left = account.balance()
    check(left == 4 * Xlm.STROOPS_PER_XLM) { "Expected 4 XLM, found $left stroops" }
    println("  balance ${Xlm.format(left)} XLM: only the payment with both signatures went through")
}

private suspend fun DoubleSealAccount.payOne(to: String, seals: Set<Seal> = Seal.entries.toSet()) =
    pay(to, Xlm.STROOPS_PER_XLM, seals) { true }

private suspend fun singleKeyAccount(testnet: StellarTestnet) {
    val owner = BouncyCastleSigner()
    println("Creating ml_dsa_account, owned by one ML-DSA-65 key")
    val account = testnet.deploy(ML_DSA_ACCOUNT_WASM, listOf(Scv.toBytes(owner.publicKey)), ByteArray(32))
    println("  $EXPLORER/contract/$account")
    testnet.deposit(account, 5 * Xlm.STROOPS_PER_XLM)

    val call = testnet.transfer(account, testnet.feePayer.getAccountId(), Xlm.STROOPS_PER_XLM)
    val signed = testnet.authorizations(call).map {
        MlDsaAuth.signAccountEntry(it, owner, testnet.expirationLedger(), testnet.network)
    }
    println("  paid 1 XLM: $EXPLORER/tx/${testnet.send(call, signed).hash}")
}

private class FlippedBit(private val inner: MlDsaSigner) : MlDsaSigner by inner {
    override suspend fun sign(message: ByteArray, context: ByteArray): ByteArray =
        inner.sign(message, context).also { it[0] = (it[0].toInt() xor 1).toByte() }
}

private class WrongKey(private val claimed: MlDsaSigner) : MlDsaSigner by BouncyCastleSigner() {
    override val publicKey: ByteArray get() = claimed.publicKey
}
