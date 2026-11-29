package com.ljku.tripsplit.ui.feature.trips

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.RepositoryException
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Settlement
import com.ljku.tripsplit.domain.SettlementEngine
import com.ljku.tripsplit.domain.SpendTotals
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.domain.TripSummaryBuilder
import com.ljku.tripsplit.sync.SyncState
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.avatarKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
internal data class AvatarUi(val id: String, val name: String, val key: String)

@Immutable
internal data class TripCardUi(
    val id: String,
    val name: String,
    val initial: String,
    val accentColor: Int?,
    val dateRange: String?,
    val avatars: List<AvatarUi>,
    val extraMembers: Int,
    val peopleCount: Int,
    val groupTotal: Long,
    /** This phone's balance in the trip; null when the trip isn't linked to anyone on this phone. */
    val myBalance: Long?,
    val isManager: Boolean,
) {
    val linked: Boolean get() = myBalance != null
}

@Immutable
internal data class TripsHomeUiState(
    val loading: Boolean = true,
    val totalTrips: Int = 0,
    val query: String = "",
    val active: List<TripCardUi> = emptyList(),
    val past: List<TripCardUi> = emptyList(),
    val archived: List<TripCardUi> = emptyList(),
    val archivedExpanded: Boolean = false,
    val waitingToSync: Boolean = false,
) {
    val noMatches: Boolean get() = totalTrips > 0 && active.isEmpty() && past.isEmpty() && archived.isEmpty()

    fun find(tripId: String?): TripCardUi? =
        if (tripId == null) null else (active + past + archived).firstOrNull { it.id == tripId }
}

@Immutable
internal data class JoinSheetUi(
    val input: String = "",
    val joining: Boolean = false,
    val error: String? = null,
)

internal sealed interface TripsHomeEvent {
    data class Message(val text: String) : TripsHomeEvent
    data class Share(val text: String, val title: String) : TripsHomeEvent
    data class OpenTrip(val tripId: String) : TripsHomeEvent
}

private enum class TripSection { ACTIVE, PAST, ARCHIVED }

private data class TripRow(val card: TripCardUi, val section: TripSection, val sortKey: Long)

