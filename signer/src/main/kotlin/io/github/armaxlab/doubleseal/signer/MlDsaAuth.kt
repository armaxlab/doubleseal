package io.github.armaxlab.doubleseal.signer

import com.soneso.stellar.sdk.Network
import com.soneso.stellar.sdk.scval.Scv
import com.soneso.stellar.sdk.smartaccount.core.AuthDigestScheme
import com.soneso.stellar.sdk.smartaccount.core.ExternalSigner
import com.soneso.stellar.sdk.smartaccount.core.SmartAccountAuth
import com.soneso.stellar.sdk.xdr.SCValXdr
import com.soneso.stellar.sdk.xdr.SorobanAddressCredentialsXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizationEntryXdr
import com.soneso.stellar.sdk.xdr.SorobanCredentialsXdr
import com.soneso.stellar.sdk.xdr.Uint32Xdr
import java.security.MessageDigest

/** Signs Soroban authorization entries with ML-DSA keys. */
public object MlDsaAuth {
    /**
     * Signs [entry] for a contract account whose signature is the bare ML-DSA
     * signature of the authorization payload, such as `ml_dsa_account` in
     * stellar/soroban-examples.
     *
     * [context] must equal the FIPS 204 context the contract verifies with.
     */
    public suspend fun signAccountEntry(
        entry: SorobanAuthorizationEntryXdr,
        signer: MlDsaSigner,
        expirationLedger: UInt,
        network: Network,
        context: ByteArray = ByteArray(0),
    ): SorobanAuthorizationEntryXdr {
        val payload = SmartAccountAuth.buildAuthPayloadHash(entry, expirationLedger, network.networkPassphrase)
        val signature = signer.checkedSign(payload, context)
        return entry.withSignature(Scv.toBytes(signature), expirationLedger)
    }

    /**
     * Adds an ML-DSA signature to [entry] for an OpenZeppelin smart account
     * (stellar-accounts 0.8.0 or later) that holds [signer] as an `External`
     * signer on the contract [verifier].
     *
     * Signatures already on the entry are kept, so a rule that needs a second
     * signer, such as Ed25519, is satisfied by signing the result again. All of
     * them must use the same [expirationLedger] and [contextRuleIds].
     */
    public suspend fun signSmartAccountEntry(
        entry: SorobanAuthorizationEntryXdr,
        signer: MlDsaSigner,
        verifier: String,
        format: VerifierFormat,
        expirationLedger: UInt,
        contextRuleIds: List<UInt>,
        network: Network,
    ): SorobanAuthorizationEntryXdr {
        val digest = SmartAccountAuth.computeEntryAuthDigest(
            entry,
            expirationLedger,
            network.networkPassphrase,
            contextRuleIds,
            AuthDigestScheme.PREIMAGE_V1,
        ).authDigest
        val signature = signer.checkedSign(digest, format.context)
        return SmartAccountAuth.addRawSignatureMapEntry(
            entry = entry.withExpiration(expirationLedger),
            signerKey = externalSigner(signer.publicKey, verifier).toScVal(),
            signatureValue = Scv.toBytes(format.encode(signer.publicKey, signature)),
            contextRuleIds = contextRuleIds,
        )
    }

    /**
     * The on-chain identity of an ML-DSA key on an OpenZeppelin smart account. The
     * key data is the SHA-256 of the public key, because the account accepts at
     * most 256 bytes and the key itself is larger.
     */
    public fun externalSigner(publicKey: ByteArray, verifier: String): ExternalSigner =
        ExternalSigner(verifier, MessageDigest.getInstance("SHA-256").digest(publicKey))

    private suspend fun MlDsaSigner.checkedSign(message: ByteArray, context: ByteArray): ByteArray {
        check(publicKey.size == parameterSet.publicKeySize) {
            "$parameterSet has a ${parameterSet.publicKeySize}-byte public key, got ${publicKey.size}"
        }
        return sign(message, context).also {
            check(it.size == parameterSet.signatureSize) {
                "$parameterSet has a ${parameterSet.signatureSize}-byte signature, got ${it.size}"
            }
        }
    }

    private fun SorobanAuthorizationEntryXdr.withExpiration(ledger: UInt): SorobanAuthorizationEntryXdr =
        updateCredentials { it.copy(signatureExpirationLedger = Uint32Xdr(ledger)) }

    private fun SorobanAuthorizationEntryXdr.withSignature(
        signature: SCValXdr,
        ledger: UInt,
    ): SorobanAuthorizationEntryXdr =
        updateCredentials { it.copy(signatureExpirationLedger = Uint32Xdr(ledger), signature = signature) }

    private inline fun SorobanAuthorizationEntryXdr.updateCredentials(
        change: (SorobanAddressCredentialsXdr) -> SorobanAddressCredentialsXdr,
    ): SorobanAuthorizationEntryXdr {
        val updated = when (val old = credentials) {
            is SorobanCredentialsXdr.Address -> SorobanCredentialsXdr.Address(change(old.value))
            is SorobanCredentialsXdr.AddressV2 -> SorobanCredentialsXdr.AddressV2(change(old.value))
            is SorobanCredentialsXdr.AddressWithDelegates -> SorobanCredentialsXdr.AddressWithDelegates(
                old.value.copy(addressCredentials = change(old.value.addressCredentials)),
            )
            is SorobanCredentialsXdr.Void ->
                throw IllegalArgumentException("Source-account credentials are signed by the transaction, not by a key")
        }
        return copy(credentials = updated)
    }
}
