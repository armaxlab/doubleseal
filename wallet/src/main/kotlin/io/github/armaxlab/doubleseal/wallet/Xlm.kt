package io.github.armaxlab.doubleseal.wallet

import com.soneso.stellar.sdk.Address

/** XLM amounts are whole stroops; decimals exist only in text. */
object Xlm {
    const val STROOPS_PER_XLM: Long = 10_000_000
    private val pattern = Regex("""(\d{1,11})(?:\.(\d{1,7}))?""")

    /** Stroops for a decimal such as `1.5`, or null if [text] is not a positive amount. */
    fun parse(text: String): Long? {
        val (whole, fraction) = pattern.matchEntire(text)?.destructured ?: return null
        val stroops = whole.toLong() * STROOPS_PER_XLM + fraction.padEnd(7, '0').toLong()
        return stroops.takeIf { it > 0 }
    }

    fun format(stroops: Long): String {
        require(stroops >= 0)
        val fraction = (stroops % STROOPS_PER_XLM).toString().padStart(7, '0').trimEnd('0')
        return "${stroops / STROOPS_PER_XLM}" + if (fraction.isEmpty()) "" else ".$fraction"
    }

    /** Whether [text] is an account (G...) or contract (C...) address. */
    fun isDestination(text: String): Boolean =
        runCatching { Address(text).addressType }.getOrNull() in
            setOf(Address.AddressType.ACCOUNT, Address.AddressType.CONTRACT)
}
