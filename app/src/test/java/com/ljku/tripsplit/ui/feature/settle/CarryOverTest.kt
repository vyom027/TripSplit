package com.ljku.tripsplit.ui.feature.settle

import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.MemberRole
import com.ljku.tripsplit.domain.PaidShare
import com.ljku.tripsplit.domain.Settlement
import com.ljku.tripsplit.domain.SettlementKind
import com.ljku.tripsplit.domain.SplitShare
import com.ljku.tripsplit.domain.Transaction
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.domain.TripIdentity
import com.ljku.tripsplit.ui.feature.insights.InsightsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarryOverTest {

    private fun trip(id: String, name: String, start: Long) =
        Trip(id = id, name = name, createdAt = start, memberIds = emptyList(), startDate = start)

    private fun identity(tripId: String, memberId: String, role: MemberRole = MemberRole.MANAGER) =
        TripIdentity(tripId, memberId, role, "token")

    /** [payer] paid [amount] for [payer] and [other], so [other] owes half. */
    private fun sharedExpense(id: String, tripId: String, payer: String, other: String, amount: Long) = Expense(
        id = id,
        tripId = tripId,
        description = "Dinner",
        totalAmount = amount,
        date = 0,
        paidBy = listOf(PaidShare(payer, amount)),
        splitAmong = listOf(SplitShare(payer, amount / 2), SplitShare(other, amount / 2)),
    )

    // Goa (old): Devang owes me ₹500. Manali (current): new trip.
    private val goaMe = Member("goa-me", "goa", "Vivek", role = MemberRole.MANAGER)
    private val goaDevang = Member("goa-devang", "goa", "Devang")
    private val manaliMe = Member("manali-me", "manali", "Vivek", role = MemberRole.MANAGER)
    private val manaliDevang = Member("manali-devang", "manali", "devang ")
    private val manaliK = Member("manali-k", "manali", "K")

    private val goa = trip("goa", "Goa", 1_000)
    private val manali = trip("manali", "Manali", 2_000)
    private val goaDinner = sharedExpense("e1", "goa", "goa-me", "goa-devang", 100_000)

    @Test
    fun openTrips_listsOtherManagedTripsWithOpenPayments() {
        val result = CarryOver.openTrips(
            currentTripId = "manali",
            trips = listOf(goa, manali),
            members = listOf(goaMe, goaDevang, manaliMe, manaliK),
            expenses = listOf(goaDinner),
            settlements = emptyList(),
            identities = mapOf("goa" to identity("goa", "goa-me"), "manali" to identity("manali", "manali-me")),
        )

        assertEquals(listOf("goa"), result.map { it.id })
        assertEquals(listOf(Transaction("goa-devang", "goa-me", 50_000)), result.single().lines)
        assertEquals("goa-me", result.single().me)
    }

    @Test
    fun openTrips_skipsTripsYouOnlyJoined_settledTrips_andKittyLines() {
        val joined = trip("joined", "Joined", 500)
        val joinedMe = Member("j-me", "joined", "Vivek")
        val joinedA = Member("j-a", "joined", "A")
        val kittyTrip = trip("kitty", "Kitty trip", 600)
        val kittyMe = Member("k-me", "kitty", "Vivek", role = MemberRole.MANAGER)
        val kitty = Member("kitty-kitty", "kitty", "Kitty", role = MemberRole.KITTY)
        // Settled: Devang paid me back in Goa.
        val paidBack = Settlement("s1", "goa", "goa-devang", "goa-me", 50_000, 0)

        val result = CarryOver.openTrips(
            currentTripId = "manali",
            trips = listOf(goa, manali, joined, kittyTrip),
            members = listOf(goaMe, goaDevang, joinedMe, joinedA, kittyMe, kitty),
            expenses = listOf(
                goaDinner,
                sharedExpense("e2", "joined", "j-me", "j-a", 10_000),
                sharedExpense("e3", "kitty", "kitty-kitty", "k-me", 10_000),
            ),
            settlements = listOf(paidBack),
            identities = mapOf(
                "goa" to identity("goa", "goa-me"),
                "joined" to identity("joined", "j-me", MemberRole.MEMBER),
                "kitty" to identity("kitty", "k-me"),
            ),
        )

        assertEquals(emptyList<OldTrip>(), result)
    }

    @Test
    fun matchPerson_youAreAlwaysYou_othersByDeviceThenName() {
        val candidates = listOf(manaliMe, manaliDevang, manaliK)

        assertEquals("manali-me", CarryOver.matchPerson(goaMe, "goa-me", candidates, "manali-me"))
        // Same name, different case and spacing.
        assertEquals("manali-devang", CarryOver.matchPerson(goaDevang, "goa-me", candidates, "manali-me"))
        // Same device, different name.
        val claimedOld = goaDevang.copy(name = "Dev", claimedBy = "uid-1")
        val claimedNew = manaliK.copy(claimedBy = "uid-1")
        assertEquals("manali-k", CarryOver.matchPerson(claimedOld, "goa-me", listOf(manaliMe, manaliDevang, claimedNew), "manali-me"))
    }

    @Test
    fun matchPerson_unsure_leavesItEmpty() {
        val twoDevangs = listOf(manaliMe, manaliDevang, manaliDevang.copy(id = "other-devang"))
        assertNull(CarryOver.matchPerson(goaDevang, "goa-me", twoDevangs, "manali-me"))
        assertNull(CarryOver.matchPerson(goaDevang, "goa-me", listOf(manaliMe, manaliK), "manali-me"))
    }

    @Test
    fun carryOver_isCountedOnceInInsights() {
        // Devang's ₹500 moved from Goa to Manali, where K now pays it.
        val movedOut = Settlement(
            "s-out", "goa", "goa-devang", "goa-me", 50_000, 0,
            kind = SettlementKind.MOVED_OUT, linkId = "link", linkedTripName = "Manali",
        )
        val carriedIn = Settlement(
            "s-in", "manali", "manali-me", "manali-k", 50_000, 0,
            kind = SettlementKind.CARRIED_IN, linkId = "link", linkedTripName = "Goa",
        )

        val data = InsightsCalculator.build(
            trips = listOf(goa, manali),
            expenses = listOf(goaDinner),
            members = listOf(goaMe, goaDevang, manaliMe, manaliK),
            settlements = listOf(movedOut, carriedIn),
            identities = mapOf("goa" to identity("goa", "goa-me"), "manali" to identity("manali", "manali-me")),
        )

        assertEquals(50_000L, data.net)
        assertEquals(0L, data.friends.first { it.name == "Devang" }.net)
        assertEquals(50_000L, data.friends.first { it.name == "K" }.net)
        // Nothing carried counts as spending: my share is still only my half of the Goa dinner.
        assertEquals(50_000L, data.yourShare)
    }
}
