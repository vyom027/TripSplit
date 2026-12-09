package com.ljku.tripsplit.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Carry-over and "change who pays" records go through the same balance maths as payments. */
class CarryOverBalancesTest {

    private val me = Member("me", "goa", "Vivek")
    private val devang = Member("devang", "goa", "Devang")
    private val k = Member("k", "goa", "K")
    private val members = listOf(me, devang, k)

    /** I paid ₹1,000 split with Devang, so Devang owes me ₹500. */
    private val dinner = Expense(
        id = "e1",
        tripId = "goa",
        description = "Dinner",
        totalAmount = 100_000,
        date = 0,
        paidBy = listOf(PaidShare("me", 100_000)),
        splitAmong = listOf(SplitShare("me", 50_000), SplitShare("devang", 50_000)),
    )

    private fun record(
        from: String,
        to: String,
        amount: Long,
        kind: SettlementKind,
        tripId: String = "goa",
        linkedTripName: String? = null,
        note: String? = null,
    ) = Settlement("s-$from-$to-$kind", tripId, from, to, amount, 0, note = note, kind = kind, linkedTripName = linkedTripName)

    @Test
    fun changeWhoPays_movesTheDebtToTheNewPayer() {
        val handover = record("devang", "k", 50_000, SettlementKind.HANDOVER)

        val debts = SettlementEngine.simplifyDebts(SettlementEngine.calculateBalances(members, listOf(dinner), listOf(handover)))

        assertEquals(listOf(Transaction("k", "me", 50_000)), debts)
    }

    @Test
    fun changeWhoPays_partOfTheAmount_splitsTheDebt() {
        val handover = record("devang", "k", 20_000, SettlementKind.HANDOVER)

        val debts = SettlementEngine.simplifyDebts(SettlementEngine.calculateBalances(members, listOf(dinner), listOf(handover)))

        assertEquals(setOf(Transaction("devang", "me", 30_000), Transaction("k", "me", 20_000)), debts.toSet())
    }

    @Test
    fun movedOut_closesTheLineInTheOldTrip() {
        val movedOut = record("devang", "me", 50_000, SettlementKind.MOVED_OUT, linkedTripName = "Manali")

        val balances = SettlementEngine.calculateBalances(members, listOf(dinner), listOf(movedOut))

        assertTrue(SettlementEngine.isAllSettled(balances))
    }

    @Test
    fun carriedIn_opensTheDebtInTheNewTrip_andJoinsWhatIsAlreadyOwed() {
        val newMe = Member("me2", "manali", "Vivek")
        val newK = Member("k2", "manali", "K")
        // K already owes me ₹300 on the new trip.
        val taxi = Expense(
            id = "e2",
            tripId = "manali",
            description = "Taxi",
            totalAmount = 60_000,
            date = 0,
            paidBy = listOf(PaidShare("me2", 60_000)),
            splitAmong = listOf(SplitShare("me2", 30_000), SplitShare("k2", 30_000)),
        )
        // Carried in from Goa: K owes me ₹500 ("to" owes "from").
        val carriedIn = record("me2", "k2", 50_000, SettlementKind.CARRIED_IN, tripId = "manali", linkedTripName = "Goa")

        val debts = SettlementEngine.simplifyDebts(
            SettlementEngine.calculateBalances(listOf(newMe, newK), listOf(taxi), listOf(carriedIn)),
        )

        assertEquals(listOf(Transaction("k2", "me2", 80_000)), debts)
    }

    @Test
    fun carriedIn_doesNotCountAsSpending() {
        val carriedIn = record("me", "k", 50_000, SettlementKind.CARRIED_IN, linkedTripName = "Goa")

        assertEquals(100_000L, SpendTotals.group(listOf(dinner)))
        assertEquals(100_000L, SpendTotals.amountPaid(listOf(dinner), "me"))
        // Records never enter spending totals: only expenses do. The carried line only moves balances.
        val balances = SettlementEngine.calculateBalances(members, listOf(dinner), listOf(carriedIn))
        assertEquals(100_000L, balances["me"])
    }

