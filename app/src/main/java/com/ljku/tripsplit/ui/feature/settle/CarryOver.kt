package com.ljku.tripsplit.ui.feature.settle

import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.MemberRole
import com.ljku.tripsplit.domain.Settlement
import com.ljku.tripsplit.domain.SettlementEngine
import com.ljku.tripsplit.domain.Transaction
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.domain.TripIdentity
import com.ljku.tripsplit.ui.design.avatarKey

/** Another trip this phone manages, with the payments still open in it. */
internal data class OldTrip(
    val id: String,
    val name: String,
    val members: Map<String, Member>,
    /** This phone's member in that trip. */
    val me: String?,
    /** Open payments between people (kitty lines left out). */
    val lines: List<Transaction>,
)

/** Pure logic for "Bring in old balance". */
internal object CarryOver {

    /** Trips other than [currentTripId] that this phone manages and that still have open payments, newest first. */
    fun openTrips(
        currentTripId: String,
        trips: List<Trip>,
        members: List<Member>,
        expenses: List<Expense>,
        settlements: List<Settlement>,
        identities: Map<String, TripIdentity>,
    ): List<OldTrip> {
        val membersByTrip = members.groupBy { it.tripId }
        val expensesByTrip = expenses.groupBy { it.tripId }
        val settlementsByTrip = settlements.groupBy { it.tripId }
        return trips
            .filter { it.id != currentTripId && identities[it.id]?.role == MemberRole.MANAGER }
            .sortedByDescending { it.startDate ?: it.createdAt }
            .mapNotNull { trip ->
                val tripMembers = membersByTrip[trip.id].orEmpty()
                val byId = tripMembers.associateBy { it.id }
                val balances = SettlementEngine.calculateBalances(
                    tripMembers,
                    expensesByTrip[trip.id].orEmpty(),
                    settlementsByTrip[trip.id].orEmpty(),
                )
                val lines = SettlementEngine.simplifyDebts(balances).filter { tx ->
                    byId[tx.fromMemberId]?.isKitty == false && byId[tx.toMemberId]?.isKitty == false
                }
                if (lines.isEmpty()) null else OldTrip(trip.id, trip.name, byId, identities[trip.id]?.memberId, lines)
            }
    }

    /**
     * The member of this trip who is the same person as [old] from another trip, or null when
     * unsure. You are always you; others match by the device that claimed them, else by name
     * when exactly one person here has that name.
     */
    fun matchPerson(old: Member, oldMe: String?, candidates: Collection<Member>, me: String?): String? {
        if (oldMe != null && old.id == oldMe) return me
        val people = candidates.filter { !it.isKitty && it.id != me }
        val uid = old.claimedBy
        if (!uid.isNullOrBlank()) people.firstOrNull { it.claimedBy == uid }?.let { return it.id }
        val key = avatarKey(old.cleanName)
        return people.filter { avatarKey(it.cleanName) == key }.singleOrNull()?.id
    }
}
