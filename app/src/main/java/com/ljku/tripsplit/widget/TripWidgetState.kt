package com.ljku.tripsplit.widget

import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.MemberRole
import com.ljku.tripsplit.domain.Settlement
import com.ljku.tripsplit.domain.SettlementEngine
import com.ljku.tripsplit.domain.SpendTotals
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.domain.TripIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

/** What the home-screen widget shows. */
internal sealed interface TripWidgetState {
    data object NoTrips : TripWidgetState

    data class CurrentTrip(
        val tripId: String,
        val tripName: String,
        /** Paise. Positive: I get money back. Negative: I owe. */
        val myBalance: Long,
        val groupSpent: Long,
        /** Manager of a trip that still takes new expenses (not locked, archived or over). */
        val canAddExpense: Boolean
    ) : TripWidgetState
}

internal object TripWidgetData {

    /** Live widget state, recomputed whenever trips, money or this device's identities change. */
    fun observe(container: AppContainer): Flow<TripWidgetState> {
        val repository = container.repository
        return combine(
            repository.observeTrips(),
            repository.observeAllExpenses(),
            repository.observeAllSettlements(),
            repository.observeAllMembers(),
            container.userPreferences.identities
        ) { trips, expenses, settlements, members, identities ->
            build(trips, expenses, settlements, members, identities, System.currentTimeMillis())
        }
            .distinctUntilChanged()
            // Keep showing the last good state rather than crashing the widget.
            .catch { }
            .flowOn(Dispatchers.Default)
    }

    /**
     * Picks my most recent active trip (one I belong to that hasn't ended and isn't archived),
     * otherwise my most recent trip. [trips] arrive newest first.
     */
    fun build(
        trips: List<Trip>,
        expenses: List<Expense>,
        settlements: List<Settlement>,
        members: List<Member>,
        identities: Map<String, TripIdentity>,
        now: Long
    ): TripWidgetState {
        val mine = trips.filter { it.id in identities }
        val trip = mine.firstOrNull { !it.archived && !it.hasEnded(now) }
            ?: mine.firstOrNull()
            ?: return TripWidgetState.NoTrips
        val identity = identities.getValue(trip.id)
        val tripExpenses = expenses.filter { it.tripId == trip.id }
        val balances = SettlementEngine.calculateBalances(
            members = members.filter { it.tripId == trip.id },
            expenses = tripExpenses,
            settlements = settlements.filter { it.tripId == trip.id }
        )
        return TripWidgetState.CurrentTrip(
            tripId = trip.id,
            tripName = trip.name,
            myBalance = balances[identity.memberId] ?: 0L,
            groupSpent = SpendTotals.group(tripExpenses),
            canAddExpense = identity.role == MemberRole.MANAGER && !trip.isEffectivelyLocked(now)
        )
    }
}
