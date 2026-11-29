package com.ljku.tripsplit.ui.feature.trips

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.RepositoryException
import com.ljku.tripsplit.data.TripBundle
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.avatarKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

// ---------------------------------------------------------------------------------------------
// Draft (manager's editable copy; survives rotation and process death as JSON)
// ---------------------------------------------------------------------------------------------

@Serializable
internal data class DraftMember(val id: String, val name: String, val isNew: Boolean = false)

@Serializable
internal data class EditDraft(
    val name: String,
    val startDate: Long? = null,
    val endDate: Long? = null,
    val budgetText: String = "",
    /** Category key -> whole rupees as typed (digits only). */
    val categoryBudgetTexts: Map<String, String> = emptyMap(),
    val accent: Int? = null,
    /** People (never the kitty) in display order, with the names as edited. */
    val members: List<DraftMember> = emptyList(),
    /** Saved members the manager removed; applied on Save. */
    val removedIds: List<String> = emptyList(),
    val newMemberInput: String = "",
) {
    companion object {
        fun from(bundle: TripBundle): EditDraft {
            val trip = bundle.trip
            return EditDraft(
                name = trip.name,
                startDate = trip.startDate,
                endDate = trip.endDate,
                budgetText = rupeesText(trip.budget),
                categoryBudgetTexts = trip.categoryBudgets
                    .mapValues { rupeesText(it.value) }
                    .filterValues { it.isNotEmpty() },
                accent = trip.accentColor,
                members = bundle.members.filter { !it.isKitty }.map { DraftMember(it.id, it.cleanName) },
            )
        }

        private fun rupeesText(paise: Long?): String {
            val rupees = paise?.let(Money::toRupees) ?: 0L
            return if (rupees > 0) rupees.toString() else ""
        }
    }
}

// ---------------------------------------------------------------------------------------------
// UI state
// ---------------------------------------------------------------------------------------------

/** Whether a person can be taken off the trip, and what that would mean. */
internal sealed interface RemovalCheck {
    /** [expenseCount] = expenses whose shares get split again. */
    data class Allowed(val expenseCount: Int) : RemovalCheck
    data class Blocked(val reason: String) : RemovalCheck
}

@Immutable
internal data class MemberRowUi(
    val id: String,
    val name: String,
    val avatarKey: String,
    val isNew: Boolean,
    val isYou: Boolean,
    val isManager: Boolean,
    val isKittyHolder: Boolean,
    val removal: RemovalCheck,
)

@Immutable
internal data class HolderChoice(val id: String, val label: String)

@Immutable
internal data class KittyUi(
    val enabled: Boolean,
    val holderId: String?,
    val holderName: String?,
    /** Money currently in the kitty (positive) or owed to it (negative). */
    val balance: Long,
    val canTurnOff: Boolean,
    val choices: List<HolderChoice>,
)

@Immutable
internal data class TripStatusUi(
    val locked: Boolean,
    val archived: Boolean,
    val ended: Boolean,
    val reopened: Boolean,
    val endDate: Long?,
)

@Immutable
internal data class PersonUi(val id: String, val name: String, val avatarKey: String)

/** What a member (not the manager) sees. */
@Immutable
internal data class ReadOnlyTripUi(
    val name: String,
    val dateRange: String?,
    val budget: Long?,
    val managerName: String?,
    val people: List<PersonUi>,
    val linked: Boolean,
)

@Immutable
internal data class EditTripUiState(
    val loading: Boolean = true,
    val missing: Boolean = false,
    val isManager: Boolean = false,
    val tripName: String = "",
    val members: List<MemberRowUi> = emptyList(),
    val kitty: KittyUi? = null,
    val status: TripStatusUi? = null,
    val readOnly: ReadOnlyTripUi? = null,
    val nameError: String? = null,
    val dateError: String? = null,
    val membersError: String? = null,
    val newMemberError: String? = null,
    val hasChanges: Boolean = false,
    val saving: Boolean = false,
    /** A kitty or status change is being saved. */
    val busy: Boolean = false,
    val leaving: Boolean = false,
) {
    val hasErrors: Boolean get() = nameError != null || dateError != null || membersError != null
    val canSave: Boolean get() = hasChanges && !hasErrors && !saving && !leaving
}

