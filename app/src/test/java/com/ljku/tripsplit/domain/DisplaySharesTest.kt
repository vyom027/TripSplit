package com.ljku.tripsplit.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplaySharesTest {

    @Test
    fun `version 1 paise shares add up to the total when shown in whole rupees`() {
        // ₹648 split five ways was stored as ₹129.60 each.
        val shares = listOf("a", "b", "c", "d", "e").map { it to 12_960L }
        val shown = SettlementEngine.displayShares(shares, me = "d")

        assertEquals(64_800L, shown.sumOf { it.second })
        assertEquals(listOf("a", "b", "c", "d", "e"), shown.map { it.first })
        shown.forEach { assertEquals(0L, it.second % Money.PAISE_PER_RUPEE) }
        assertEquals(3, shown.count { it.second == 13_000L })
        assertEquals(2, shown.count { it.second == 12_900L })
        // Your own row wins the tie so it matches the rounded "Your share" elsewhere.
        assertEquals(13_000L, shown.first { it.first == "d" }.second)
    }

    @Test
    fun `uneven paise shares keep the total and round by largest remainder`() {
        val shares = listOf("a" to 33_333L, "b" to 33_333L, "c" to 33_334L)
        val shown = SettlementEngine.displayShares(shares, me = null)

        assertEquals(100_000L, shown.sumOf { it.second })
        shown.forEach { assertEquals(0L, it.second % Money.PAISE_PER_RUPEE) }
    }

    @Test
    fun `whole rupee shares come back unchanged`() {
        val shares = listOf("a" to 50_000L, "b" to 30_000L)
        assertEquals(shares, SettlementEngine.displayShares(shares, me = "b"))
    }
}
