package com.ljku.tripsplit.ui.feature.insights

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.Settlement
import com.ljku.tripsplit.domain.SettlementEngine
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.domain.TripIdentity
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.feature.stats.ChartBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

@Immutable
data class InsightsUiState(
    val loading: Boolean = true,
    val data: InsightsData? = null,
)

@Immutable
data class InsightsData(
    /** Trips on this phone where I'm a member (I have an identity in them). */
    val tripCount: Int,
    /** What I paid for expenses, group and personal. */
    val youPaid: Long,
    /** My part of expenses, group and personal. */
    val yourShare: Long,
    /** Sum of my balances; positive means people owe me overall. */
    val net: Long,
    val friends: List<FriendBalance>,
    val categories: List<CategorySlice>,
    val categoryTotal: Long,
    val months: List<ChartBar>,
    val highestMonthIndex: Int,
    val highestMonthLabel: String?,
    val trips: List<TripShare>,
)

@Immutable
data class FriendBalance(
    val key: String,
    val name: String,
    /** Positive: they owe me. Negative: I owe them. */
    val net: Long,
    val trips: List<FriendTripBalance>,
)

@Immutable
data class FriendTripBalance(val tripId: String, val tripName: String, val net: Long)

@Immutable
data class CategorySlice(val key: String, val label: String, val amount: Long, val percent: Int)

@Immutable
data class TripShare(
    val tripId: String,
    val name: String,
    val subtitle: String,
    val share: Long,
    val accentColor: Int?,
)

class InsightsViewModel(container: AppContainer) : ViewModel() {
    private val repository = container.repository
    private val prefs = container.userPreferences

    val state: StateFlow<InsightsUiState> = combine(
        repository.observeTrips(),
        repository.observeAllExpenses(),
        repository.observeAllMembers(),
        repository.observeAllSettlements(),
        prefs.identities,
    ) { trips, expenses, members, settlements, identities ->
        InsightsUiState(
            loading = false,
            data = InsightsCalculator.build(trips, expenses, members, settlements, identities),
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InsightsUiState())
}

/** Pure cross-trip maths for the Insights tab; runs off the main thread. */
internal object InsightsCalculator {
    private const val MONTHS = 6

