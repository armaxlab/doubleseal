package io.github.armaxlab.doubleseal.wallet

import com.soneso.stellar.sdk.Address
import com.soneso.stellar.sdk.KeyPair
import com.soneso.stellar.sdk.Network
import com.soneso.stellar.sdk.StrKey
import com.soneso.stellar.sdk.rpc.exception.PrepareTransactionException
import com.soneso.stellar.sdk.scval.Scv
import com.soneso.stellar.sdk.smartaccount.core.AuthDigestScheme
import com.soneso.stellar.sdk.smartaccount.core.Ed25519Signature
import com.soneso.stellar.sdk.smartaccount.core.ExternalSigner
import com.soneso.stellar.sdk.smartaccount.core.SmartAccountAuth
import com.soneso.stellar.sdk.xdr.ContractIDPreimageFromAddressXdr
import com.soneso.stellar.sdk.xdr.ContractIDPreimageXdr
import com.soneso.stellar.sdk.xdr.HashIDPreimageContractIDXdr
import com.soneso.stellar.sdk.xdr.HashIDPreimageXdr
import com.soneso.stellar.sdk.xdr.HashXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizationEntryXdr
import com.soneso.stellar.sdk.xdr.Uint256Xdr
import com.soneso.stellar.sdk.xdr.XdrWriter
import io.github.armaxlab.doubleseal.signer.MlDsaAuth
import io.github.armaxlab.doubleseal.signer.VerifierFormat
import java.security.MessageDigest

// Testnet contracts: the OpenZeppelin stellar-accounts 0.8.0 example account,
// its Ed25519 verifier, and the ML-DSA verifier of Manatee Wallet.
private const val ACCOUNT_WASM = "c514d35ea67eaea9bfc1fb3327854c0c06111bc1ddebd4fe217c504c1004b9e1"
private const val ED25519_VERIFIER = "CAW2Z46INPO5VIJEILMYSSEOLBVJIIII5GOE3TN5EUURSRM2FJCF7AJ6"
private const val ML_DSA_VERIFIER = "CANJ3PIMAOBUEIJRQN7FZ2MHUISKQH7PDXHU4L5HLRMK6HSUSFTB6J43"

/** The two signatures a [DoubleSealAccount] needs. */
enum class Seal { ED25519, ML_DSA }

sealed interface PaymentResult {
    data class Paid(val receipt: StellarTestnet.Receipt) : PaymentResult

    /** The person said no; nothing was signed. */
    data object Declined : PaymentResult

    /** The account contract refused the signatures; nothing was sent. */
    data object Refused : PaymentResult
}

/**
 * A smart account whose only rule needs two signatures: Ed25519 by the fee payer
 * of [testnet], and ML-DSA by the key of [mlDsaPublicKey].
 *
 * [address] follows from the two keys alone, so whoever has the keys finds the
 * account again without storing anything else.
 */
class DoubleSealAccount private constructor(
    private val testnet: StellarTestnet,
    private val mlDsaPublicKey: ByteArray,
    val address: String,
) {
    private val ed25519Signer =
        ExternalSigner.ed25519(ED25519_VERIFIER, KeyPair.fromAccountId(testnet.feePayer).getPublicKey())

    suspend fun exists(): Boolean = testnet.exists(address)

    suspend fun balance(): Long = testnet.balance(address)

    /** Creates the account on the network. The fee payer must be funded. */
    suspend fun create(keys: WalletKeys) {
        val signers = listOf(ed25519Signer, MlDsaAuth.externalSigner(mlDsaPublicKey, ML_DSA_VERIFIER))
        val created = testnet.deploy(
            ACCOUNT_WASM,
            constructorArgs = listOf(Scv.toVec(signers.map { it.toScVal() }), Scv.toMap(emptyList())),
            salt = sha256(mlDsaPublicKey),
            payer = keys.ed25519,
        )
        check(created == address) { "Created $created instead of $address" }
    }

    /**
     * Pays [stroops] to [to] if [approve] hands over the keys, or null to
     * decline. [approve] gets what the authorization entry says, not what was
     * asked for, and both must agree.
     *
     * With fewer than all [seals] the account refuses the payment.
     */
    suspend fun pay(
        to: String,
        stroops: Long,
        seals: Set<Seal> = Seal.entries.toSet(),
        approve: suspend (Payment) -> WalletKeys?,
    ): PaymentResult {
        val call = testnet.transfer(address, to, stroops)
        val entry = testnet.authorizations(call).single()
        val payment = Payment.read(entry, address, testnet.xlmContract())
        check(payment == Payment(address, to, stroops)) { "The network returned a different payment" }
        val keys = approve(payment) ?: return PaymentResult.Declined

        val signed = sign(entry, keys, seals)
        return try {
            PaymentResult.Paid(testnet.send(call, listOf(signed), keys.ed25519))
        } catch (e: PrepareTransactionException) {
            if ("Error(Auth, InvalidAction)" !in e.simulationError.orEmpty()) throw e
            PaymentResult.Refused
        }
    }

    private suspend fun sign(
        entry: SorobanAuthorizationEntryXdr,
        keys: WalletKeys,
        seals: Set<Seal>,
    ): SorobanAuthorizationEntryXdr {
        val expiration = testnet.expirationLedger()
        val rules = listOf(0u)
        var signed = entry
        if (Seal.ED25519 in seals) {
            val digest = SmartAccountAuth.computeEntryAuthDigest(
                entry, expiration, testnet.network.networkPassphrase, rules, AuthDigestScheme.PREIMAGE_V1,
            ).authDigest
            val signature = Ed25519Signature(keys.ed25519.getPublicKey(), keys.ed25519.sign(digest))
            signed = SmartAccountAuth.signAuthEntry(signed, ed25519Signer, signature, expiration, rules)
        }
        if (Seal.ML_DSA in seals) {
            signed = MlDsaAuth.signSmartAccountEntry(
                signed, keys.mlDsa, ML_DSA_VERIFIER, VerifierFormat.MANATEE, expiration, rules, testnet.network,
            )
        }
        return signed
    }

    companion object {
        suspend fun of(testnet: StellarTestnet, mlDsaPublicKey: ByteArray): DoubleSealAccount =
            DoubleSealAccount(
                testnet,
                mlDsaPublicKey,
                contractAddress(testnet.feePayer, sha256(mlDsaPublicKey), testnet.network),
            )

        /** The address of the contract that [deployer] creates with [salt]. */
        internal suspend fun contractAddress(deployer: String, salt: ByteArray, network: Network): String {
            val preimage = HashIDPreimageXdr.ContractID(
                HashIDPreimageContractIDXdr(
                    HashXdr(network.networkId()),
                    ContractIDPreimageXdr.FromAddress(
                        ContractIDPreimageFromAddressXdr(Address(deployer).toSCAddress(), Uint256Xdr(salt)),
                    ),
                ),
            )
            return StrKey.encodeContract(sha256(XdrWriter().also(preimage::encode).toByteArray()))
        }

        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    }
}
