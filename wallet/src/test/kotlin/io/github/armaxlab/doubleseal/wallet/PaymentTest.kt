package io.github.armaxlab.doubleseal.wallet

import com.ionspin.kotlin.bignum.integer.BigInteger
import com.soneso.stellar.sdk.Address
import com.soneso.stellar.sdk.scval.Scv
import com.soneso.stellar.sdk.xdr.Int64Xdr
import com.soneso.stellar.sdk.xdr.InvokeContractArgsXdr
import com.soneso.stellar.sdk.xdr.SCSymbolXdr
import com.soneso.stellar.sdk.xdr.SorobanAddressCredentialsXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizationEntryXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizedFunctionXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizedInvocationXdr
import com.soneso.stellar.sdk.xdr.SorobanCredentialsXdr
import com.soneso.stellar.sdk.xdr.Uint32Xdr
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val XLM = "CDLZFC3SYJYDZT7K67VZ75HPJVIEUVNIXF47ZG2FB2RMQQVU2HHGCYSC"
private const val ACCOUNT = "CAIG62C54ZF33FNEG6TSULYWCZ3WVIULINOG7GJQYUOYC446CYZIGAVY"
private const val OTHER = "CBLAHYSYJ2QTQ5BDNSI4QWDKIIY73POU64ZCSZJC6CTOSXIDVG3V54RU"

class PaymentTest {
    @Test
    fun `reads an XLM transfer out of the account`() {
        assertEquals(Payment(ACCOUNT, OTHER, 25), Payment.read(entry(), ACCOUNT, XLM))
        assertEquals(Long.MAX_VALUE, Payment.read(entry(amount = BigInteger.fromLong(Long.MAX_VALUE)), ACCOUNT, XLM).stroops)
    }

    @Test
    fun `refuses anything that is not one plain XLM transfer`() {
        val refused = mapOf(
            "another signer" to entry(signer = OTHER),
            "another token" to entry(contract = OTHER),
            "another function" to entry(function = "approve"),
            "another source" to entry(from = OTHER),
            "zero" to entry(amount = BigInteger.ZERO),
            "negative" to entry(amount = BigInteger.fromLong(-1)),
            "more than a Long" to entry(amount = BigInteger.fromLong(Long.MAX_VALUE) + BigInteger.ONE),
            "a nested call" to entry().let { it.copy(rootInvocation = it.rootInvocation.copy(subInvocations = listOf(it.rootInvocation))) },
            "no signer" to entry().copy(credentials = SorobanCredentialsXdr.Void),
        )
        for ((name, entry) in refused) {
            assertFailsWith<IllegalArgumentException>(name) { Payment.read(entry, ACCOUNT, XLM) }
        }
    }

    private fun entry(
        signer: String = ACCOUNT,
        contract: String = XLM,
        function: String = "transfer",
        from: String = ACCOUNT,
        amount: BigInteger = BigInteger.fromLong(25),
    ) = SorobanAuthorizationEntryXdr(
        credentials = SorobanCredentialsXdr.AddressV2(
            SorobanAddressCredentialsXdr(Address(signer).toSCAddress(), Int64Xdr(7), Uint32Xdr(0u), Scv.toVoid()),
        ),
        rootInvocation = SorobanAuthorizedInvocationXdr(
            function = SorobanAuthorizedFunctionXdr.ContractFn(
                InvokeContractArgsXdr(
                    Address(contract).toSCAddress(),
                    SCSymbolXdr(function),
                    listOf(
                        Scv.toAddress(Address(from).toSCAddress()),
                        Scv.toAddress(Address(OTHER).toSCAddress()),
                        Scv.toInt128(amount),
                    ),
                ),
            ),
            subInvocations = emptyList(),
        ),
    )
}