    fun build(
        trips: List<Trip>,
        expenses: List<Expense>,
        members: List<Member>,
        settlements: List<Settlement>,
        identities: Map<String, TripIdentity>,
        now: Long = System.currentTimeMillis(),
    ): InsightsData {
        val myTrips = trips
            .filter { identities.containsKey(it.id) }
            .sortedByDescending { it.startDate ?: it.createdAt }
        val expensesByTrip = expenses.groupBy { it.tripId }
        val membersByTrip = members.groupBy { it.tripId }
        val settlementsByTrip = settlements.groupBy { it.tripId }

        val friendKeys = FriendKeys(identities)

        // Last six calendar months, oldest first.
        val monthCalendar = Calendar.getInstance().apply { timeInMillis = now }
        val currentMonth = monthKey(monthCalendar)
        val monthKeys = (MONTHS - 1 downTo 0).map { currentMonth - it }
        val monthTotals = HashMap<Int, Long>()

        var youPaid = 0L
        var yourShare = 0L
        var net = 0L
        val categoryTotals = HashMap<String, Long>()
        val friendAcc = LinkedHashMap<String, FriendAccumulator>()
        val tripShares = ArrayList<TripShare>(myTrips.size)
        val dateCalendar = Calendar.getInstance()

        for (trip in myTrips) {
            val me = identities.getValue(trip.id).memberId
            val tripMembers = membersByTrip[trip.id].orEmpty()
            val tripExpenses = expensesByTrip[trip.id].orEmpty()
            val tripSettlements = settlementsByTrip[trip.id].orEmpty()

            var tripShare = 0L
            for (expense in tripExpenses) {
                youPaid += expense.paidBy.sumOf { if (it.memberId == me) it.amountPaid else 0L }
                val mine = myShareOf(expense, me)
                if (mine <= 0) continue
                tripShare += mine
                val category = Categories.of(expense.category).key
                categoryTotals[category] = (categoryTotals[category] ?: 0L) + mine
                dateCalendar.timeInMillis = expense.date
                val month = monthKey(dateCalendar)
                if (month in monthKeys) monthTotals[month] = (monthTotals[month] ?: 0L) + mine
            }
            yourShare += tripShare

            val balances = SettlementEngine.calculateBalances(tripMembers, tripExpenses, tripSettlements)
            net += balances[me] ?: 0L
            val debts = SettlementEngine.simplifyDebts(balances)
            for (friend in tripMembers) {
                if (friend.isKitty || friend.id == me) continue
                val key = friendKeys.keyOf(friend)
                val amount = SettlementEngine.netBetween(me, friend.id, debts)
                // Trips are newest first, so the first name seen is the most recent one.
                val acc = friendAcc.getOrPut(key) { FriendAccumulator(friend.cleanName.ifBlank { "Someone" }) }
                acc.net += amount
                acc.trips += FriendTripBalance(trip.id, trip.name, amount)
            }

            val subtitle = listOfNotNull(
                Dates.pickerRange(trip.startDate, trip.endDate),
                "${tripExpenses.size} ${if (tripExpenses.size == 1) "expense" else "expenses"}",
            ).joinToString(" · ")
            tripShares += TripShare(trip.id, trip.name, subtitle, tripShare, trip.accentColor)
        }

        val friends = friendAcc.map { (key, acc) ->
            FriendBalance(
                key = key,
                name = acc.name,
                net = acc.net,
                trips = acc.trips.sortedWith(
                    compareBy<FriendTripBalance> { Money.isSettled(it.net) }.thenByDescending { abs(it.net) },
                ),
            )
        }.sortedWith(
            compareBy<FriendBalance> { Money.isSettled(it.net) }
                .thenByDescending { abs(it.net) }
                .thenBy { it.name.lowercase(Locale.ROOT) },
        )

        val categoryTotal = categoryTotals.values.sum()
        val ordered = categoryTotals.entries
            .filter { it.value > 0 }
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
        val percents = largestRemainderPercents(ordered.map { it.value })
        val categories = ordered.mapIndexed { index, entry ->
            CategorySlice(entry.key, Categories.of(entry.key).label, entry.value, percents[index])
        }

        val shortMonth = SimpleDateFormat("MMM", Locale.getDefault())
        val longMonth = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
        val months = monthKeys.map { key ->
            ChartBar(key = key.toLong(), label = shortMonth.format(monthStart(key)), amount = monthTotals[key] ?: 0L)
        }
        val highestMonth = months.indices.maxByOrNull { months[it].amount }?.takeIf { months[it].amount > 0 } ?: -1

        return InsightsData(
            tripCount = myTrips.size,
            youPaid = youPaid,
            yourShare = yourShare,
            net = net,
            friends = friends,
            categories = categories,
            categoryTotal = categoryTotal,
            months = months,
            highestMonthIndex = highestMonth,
            highestMonthLabel = if (highestMonth >= 0) longMonth.format(monthStart(monthKeys[highestMonth])) else null,
            trips = tripShares,
        )
    }

    /** My part of an expense: my split share, or the whole amount of my own personal expense. */
    private fun myShareOf(expense: Expense, me: String): Long {
        if (expense.isPersonal) {
            val owner = expense.personalMemberId
                ?: expense.splitAmong.firstOrNull()?.memberId
                ?: expense.paidBy.firstOrNull()?.memberId
            return if (owner == me) expense.totalAmount else 0L
        }
        return expense.splitAmong.sumOf { if (it.memberId == me) it.amountOwed else 0L }
    }

    /** Whole percentages that always add up to exactly 100. */
    private fun largestRemainderPercents(values: List<Long>): List<Int> {
        val total = values.sum()
        if (total <= 0) return values.map { 0 }
        val exact = values.map { it * 100.0 / total }
        val floors = exact.map { it.toInt() }.toMutableList()
        var remainder = 100 - floors.sum()
        val byFraction = exact.indices.sortedByDescending { exact[it] - floors[it] }
        var i = 0
        while (remainder > 0 && byFraction.isNotEmpty()) {
            floors[byFraction[i % byFraction.size]]++
            remainder--
            i++
        }
        return floors
    }

    private fun monthKey(calendar: Calendar): Int = calendar.get(Calendar.YEAR) * 12 + calendar.get(Calendar.MONTH)

    private fun monthStart(key: Int): java.util.Date = Calendar.getInstance().apply {
        clear()
        set(key / 12, key % 12, 1)
    }.time

    private class FriendAccumulator(val name: String) {
        var net = 0L
        val trips = ArrayList<FriendTripBalance>()
    }
}
