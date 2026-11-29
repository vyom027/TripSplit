package com.ljku.tripsplit.ui.feature.expense

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.RepositoryException
import com.ljku.tripsplit.data.TripBundle
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.ExpenseItem
import com.ljku.tripsplit.domain.ExpenseRequest
import com.ljku.tripsplit.domain.ExpenseRequestStatus
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.PaidShare
import com.ljku.tripsplit.domain.SETTLEMENT_CATEGORY
import com.ljku.tripsplit.domain.SettlementEngine
import com.ljku.tripsplit.domain.SplitMode
import com.ljku.tripsplit.domain.SplitShare
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.domain.toRequest
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.avatarKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------
// Draft (everything the person typed; saved in SavedStateHandle as JSON)
// ---------------------------------------------------------------------------------------------

/** Split choices in segmented-control order. PERSONAL is a separate switch, not a split choice. */
internal val FormSplitModes = listOf(
    SplitMode.EQUAL,
    SplitMode.EXACT,
    SplitMode.SHARES,
    SplitMode.PERCENTAGE,
    SplitMode.ITEMIZED,
)

internal const val MAX_SHARES = 20
private const val MAX_DESCRIPTION = 100
private const val MAX_NOTES = 500

@Serializable
data class ItemDraft(
    val key: String,
    val name: String = "",
    /** Whole rupees as plain digits. */
    val price: String = "",
    val memberIds: List<String> = emptyList(),
)

/** Amount fields hold whole rupees as plain digits ("1250"), never a decimal point. */
@Serializable
data class ExpenseDraft(
    val amount: String = "",
    val description: String = "",
    val category: String = "Other",
    /** Local timestamp. */
    val date: Long = 0L,
    val payerId: String? = null,
    val multiPayer: Boolean = false,
    val payerAmounts: Map<String, String> = emptyMap(),
    /** A [SplitMode] name from [FormSplitModes]. */
    val mode: String = SplitMode.EQUAL.name,
    val personal: Boolean = false,
    val personalMemberId: String? = null,
    val participants: List<String> = emptyList(),
    val exact: Map<String, String> = emptyMap(),
    /** Missing entries count as 1 share. */
    val shares: Map<String, Int> = emptyMap(),
    val percents: Map<String, String> = emptyMap(),
    val items: List<ItemDraft> = emptyList(),
    val extra: String = "",
    val notes: String = "",
) {
    val splitMode: SplitMode
        get() = FormSplitModes.firstOrNull { it.name == mode } ?: SplitMode.EQUAL

    val itemized: Boolean get() = !personal && splitMode == SplitMode.ITEMIZED

    fun sharesOf(memberId: String): Int = shares[memberId] ?: 1
}

// ---------------------------------------------------------------------------------------------
// UI state
// ---------------------------------------------------------------------------------------------

enum class FormMode { NEW_EXPENSE, EDIT_EXPENSE, NEW_REQUEST, EDIT_REQUEST, REVIEW_REQUEST }

@Immutable
data class FormPerson(val id: String, val name: String, val avatarKey: String, val isKitty: Boolean = false, val isMe: Boolean = false)

@Immutable
data class RecentPick(val description: String, val category: String)

enum class StatusTone { DONE, PENDING, OVER }

@Immutable
data class FormStatus(val text: String, val tone: StatusTone)

enum class UnavailableKind { NOT_FOUND, NOT_LINKED, DELETED, HANDLED, PAYMENT, LOCKED }

sealed interface ExpenseFormUiState {
    data object Loading : ExpenseFormUiState

    @Immutable
    data class Unavailable(val kind: UnavailableKind, val title: String, val message: String) : ExpenseFormUiState

    @Immutable
    data class Ready(
        val mode: FormMode,
        val title: String,
        val subtitle: String?,
        val saveLabel: String,
        val intro: String?,
        val people: List<FormPerson>,
        val payers: List<FormPerson>,
        val recent: List<RecentPick>,
        /** Paise. Typed amount, or the item total for itemized bills. */
        val total: Long,
        val payerStatus: FormStatus?,
        val splitStatus: FormStatus?,
        /** Exact mode: paise still to assign (negative when over). */
        val exactRemaining: Long,
        /** Each person's computed share (paise), for the per-person rows. */
        val shareAmounts: Map<String, Long>,
        /** Inline problems per itemized item key. */
        val itemErrors: Map<String, String>,
        val preview: List<ShareLine>,
        val blockingReason: String?,
        val saving: Boolean,
        val discardMessage: String,
        val declineMessage: String?,
    ) : ExpenseFormUiState {
        val canSave: Boolean get() = blockingReason == null && !saving
        val isNew: Boolean get() = mode == FormMode.NEW_EXPENSE || mode == FormMode.NEW_REQUEST
    }
}

sealed interface FormEvent {
    data class Message(val text: String) : FormEvent
    data class Done(val message: String) : FormEvent
}

