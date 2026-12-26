package io.github.armaxlab.doubleseal.wallet

import com.ionspin.kotlin.bignum.integer.BigInteger
import com.soneso.stellar.sdk.Address
import com.soneso.stellar.sdk.AssetTypeNative
import com.soneso.stellar.sdk.FriendBot
import com.soneso.stellar.sdk.InvokeHostFunctionOperation
import com.soneso.stellar.sdk.KeyPair
import com.soneso.stellar.sdk.Network
import com.soneso.stellar.sdk.Transaction
import com.soneso.stellar.sdk.TransactionBuilder
import com.soneso.stellar.sdk.contract.ContractClient
import com.soneso.stellar.sdk.rpc.SorobanServer
import com.soneso.stellar.sdk.rpc.exception.AccountNotFoundException
import com.soneso.stellar.sdk.rpc.responses.GetTransactionStatus
import com.soneso.stellar.sdk.rpc.responses.SendTransactionStatus
import com.soneso.stellar.sdk.scval.Scv
import com.soneso.stellar.sdk.xdr.SCValXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizationEntryXdr
import kotlin.io.encoding.Base64

private const val RPC_URL = "https://soroban-testnet.stellar.org"

/** Submits contract calls to the Stellar testnet. [feePayer] is the ordinary account (G...) that pays the fees. */
class StellarTestnet(val feePayer: String) : AutoCloseable {
    private val server = SorobanServer(RPC_URL)

    val network: Network = Network.TESTNET

    class Receipt(val hash: String, val feeCharged: Long, val envelopeBytes: Int)

    /** Address of the contract that holds XLM balances. */
    suspend fun xlmContract(): String = AssetTypeNative.getContractId(network)

    /** Gives the fee payer testnet XLM if it does not exist yet. */
    suspend fun fundFeePayer() {
        try {
            server.getAccount(feePayer)
        } catch (_: AccountNotFoundException) {
            check(FriendBot.fundTestnetAccount(feePayer)) { "Friendbot did not fund the fee payer" }
        }
    }

    suspend fun exists(contract: String): Boolean =
        server.getContractData(
            contract,
            Scv.toLedgerKeyContractInstance(),
            SorobanServer.Durability.PERSISTENT,
        ) != null

    /** Creates a contract from code that is already on the network and returns its address. */
    suspend fun deploy(wasmHash: String, constructorArgs: List<SCValXdr>, salt: ByteArray, payer: KeyPair): String =
        ContractClient.deployFromWasmId(
            wasmId = wasmHash,
            constructorArgs = constructorArgs,
            source = feePayer,
            signer = payer,
            network = network,
            rpcUrl = RPC_URL,
            salt = salt,
            loadSpec = false,
        ).contractId

    /** Moves XLM out of the fee payer. */
    suspend fun deposit(to: String, stroops: Long, payer: KeyPair): Receipt {
        val call = transfer(feePayer, to, stroops)
        return send(call, authorizations(call), payer)
    }

    suspend fun transfer(from: String, to: String, stroops: Long): InvokeHostFunctionOperation =
        InvokeHostFunctionOperation.invokeContractFunction(
            xlmContract(),
            "transfer",
            listOf(
                Scv.toAddress(Address(from).toSCAddress()),
                Scv.toAddress(Address(to).toSCAddress()),
                Scv.toInt128(BigInteger.fromLong(stroops)),
            ),
        )

    /** XLM held by a contract account, in stroops. */
    suspend fun balance(contract: String): Long =
        server.getSACBalance(contract, AssetTypeNative, network).balanceEntry?.amount?.toLong() ?: 0L

    /** The authorization entries that [call] needs, unsigned, as the network reports them. */
    suspend fun authorizations(call: InvokeHostFunctionOperation): List<SorobanAuthorizationEntryXdr> {
        val simulation = server.simulateTransaction(build(call))
        check(simulation.error == null) { "Simulation failed: ${simulation.error}" }
        return simulation.results?.single()?.parseAuth().orEmpty()
    }

    /** The last ledger for a signature made now, about eight minutes ahead. */
    suspend fun expirationLedger(): UInt = (server.getLatestLedger().sequence + 100).toUInt()

    /**
     * Sends [call] with [signed] entries; [payer] is the key of [feePayer]. The
     * call is simulated once more first, because only a run with signatures
     * executes `__check_auth` and reports the resources it needs.
     */
    suspend fun send(
        call: InvokeHostFunctionOperation,
        signed: List<SorobanAuthorizationEntryXdr>,
        payer: KeyPair,
    ): Receipt {
        val prepared = server.prepareTransaction(build(InvokeHostFunctionOperation(call.hostFunction, signed)))
        prepared.sign(payer)
        val sent = server.sendTransaction(prepared)
        check(sent.status == SendTransactionStatus.PENDING) { "Not accepted: ${sent.status} ${sent.errorResultXdr}" }
        val hash = checkNotNull(sent.hash)
        val done = server.pollTransaction(hash)
        check(done.status == GetTransactionStatus.SUCCESS) { "Transaction $hash ended as ${done.status}" }
        val feeCharged = checkNotNull(done.parseResultXdr()).feeCharged.value
        return Receipt(hash, feeCharged, Base64.decode(prepared.toEnvelopeXdrBase64()).size)
    }

    override fun close(): Unit = server.close()

    private suspend fun build(operation: InvokeHostFunctionOperation): Transaction =
        TransactionBuilder(server.getAccount(feePayer), network)
            .setBaseFee(100)
            .addOperation(operation)
            .setTimeout(120L)
            .build()
}
