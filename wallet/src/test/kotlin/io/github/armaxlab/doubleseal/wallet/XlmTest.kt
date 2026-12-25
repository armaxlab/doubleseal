package io.github.armaxlab.doubleseal.wallet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class XlmTest {
    @Test
    fun `parses decimals exactly`() {
        assertEquals(15_000_000, Xlm.parse("1.5"))
        assertEquals(1, Xlm.parse("0.0000001"))
        assertEquals(999_999_999_999_999_999, Xlm.parse("99999999999.9999999"))
    }

    @Test
    fun `refuses what is not a positive amount`() {
        for (text in listOf("", "0", "0.0", "-1", "+1", "1,5", "1.", ".5", "1e3", "0.00000001", "1 ", "100000000000")) {
            assertNull(Xlm.parse(text), text)
        }
    }

    @Test
    fun `formats without trailing zeros`() {
        assertEquals("0", Xlm.format(0))
        assertEquals("4", Xlm.format(40_000_000))
        assertEquals("0.0024262", Xlm.format(24_262))
    }

    @Test
    fun `destinations are accounts and contracts with a valid checksum`() {
        assertTrue(Xlm.isDestination("CDLZFC3SYJYDZT7K67VZ75HPJVIEUVNIXF47ZG2FB2RMQQVU2HHGCYSC"))
        assertTrue(Xlm.isDestination("GAAZI4TCR3TY5OJHCTJC2A4QSY6CJWJH5IAJTGKIN2ER7LBNVKOCCWN7"))
        assertFalse(Xlm.isDestination("CDLZFC3SYJYDZT7K67VZ75HPJVIEUVNIXF47ZG2FB2RMQQVU2HHGCYSD"))
        assertFalse(Xlm.isDestination(""))
    }
}
