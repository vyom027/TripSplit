package com.ljku.tripsplit.ui.feature.dashboard

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.TripBundle
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.ExpenseRequestStatus
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.SpendTotals
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.domain.TripSummaryBuilder
import com.ljku.tripsplit.domain.carryOverNote
import com.ljku.tripsplit.sync.SyncState
import com.ljku.tripsplit.sync.TripRemoteState
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.avatarKey
import com.ljku.tripsplit.ui.feature.expense.ExpenseFormResults
import com.ljku.tripsplit.ui.feature.expense.friendlyError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// ---------------------------------------------------------------------------------------------
// Filters
// ---------------------------------------------------------------------------------------------

enum class ExpenseSort(val label: String) {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    AMOUNT("Highest amount"),
}

/** Expense list filters. Saved in SavedStateHandle as JSON so they survive process death. */
@Serializable
data class ExpenseFilters(
    /** [CHIP_ALL], [CHIP_MINE] or a category key. */
    val chip: String = CHIP_ALL,
    val query: String = "",
    val payerIds: List<String> = emptyList(),
    /** Date-picker values (UTC midnight), inclusive. */
    val fromDate: Long? = null,
    val toDate: Long? = null,
    val sort: String = ExpenseSort.NEWEST.name,
) {
    val sortOrder: ExpenseSort get() = ExpenseSort.entries.firstOrNull { it.name == sort } ?: ExpenseSort.NEWEST

    /** Number of filters set in the filter sheet (payer, dates, sort). */
    val sheetCount: Int
        get() = (if (payerIds.isNotEmpty()) 1 else 0) +
            (if (fromDate != null || toDate != null) 1 else 0) +
            (if (sortOrder != ExpenseSort.NEWEST) 1 else 0)

    /** True when anything narrows the list (sort alone does not). */
    val narrows: Boolean
        get() = chip != CHIP_ALL || query.isNotBlank() || payerIds.isNotEmpty() || fromDate != null || toDate != null

    companion object {
        const val CHIP_ALL = "__all"
        const val CHIP_MINE = "__mine"
    }
}

// ---------------------------------------------------------------------------------------------
// UI state
// ---------------------------------------------------------------------------------------------

@Immutable
data class PersonUi(val id: String, val name: String, val avatarKey: String, val isKitty: Boolean = false)

@Immutable
data class HeroUi(
    val groupTotal: Long,
    val personalTotal: Long,
    val budget: Long?,
    val peopleCount: Int,
    /** Null when this device doesn't know which member it is. */
    val myBalance: Long?,
    /** Where part of my balance came from or went to: "₹167 brought in from test". */
    val balanceNote: String? = null,
)

/** [fromName] / [toName] read "You" for this device's member; the avatar fields keep real names. */
@Immutable
data class DebtUi(
    val fromId: String,
    val fromName: String,
    val toId: String,
    val toName: String,
    val amount: Long,
    val fromAvatar: String,
    val toAvatar: String,
    val fromAvatarKey: String,
    val toAvatarKey: String,
    val fromIsKitty: Boolean,
    val toIsKitty: Boolean,
    /** Screen-reader sentence, e.g. "You pay Asha ₹500" / "Ravi pays you ₹200". */
    val spoken: String,
)

/** The trip stopped syncing for good (deleted by the manager, or this phone lost access). */
@Immutable
data class AccessLostUi(val title: String, val message: String)

@Immutable
data class KittyUi(
    val holderName: String?,
    val moneyIn: Long,
    val spent: Long,
    val remaining: Long,
)

enum class InvolvementKind { LENT, SHARE, NONE }

@Immutable
data class ExpenseRowUi(
    val id: String,
    val description: String,
    val category: String,
    val subtitle: String,
    val total: Long,
    val involvementKind: InvolvementKind?,
    val involvementText: String?,
    val commentCount: Int,
)

sealed interface ExpenseListEntry {
    val key: String

    @Immutable
    data class DayHeader(override val key: String, val title: String, val total: Long) : ExpenseListEntry