/** Everything the form can change; the screen talks to the ViewModel only through this. */
interface ExpenseFormActions {
    fun setAmount(text: String)
    fun setDescription(text: String)
    fun pickRecent(pick: RecentPick)
    fun setCategory(key: String)
    fun setDateFromPicker(pickerMillis: Long)
    fun setPersonal(on: Boolean)
    fun setPersonalMember(memberId: String)
    fun setPayer(memberId: String)
    fun setMultiPayer(on: Boolean)
    fun setPayerAmount(memberId: String, text: String)
    fun setSplitMode(mode: SplitMode)
    fun toggleParticipant(memberId: String)
    fun setAllParticipants(selected: Boolean)
    fun setExact(memberId: String, text: String)
    fun splitRestEqually()
    fun changeShares(memberId: String, delta: Int)
    fun setPercent(memberId: String, text: String)
    fun splitPercentEvenly()
    fun addItem()
    fun removeItem(key: String)
    fun setItemName(key: String, name: String)
    fun setItemPrice(key: String, text: String)
    fun toggleItemMember(key: String, memberId: String)
    fun setExtra(text: String)
    fun setNotes(text: String)
}

/** Static facts about the trip for this form; rebuilt whenever the trip data changes. */
private data class FormContext(
    val trip: Trip,
    val mode: FormMode,
    val me: String?,
    val isManager: Boolean,
    val people: List<FormPerson>,
    val payers: List<FormPerson>,
    val expense: Expense?,
    val request: ExpenseRequest?,
    val requesterName: String?,
    val recent: List<RecentPick>,
    val locked: Boolean,
) {
    /** The draft can be built once the thing being edited is known. */
    val canInitialise: Boolean
        get() = when (mode) {
            FormMode.NEW_EXPENSE, FormMode.NEW_REQUEST -> true
            FormMode.EDIT_EXPENSE -> expense != null
            FormMode.EDIT_REQUEST, FormMode.REVIEW_REQUEST -> request != null
        }
}

/** The expense the current draft describes, plus what (if anything) stops it from saving. */
private data class Computed(
    val total: Long,
    val paidBy: List<PaidShare>,
    val splits: List<SplitShare>,
    val items: List<ExpenseItem>,
    val extra: Long,
    val personalId: String?,
    val payerStatus: FormStatus?,
    val splitStatus: FormStatus?,
    val exactRemaining: Long,
    val itemErrors: Map<String, String>,
    val blockingReason: String?,
)

// ---------------------------------------------------------------------------------------------
// ViewModel
// ---------------------------------------------------------------------------------------------

