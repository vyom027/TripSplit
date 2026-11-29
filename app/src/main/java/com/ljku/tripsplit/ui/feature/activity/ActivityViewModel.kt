package com.ljku.tripsplit.ui.feature.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.domain.ActivityEntry
import com.ljku.tripsplit.domain.ActivityType
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.ui.common.Dates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class ActivityUiState(
    val loading: Boolean = true,
    val tripGone: Boolean = false,
    val tripName: String = "",
    /** Newest day first; entries inside a day newest first. */
    val days: List<ActivityDay> = emptyList(),
    /** The trip has expenses. With no activity rows, it predates activity tracking (version 1). */
    val hasExpenses: Boolean = false,
)

data class ActivityDay(
    /** "Today", "Yesterday", "Mon, 12 Mar". */
    val title: String,
    val entries: List<ActivityRowUi>,
)

data class ActivityRowUi(
    val id: String,
    val type: ActivityType,
    /** "Asha", "Asha (you)" or "Someone". */
    val actor: String,
    val message: String,
    val time: String,
    /** Set when the entry is about an expense that still exists, so it can be opened. */
    val expenseId: String?,
)

class ActivityViewModel(
    private val tripId: String,
    container: AppContainer,
) : ViewModel() {
    private val repository = container.repository

    private val me = container.userPreferences.identities
        .map { repository.myMemberId(tripId) }
        .distinctUntilChanged()

    private val expenseIds = repository.observeExpenses(tripId)
        .map { list -> list.mapTo(HashSet()) { it.id } }
        .distinctUntilChanged()

    val state: StateFlow<ActivityUiState> = combine(
        repository.observeTrip(tripId),
        repository.observeMembers(tripId),
        repository.observeActivity(tripId),
        expenseIds,
        me,
    ) { trip, members, entries, ids, myId ->
        build(trip, members, entries, ids, myId)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivityUiState())

    private fun build(
        trip: Trip?,
        members: List<Member>,
        entries: List<ActivityEntry>,
        expenseIds: Set<String>,
        me: String?,
    ): ActivityUiState {
        if (trip == null) return ActivityUiState(loading = false, tripGone = true)
        val byId = members.associateBy { it.id }
        // Group by calendar day, keeping the newest-first order (a LinkedHashMap keeps insertion order).
        val days = entries
            .sortedByDescending { it.createdAt }
            .groupBy { Dates.dayHeader(it.createdAt) }
            .map { (title, dayEntries) ->
                ActivityDay(
                    title = title,
                    entries = dayEntries.map { entry ->
                        ActivityRowUi(
                            id = entry.id,
                            type = entry.type,
                            actor = actorName(byId[entry.memberId], me),
                            message = wholeRupees(entry.message),
                            time = Dates.time(entry.createdAt),
                            expenseId = entry.refId?.takeIf { entry.type in OPENABLE && it in expenseIds },
                        )
                    },
                )
            }
        return ActivityUiState(
            loading = false,
            tripName = trip.name,
            days = days,
            hasExpenses = expenseIds.isNotEmpty(),
        )
    }

    private fun actorName(member: Member?, me: String?): String = when {
        member == null -> "Someone"
        member.isKitty -> "Kitty"
        else -> member.displayName(me)
    }

    private companion object {
        val OPENABLE = setOf(ActivityType.EXPENSE_ADDED, ActivityType.EXPENSE_EDITED, ActivityType.COMMENT_ADDED)

        /** "₹1,200.50" written by older versions of the app. */
        val DECIMAL_AMOUNT = Regex("₹\\s?([0-9][0-9,]*)\\.([0-9]{1,2})(?![0-9])")

        /** Older entries may hold amounts with paise; show them as whole rupees like everything else. */
        fun wholeRupees(message: String): String = DECIMAL_AMOUNT.replace(message) { match ->
            val rupees = match.groupValues[1].replace(",", "").toLongOrNull() ?: return@replace match.value
            val paise = match.groupValues[2].padEnd(2, '0').toLong()
            Money.format(Money.fromRupees(rupees) + paise)
        }
    }
}