    @Immutable
    data class Row(override val key: String, val row: ExpenseRowUi, val first: Boolean, val last: Boolean) : ExpenseListEntry
}

sealed interface DashboardUiState {
    data object Loading : DashboardUiState

    /** The trip was never found on this device. */
    data object NotFound : DashboardUiState

    /** The trip was loaded and then disappeared (deleted or left). */
    data object Gone : DashboardUiState

    @Immutable
    data class Ready(
        val tripId: String,
        val tripName: String,
        val dateRange: String?,
        val accent: Int?,
        val isManager: Boolean,
        val myMemberId: String?,
        val locked: Boolean,
        val lockedTitle: String,
        val lockedMessage: String,
        val hero: HeroUi,
        val requestsWaiting: Int,
        val debts: List<DebtUi>,
        val debtCount: Int,
        val kitty: KittyUi?,
        val hasExpenses: Boolean,
        val filters: ExpenseFilters,
        val categoryChips: List<String>,
        val payerOptions: List<PersonUi>,
        val entries: List<ExpenseListEntry>,
        val shownCount: Int,
        val syncNotice: String?,
        val accessLost: AccessLostUi? = null,
    ) : DashboardUiState {
        val canAddExpenses: Boolean get() = isManager && !locked && accessLost == null
        val canRequestExpenses: Boolean get() = !isManager && !locked && myMemberId != null && accessLost == null
    }
}

sealed interface DashboardEvent {
    data class Message(val text: String) : DashboardEvent
    data class ExpenseDeleted(val expense: Expense) : DashboardEvent
}

/** Sync status for this trip: [pending] and [retrying] are this trip's own, [state] is the phone's. */
private data class SyncInfo(val state: SyncState, val pending: Int, val retrying: Boolean, val remote: TripRemoteState?)

// ---------------------------------------------------------------------------------------------
// ViewModel
// ---------------------------------------------------------------------------------------------

