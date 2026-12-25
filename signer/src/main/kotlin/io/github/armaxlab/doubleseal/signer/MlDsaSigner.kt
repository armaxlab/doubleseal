package io.github.armaxlab.doubleseal.signer

/** An ML-DSA parameter set (FIPS 204) that Stellar contracts can verify since protocol 30. */
public enum class MlDsaParameterSet(
    public val publicKeySize: Int,
    public val signatureSize: Int,
) {
    ML_DSA_44(1312, 2420),
    ML_DSA_65(1952, 3309),
    ML_DSA_87(2592, 4627),
}

/**
 * An ML-DSA key that can sign. The private key stays behind this interface, so
 * it can live in pq-mobile, a system keystore or a remote signer.
 */
public interface MlDsaSigner {
    public val parameterSet: MlDsaParameterSet

    /** The encoded public key, [MlDsaParameterSet.publicKeySize] bytes. */
    public val publicKey: ByteArray

    /** A pure (not pre-hashed) ML-DSA signature of [message] under the FIPS 204 [context]. */
    public suspend fun sign(message: ByteArray, context: ByteArray): ByteArray
}
