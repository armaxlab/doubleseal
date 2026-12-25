package io.github.armaxlab.doubleseal.wallet

import com.soneso.stellar.sdk.Network
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking

class AddressTest {
    /** Expected value from `stellar contract id wasm` 30.1.0. */
    @Test
    fun `contract address matches the Stellar CLI`() = runBlocking {
        val address = DoubleSealAccount.contractAddress(
            deployer = "GAAZI4TCR3TY5OJHCTJC2A4QSY6CJWJH5IAJTGKIN2ER7LBNVKOCCWN7",
            salt = ByteArray(32) { 7 },
            network = Network.TESTNET,
        )
        assertEquals("CAGPZOUQ3Q4SLXWHCV2UG5R5XYV3T2UK5ESU6W3YPSYLWTINBLM7QHDT", address)
    }
}