    @Test
    fun kindParse_defaultsToPayment() {
        assertEquals(SettlementKind.PAYMENT, SettlementKind.parse(null))
        assertEquals(SettlementKind.PAYMENT, SettlementKind.parse("SOMETHING_NEW"))
        assertEquals(SettlementKind.CARRIED_IN, SettlementKind.parse("CARRIED_IN"))
    }

    @Test
    fun describeMove_wording() {
        val names = mapOf("me" to "Vivek", "devang" to "Devang", "k" to "K", "priya" to "Priya")
        val nameOf: (String) -> String = { names.getValue(it) }

        assertNull(record("devang", "me", 50_000, SettlementKind.PAYMENT).describeMove(nameOf, "me"))

        val handover = record("devang", "k", 50_000, SettlementKind.HANDOVER)
        assertEquals("K pays instead of Devang", handover.describeMove(nameOf, "me"))
        assertEquals("You pay instead of Devang", handover.describeMove(nameOf, "k"))

        val movedOut = record("devang", "me", 50_000, SettlementKind.MOVED_OUT, linkedTripName = "Manali")
        assertEquals("Devang's payment to you moved to Manali", movedOut.describeMove(nameOf, "me"))
        assertEquals("Devang's payment to Vivek moved to Manali", movedOut.describeMove(nameOf))

        val carried = record("me", "k", 50_000, SettlementKind.CARRIED_IN, linkedTripName = "Goa")
        assertEquals("K owes you · from Goa", carried.describeMove(nameOf, "me"))
        assertEquals("You owe Vivek · from Goa", carried.describeMove(nameOf, "k"))

        val byHand = record("priya", "k", 30_000, SettlementKind.CARRIED_IN, note = "Old loan")
        assertEquals("K owes Priya · Old loan", byHand.describeMove(nameOf, "me"))
        assertEquals("K owes Priya · added by hand", byHand.copy(note = null).describeMove(nameOf, "me"))
    }

    @Test
    fun carryOverNote_wholeBalanceBroughtIn_namesTheTrip() {
        val carried = record("me", "k", 16_700, SettlementKind.CARRIED_IN, linkedTripName = "test")

        assertEquals("₹167 brought in from test", carryOverNote(listOf(carried), me = "me", balance = 16_700))
        // The person who pays sees the same line: it explains their −₹167.
        assertEquals("₹167 brought in from test", carryOverNote(listOf(carried), me = "k", balance = -16_700))
    }

    @Test
    fun carryOverNote_mixedWithExpenses_saysIncludes() {
        val carried = record("me", "k", 16_700, SettlementKind.CARRIED_IN, linkedTripName = "test")

        assertEquals("Includes ₹167 brought in from test", carryOverNote(listOf(carried), me = "me", balance = 66_700))
    }

    @Test
    fun carryOverNote_byHandAndSeveralTrips() {
        val byHand = record("me", "k", 10_000, SettlementKind.CARRIED_IN)
        assertEquals("₹100 added by hand", carryOverNote(listOf(byHand), me = "me", balance = 10_000))

        val fromGoa = record("me", "k", 10_000, SettlementKind.CARRIED_IN, linkedTripName = "Goa")
        val fromManali = record("me", "devang", 10_000, SettlementKind.CARRIED_IN, linkedTripName = "Manali")
        assertEquals(
            "₹300 brought in from Goa and 2 more",
            carryOverNote(listOf(fromGoa, fromManali, byHand), me = "me", balance = 30_000),
        )
        assertEquals("₹200 brought in from Goa, Manali", carryOverNote(listOf(fromGoa, fromManali), me = "me", balance = 20_000))
    }

    @Test
    fun carryOverNote_movedOut_namesWhereItWent() {
        val movedOut = record("k", "me", 16_700, SettlementKind.MOVED_OUT, linkedTripName = "New")

        assertEquals("₹167 moved to New", carryOverNote(listOf(movedOut), me = "me", balance = 0))
    }

    @Test
    fun carryOverNote_nothingCarried_isNull() {
        val payment = record("devang", "me", 50_000, SettlementKind.PAYMENT)
        val othersOnly = record("devang", "k", 10_000, SettlementKind.CARRIED_IN, linkedTripName = "Goa")

        assertNull(carryOverNote(emptyList(), me = "me", balance = 0))
        assertNull(carryOverNote(listOf(payment, othersOnly), me = "me", balance = 50_000))
    }
}
