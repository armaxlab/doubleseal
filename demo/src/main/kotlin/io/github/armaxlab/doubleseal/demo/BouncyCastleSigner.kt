package io.github.armaxlab.doubleseal.demo

import io.github.armaxlab.doubleseal.signer.MlDsaParameterSet
import io.github.armaxlab.doubleseal.signer.MlDsaSigner
import java.security.SecureRandom
import org.bouncycastle.crypto.generators.MLDSAKeyPairGenerator
import org.bouncycastle.crypto.params.MLDSAKeyGenerationParameters
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters
import org.bouncycastle.crypto.params.ParametersWithContext
import org.bouncycastle.crypto.signers.MLDSASigner

/** An ML-DSA-65 key for a laptop, so the demo needs no native library. The Android app uses pq-mobile. */
class BouncyCastleSigner : MlDsaSigner {
    private val keyPair = MLDSAKeyPairGenerator()
        .apply { init(MLDSAKeyGenerationParameters(SecureRandom(), MLDSAParameters.ml_dsa_65)) }
        .generateKeyPair()

    override val parameterSet = MlDsaParameterSet.ML_DSA_65
    override val publicKey: ByteArray = (keyPair.public as MLDSAPublicKeyParameters).encoded

    override suspend fun sign(message: ByteArray, context: ByteArray): ByteArray =
        MLDSASigner().run {
            init(true, ParametersWithContext(keyPair.private, context))
            update(message, 0, message.size)
            generateSignature()
        }
}