class TripDashboardViewModel(
    private val tripId: String,
    container: AppContainer,
    private val handle: SavedStateHandle,
) : ViewModel() {

    private val repository = container.repository
    private val json = Json { ignoreUnknownKeys = true }

    private val filters = MutableStateFlow(restoreFilters())

    private val _events = Channel<DashboardEvent>(Channel.BUFFERED)
    val events: Flow<DashboardEvent> = _events.receiveAsFlow()

    // Only touched from the state pipeline (one collector at a time).
    @Volatile private var everLoaded = false
    @Volatile private var latestBundle: TripBundle? = null

    private val syncEngine = container.sync

    private val syncInfo: Flow<SyncInfo> =
        combine(
            syncEngine.state,
            repository.observePendingSyncCount(tripId),
            syncEngine.retryingTrips,
            syncEngine.tripStates,
        ) { s, p, retrying, remote -> SyncInfo(s, p, tripId in retrying, remote[tripId]) }

    val state: StateFlow<DashboardUiState> = combine(
        repository.observeTripBundle(tripId),
        repository.observeCommentCounts(tripId),
        filters,
        syncInfo,
        container.userPreferences.identities,
    ) { bundle, counts, f, sync, _ ->
        build(bundle, counts, f, sync)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState.Loading)

    init {
        // Results left by the expense form / detail screen ("Expense added", deletions with Undo).
        viewModelScope.launch {
            ExpenseFormResults.latest.filterNotNull().collect { result ->
                if (result.tripId != tripId) return@collect
                ExpenseFormResults.consume(result)
                if (System.currentTimeMillis() - result.at > ExpenseFormResults.MAX_AGE_MS) return@collect
                val undo = result.undoExpense
                _events.send(if (undo != null) DashboardEvent.ExpenseDeleted(undo) else DashboardEvent.Message(result.message))
            }
        }
        // Changes the server refused and that were put back ("A change to Goa could not be saved...").
        viewModelScope.launch {
            syncEngine.notices.filter { it.tripId == tripId }.collect { _events.send(DashboardEvent.Message(it.message)) }
        }
    }

    // ------------------------------------------------------------------ filter actions

    fun setChip(chip: String) = updateFilters { it.copy(chip = chip) }

    fun setQuery(query: String) = updateFilters { it.copy(query = query) }

    fun togglePayer(memberId: String) = updateFilters {
        it.copy(payerIds = if (memberId in it.payerIds) it.payerIds - memberId else it.payerIds + memberId)
    }

    fun setFromDate(pickerMillis: Long?) = updateFilters {
        val to = it.toDate
        it.copy(fromDate = pickerMillis, toDate = if (pickerMillis != null && to != null && to < pickerMillis) null else to)
    }

    fun setToDate(pickerMillis: Long?) = updateFilters {
        val from = it.fromDate
        it.copy(toDate = pickerMillis, fromDate = if (pickerMillis != null && from != null && from > pickerMillis) null else from)
    }

    fun setSort(sort: ExpenseSort) = updateFilters { it.copy(sort = sort.name) }

    /** Clears everything that narrows the list; the sort order stays. */
    fun clearFilters() = updateFilters { ExpenseFilters(sort = it.sort) }

    private fun updateFilters(transform: (ExpenseFilters) -> ExpenseFilters) {
        filters.update(transform)
        handle[KEY_FILTERS] = json.encodeToString(ExpenseFilters.serializer(), filters.value)
    }

    private fun restoreFilters(): ExpenseFilters {
        val raw = handle.get<String>(KEY_FILTERS) ?: return ExpenseFilters()
        return runCatching { json.decodeFromString(ExpenseFilters.serializer(), raw) }.getOrDefault(ExpenseFilters())
    }

    // ------------------------------------------------------------------ data actions

    fun deleteExpense(expenseId: String) {
        viewModelScope.launch {
            try {
                val removed = repository.deleteExpense(expenseId)
                if (removed != null) _events.send(DashboardEvent.ExpenseDeleted(removed))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(DashboardEvent.Message(friendlyError(e, "Couldn't delete. Check your connection and try again.")))
            }
        }
    }

    fun restoreExpense(expense: Expense) {
        viewModelScope.launch {
            try {
                repository.restoreExpense(expense)
                _events.send(DashboardEvent.Message("Expense restored"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(DashboardEvent.Message(friendlyError(e, "Couldn't restore the expense. Try again.")))
            }
        }
    }

    fun reopenTrip() {
        val trip = latestBundle?.trip ?: return
        viewModelScope.launch {
            try {
                repository.saveTripSettings(trip.copy(unlocked = true, locked = false, archived = false))
                _events.send(DashboardEvent.Message("Trip reopened"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(DashboardEvent.Message(friendlyError(e)))
            }
        }
    }

    /** For a trip that no longer syncs: removes it from this phone only. The screen then closes (Gone). */
    fun removeFromThisPhone() {
        viewModelScope.launch {
            try {
                repository.removeFromThisPhone(tripId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(DashboardEvent.Message(friendlyError(e, "Couldn't remove the trip. Try again.")))
            }
        }
    }

    /** Plain-text summary for the share sheet, or null before the trip has loaded. */
    fun summaryText(): String? {
        val bundle = latestBundle ?: return null
        return TripSummaryBuilder.buildShareText(bundle.trip, bundle.members, bundle.expenses, bundle.settlements)
    }

    // ------------------------------------------------------------------ state building

    private fun build(
        bundle: TripBundle?,
        commentCounts: Map<String, Int>,
        f: ExpenseFilters,
        sync: SyncInfo,
    ): DashboardUiState {
        if (bundle == null) {
            latestBundle = null
            return if (everLoaded) DashboardUiState.Gone else DashboardUiState.NotFound
        }
        everLoaded = true
        latestBundle = bundle

        val trip = bundle.trip
        val members = bundle.members
        val byId = members.associateBy { it.id }
        val me = repository.myMemberId(tripId)?.takeIf { it in byId }
        val isManager = repository.isManager(tripId)
        val people = members.filter { !it.isKitty }
        val kittyMember = members.firstOrNull { it.isKitty }

        fun name(id: String?): String = byId[id]?.cleanName ?: "Someone"
        fun avatarKeyOf(id: String?): String = byId[id]?.avatarKey() ?: avatarKey(name(id))
        fun who(id: String?, capital: Boolean): String =
            if (id != null && id == me) (if (capital) "You" else "you") else name(id)

        // Hero
        val myBalance = me?.let { bundle.balances[it] ?: 0L }
        val hero = HeroUi(
            groupTotal = SpendTotals.group(bundle.expenses),
            personalTotal = SpendTotals.personal(bundle.expenses),
            budget = trip.budget?.takeIf { it > 0 },
            peopleCount = people.size,
            myBalance = myBalance,
            balanceNote = if (me != null && myBalance != null) carryOverNote(bundle.settlements, me, myBalance) else null,
        )

        // Requests
        val pending = bundle.requests.filter { it.status == ExpenseRequestStatus.PENDING }
        val waiting = if (isManager) pending.size else pending.count { it.fromMemberId == me }

        // Debts: the ones involving me first, then the largest.
        val allDebts = bundle.debts
        val topDebts = allDebts
            .sortedWith(
                compareByDescending<com.ljku.tripsplit.domain.Transaction> {
                    it.fromMemberId == me || it.toMemberId == me
                }.thenByDescending { it.amount },
            )
            .take(3)
            .map {
                DebtUi(
                    fromId = it.fromMemberId,
                    fromName = who(it.fromMemberId, true),
                    toId = it.toMemberId,
                    toName = who(it.toMemberId, true),
                    amount = it.amount,
                    fromAvatar = name(it.fromMemberId),
                    toAvatar = name(it.toMemberId),
                    fromAvatarKey = avatarKeyOf(it.fromMemberId),
                    toAvatarKey = avatarKeyOf(it.toMemberId),
                    fromIsKitty = byId[it.fromMemberId]?.isKitty == true,
                    toIsKitty = byId[it.toMemberId]?.isKitty == true,
                    spoken = "${who(it.fromMemberId, true)} ${if (it.fromMemberId == me) "pay" else "pays"} " +
                        "${who(it.toMemberId, false)} ${Money.format(it.amount)}",
                )
            }

        // Kitty
        val kitty = if (trip.hasKitty && kittyMember != null) {
            val moneyIn = bundle.settlements.filter { it.toMemberId == kittyMember.id }.sumOf { it.amount }
            val spent = bundle.expenses.filter { !it.isPersonal }
                .sumOf { e -> e.paidBy.filter { it.memberId == kittyMember.id }.sumOf { it.amountPaid } }
            val remaining = (-(bundle.balances[kittyMember.id] ?: 0L)).coerceAtLeast(0L)
            KittyUi(
                // Mid-sentence ("Held by you"), so lower case for this device's member.
                holderName = trip.kittyHolderId?.let { who(it, false) },
                moneyIn = moneyIn,
                spent = spent,
                remaining = remaining,
            )
        } else {
            null
        }

        // Expense list
        val categoriesPresent = Categories.all
            .filter { style -> bundle.expenses.any { Categories.of(it.category) == style } }
            .map { it.key }
        val chip = when {
            f.chip == ExpenseFilters.CHIP_MINE && me != null -> ExpenseFilters.CHIP_MINE
            f.chip in categoriesPresent -> f.chip
            else -> ExpenseFilters.CHIP_ALL
        }
        val effective = f.copy(chip = chip)
        val filtered = filterExpenses(bundle.expenses, effective, me, byId)
        val entries = buildEntries(filtered, effective.sortOrder, commentCounts, me, ::who)

        val payerOptions = (people + listOfNotNull(kittyMember.takeIf { trip.hasKitty }))
            .map { PersonUi(it.id, if (it.isKitty) "Kitty" else it.displayName(me), it.avatarKey(), isKitty = it.isKitty) }

        val locked = trip.isEffectivelyLocked()
        val (lockedTitle, lockedMessage) = lockedCopy(trip, isManager)

        return DashboardUiState.Ready(
            tripId = trip.id,
            tripName = trip.name,
            dateRange = Dates.pickerRange(trip.startDate, trip.endDate),
            accent = trip.accentColor,
            isManager = isManager,
            myMemberId = me,
            locked = locked,
            lockedTitle = lockedTitle,
            lockedMessage = lockedMessage,
            hero = hero,
            requestsWaiting = waiting,
            debts = topDebts,
            debtCount = allDebts.size,
            kitty = kitty,
            hasExpenses = bundle.expenses.isNotEmpty(),
            filters = effective,
            categoryChips = categoriesPresent,
            payerOptions = payerOptions,
            entries = entries,
            shownCount = filtered.size,
            syncNotice = syncNotice(sync),
            accessLost = accessLost(sync.remote),
        )
    }

    private fun filterExpenses(
        expenses: List<Expense>,
        f: ExpenseFilters,
        me: String?,
        byId: Map<String, Member>,
    ): List<Expense> {
        val query = f.query.trim().lowercase()
        val payers = f.payerIds.toSet()
        return expenses.filter { e ->
            val chipOk = when (f.chip) {
                ExpenseFilters.CHIP_ALL -> true
                ExpenseFilters.CHIP_MINE -> me != null && involves(e, me)
                else -> Categories.of(e.category).key == f.chip
            }
            if (!chipOk) return@filter false
            if (payers.isNotEmpty()) {
                val payerOk = if (e.isPersonal) e.personalMemberId in payers else e.paidBy.any { it.memberId in payers }
                if (!payerOk) return@filter false
            }
            if (f.fromDate != null || f.toDate != null) {
                val day = Dates.localToPicker(e.date)
                if (f.fromDate != null && day < f.fromDate) return@filter false
                if (f.toDate != null && day > f.toDate) return@filter false
            }
            if (query.isNotEmpty()) {
                val text = buildString {
                    append(e.description.lowercase()).append('\n')
                    e.notes?.let { append(it.lowercase()).append('\n') }
                    append(Categories.of(e.category).label.lowercase()).append('\n')
                    e.paidBy.forEach { p -> byId[p.memberId]?.let { append(it.cleanName.lowercase()).append('\n') } }
                    e.items.forEach { append(it.name.lowercase()).append('\n') }
                }
                if (!text.contains(query)) return@filter false
            }
            true
        }
    }

    private fun involves(e: Expense, me: String): Boolean =
        if (e.isPersonal) e.personalMemberId == me
        else e.paidBy.any { it.memberId == me } || e.splitAmong.any { it.memberId == me }

    private fun buildEntries(
        expenses: List<Expense>,
        sort: ExpenseSort,
        commentCounts: Map<String, Int>,
        me: String?,
        who: (String?, Boolean) -> String,
    ): List<ExpenseListEntry> {
        if (expenses.isEmpty()) return emptyList()
        val result = ArrayList<ExpenseListEntry>(expenses.size + 16)
        when (sort) {
            ExpenseSort.AMOUNT -> {
                val sorted = expenses.sortedWith(compareByDescending<Expense> { it.totalAmount }.thenByDescending { it.date })
                sorted.forEachIndexed { index, e ->
                    result += ExpenseListEntry.Row(
                        key = e.id,
                        row = rowOf(e, commentCounts, me, who, withDate = true),
                        first = index == 0,
                        last = index == sorted.lastIndex,
                    )
                }
            }
            ExpenseSort.NEWEST, ExpenseSort.OLDEST -> {
                val sorted = if (sort == ExpenseSort.NEWEST) expenses.sortedByDescending { it.date } else expenses.sortedBy { it.date }
                // groupBy keeps encounter order, so days stay in the sorted order.
                val days = sorted.groupBy { Dates.localToPicker(it.date) }
                days.forEach { (day, list) ->
                    result += ExpenseListEntry.DayHeader(
                        key = "day-$day",
                        title = Dates.dayHeader(list.first().date),
                        total = list.sumOf { it.totalAmount },
                    )
                    list.forEachIndexed { index, e ->
                        result += ExpenseListEntry.Row(
                            key = e.id,
                            row = rowOf(e, commentCounts, me, who, withDate = false),
                            first = index == 0,
                            last = index == list.lastIndex,
                        )
                    }
                }
            }
        }
        return result
    }

    private fun rowOf(
        e: Expense,
        commentCounts: Map<String, Int>,
        me: String?,
        who: (String?, Boolean) -> String,
        withDate: Boolean,
    ): ExpenseRowUi {
        val whenText = if (withDate) Dates.shortDate(e.date) else Dates.time(e.date)
        val subtitle = if (e.isPersonal) {
            "Personal · ${who(e.personalMemberId, true)}"
        } else {
            val payers = e.paidBy.filter { it.amountPaid > 0 }
            val payerText = when (payers.size) {
                0 -> "someone"
                1 -> who(payers[0].memberId, false)
                else -> "${who(payers[0].memberId, false)} and ${payers.size - 1} more"
            }
            "Paid by $payerText · $whenText"
        }

        var kind: InvolvementKind? = null
        var text: String? = null
        if (me != null) {
            if (e.isPersonal) {
                if (e.personalMemberId == me) {
                    kind = InvolvementKind.SHARE
                    text = "Your share ${Money.format(e.totalAmount)}"
                } else {
                    kind = InvolvementKind.NONE
                    text = "Not involved"
                }
            } else {
                val paid = e.paidBy.filter { it.memberId == me }.sumOf { it.amountPaid }
                val owed = e.splitAmong.filter { it.memberId == me }.sumOf { it.amountOwed }
                val net = paid - owed
                when {
                    paid > 0 && !Money.isSettled(net) && net > 0 -> {
                        kind = InvolvementKind.LENT
                        text = "You lent ${Money.format(net)}"
                    }
                    owed > 0 -> {
                        kind = InvolvementKind.SHARE
                        text = "Your share ${Money.format(owed)}"
                    }
                    else -> {
                        kind = InvolvementKind.NONE
                        text = "Not involved"
                    }
                }
            }
        }

        return ExpenseRowUi(
            id = e.id,
            description = e.description.ifBlank { "Expense" },
            category = e.category,
            subtitle = subtitle,
            total = e.totalAmount,
            involvementKind = kind,
            involvementText = text,
            commentCount = commentCounts[e.id] ?: 0,
        )
    }

    private fun lockedCopy(trip: Trip, isManager: Boolean): Pair<String, String> {
        val reopenHint = if (isManager) " Reopen it if you need to add something." else " Ask the manager if something is missing."
        return when {
            trip.archived -> "This trip is archived" to "Archived trips don't take new expenses.$reopenHint"
            trip.locked -> "This trip is locked" to "The manager locked this trip, so new expenses can't be added.$reopenHint"
            else -> {
                val ended = trip.endDate?.let { " on ${Dates.pickerDate(it)}" }.orEmpty()
                "This trip has ended" to "The trip ended$ended, so new expenses can't be added.$reopenHint"
            }
        }
    }

    private fun syncNotice(sync: SyncInfo): String? {
        // A trip that no longer syncs shows the access card instead.
        if (sync.remote != null) return null
        val changes = if (sync.pending == 1) "1 change" else "${sync.pending} changes"
        return when {
            // Offline is about the phone, so every trip says it.
            sync.state == SyncState.OFFLINE ->
                if (sync.pending > 0) "You're offline. $changes will sync when you reconnect."
                else "You're offline. Showing what's saved on this phone."
            // Errors are about this trip only.
            sync.retrying && sync.pending > 0 -> "Couldn't sync $changes yet. We'll keep trying."
            else -> null
        }
    }

    private fun accessLost(remote: TripRemoteState?): AccessLostUi? = when (remote) {
        null -> null
        TripRemoteState.DELETED -> AccessLostUi(
            title = "This trip was deleted",
            message = "The manager deleted this trip, so it no longer syncs. What you see is what this phone had saved.",
        )
        TripRemoteState.NO_ACCESS -> AccessLostUi(
            title = "You no longer have access to this trip",
            message = "The manager may have removed you, reset your link or deleted the trip. " +
                "If you should still be in it, ask them for a new link.",
        )
    }

    private companion object {
        const val KEY_FILTERS = "dashboard_filters"
    }
}
