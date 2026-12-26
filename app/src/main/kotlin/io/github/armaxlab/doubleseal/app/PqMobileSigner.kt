package io.github.armaxlab.doubleseal.app

import io.github.armaxlab.doubleseal.signer.MlDsaParameterSet
import io.github.armaxlab.doubleseal.signer.MlDsaSigner
import uniffi.pq_mobile_ffi.mldsa65PublicKey
import uniffi.pq_mobile_ffi.mldsa65Sign

/** The ML-DSA-65 key of [seed], used through pq-mobile. */
class PqMobileSigner(private val seed: ByteArray) : MlDsaSigner {
    override val parameterSet = MlDsaParameterSet.ML_DSA_65
    override val publicKey: ByteArray = mldsa65PublicKey(seed)

    override suspend fun sign(message: ByteArray, context: ByteArray): ByteArray = mldsa65Sign(seed, message, context)
}