internal sealed interface EditTripEvent {
    data class Message(val text: String) : EditTripEvent
    /** A change that was saved straight away and can be reverted from the snackbar. */
    data class Undoable(val text: String, val undo: () -> Unit) : EditTripEvent
    data object Left : EditTripEvent
}

private enum class StatusField { LOCKED, ARCHIVED, REOPENED }

private data class Transient(
    val saving: Boolean = false,
    val busy: Boolean = false,
    val leaving: Boolean = false,
    val newMemberError: String? = null,
)

/** A loaded trip plus the per-member facts the screen needs (computed once per data change). */
private class LoadedTrip(
    val bundle: TripBundle,
    /** People who paid for an expense or appear in a recorded payment. */
    val hasMoneyHistory: Set<String>,
    /** memberId -> number of expenses they are part of. */
    val expenseCounts: Map<String, Int>,
    val kittyBalance: Long,
)

// ---------------------------------------------------------------------------------------------
// ViewModel
// ---------------------------------------------------------------------------------------------

internal class EditTripViewModel(
    private val tripId: String,
    container: AppContainer,
    private val handle: SavedStateHandle,
) : ViewModel() {
    private val repository = container.repository

    /** Known before anything loads, so the screen can pick its title and bars straight away. */
    val isManager: Boolean = repository.isManager(tripId)
    private val myId = repository.myMemberId(tripId)

    private val _draft = MutableStateFlow(restoreDraft())

    /** Read directly by the text fields (synchronous updates). */
    val draft: StateFlow<EditDraft?> = _draft.asStateFlow()

    private val transient = MutableStateFlow(Transient())

    private val _events = Channel<EditTripEvent>(Channel.BUFFERED)
    val events: Flow<EditTripEvent> = _events.receiveAsFlow()

    /** Last trip seen; used by actions and kept on screen while leaving. */
    private var latest: LoadedTrip? = null

    private val loaded: Flow<LoadedTrip?> = repository.observeTripBundle(tripId)
        .map { bundle -> bundle?.let(::analyze) }
        .onEach { trip ->
            if (trip == null) return@onEach
            latest = trip
            // Start editing only once the trip AND its people are in (never from an empty list).
            if (isManager && _draft.value == null && trip.bundle.members.any { !it.isKitty }) {
                setDraft(EditDraft.from(trip.bundle))
            }
        }

    val uiState: StateFlow<EditTripUiState> = combine(loaded, _draft, transient) { trip, draft, t ->
        val shown = trip ?: latest.takeIf { t.leaving }
        when {
            shown == null -> EditTripUiState(loading = false, missing = true)
            isManager && draft == null -> EditTripUiState(loading = true)
            else -> buildState(shown, draft, t)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EditTripUiState())

    // ------------------------------------------------------------------ draft edits

    fun setName(value: String) = updateDraft { it.copy(name = value.take(MAX_TRIP_NAME_LENGTH)) }

    fun setStartDate(value: Long?) = updateDraft { it.copy(startDate = value) }

    fun setEndDate(value: Long?) = updateDraft { it.copy(endDate = value) }

    fun setBudget(rupeesText: String) = updateDraft { it.copy(budgetText = Money.sanitizeInput(rupeesText)) }

    fun setCategoryBudget(key: String, rupeesText: String) = updateDraft {
        val clean = Money.sanitizeInput(rupeesText)
        val next = if (clean.isEmpty()) it.categoryBudgetTexts - key else it.categoryBudgetTexts + (key to clean)
        it.copy(categoryBudgetTexts = next)
    }

    fun setAccent(argb: Int) = updateDraft { it.copy(accent = argb) }

    fun setNewMemberInput(value: String) {
        transient.update { it.copy(newMemberError = null) }
        updateDraft { it.copy(newMemberInput = value.take(MAX_NAME_LENGTH)) }
    }

    /** Adds the typed person. Returns false (and shows why) when the name can't be added. */
    fun addMember(): Boolean {
        val current = _draft.value ?: return false
        val name = cleanName(current.newMemberInput)
        if (name.isEmpty()) return false
        if (current.members.any { cleanName(it.name).equals(name, ignoreCase = true) }) {
            transient.update { it.copy(newMemberError = "$name is already on the trip.") }
            return false
        }
        transient.update { it.copy(newMemberError = null) }
        updateDraft {
            it.copy(
                members = it.members + DraftMember(UUID.randomUUID().toString(), name, isNew = true),
                newMemberInput = "",
            )
        }
        return true
    }

    /** Renames someone in the draft. Returns a message when the name can't be used. */
    fun renameMember(id: String, raw: String): String? {
        val current = _draft.value ?: return null
        val name = cleanName(raw)
        if (name.isEmpty()) return "Add a name."
        if (current.members.any { it.id != id && cleanName(it.name).equals(name, ignoreCase = true) }) {
            return "$name is already on the trip."
        }
        updateDraft { d -> d.copy(members = d.members.map { if (it.id == id) it.copy(name = name) else it }) }
        return null
    }

    /** Takes someone off the draft (after the screen confirmed it). Applied on Save. */
    fun removeMember(id: String) {
        val row = uiState.value.members.firstOrNull { it.id == id } ?: return
        if (row.removal is RemovalCheck.Blocked) return
        updateDraft { d ->
            d.copy(
                members = d.members.filterNot { it.id == id },
                removedIds = if (row.isNew) d.removedIds else (d.removedIds + id).distinct(),
            )
        }
    }

    // ------------------------------------------------------------------ save

    fun save() {
        // Never overlap a kitty / status write: Save rewrites the whole trip row.
        if (!isManager || transient.value.saving || transient.value.busy) return
        // A name typed but not added yet is added now (stop if it can't be).
        if (_draft.value?.newMemberInput?.isNotBlank() == true && !addMember()) return
        val trip = latest ?: return
        val draft = _draft.value ?: return
        val check = buildState(trip, draft, transient.value)
        if (!check.hasChanges || check.hasErrors) return
        transient.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val bundle = trip.bundle
                // Start from the stored rows, not the last emission, so a kitty or status change
                // saved a moment ago is never written back over.
                val baseTrip = repository.getTrip(tripId) ?: bundle.trip
                val baseMembers = repository.getMembers(tripId).ifEmpty { bundle.members }
                val removed = draft.removedIds.toSet()
                val edited = draft.members.associateBy { it.id }
                val savedIds = baseMembers.map { it.id }.toSet()
                val kept = baseMembers
                    .filter { it.id !in removed }
                    .map { member ->
                        val newName = edited[member.id]?.let { cleanName(it.name) }
                        if (!newName.isNullOrEmpty() && newName != member.cleanName) member.copy(name = newName) else member
                    }
                val added = draft.members
                    .filter { it.id !in savedIds }
                    .map { Member(id = it.id, tripId = tripId, name = cleanName(it.name)) }
                // Budgets for keys this screen doesn't show (older data) are kept as they are.
                val otherBudgets = baseTrip.categoryBudgets.filterKeys { it !in PickableCategoryKeys }
                val updatedTrip = baseTrip.copy(
                    name = cleanName(draft.name, MAX_TRIP_NAME_LENGTH),
                    startDate = draft.startDate,
                    endDate = draft.endDate,
                    budget = parseRupees(draft.budgetText)?.let(Money::fromRupees),
                    categoryBudgets = otherBudgets +
                        parseCategoryBudgets(draft.categoryBudgetTexts).mapValues { Money.fromRupees(it.value) },
                    accentColor = draft.accent,
                )
                repository.updateTrip(updatedTrip, kept + added, removed)
                // The saved trip is now the baseline: nobody is "new" or pending removal any more.
                updateDraft { d -> d.copy(removedIds = emptyList(), members = d.members.map { it.copy(isNew = false) }) }
                _events.send(EditTripEvent.Message("Changes saved"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: RepositoryException) {
                _events.send(EditTripEvent.Message(e.message ?: SAVE_ERROR))
            } catch (e: Exception) {
                _events.send(EditTripEvent.Message(SAVE_ERROR))
            } finally {
                transient.update { it.copy(saving = false) }
            }
        }
    }

    // ------------------------------------------------------------------ kitty (saved straight away)

    fun setKittyEnabled(enabled: Boolean) {
        val trip = latest ?: return
        val bundle = trip.bundle
        val current = bundle.trip.kittyHolderId
        if (enabled == (current != null)) return
        if (enabled) {
            val people = bundle.members.filter { !it.isKitty }
            val holder = people.firstOrNull { it.id == myId } ?: people.firstOrNull() ?: return
            changeKitty(holder.id, "Kitty turned on. ${holder.cleanName} holds it.")
        } else {
            if (!Money.isSettled(trip.kittyBalance)) {
                send(kittyNotEmptyMessage(trip.kittyBalance))
                return
            }
            changeKitty(null, "Kitty turned off")
        }
    }

    fun setKittyHolder(memberId: String) {
        val bundle = latest?.bundle ?: return
        if (bundle.trip.kittyHolderId == null || bundle.trip.kittyHolderId == memberId) return
        val holder = bundle.members.firstOrNull { it.id == memberId && !it.isKitty } ?: return
        changeKitty(holder.id, "${holder.cleanName} now holds the kitty")
    }

    private fun changeKitty(holderId: String?, message: String, isUndo: Boolean = false) {
        if (!isManager || transient.value.busy || transient.value.saving) return
        val trip = latest ?: return
        // Also covers Undo of "turned on": money may have gone in since.
        if (holderId == null && !Money.isSettled(trip.kittyBalance)) {
            send(kittyNotEmptyMessage(trip.kittyBalance))
            return
        }
        val previous = trip.bundle.trip.kittyHolderId
        transient.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                repository.setKittyHolder(tripId, holderId)
                if (!isUndo) {
                    _events.send(EditTripEvent.Undoable(message) { changeKitty(previous, "", isUndo = true) })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RepositoryException) {
                _events.send(EditTripEvent.Message(e.message ?: SAVE_ERROR))
            } catch (e: Exception) {
                _events.send(EditTripEvent.Message(SAVE_ERROR))
            } finally {
                transient.update { it.copy(busy = false) }
            }
        }
    }

    // ------------------------------------------------------------------ status (saved straight away)

    fun setLocked(value: Boolean) = changeStatus(StatusField.LOCKED, value)

    fun setArchived(value: Boolean) = changeStatus(StatusField.ARCHIVED, value)

    fun setReopened(value: Boolean) = changeStatus(StatusField.REOPENED, value)

    private fun changeStatus(field: StatusField, value: Boolean, isUndo: Boolean = false) {
        if (!isManager || transient.value.busy || transient.value.saving) return
        val shown = latest?.bundle?.trip ?: return
        if (field.read(shown) == value) return
        transient.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                // saveTripSettings writes the whole row: start from what is stored right now.
                val trip = repository.getTrip(tripId) ?: shown
                val previous = field.read(trip)
                if (previous != value) {
                    repository.saveTripSettings(field.write(trip, value))
                    if (!isUndo) {
                        _events.send(EditTripEvent.Undoable(field.message(value)) { changeStatus(field, previous, isUndo = true) })
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RepositoryException) {
                _events.send(EditTripEvent.Message(e.message ?: SAVE_ERROR))
            } catch (e: Exception) {
                _events.send(EditTripEvent.Message(SAVE_ERROR))
            } finally {
                transient.update { it.copy(busy = false) }
            }
        }
    }

    // ------------------------------------------------------------------ delete / leave

    fun deleteOrLeave() {
        if (transient.value.leaving) return
        transient.update { it.copy(leaving = true) }
        viewModelScope.launch {
            try {
                repository.deleteOrLeaveTrip(tripId)
                _events.send(EditTripEvent.Left)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RepositoryException) {
                transient.update { it.copy(leaving = false) }
                _events.send(EditTripEvent.Message(e.message ?: GENERIC_ERROR))
            } catch (e: Exception) {
                transient.update { it.copy(leaving = false) }
                _events.send(EditTripEvent.Message(GENERIC_ERROR))
            }
        }
    }

    // ------------------------------------------------------------------ state building

    private fun analyze(bundle: TripBundle): LoadedTrip {
        val history = HashSet<String>()
        val counts = HashMap<String, Int>()
        for (expense in bundle.expenses) {
            val involved = HashSet<String>()
            expense.paidBy.forEach { paid ->
                involved += paid.memberId
                if (paid.amountPaid > 0) history += paid.memberId
            }
            expense.splitAmong.forEach { involved += it.memberId }
            expense.items.forEach { item -> involved += item.memberIds }
            expense.personalMemberId?.let { involved += it }
            involved.forEach { id -> counts[id] = (counts[id] ?: 0) + 1 }
        }
        for (settlement in bundle.settlements) {
            history += settlement.fromMemberId
            history += settlement.toMemberId
        }
        val kittyId = bundle.members.firstOrNull { it.isKitty }?.id ?: repository.kittyMemberId(tripId)
        return LoadedTrip(
            bundle = bundle,
            hasMoneyHistory = history,
            expenseCounts = counts,
            kittyBalance = bundle.balances[kittyId] ?: 0L,
        )
    }

    private fun buildState(trip: LoadedTrip, draft: EditDraft?, t: Transient): EditTripUiState {
        val bundle = trip.bundle
        val saved = bundle.trip
        val status = TripStatusUi(
            locked = saved.locked,
            archived = saved.archived,
            ended = saved.hasEnded(),
            reopened = saved.unlocked,
            endDate = saved.endDate,
        )
        if (!isManager || draft == null) {
            val people = bundle.members.filter { !it.isKitty }
            return EditTripUiState(
                loading = false,
                isManager = false,
                tripName = saved.name,
                readOnly = ReadOnlyTripUi(
                    name = saved.name,
                    dateRange = Dates.pickerRange(saved.startDate, saved.endDate),
                    budget = saved.budget?.takeIf { it > 0 },
                    managerName = people.firstOrNull { it.id == saved.managerMemberId || it.isManager }?.cleanName,
                    people = people.map { PersonUi(it.id, it.displayName(myId), it.avatarKey()) },
                    linked = myId != null,
                ),
                status = status,
                leaving = t.leaving,
            )
        }

        val savedById = bundle.members.associateBy { it.id }
        val removedNow = draft.removedIds.toSet()
        val rows = draft.members.map { m ->
            val stored = savedById[m.id]
            val isNew = stored == null
            val isManagerMember = stored != null && (stored.isManager || stored.id == saved.managerMemberId)
            val isHolder = saved.kittyHolderId == m.id
            val displayName = cleanName(m.name).ifEmpty { stored?.cleanName ?: "This person" }
            val removal = when {
                isManagerMember || m.id == myId -> RemovalCheck.Blocked("The trip manager can't be removed.")
                // Someone added in this edit was never saved, so taking them off again is always fine.
                isNew -> RemovalCheck.Allowed(0)
                draft.members.size <= 2 -> RemovalCheck.Blocked("A trip needs at least two people. Add someone else first.")
                isHolder -> RemovalCheck.Blocked("$displayName holds the kitty. Choose someone else to hold it first.")
                m.id in trip.hasMoneyHistory -> RemovalCheck.Blocked(
                    "$displayName has paid for expenses or has recorded payments. Settle up and move their payments first.",
                )
                else -> RemovalCheck.Allowed(trip.expenseCounts[m.id] ?: 0)
            }
            MemberRowUi(
                id = m.id,
                name = m.name,
                avatarKey = avatarKey(m.name, stored?.claimedBy),
                isNew = isNew,
                isYou = m.id == myId,
                isManager = isManagerMember,
                isKittyHolder = isHolder,
                removal = removal,
            )
        }

        val nameError = if (draft.name.isBlank()) "Add a trip name." else null
        val start = draft.startDate
        val end = draft.endDate
        val dateError = if (start != null && end != null && end < start) {
            "The end date must be on or after the start date."
        } else {
            null
        }
        val cleanNames = draft.members.map { cleanName(it.name).lowercase() }
        val membersError = when {
            cleanNames.any { it.isEmpty() } -> "Everyone on the trip needs a name."
            cleanNames.size != cleanNames.toSet().size -> "Two people can't have the same name."
            else -> null
        }

        val holderId = saved.kittyHolderId
        val choices = bundle.members
            .filter { !it.isKitty && it.id !in removedNow }
            .map { HolderChoice(it.id, it.displayName(myId)) }
        val kitty = KittyUi(
            enabled = holderId != null,
            holderId = holderId,
            holderName = savedById[holderId]?.cleanName,
            balance = trip.kittyBalance,
            canTurnOff = Money.isSettled(trip.kittyBalance),
            choices = choices,
        )

        return EditTripUiState(
            loading = false,
            isManager = true,
            tripName = saved.name,
            members = rows,
            kitty = kitty,
            status = status,
            nameError = nameError,
            dateError = dateError,
            membersError = membersError,
            newMemberError = t.newMemberError,
            // A typed name that wasn't added yet counts: Save adds it.
            hasChanges = hasChanges(draft, bundle) || draft.newMemberInput.isNotBlank(),
            saving = t.saving,
            busy = t.busy,
            leaving = t.leaving,
        )
    }

    /** Compared with the saved trip (in whole rupees), so a save or a sync naturally clears it. */
    private fun hasChanges(draft: EditDraft, bundle: TripBundle): Boolean {
        val trip = bundle.trip
        if (cleanName(draft.name, MAX_TRIP_NAME_LENGTH) != cleanName(trip.name, MAX_TRIP_NAME_LENGTH)) return true
        if (draft.startDate != trip.startDate || draft.endDate != trip.endDate) return true
        if (parseRupees(draft.budgetText) != trip.budget?.let(Money::toRupees)?.takeIf { it > 0 }) return true
        val savedCategories = trip.categoryBudgets
            .filterKeys { it in PickableCategoryKeys }
            .mapValues { Money.toRupees(it.value) }
            .filterValues { it > 0 }
        if (parseCategoryBudgets(draft.categoryBudgetTexts) != savedCategories) return true
        if (draft.accent != trip.accentColor) return true
        if (draft.removedIds.isNotEmpty()) return true
        val saved = bundle.members.filter { !it.isKitty }.associateBy { it.id }
        return draft.members.any { m ->
            val stored = saved[m.id]
            stored == null || cleanName(m.name) != stored.cleanName
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun updateDraft(transform: (EditDraft) -> EditDraft) {
        val current = _draft.value ?: return
        setDraft(transform(current))
    }

    private fun setDraft(next: EditDraft) {
        _draft.value = next
        handle[KEY_DRAFT] = json.encodeToString(EditDraft.serializer(), next)
    }

    private fun restoreDraft(): EditDraft? {
        val saved = handle.get<String>(KEY_DRAFT) ?: return null
        return runCatching { json.decodeFromString(EditDraft.serializer(), saved) }.getOrNull()
    }

    private fun send(text: String) {
        viewModelScope.launch { _events.send(EditTripEvent.Message(text)) }
    }

    private fun StatusField.read(trip: Trip): Boolean = when (this) {
        StatusField.LOCKED -> trip.locked
        StatusField.ARCHIVED -> trip.archived
        StatusField.REOPENED -> trip.unlocked
    }

    private fun StatusField.write(trip: Trip, value: Boolean): Trip = when (this) {
        StatusField.LOCKED -> trip.copy(locked = value)
        StatusField.ARCHIVED -> trip.copy(archived = value)
        StatusField.REOPENED -> trip.copy(unlocked = value)
    }

    private fun StatusField.message(value: Boolean): String = when (this) {
        StatusField.LOCKED -> if (value) "Trip locked" else "Trip unlocked"
        StatusField.ARCHIVED -> if (value) "Trip archived" else "Trip moved out of the archive"
        StatusField.REOPENED -> if (value) "Trip reopened" else "Trip closed again"
    }

    private companion object {
        const val KEY_DRAFT = "edit_trip_draft"
        val json = Json { ignoreUnknownKeys = true }
        val PickableCategoryKeys: Set<String> = Categories.all.map { it.key }.toSet()

        fun parseRupees(text: String): Long? = Money.parseRupees(text)?.takeIf { it > 0 }

        /** Only categories with a positive amount; keys are the pickable category keys. */
        fun parseCategoryBudgets(texts: Map<String, String>): Map<String, Long> =
            Categories.all.mapNotNull { category ->
                texts[category.key]?.let(::parseRupees)?.let { category.key to it }
            }.toMap()

        fun kittyNotEmptyMessage(balance: Long): String =
            if (balance > 0) {
                "The kitty still has ${Money.format(balance)}. Spend it or pay it back before turning the kitty off."
            } else {
                "The kitty is short by ${Money.format(-balance)}. Settle it before turning the kitty off."
            }
    }
}