class ExpenseFormViewModel(
    private val tripId: String,
    private val expenseId: String?,
    private val requestId: String?,
    private val asRequest: Boolean,
    container: AppContainer,
    private val handle: SavedStateHandle,
) : ViewModel(), ExpenseFormActions {

    private val repository = container.repository
    private val prefs = container.userPreferences
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The draft lives in snapshot state so text fields read it synchronously (a StateFlow round
     * trip can drop keystrokes). Every change is mirrored to [draftFlow] for the derived UI state
     * and saved to the SavedStateHandle, so it survives rotation and process death.
     */
    var draft: ExpenseDraft? by mutableStateOf(restore(KEY_DRAFT))
        private set

    private var initialDraft: ExpenseDraft? by mutableStateOf(restore(KEY_INITIAL))

    /** True when the person changed something since the form opened. */
    val isDirty: Boolean
        get() {
            val current = draft ?: return false
            return current != initialDraft
        }

    /** Title to show before the trip has loaded. */
    val placeholderTitle: String = when {
        requestId != null -> "Request"
        expenseId != null -> "Edit expense"
        asRequest -> "Request expense"
        else -> "Add expense"
    }

    private val draftFlow = MutableStateFlow(draft)
    private val saving = MutableStateFlow(false)

    private val _events = Channel<FormEvent>(Channel.BUFFERED)
    val events: Flow<FormEvent> = _events.receiveAsFlow()

    @Volatile private var latestContext: FormContext? = null

    private val contextFlow: Flow<FormContext?> = repository.observeTripBundle(tripId)
        .map { bundle -> bundle?.let(::buildContext) }
        .flowOn(Dispatchers.Default)

    val state: StateFlow<ExpenseFormUiState> = combine(contextFlow, draftFlow, saving) { ctx, d, isSaving ->
        latestContext = ctx
        buildState(ctx, d, isSaving)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExpenseFormUiState.Loading)

    init {
        if (draft == null) {
            viewModelScope.launch {
                val ctx = contextFlow.filterNotNull().first { it.canInitialise }
                if (draft != null) return@launch
                val source = when (ctx.mode) {
                    FormMode.EDIT_EXPENSE -> ctx.expense
                    FormMode.EDIT_REQUEST, FormMode.REVIEW_REQUEST -> ctx.request?.toExpense()
                    FormMode.NEW_EXPENSE, FormMode.NEW_REQUEST -> null
                }
                val initial = if (source != null) draftFrom(source, ctx) else newDraft(ctx)
                initialDraft = initial
                handle[KEY_INITIAL] = encode(initial)
                applyDraft(initial)
            }
        }
    }

    // ------------------------------------------------------------------ draft plumbing

    private fun restore(key: String): ExpenseDraft? {
        val raw = handle.get<String>(key) ?: return null
        return runCatching { json.decodeFromString(ExpenseDraft.serializer(), raw) }.getOrNull()
    }

    private fun encode(d: ExpenseDraft): String = json.encodeToString(ExpenseDraft.serializer(), d)

    private fun applyDraft(d: ExpenseDraft) {
        draft = d
        draftFlow.value = d
        handle[KEY_DRAFT] = encode(d)
    }

    private inline fun update(transform: (ExpenseDraft) -> ExpenseDraft) {
        val current = draft ?: return
        val next = transform(current)
        if (next != current) applyDraft(next)
    }

    private fun peopleIds(): List<String> = latestContext?.people?.map { it.id }.orEmpty()

    // ------------------------------------------------------------------ actions

    override fun setAmount(text: String) = update { it.copy(amount = Money.sanitizeInput(text)) }

    override fun setDescription(text: String) = update { it.copy(description = text.take(MAX_DESCRIPTION)) }

    override fun pickRecent(pick: RecentPick) = update {
        it.copy(description = pick.description.take(MAX_DESCRIPTION), category = pickableCategory(pick.category))
    }

    override fun setCategory(key: String) = update { it.copy(category = pickableCategory(key)) }

    override fun setDateFromPicker(pickerMillis: Long) = update {
        it.copy(date = Dates.pickerToLocal(pickerMillis, keepTimeFrom = it.date))
    }

    override fun setPersonal(on: Boolean) = update { d ->
        if (!on) return@update d.copy(personal = false)
        val people = peopleIds()
        val me = latestContext?.me
        val who = d.personalMemberId?.takeIf { it in people }
            ?: me?.takeIf { it in people }
            ?: d.payerId?.takeIf { it in people }
            ?: people.firstOrNull()
        d.copy(personal = true, personalMemberId = who)
    }

    override fun setPersonalMember(memberId: String) = update { it.copy(personalMemberId = memberId) }

    override fun setPayer(memberId: String) = update { it.copy(payerId = memberId) }

    override fun setMultiPayer(on: Boolean) = update { d ->
        if (on) {
            val hasAmounts = d.payerAmounts.values.any { it.isNotBlank() }
            val total = totalOf(d)
            val amounts = when {
                hasAmounts -> d.payerAmounts
                total > 0 -> d.payerId?.let { mapOf(it to rupeesInput(total)) }.orEmpty()
                else -> emptyMap()
            }
            d.copy(multiPayer = true, payerAmounts = amounts)
        } else {
            val biggest = d.payerAmounts.entries
                .map { it.key to paiseOf(it.value) }
                .filter { it.second > 0 }
                .maxByOrNull { it.second }
                ?.first
            d.copy(multiPayer = false, payerId = biggest ?: d.payerId)
        }
    }

    override fun setPayerAmount(memberId: String, text: String) = update {
        it.copy(payerAmounts = it.payerAmounts + (memberId to Money.sanitizeInput(text)))
    }

    override fun setSplitMode(mode: SplitMode) = update { d ->
        if (mode !in FormSplitModes) return@update d
        val leavingItems = d.splitMode == SplitMode.ITEMIZED && mode != SplitMode.ITEMIZED
        d.copy(
            mode = mode.name,
            // Keep the item total as the amount when switching away from an itemized bill.
            amount = if (leavingItems && d.amount.isBlank()) rupeesInput(totalOf(d)) else d.amount,
            items = if (mode == SplitMode.ITEMIZED && d.items.isEmpty()) listOf(ItemDraft(newKey())) else d.items,
        )
    }

    override fun toggleParticipant(memberId: String) = update {
        val next = if (memberId in it.participants) it.participants - memberId else it.participants + memberId
        it.copy(participants = next)
    }

    override fun setAllParticipants(selected: Boolean) = update {
        it.copy(participants = if (selected) peopleIds() else emptyList())
    }

    override fun setExact(memberId: String, text: String) = update {
        it.copy(exact = it.exact + (memberId to Money.sanitizeInput(text)))
    }

    override fun splitRestEqually() = update { d ->
        val ctx = latestContext ?: return@update d
        val participants = ctx.people.map { it.id }.filter { it in d.participants }
        if (participants.isEmpty()) return@update d
        val assigned = participants.sumOf { paiseOf(d.exact[it]) }
        val remainingRupees = Money.toRupees(totalOf(d) - assigned)
        if (remainingRupees <= 0) return@update d
        val empty = participants.filter { paiseOf(d.exact[it]) <= 0 }
        val targets = empty.ifEmpty { participants }
        val extra = SettlementEngine.distribute(remainingRupees, targets.associateWith { 1L }, targets)
        val next = d.exact.toMutableMap()
        extra.forEach { share ->
            val current = Money.toRupees(paiseOf(d.exact[share.memberId]))
            next[share.memberId] = (current + Money.toRupees(share.amountOwed)).toString()
        }
        d.copy(exact = next)
    }

    override fun changeShares(memberId: String, delta: Int) = update {
        val next = (it.sharesOf(memberId) + delta).coerceIn(0, MAX_SHARES)
        it.copy(shares = it.shares + (memberId to next))
    }

    override fun setPercent(memberId: String, text: String) = update {
        val clean = Money.sanitizeInput(text).take(3)
        val capped = if ((clean.toIntOrNull() ?: 0) > 100) "100" else clean
        it.copy(percents = it.percents + (memberId to capped))
    }

    override fun splitPercentEvenly() = update { d ->
        val participants = peopleIds().filter { it in d.participants }
        if (participants.isEmpty()) return@update d
        // distribute() works in whole units; 100 units here are 100 percentage points.
        val even = SettlementEngine.distribute(100, participants.associateWith { 1L }, participants)
        d.copy(percents = d.percents + even.associate { it.memberId to Money.toRupees(it.amountOwed).toString() })
    }

    override fun addItem() = update { it.copy(items = it.items + ItemDraft(newKey())) }

    override fun removeItem(key: String) = update { d -> d.copy(items = d.items.filterNot { it.key == key }) }

    override fun setItemName(key: String, name: String) = updateItem(key) { it.copy(name = name.take(MAX_DESCRIPTION)) }

    override fun setItemPrice(key: String, text: String) = updateItem(key) { it.copy(price = Money.sanitizeInput(text)) }

    override fun toggleItemMember(key: String, memberId: String) = updateItem(key) {
        it.copy(memberIds = if (memberId in it.memberIds) it.memberIds - memberId else it.memberIds + memberId)
    }

    override fun setExtra(text: String) = update { it.copy(extra = Money.sanitizeInput(text)) }

    override fun setNotes(text: String) = update { it.copy(notes = text.take(MAX_NOTES)) }

    private inline fun updateItem(key: String, crossinline transform: (ItemDraft) -> ItemDraft) = update { d ->
        d.copy(items = d.items.map { if (it.key == key) transform(it) else it })
    }

    // ------------------------------------------------------------------ save / decline

    fun save() {
        val ctx = latestContext ?: return
        val d = draft ?: return
        if (saving.value) return
        val computed = compute(ctx, d)
        val reason = computed.blockingReason
        if (reason != null) {
            _events.trySend(FormEvent.Message(reason))
            return
        }
        saving.value = true
        viewModelScope.launch {
            try {
                val expense = buildExpense(ctx, d, computed)
                val message = when (ctx.mode) {
                    FormMode.NEW_EXPENSE -> {
                        repository.saveExpense(expense)
                        "Expense added"
                    }
                    FormMode.EDIT_EXPENSE -> {
                        repository.saveExpense(expense)
                        "Changes saved"
                    }
                    FormMode.NEW_REQUEST, FormMode.EDIT_REQUEST -> {
                        val me = ctx.me ?: throw RepositoryException(NOT_LINKED_MESSAGE)
                        repository.submitRequest(expense.toRequest(me))
                        if (ctx.mode == FormMode.NEW_REQUEST) "Request sent to the manager" else "Request updated"
                    }
                    FormMode.REVIEW_REQUEST -> {
                        val request = ctx.request ?: throw RepositoryException("This request was already handled.")
                        repository.approveRequest(request, expense)
                        "Request approved"
                    }
                }
                ExpenseFormResults.post(tripId, message)
                // saving stays true: the screen closes and must not accept a second tap.
                _events.send(FormEvent.Done(message))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saving.value = false
                _events.send(FormEvent.Message(friendlyError(e)))
            }
        }
    }

    fun decline() {
        val request = latestContext?.request ?: return
        if (saving.value) return
        saving.value = true
        viewModelScope.launch {
            try {
                repository.rejectRequest(request)
                ExpenseFormResults.post(tripId, "Request declined")
                _events.send(FormEvent.Done("Request declined"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saving.value = false
                _events.send(FormEvent.Message(friendlyError(e, "Couldn't decline. Check your connection and try again.")))
            }
        }
    }

    private fun buildExpense(ctx: FormContext, d: ExpenseDraft, c: Computed): Expense {
        val id = when (ctx.mode) {
            FormMode.EDIT_EXPENSE -> ctx.expense?.id ?: expenseId ?: newKey()
            FormMode.EDIT_REQUEST, FormMode.REVIEW_REQUEST -> ctx.request?.id ?: requestId ?: newKey()
            FormMode.NEW_EXPENSE, FormMode.NEW_REQUEST -> newKey()
        }
        return Expense(
            id = id,
            tripId = tripId,
            description = d.description.trim(),
            totalAmount = c.total,
            date = d.date,
            paidBy = c.paidBy,
            splitAmong = c.splits,
            splitMode = if (d.personal) SplitMode.PERSONAL else d.splitMode,
            category = pickableCategory(d.category),
            notes = d.notes.trim().ifBlank { null },
            isPersonal = d.personal,
            personalMemberId = if (d.personal) c.personalId else null,
            items = c.items,
            extraAmount = c.extra,
            createdBy = ctx.expense?.createdBy ?: ctx.request?.fromMemberId ?: ctx.me,
            updatedAt = System.currentTimeMillis(),
        )
    }

    // ------------------------------------------------------------------ context

    private fun buildContext(bundle: TripBundle): FormContext {
        val members = bundle.members
        val me = repository.myMemberId(tripId)?.takeIf { id -> members.any { it.id == id } }
        val isManager = repository.isManager(tripId)
        val request = requestId?.let { id ->
            bundle.requests.firstOrNull { it.id == id && it.status == ExpenseRequestStatus.PENDING }
        }
        val expense = expenseId?.let { id -> bundle.expenses.firstOrNull { it.id == id } }
        val mode = when {
            isManager && requestId != null -> FormMode.REVIEW_REQUEST
            isManager && expenseId != null -> FormMode.EDIT_EXPENSE
            isManager -> FormMode.NEW_EXPENSE
            requestId != null && (request == null || request.fromMemberId == me) -> FormMode.EDIT_REQUEST
            else -> FormMode.NEW_REQUEST
        }
        val people = members.filter { !it.isKitty }.map { FormPerson(it.id, it.displayName(me), it.avatarKey(), isMe = it.id == me) }
        val kitty = members.firstOrNull { it.isKitty }?.takeIf { bundle.trip.hasKitty }
        val payers = people + listOfNotNull(kitty?.let { FormPerson(it.id, "Kitty", it.avatarKey(), isKitty = true) })
        return FormContext(
            trip = bundle.trip,
            mode = mode,
            me = me,
            isManager = isManager,
            people = people,
            payers = payers,
            expense = expense,
            request = request,
            requesterName = request?.let { r -> members.firstOrNull { it.id == r.fromMemberId }?.cleanName },
            recent = recentPicks(bundle.expenses),
            locked = bundle.trip.isEffectivelyLocked(),
        )
    }

    /** Up to six descriptions used most often in this trip, each with its latest category. */
    private fun recentPicks(expenses: List<Expense>): List<RecentPick> =
        expenses
            .filter { it.description.isNotBlank() && it.category != SETTLEMENT_CATEGORY }
            .groupBy { it.description.trim().lowercase() }
            .values
            .map { group ->
                val latest = group.maxBy { it.date }
                Triple(RecentPick(latest.description.trim(), pickableCategory(latest.category)), group.size, latest.date)
            }
            .sortedWith(compareByDescending<Triple<RecentPick, Int, Long>> { it.second }.thenByDescending { it.third })
            .take(6)
            .map { it.first }

    // ------------------------------------------------------------------ initial drafts

    private fun defaultPayer(ctx: FormContext): String? {
        val ids = ctx.payers.map { it.id }
        return prefs.lastPayerId(tripId)?.takeIf { it in ids }
            ?: ctx.me?.takeIf { it in ids }
            ?: ctx.people.firstOrNull()?.id
    }

    private fun newDraft(ctx: FormContext): ExpenseDraft = ExpenseDraft(
        date = System.currentTimeMillis(),
        payerId = defaultPayer(ctx),
        participants = ctx.people.map { it.id },
    )

    private fun draftFrom(e: Expense, ctx: FormContext): ExpenseDraft {
        val peopleIds = ctx.people.map { it.id }
        val payerIds = ctx.payers.map { it.id }
        val payers = e.paidBy.filter { it.memberId in payerIds && it.amountPaid > 0 }
        val multi = payers.size > 1
        val splitIds = peopleIds.filter { id -> e.splitAmong.any { it.memberId == id && it.amountOwed > 0 } }
        val base = ExpenseDraft(
            amount = rupeesInput(e.totalAmount),
            description = e.description.take(MAX_DESCRIPTION),
            category = pickableCategory(e.category),
            date = e.date,
            payerId = payers.firstOrNull()?.memberId ?: defaultPayer(ctx),
            multiPayer = multi,
            payerAmounts = if (multi) payers.associate { it.memberId to rupeesInput(it.amountPaid) } else emptyMap(),
            participants = splitIds.ifEmpty { peopleIds },
            notes = e.notes.orEmpty().take(MAX_NOTES),
        )
        if (e.isPersonal || e.splitMode == SplitMode.PERSONAL) {
            val who = (e.personalMemberId ?: e.splitAmong.firstOrNull()?.memberId)?.takeIf { it in peopleIds }
            return base.copy(personal = true, personalMemberId = who, multiPayer = false, payerId = who ?: base.payerId)
        }
        val exactDraft = base.copy(
            mode = SplitMode.EXACT.name,
            exact = e.splitAmong.filter { it.memberId in peopleIds }.associate { it.memberId to rupeesInput(it.amountOwed) },
        )
        return when (e.splitMode) {
            SplitMode.EQUAL, SplitMode.PERSONAL -> base
            SplitMode.EXACT -> exactDraft
            SplitMode.SHARES -> sharesFor(e.totalAmount, e.splitAmong, splitIds)
                ?.let { base.copy(mode = SplitMode.SHARES.name, shares = it) } ?: exactDraft
            SplitMode.PERCENTAGE -> percentsFor(e.totalAmount, e.splitAmong, splitIds)
                ?.let { p -> base.copy(mode = SplitMode.PERCENTAGE.name, percents = p.mapValues { it.value.toString() }) } ?: exactDraft
            SplitMode.ITEMIZED -> if (e.items.isEmpty()) {
                exactDraft
            } else {
                base.copy(
                    mode = SplitMode.ITEMIZED.name,
                    items = e.items.map { item ->
                        ItemDraft(
                            key = newKey(),
                            name = item.name,
                            price = rupeesInput(item.amount),
                            memberIds = item.memberIds.filter { it in peopleIds },
                        )
                    },
                    extra = rupeesInput(e.extraAmount),
                )
            }
        }
    }

    /** Finds whole share counts (1..20) that rebuild exactly the stored amounts, or null. */
    private fun sharesFor(total: Long, splits: List<SplitShare>, ids: List<String>): Map<String, Int>? {
        val totalRupees = Money.toRupees(total)
        if (totalRupees <= 0 || ids.isEmpty()) return null
        val target = splits.associate { it.memberId to Money.toRupees(it.amountOwed) }
        for (count in ids.size..ids.size * MAX_SHARES) {
            val guess = ids.associateWith { id -> ((target[id] ?: 0L) * count.toDouble() / totalRupees).roundToInt() }
            if (guess.values.any { it < 1 || it > MAX_SHARES }) continue
            val rebuilt = SettlementEngine.buildShareSplits(total, guess).associate { it.memberId to Money.toRupees(it.amountOwed) }
            if (rebuilt == target) return guess
        }
        return null
    }

    /** Whole percentages adding up to 100 that rebuild exactly the stored amounts, or null. */
    private fun percentsFor(total: Long, splits: List<SplitShare>, ids: List<String>): Map<String, Int>? {
        val totalRupees = Money.toRupees(total)
        if (totalRupees <= 0 || ids.isEmpty()) return null
        val target = splits.associate { it.memberId to Money.toRupees(it.amountOwed) }
        val raw = ids.associateWith { id -> ((target[id] ?: 0L) * 100.0 / totalRupees).roundToInt() }.toMutableMap()
        val diff = 100 - raw.values.sum()
        val largest = raw.maxByOrNull { it.value }?.key ?: return null
        raw[largest] = (raw.getValue(largest) + diff)
        if (raw.values.any { it <= 0 || it > 100 }) return null
        val rebuilt = SettlementEngine.buildPercentageSplits(total, raw.mapValues { it.value.toDouble() })
            .associate { it.memberId to Money.toRupees(it.amountOwed) }
        return raw.takeIf { rebuilt == target }
    }

    // ------------------------------------------------------------------ state building

    private fun buildState(ctx: FormContext?, d: ExpenseDraft?, isSaving: Boolean): ExpenseFormUiState {
        if (ctx == null) {
            return ExpenseFormUiState.Unavailable(
                UnavailableKind.NOT_FOUND,
                "Trip not found",
                "This trip isn't on this phone any more. It may have been deleted, or you left it.",
            )
        }
        // After a successful save the request / expense may vanish; keep showing the form.
        if (!isSaving) unavailable(ctx)?.let { return it }
        if (d == null) return ExpenseFormUiState.Loading

        val c = compute(ctx, d)
        val byId = ctx.payers.associateBy { it.id }
        val preview = c.splits.map { share ->
            val person = byId[share.memberId]
            ShareLine(
                share.memberId,
                person?.name ?: "Someone",
                person?.avatarKey ?: avatarKey("Someone"),
                share.amountOwed,
                share.memberId == ctx.me,
            )
        }
        val (title, saveLabel) = when (ctx.mode) {
            FormMode.NEW_EXPENSE -> "Add expense" to "Add expense"
            FormMode.EDIT_EXPENSE -> "Edit expense" to "Save changes"
            FormMode.NEW_REQUEST -> "Request expense" to "Send request"
            FormMode.EDIT_REQUEST -> "Edit request" to "Update request"
            FormMode.REVIEW_REQUEST -> "Review request" to "Approve"
        }
        val requester = ctx.requesterName ?: "A member"
        val subtitle = if (ctx.mode == FormMode.REVIEW_REQUEST) "From $requester" else ctx.trip.name
        val intro = when (ctx.mode) {
            FormMode.NEW_REQUEST, FormMode.EDIT_REQUEST ->
                "The trip manager checks requests before they count. It shows up in the list once it's approved."
            FormMode.REVIEW_REQUEST -> {
                val sent = ctx.request?.createdAt?.let { " on ${Dates.dateTime(it)}" }.orEmpty()
                "$requester sent this$sent. Change anything that's off, then approve or decline."
            }
            FormMode.NEW_EXPENSE, FormMode.EDIT_EXPENSE -> null
        }
        val discardMessage = when (ctx.mode) {
            FormMode.NEW_EXPENSE -> "This expense won't be added."
            FormMode.EDIT_EXPENSE -> "Your changes to this expense won't be saved."
            FormMode.NEW_REQUEST -> "This request won't be sent."
            FormMode.EDIT_REQUEST -> "Your changes to this request won't be saved."
            FormMode.REVIEW_REQUEST -> "Your edits won't be saved. The request stays waiting."
        }
        val declineMessage = ctx.request?.let { r ->
            "$requester's request for ${r.description.ifBlank { "an expense" }} (${Money.format(r.totalAmount)}) will be removed. It won't count in any balance."
        }
        return ExpenseFormUiState.Ready(
            mode = ctx.mode,
            title = title,
            subtitle = subtitle,
            saveLabel = saveLabel,
            intro = intro,
            people = ctx.people,
            payers = ctx.payers,
            recent = ctx.recent,
            total = c.total,
            payerStatus = c.payerStatus,
            splitStatus = c.splitStatus,
            exactRemaining = c.exactRemaining,
            shareAmounts = c.splits.associate { it.memberId to it.amountOwed },
            itemErrors = c.itemErrors,
            preview = preview,
            blockingReason = c.blockingReason,
            saving = isSaving,
            discardMessage = discardMessage,
            declineMessage = declineMessage,
        )
    }

    private fun unavailable(ctx: FormContext): ExpenseFormUiState.Unavailable? = when {
        !ctx.isManager && ctx.me == null -> ExpenseFormUiState.Unavailable(
            UnavailableKind.NOT_LINKED,
            "You're not linked to this trip",
            "This phone doesn't know which member you are, so it can't send requests. Open your invite link again to join.",
        )
        ctx.mode == FormMode.EDIT_EXPENSE && ctx.expense == null -> ExpenseFormUiState.Unavailable(
            UnavailableKind.DELETED,
            "This expense was deleted",
            "Someone removed it from the trip, so there's nothing to edit.",
        )
        (ctx.mode == FormMode.REVIEW_REQUEST || ctx.mode == FormMode.EDIT_REQUEST) && ctx.request == null ->
            ExpenseFormUiState.Unavailable(
                UnavailableKind.HANDLED,
                "This request was already handled",
                "It was approved, declined or withdrawn, so there's nothing left to do here.",
            )
        ctx.request?.isSettlement == true -> ExpenseFormUiState.Unavailable(
            UnavailableKind.PAYMENT,
            "This is a payment, not an expense",
            "Confirm or decline payments from the requests list.",
        )
        ctx.mode != FormMode.REVIEW_REQUEST && ctx.locked -> ExpenseFormUiState.Unavailable(
            UnavailableKind.LOCKED,
            "This trip is closed",
            when (ctx.mode) {
                FormMode.EDIT_EXPENSE ->
                    "Expenses can't be changed while the trip is locked, archived or over. Reopen it from the trip screen first."
                FormMode.NEW_EXPENSE ->
                    "New expenses can't be added while the trip is locked, archived or over. Reopen it from the trip screen first."
                else ->
                    "New requests can't be sent while the trip is locked, archived or over. Ask the manager if something is missing."
            },
        )
        else -> null
    }

    private fun totalOf(d: ExpenseDraft): Long =
        if (d.itemized) SettlementEngine.itemizedTotal(itemsOf(d, peopleIds()), paiseOf(d.extra)) else paiseOf(d.amount)

    private fun itemsOf(d: ExpenseDraft, peopleIds: List<String>): List<ExpenseItem> =
        d.items.mapIndexed { index, item ->
            ExpenseItem(
                name = item.name.trim().ifBlank { "Item ${index + 1}" },
                amount = paiseOf(item.price),
                memberIds = peopleIds.filter { it in item.memberIds },
            )
        }

    private fun compute(ctx: FormContext, d: ExpenseDraft): Computed {
        val peopleIds = ctx.people.map { it.id }
        val payerIds = ctx.payers.map { it.id }
        val mode = d.splitMode
        val itemized = d.itemized
        val items = if (itemized) itemsOf(d, peopleIds) else emptyList()
        val extra = if (itemized) paiseOf(d.extra) else 0L
        val total = if (itemized) SettlementEngine.itemizedTotal(items, extra) else paiseOf(d.amount)
        val participants = peopleIds.filter { it in d.participants }
        val personalId = d.personalMemberId?.takeIf { it in peopleIds }

        val splits: List<SplitShare> = when {
            d.personal -> if (personalId != null && total > 0) listOf(SplitShare(personalId, total)) else emptyList()
            mode == SplitMode.EXACT -> participants.mapNotNull { id ->
                paiseOf(d.exact[id]).takeIf { it > 0 }?.let { SplitShare(id, it) }
            }
            mode == SplitMode.SHARES -> SettlementEngine.buildShareSplits(total, participants.associateWith { d.sharesOf(it) })
            mode == SplitMode.PERCENTAGE -> SettlementEngine.buildPercentageSplits(
                total,
                participants.associateWith { (d.percents[it]?.toIntOrNull() ?: 0).toDouble() },
            )
            mode == SplitMode.ITEMIZED -> SettlementEngine.buildItemizedSplits(items, extra)
            else -> SettlementEngine.buildEqualSplits(total, participants)
        }

        val paidBy: List<PaidShare> = when {
            d.personal -> if (personalId != null && total > 0) listOf(PaidShare(personalId, total)) else emptyList()
            d.multiPayer -> payerIds.mapNotNull { id -> paiseOf(d.payerAmounts[id]).takeIf { it > 0 }?.let { PaidShare(id, it) } }
            else -> d.payerId?.takeIf { it in payerIds && total > 0 }?.let { listOf(PaidShare(it, total)) }.orEmpty()
        }

        // Live statuses shown next to the inputs.
        val payerStatus = if (!d.personal && d.multiPayer) moneyStatus(total, paidBy.sumOf { it.amountPaid }) else null
        val exactAssigned = participants.sumOf { paiseOf(d.exact[it]) }
        val percentTotal = participants.sumOf { d.percents[it]?.toIntOrNull() ?: 0 }
        val shareTotal = participants.sumOf { d.sharesOf(it) }
        val splitStatus = when {
            d.personal -> null
            mode == SplitMode.EXACT -> moneyStatus(total, exactAssigned)
            mode == SplitMode.PERCENTAGE -> {
                val left = 100 - percentTotal
                when {
                    left > 0 -> FormStatus("$left% left to assign", StatusTone.PENDING)
                    left < 0 -> FormStatus("${-left}% over 100%", StatusTone.OVER)
                    else -> FormStatus("Adds up to 100%", StatusTone.DONE)
                }
            }
            mode == SplitMode.SHARES -> FormStatus(
                if (shareTotal == 1) "1 share in total" else "$shareTotal shares in total",
                if (shareTotal > 0) StatusTone.DONE else StatusTone.PENDING,
            )
            else -> null
        }

        // Inline problems for itemized rows that the person has started filling in.
        val itemErrors = if (itemized) {
            d.items.mapNotNull { item ->
                val price = paiseOf(item.price)
                val people = peopleIds.any { it in item.memberIds }
                val started = item.name.isNotBlank() || price > 0 || people
                when {
                    !started -> null
                    price <= 0 -> item.key to "Add a price"
                    !people -> item.key to "Choose who shared this"
                    else -> null
                }
            }.toMap()
        } else {
            emptyMap()
        }

        val reason = blockingReason(ctx, d, total, items, participants, personalId, paidBy, splits, exactAssigned, percentTotal, shareTotal)
        return Computed(
            total = total,
            paidBy = paidBy,
            splits = splits,
            items = items,
            extra = extra,
            personalId = personalId,
            payerStatus = payerStatus,
            splitStatus = splitStatus,
            exactRemaining = if (!d.personal && mode == SplitMode.EXACT) total - exactAssigned else 0L,
            itemErrors = itemErrors,
            blockingReason = reason,
        )
    }

    private fun moneyStatus(total: Long, assigned: Long): FormStatus {
        val left = total - assigned
        return when {
            total <= 0 -> FormStatus("Enter the amount first", StatusTone.PENDING)
            !Money.isSettled(left) && left > 0 -> FormStatus("${Money.format(left)} left to assign", StatusTone.PENDING)
            !Money.isSettled(left) && left < 0 -> FormStatus("${Money.format(-left)} over the total", StatusTone.OVER)
            else -> FormStatus("Adds up to ${Money.format(total)}", StatusTone.DONE)
        }
    }

    /** The first thing stopping the save, in the order the form is filled in; null when it can save. */
    private fun blockingReason(
        ctx: FormContext,
        d: ExpenseDraft,
        total: Long,
        items: List<ExpenseItem>,
        participants: List<String>,
        personalId: String?,
        paidBy: List<PaidShare>,
        splits: List<SplitShare>,
        exactAssigned: Long,
        percentTotal: Int,
        shareTotal: Int,
    ): String? {
        if (d.itemized) {
            if (items.isEmpty()) return "Add at least one item"
            items.forEachIndexed { index, item ->
                val label = d.items[index].name.trim().ifBlank { "item ${index + 1}" }
                if (item.amount <= 0) return "Add a price for $label"
                if (item.memberIds.isEmpty()) return "Choose who shared $label"
            }
        }
        if (total <= 0) return "Enter an amount"
        if (d.description.isBlank()) return "Add a description"
        if (d.personal) {
            if (personalId == null) return "Choose whose expense this is"
        } else {
            if (d.multiPayer) {
                val paid = paidBy.sumOf { it.amountPaid }
                if (paidBy.isEmpty()) return "Enter how much each person paid"
                val left = total - paid
                if (left > 0) return "${Money.format(left)} of the payments still to assign"
                if (left < 0) return "Payments are ${Money.format(-left)} more than the total"
            } else if (paidBy.isEmpty()) {
                return "Choose who paid"
            }
            if (d.splitMode != SplitMode.ITEMIZED && participants.isEmpty()) return "Choose who's sharing this"
            when (d.splitMode) {
                SplitMode.EXACT -> {
                    val left = total - exactAssigned
                    if (left > 0) return "${Money.format(left)} of the split still to assign"
                    if (left < 0) return "The split is ${Money.format(-left)} more than the total"
                }
                SplitMode.SHARES -> if (shareTotal <= 0) return "Give at least one person a share"
                SplitMode.PERCENTAGE -> if (percentTotal != 100) return "Percentages add up to $percentTotal%, not 100%"
                else -> Unit
            }
        }
        if (!SettlementEngine.isValidSplit(total, splits)) return "The split doesn't add up to the total"
        if (paidBy.sumOf { it.amountPaid } != total) return "The payments don't add up to the total"
        // The kitty can pay but never owes a share.
        if (splits.any { share -> ctx.payers.any { it.id == share.memberId && it.isKitty } }) {
            return "The kitty can't owe a share"
        }
        return null
    }

    private companion object {
        const val KEY_DRAFT = "expense_form_draft"
        const val KEY_INITIAL = "expense_form_initial"
        const val NOT_LINKED_MESSAGE = "This phone isn't linked to anyone in this trip."

        fun newKey(): String = UUID.randomUUID().toString()

        fun paiseOf(text: String?): Long = Money.parseToPaise(text.orEmpty()) ?: 0L

        /** Settlement is never a pickable category; unknown keys become Other. */
        fun pickableCategory(key: String?): String {
            val style = Categories.of(key)
            return if (style == Categories.Settlement) Categories.Other.key else style.key
        }
    }
}
