package com.ljku.tripsplit.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class WholeRupeeTest {

    private fun rupees(r: Long) = Money.fromRupees(r)

    @Test
    fun parseAcceptsOnlyWholeRupees() {
        assertEquals(1200L, Money.parseRupees("1200"))
        assertEquals(123456L, Money.parseRupees("1,23,456"))
        assertEquals(500L, Money.parseRupees(" ₹500 "))
        assertNull(Money.parseRupees("19.99"))
        assertNull(Money.parseRupees("abc"))
        assertNull(Money.parseRupees(""))
        assertEquals("1200", Money.sanitizeInput("1,2.00"))
    }

    @Test
    fun formatsWithIndianGroupingAndNoDecimals() {
        assertEquals("₹0", Money.format(0))
        assertEquals("₹999", Money.format(rupees(999)))
        assertEquals("₹1,000", Money.format(rupees(1000)))
        assertEquals("₹1,23,456", Money.format(rupees(123456)))
        assertEquals("₹1,00,00,000", Money.format(rupees(10_000_000)))
        assertEquals("−₹250", Money.format(-rupees(250)))
        assertEquals("+₹40", Money.formatSigned(rupees(40)))
        // Legacy paise round to the nearest rupee.
        assertEquals("₹101", Money.format(10050))
        assertEquals("₹100", Money.format(10049))
    }

    @Test
    fun equalSplitAlwaysAddsUpInWholeRupees() {
        val splits = SettlementEngine.buildEqualSplits(rupees(100), listOf("a", "b", "c"))
        assertEquals(rupees(100), splits.sumOf { it.amountOwed })
        assertEquals(listOf(rupees(34), rupees(33), rupees(33)), splits.map { it.amountOwed })
        assertTrue(splits.all { it.amountOwed % 100 == 0L })
    }

    @Test
    fun percentageAndShareSplitsAddUp() {
        val pct = SettlementEngine.buildPercentageSplits(rupees(999), mapOf("a" to 33.3, "b" to 33.3, "c" to 33.4))
        assertEquals(rupees(999), pct.sumOf { it.amountOwed })
        val shares = SettlementEngine.buildShareSplits(rupees(1000), mapOf("a" to 1, "b" to 2))
        assertEquals(listOf(rupees(333), rupees(667)), shares.map { it.amountOwed })
    }

    @Test
    fun itemizedSplitSharesItemsAndTaxProportionally() {
        val items = listOf(
            ExpenseItem("Pizza", rupees(600), listOf("a", "b")),
            ExpenseItem("Juice", rupees(100), listOf("c"))
        )
        val splits = SettlementEngine.buildItemizedSplits(items, extraPaise = rupees(70))
        val byId = splits.associate { it.memberId to it.amountOwed }
        assertEquals(rupees(770), splits.sumOf { it.amountOwed })
        assertEquals(SettlementEngine.itemizedTotal(items, rupees(70)), splits.sumOf { it.amountOwed })
        assertEquals(rupees(330), byId["a"])
        assertEquals(rupees(330), byId["b"])
        assertEquals(rupees(110), byId["c"])
    }

    @Test
    fun strayPaiseDoNotBlockSettlement() {
        // Old data: 50 paise left over from a rounding bug.
        val balances = mapOf("a" to 50L, "b" to -50L)
        assertTrue(SettlementEngine.simplifyDebts(balances).isEmpty())
        assertTrue(SettlementEngine.isAllSettled(balances))
    }

    @Test
    fun legacyPaiseBalancesAgreeWithTransfers() {
        // Version 1 data: A paid ₹2.25 split three ways at 75 paise each, so A +₹1.50, B and C −₹0.75.
        val members = listOf(Member("a", "t", "A"), Member("b", "t", "B"), Member("c", "t", "C"))
        val expense = Expense(
            id = "e", tripId = "t", description = "Tea", totalAmount = 225, date = 0,
            paidBy = listOf(PaidShare("a", 225)),
            splitAmong = listOf(SplitShare("a", 75), SplitShare("b", 75), SplitShare("c", 75))
        )
        val balances = SettlementEngine.calculateBalances(members, listOf(expense))
        assertEquals(mapOf("a" to rupees(2), "b" to -rupees(1), "c" to -rupees(1)), balances)
        assertEquals(balances, SettlementEngine.normalizeBalances(mapOf("a" to 150L, "b" to -75L, "c" to -75L)))

        val txs = SettlementEngine.simplifyDebts(mapOf("a" to 150L, "b" to -75L, "c" to -75L))
        assertEquals(setOf("b", "c"), txs.map { it.fromMemberId }.toSet())
        assertTrue(txs.all { it.toMemberId == "a" && it.amount == rupees(1) })
        assertEquals(balances.getValue("a"), txs.sumOf { it.amount })
        assertFalse(SettlementEngine.isAllSettled(balances))
        assertFalse(SettlementEngine.isAllSettled(mapOf("a" to 150L, "b" to -75L, "c" to -75L)))
    }

    @Test
    fun legacyRoundingResidueSettlesToZero() {
        // ₹100 split three ways at ₹33.33 each, then B and C each paid A back ₹33: one paisa is lost.
        val balances = mapOf("a" to 67L, "b" to -33L, "c" to -33L)
        assertEquals(mapOf("a" to 0L, "b" to 0L, "c" to 0L), SettlementEngine.normalizeBalances(balances))
        assertTrue(SettlementEngine.simplifyDebts(balances).isEmpty())
        assertTrue(SettlementEngine.isAllSettled(balances))
    }

    @Test
    fun normalisedBalancesStayWholeZeroSumAndAgree() {
        val random = Random(42)
        repeat(500) {
            val count = 2 + random.nextInt(6)
            val raw = (0 until count - 1).associate { "m$it" to random.nextLong(-50_000L, 50_000L) }.toMutableMap()
            raw["m${count - 1}"] = -raw.values.sum()
            val normal = SettlementEngine.normalizeBalances(raw)
            assertEquals(0L, normal.values.sum())
            for ((id, paise) in normal) {
                assertEquals(0L, paise % 100)
                assertTrue(abs(paise - raw.getValue(id)) < 100)
            }
            val txs = SettlementEngine.simplifyDebts(raw)
            assertEquals(txs.isEmpty(), SettlementEngine.isAllSettled(raw))
            for ((id, paise) in normal) {
                val received = txs.filter { it.toMemberId == id }.sumOf { it.amount }
                val paid = txs.filter { it.fromMemberId == id }.sumOf { it.amount }
                assertEquals(paise, received - paid)
            }
        }
    }

    @Test
    fun wholeRupeeBalancesAreUnchanged() {
        val balances = mapOf("a" to rupees(200), "b" to -rupees(150), "c" to -rupees(50))
        assertEquals(balances, SettlementEngine.normalizeBalances(balances))
    }

    @Test
    fun settlementsAreWholeRupees() {
        val members = listOf(Member("a", "t", "A"), Member("b", "t", "B"), Member("c", "t", "C"))
        val expense = Expense(
            id = "e", tripId = "t", description = "Dinner", totalAmount = rupees(1000), date = 0,
            paidBy = listOf(PaidShare("a", rupees(1000))),
            splitAmong = SettlementEngine.buildEqualSplits(rupees(1000), listOf("a", "b", "c"))
        )
        val balances = SettlementEngine.calculateBalances(members, listOf(expense))
        val txs = SettlementEngine.simplifyDebts(balances)
        assertTrue(txs.all { it.amount % 100 == 0L })
        assertEquals(rupees(666), txs.sumOf { it.amount })
    }

    @Test
    fun kittyActsLikeAMember() {
        val members = listOf(Member("a", "t", "A"), Member("b", "t", "B"), Member("k", "t", "Kitty", role = MemberRole.KITTY))
        val contributions = listOf(
            Settlement("s1", "t", "a", "k", rupees(500), 0),
            Settlement("s2", "t", "b", "k", rupees(500), 0)
        )
        val spend = Expense(
            id = "e", tripId = "t", description = "Fuel", totalAmount = rupees(800), date = 0,
            paidBy = listOf(PaidShare("k", rupees(800))),
            splitAmong = SettlementEngine.buildEqualSplits(rupees(800), listOf("a", "b"))
        )
        val balances = SettlementEngine.calculateBalances(members, listOf(spend), contributions)
        assertEquals(rupees(100), balances["a"])
        assertEquals(rupees(100), balances["b"])
        assertEquals(-rupees(200), balances["k"])
    }

    @Test
    fun removingMemberKeepsExpensesBalanced() {
        val expense = Expense(
            id = "e", tripId = "t", description = "Cab", totalAmount = rupees(300), date = 0,
            paidBy = listOf(PaidShare("a", rupees(300))),
            splitAmong = SettlementEngine.buildEqualSplits(rupees(300), listOf("a", "b", "c"))
        )
        val cleaned = SettlementEngine.sanitizeExpensesAfterMemberRemoval(listOf(expense), listOf("a", "b"), setOf("c")).single()
        assertEquals(rupees(300), cleaned.splitAmong.sumOf { it.amountOwed })
        assertTrue(cleaned.splitAmong.none { it.memberId == "c" })
    }
}
