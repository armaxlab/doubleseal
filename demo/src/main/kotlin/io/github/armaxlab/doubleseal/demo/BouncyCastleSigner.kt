package io.github.armaxlab.doubleseal.demo

import io.github.armaxlab.doubleseal.signer.MlDsaParameterSet
import io.github.armaxlab.doubleseal.signer.MlDsaSigner
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters
import org.bouncycastle.crypto.params.ParametersWithContext
import org.bouncycastle.crypto.signers.MLDSASigner

/** An ML-DSA-65 key for a laptop, so the demo needs no native library. The Android app uses pq-mobile. */
class BouncyCastleSigner(seed: ByteArray) : MlDsaSigner {
    private val privateKey = MLDSAPrivateKeyParameters(MLDSAParameters.ml_dsa_65, seed)

    override val parameterSet = MlDsaParameterSet.ML_DSA_65
    override val publicKey: ByteArray = privateKey.publicKey

    override suspend fun sign(message: ByteArray, context: ByteArray): ByteArray =
        MLDSASigner().run {
            init(true, ParametersWithContext(privateKey, context))
            update(message, 0, message.size)
            generateSignature()
        }
}
