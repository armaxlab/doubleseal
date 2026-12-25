package io.github.armaxlab.doubleseal.signer

import com.soneso.stellar.sdk.scval.Scv
import com.soneso.stellar.sdk.xdr.XdrWriter

/**
 * How an ML-DSA verifier contract expects a signature.
 *
 * There is no common format on Stellar yet: verifiers differ in the FIPS 204
 * context string and in how the public key travels with the signature. A
 * signature made for one format fails on a verifier that uses another.
 */
public class VerifierFormat(
    context: ByteArray,
    public val layout: Layout,
) {
    public enum class Layout {
        /** `public_key || signature`. */
        CONCATENATED,

        /** The XDR of the contract struct `{ public_key: Bytes, signature: Bytes }`. */
        XDR_STRUCT,
    }

    private val contextBytes = context.copyOf()

    init {
        require(context.size <= 255) { "A FIPS 204 context has at most 255 bytes, got ${context.size}" }
    }

    /** The FIPS 204 context string. */
    public val context: ByteArray get() = contextBytes.copyOf()

    internal fun encode(publicKey: ByteArray, signature: ByteArray): ByteArray = when (layout) {
        Layout.CONCATENATED -> publicKey + signature
        Layout.XDR_STRUCT -> {
            val struct = Scv.toMap(
                linkedMapOf(
                    Scv.toSymbol("public_key") to Scv.toBytes(publicKey),
                    Scv.toSymbol("signature") to Scv.toBytes(signature),
                ),
            )
            XdrWriter().also(struct::encode).toByteArray()
        }
    }

    public companion object {
        /** The verifier of Manatee Wallet, on testnet and mainnet. ML-DSA-44, 65 and 87. */
        public val MANATEE: VerifierFormat =
            VerifierFormat("manatee-wallet/v1".encodeToByteArray(), Layout.CONCATENATED)

        /** The format of the Perch and Nido verifiers. ML-DSA-65. */
        public val NIDO: VerifierFormat =
            VerifierFormat("nido-mldsa-v1".encodeToByteArray(), Layout.XDR_STRUCT)
    }
}