internal class TripsHomeViewModel(
    private val container: AppContainer,
    private val handle: SavedStateHandle,
) : ViewModel() {
    private val repository = container.repository
    private val prefs = container.userPreferences
    private val joinUseCase = JoinUseCase(container)

    /** Read directly by the search field (synchronous, so typing never lags behind). */
    val query: StateFlow<String> = handle.getStateFlow(KEY_QUERY, "")
    private val archivedExpanded: StateFlow<Boolean> = handle.getStateFlow(KEY_ARCHIVED, false)

    private val _events = Channel<TripsHomeEvent>(Channel.BUFFERED)
    val events: Flow<TripsHomeEvent> = _events.receiveAsFlow()

    /** Every trip turned into a card once per data change (grouped by trip, never per item in UI). */
    private val rows: Flow<List<TripRow>> = combine(
        repository.observeTrips(),
        repository.observeAllMembers(),
        repository.observeAllExpenses(),
        repository.observeAllSettlements(),
        container.userPreferences.identities,
    ) { trips, members, expenses, settlements, _ ->
        buildRows(trips, members, expenses, settlements)
    }.flowOn(Dispatchers.Default)

    private val waitingToSync: Flow<Boolean> = combine(
        repository.observePendingSyncCount(),
        container.sync.state,
    ) { pending, state -> pending > 0 && state == SyncState.OFFLINE }.distinctUntilChanged()

    val uiState: StateFlow<TripsHomeUiState> = combine(
        rows,
        query,
        archivedExpanded,
        waitingToSync,
    ) { allRows, currentQuery, expanded, waiting ->
        val needle = currentQuery.trim()
        val visible = if (needle.isEmpty()) allRows else allRows.filter { it.card.name.contains(needle, ignoreCase = true) }
        fun section(s: TripSection) = visible.filter { it.section == s }.sortedByDescending { it.sortKey }.map { it.card }
        TripsHomeUiState(
            loading = false,
            totalTrips = allRows.size,
            query = currentQuery,
            active = section(TripSection.ACTIVE),
            past = section(TripSection.PAST),
            archived = section(TripSection.ARCHIVED),
            // Searching shows matching archived trips too.
            archivedExpanded = expanded || needle.isNotEmpty(),
            waitingToSync = waiting,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripsHomeUiState())

    // ------------------------------------------------------------------ notifications card

    /**
     * The one-time notifications card hasn't been answered and notifications weren't turned off in
     * Profile. The screen also checks that the Android 13+ permission is still missing.
     */
    val notificationPromptPending: StateFlow<Boolean> = combine(
        prefs.notificationPromptHandled,
        prefs.notificationsEnabled,
    ) { handled, enabled -> !handled && enabled }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            !prefs.notificationPromptHandled.value && prefs.notificationsEnabled.value,
        )

    fun dismissNotificationPrompt() = prefs.setNotificationPromptHandled()

    fun onNotificationPermissionResult(granted: Boolean) {
        prefs.setNotificationPromptHandled()
        // Same as the switch in Profile: the setting follows the answer.
        prefs.setNotificationsEnabled(granted)
        val text = if (granted) {
            "Notifications turned on"
        } else {
            "Notifications are off. You can turn them on later in Profile."
        }
        _events.trySend(TripsHomeEvent.Message(text))
    }

    // ------------------------------------------------------------------ join sheet

    /** Read directly by the invite field. */
    val joinInput: StateFlow<String> = handle.getStateFlow(KEY_JOIN_INPUT, "")
    private val joinStatus = MutableStateFlow(JoinSheetUi())

    val joinSheet: StateFlow<JoinSheetUi> = combine(joinInput, joinStatus) { input, status ->
        status.copy(input = input)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), JoinSheetUi(input = joinInput.value))

    fun setQuery(value: String) {
        handle[KEY_QUERY] = value.take(MAX_TRIP_NAME_LENGTH)
    }

    fun toggleArchived() {
        handle[KEY_ARCHIVED] = !archivedExpanded.value
    }

    fun setJoinInput(value: String) {
        handle[KEY_JOIN_INPUT] = value.take(500)
        joinStatus.update { it.copy(error = null) }
    }

    fun clearJoinError() {
        joinStatus.update { it.copy(error = null) }
    }

    /** Called only after the person taps Paste. */
    fun onPasted(text: String?) {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            joinStatus.update { it.copy(error = "Nothing to paste. Copy the invite link first.") }
        } else {
            setJoinInput(trimmed)
        }
    }

    fun join() {
        if (joinStatus.value.joining) return
        val input = joinInput.value
        if (input.isBlank()) return
        joinStatus.value = JoinSheetUi(joining = true)
        viewModelScope.launch {
            val outcome = try {
                joinUseCase.join(input)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                JoinOutcome.Failed("Couldn't join right now. Check your connection and try again.")
            }
            if (outcome is JoinOutcome.Joined) {
                handle[KEY_JOIN_INPUT] = ""
                joinStatus.value = JoinSheetUi()
                _events.send(TripsHomeEvent.OpenTrip(outcome.tripId))
            } else {
                joinStatus.value = JoinSheetUi(error = outcome.problemMessage(fromDeepLink = false))
            }
        }
    }

    // ------------------------------------------------------------------ trip actions

    fun shareSummary(tripId: String) {
        viewModelScope.launch {
            try {
                val bundle = repository.getBundle(tripId)
                if (bundle == null) {
                    _events.send(TripsHomeEvent.Message("This trip is no longer on this phone."))
                    return@launch
                }
                val text = TripSummaryBuilder.buildShareText(bundle.trip, bundle.members, bundle.expenses, bundle.settlements)
                _events.send(TripsHomeEvent.Share(text, "Share ${bundle.trip.name}"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(TripsHomeEvent.Message("Couldn't prepare the summary. Please try again."))
            }
        }
    }

    fun deleteOrLeave(card: TripCardUi) {
        viewModelScope.launch {
            try {
                repository.deleteOrLeaveTrip(card.id)
                val message = when {
                    card.isManager -> "Trip deleted"
                    card.linked -> "You left ${card.name}"
                    else -> "Removed from this phone"
                }
                _events.send(TripsHomeEvent.Message(message))
            } catch (e: CancellationException) {
                throw e
            } catch (e: RepositoryException) {
                _events.send(TripsHomeEvent.Message(e.message ?: GENERIC_ERROR))
            } catch (e: Exception) {
                _events.send(TripsHomeEvent.Message(GENERIC_ERROR))
            }
        }
    }

    // ------------------------------------------------------------------ building cards

    private fun buildRows(
        trips: List<Trip>,
        members: List<Member>,
        expenses: List<Expense>,
        settlements: List<Settlement>,
    ): List<TripRow> {
        val membersByTrip = members.groupBy { it.tripId }
        val expensesByTrip = expenses.groupBy { it.tripId }
        val settlementsByTrip = settlements.groupBy { it.tripId }
        val now = System.currentTimeMillis()
        return trips.map { trip ->
            val tripMembers = membersByTrip[trip.id].orEmpty()
            val tripExpenses = expensesByTrip[trip.id].orEmpty()
            val people = tripMembers.filter { !it.isKitty }
            val myId = repository.myMemberId(trip.id)
            val myBalance = myId?.let { id ->
                val balances = SettlementEngine.calculateBalances(
                    tripMembers,
                    tripExpenses,
                    settlementsByTrip[trip.id].orEmpty(),
                )
                balances[id] ?: 0L
            }
            val card = TripCardUi(
                id = trip.id,
                name = trip.name,
                initial = trip.name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?",
                accentColor = trip.accentColor,
                dateRange = Dates.pickerRange(trip.startDate, trip.endDate),
                avatars = people.take(MAX_AVATARS).map { AvatarUi(it.id, it.cleanName, it.avatarKey()) },
                extraMembers = (people.size - MAX_AVATARS).coerceAtLeast(0),
                peopleCount = people.size,
                groupTotal = SpendTotals.group(tripExpenses),
                myBalance = myBalance,
                isManager = repository.isManager(trip.id),
            )
            val section = when {
                trip.archived -> TripSection.ARCHIVED
                trip.hasEnded(now) -> TripSection.PAST
                else -> TripSection.ACTIVE
            }
            val sortKey = when (section) {
                TripSection.PAST -> trip.endDate ?: trip.createdAt
                else -> trip.startDate ?: trip.createdAt
            }
            TripRow(card, section, sortKey)
        }
    }

    private companion object {
        const val KEY_QUERY = "trips_query"
        const val KEY_ARCHIVED = "trips_archived_expanded"
        const val KEY_JOIN_INPUT = "trips_join_input"
        const val MAX_AVATARS = 4
    }
}
