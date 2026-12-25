package io.github.armaxlab.doubleseal.signer

import com.soneso.stellar.sdk.Address
import com.soneso.stellar.sdk.Network
import com.soneso.stellar.sdk.scval.Scv
import com.soneso.stellar.sdk.smartaccount.core.AuthDigestScheme
import com.soneso.stellar.sdk.smartaccount.core.ExternalSigner
import com.soneso.stellar.sdk.smartaccount.core.SmartAccountAuth
import com.soneso.stellar.sdk.smartaccount.core.SmartAccountAuthPayloadCodec
import com.soneso.stellar.sdk.xdr.Int64Xdr
import com.soneso.stellar.sdk.xdr.InvokeContractArgsXdr
import com.soneso.stellar.sdk.xdr.SCSymbolXdr
import com.soneso.stellar.sdk.xdr.SCValXdr
import com.soneso.stellar.sdk.xdr.SorobanAddressCredentialsXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizationEntryXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizedFunctionXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizedInvocationXdr
import com.soneso.stellar.sdk.xdr.SorobanCredentialsXdr
import com.soneso.stellar.sdk.xdr.Uint32Xdr
import com.soneso.stellar.sdk.xdr.XdrReader
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.coroutines.runBlocking

private const val ACCOUNT = "CDLZFC3SYJYDZT7K67VZ75HPJVIEUVNIXF47ZG2FB2RMQQVU2HHGCYSC"
private const val VERIFIER = "CANJ3PIMAOBUEIJRQN7FZ2MHUISKQH7PDXHU4L5HLRMK6HSUSFTB6J43"
private val network = Network.TESTNET

class MlDsaAuthTest {
    private val signer = RecordingSigner()

    @Test
    fun `account entry carries the bare signature of the payload`() = runBlocking {
        val context = "ctx".encodeToByteArray()
        val signed = MlDsaAuth.signAccountEntry(entry(), signer, 500u, network, context)

        assertContentEquals(SmartAccountAuth.buildAuthPayloadHash(entry(), 500u, network.networkPassphrase), signer.message)
        assertContentEquals(context, signer.context)
        val credentials = assertIs<SorobanCredentialsXdr.AddressV2>(signed.credentials).value
        assertEquals(500u, credentials.signatureExpirationLedger.value)
        assertContentEquals(signer.signature, credentials.signature.bytes())
    }

    @Test
    fun `smart account entry carries key and signature under the hashed key`() = runBlocking {
        val signed = MlDsaAuth.signSmartAccountEntry(
            entry(), signer, VERIFIER, VerifierFormat.MANATEE, 500u, listOf(3u), network,
        )

        val digest = SmartAccountAuth.computeEntryAuthDigest(
            entry(), 500u, network.networkPassphrase, listOf(3u), AuthDigestScheme.PREIMAGE_V1,
        )
        assertContentEquals(digest.authDigest, signer.message)
        assertContentEquals("manatee-wallet/v1".encodeToByteArray(), signer.context)
        val payload = signed.payload()
        assertEquals(listOf(3u), payload.contextRuleIds)
        val (identity, signature) = payload.signers.entries.single()
        assertEquals(ExternalSigner(VERIFIER, MessageDigest.getInstance("SHA-256").digest(signer.publicKey)), identity)
        assertContentEquals(signer.publicKey + signer.signature, signature)
    }

    @Test
    fun `signing again keeps the signatures of other signers`() = runBlocking {
        var entry = entry()
        for (key in listOf(signer, RecordingSigner(keyByte = 9))) {
            entry = MlDsaAuth.signSmartAccountEntry(
                entry, key, VERIFIER, VerifierFormat.MANATEE, 500u, listOf(0u), network,
            )
        }
        assertEquals(2, entry.payload().signers.size)
    }

    @Test
    fun `struct layout is the XDR of a contract struct`() {
        val bytes = VerifierFormat.NIDO.encode(byteArrayOf(1), byteArrayOf(2))
        val fields = assertIs<SCValXdr.Map>(SCValXdr.decode(XdrReader(bytes))).value!!.value
        assertEquals(listOf("public_key", "signature"), fields.map { assertIs<SCValXdr.Sym>(it.key).value.value })
        assertContentEquals(byteArrayOf(1), fields[0].`val`.bytes())
        assertContentEquals(byteArrayOf(2), fields[1].`val`.bytes())
    }

    @Test
    fun `a signature of the wrong size is refused before submission`() {
        val broken = object : MlDsaSigner by signer {
            override suspend fun sign(message: ByteArray, context: ByteArray) = ByteArray(64)
        }
        assertFailsWith<IllegalStateException> {
            runBlocking { MlDsaAuth.signAccountEntry(entry(), broken, 500u, network) }
        }
    }

    @Test
    fun `a context over 255 bytes is refused`() {
        assertFailsWith<IllegalArgumentException> {
            VerifierFormat(ByteArray(256), VerifierFormat.Layout.CONCATENATED)
        }
    }

    private fun SCValXdr.bytes() = assertIs<SCValXdr.Bytes>(this).value.value

    private fun SorobanAuthorizationEntryXdr.payload() =
        SmartAccountAuthPayloadCodec.read(assertIs<SorobanCredentialsXdr.AddressV2>(credentials).value.signature)

    private fun entry() = SorobanAuthorizationEntryXdr(
        credentials = SorobanCredentialsXdr.AddressV2(
            SorobanAddressCredentialsXdr(
                address = Address(ACCOUNT).toSCAddress(),
                nonce = Int64Xdr(7),
                signatureExpirationLedger = Uint32Xdr(0u),
                signature = Scv.toVoid(),
            ),
        ),
        rootInvocation = SorobanAuthorizedInvocationXdr(
            function = SorobanAuthorizedFunctionXdr.ContractFn(
                InvokeContractArgsXdr(Address(ACCOUNT).toSCAddress(), SCSymbolXdr("transfer"), emptyList()),
            ),
            subInvocations = emptyList(),
        ),
    )
}

private class RecordingSigner(keyByte: Byte = 5) : MlDsaSigner {
    override val parameterSet = MlDsaParameterSet.ML_DSA_65
    override val publicKey = ByteArray(parameterSet.publicKeySize) { keyByte }
    val signature = ByteArray(parameterSet.signatureSize) { 6 }
    lateinit var message: ByteArray
    lateinit var context: ByteArray

    override suspend fun sign(message: ByteArray, context: ByteArray): ByteArray {
        this.message = message
        this.context = context
        return signature
    }
}
