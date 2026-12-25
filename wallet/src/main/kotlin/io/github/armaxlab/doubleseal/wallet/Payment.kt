package io.github.armaxlab.doubleseal.wallet

import com.soneso.stellar.sdk.Address
import com.soneso.stellar.sdk.scval.Scv
import com.soneso.stellar.sdk.xdr.SCAddressXdr
import com.soneso.stellar.sdk.xdr.SorobanAddressCredentialsXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizationEntryXdr
import com.soneso.stellar.sdk.xdr.SorobanAuthorizedFunctionXdr
import com.soneso.stellar.sdk.xdr.SorobanCredentialsXdr

/** An XLM payment, as an authorization entry describes it. */
data class Payment(val from: String, val to: String, val stroops: Long) {
    companion object {
        /**
         * Reads the payment that signing [entry] would allow.
         *
         * Fails for anything that is not exactly one XLM transfer out of
         * [account], so a person is never asked to approve something the wallet
         * cannot show in full.
         */
        fun read(entry: SorobanAuthorizationEntryXdr, account: String, xlmContract: String): Payment {
            require(address(entry.signer().address) == account) { "The authorization is for another account" }

            val root = entry.rootInvocation
            require(root.subInvocations.isEmpty()) { "The authorization allows further calls" }
            val call = (root.function as? SorobanAuthorizedFunctionXdr.ContractFn)?.value
            requireNotNull(call) { "The authorization is not a contract call" }
            require(address(call.contractAddress) == xlmContract) { "The authorization is not for XLM" }
            require(call.functionName.value == "transfer" && call.args.size == 3) { "The authorization is not a transfer" }

            val (from, to, amount) = call.args
            require(address(Scv.fromAddress(from)) == account) { "The transfer is out of another account" }
            val stroops = Scv.fromInt128(amount)
            require(stroops.isPositive && stroops <= Long.MAX_VALUE) { "The amount is out of range" }
            return Payment(account, address(Scv.fromAddress(to)), stroops.longValue())
        }

        private fun address(xdr: SCAddressXdr): String = Address.fromSCAddress(xdr).toString()

        private fun SorobanAuthorizationEntryXdr.signer(): SorobanAddressCredentialsXdr =
            when (val credentials = credentials) {
                is SorobanCredentialsXdr.Address -> credentials.value
                is SorobanCredentialsXdr.AddressV2 -> credentials.value
                else -> throw IllegalArgumentException("The authorization has unsupported credentials")
            }
    }
}
