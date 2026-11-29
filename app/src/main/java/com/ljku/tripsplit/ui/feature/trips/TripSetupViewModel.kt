package com.ljku.tripsplit.ui.feature.trips

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.RepositoryException
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.ui.common.Dates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/** Everything typed into the new-trip form. Saved as JSON in the SavedStateHandle. */
@Serializable
internal data class SetupDraft(
    val tripId: String,
    val meId: String,
    val name: String = "",
    val startDate: Long? = null,
    val endDate: Long? = null,
    val myName: String = "",
    val myUpi: String = "",
    val friendInput: String = "",
    val friends: List<DraftPerson> = emptyList(),
    val budgetText: String = "",
    val accent: Int,
    val kittyEnabled: Boolean = false,
    /** Member id of the kitty holder; null = you. */
    val kittyHolderId: String? = null,
)

@Immutable
internal data class TripSetupUiState(
    val draft: SetupDraft,
    val saving: Boolean = false,
    val friendError: String? = null,
    val dateError: String? = null,
    val upiError: String? = null,
    /** Why Create is disabled, in one sentence; null when it can be tapped. */
    val blockedReason: String? = null,
    val hasUnsavedInput: Boolean = false,
) {
    val canCreate: Boolean get() = blockedReason == null && !saving
    val kittyHolderId: String get() = draft.kittyHolderId ?: draft.meId
}

internal sealed interface SetupEvent {
    data class Created(val tripId: String) : SetupEvent
    data class Message(val text: String) : SetupEvent
}

internal class TripSetupViewModel(
    container: AppContainer,
    private val handle: SavedStateHandle,
) : ViewModel() {
    private val repository = container.repository
    private val prefs = container.userPreferences

    private val _draft = MutableStateFlow(restoreDraft() ?: newDraft())

    /** Read directly by the text fields (synchronous updates). */
    val draft: StateFlow<SetupDraft> = _draft.asStateFlow()

    private val saving = MutableStateFlow(false)
    private val friendError = MutableStateFlow<String?>(null)

    private val _events = Channel<SetupEvent>(Channel.BUFFERED)
    val events: Flow<SetupEvent> = _events.receiveAsFlow()

    val uiState: StateFlow<TripSetupUiState> = combine(_draft, saving, friendError) { d, s, e -> buildState(d, s, e) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), buildState(_draft.value, false, null))

    // ------------------------------------------------------------------ edits

    fun setName(value: String) = update { it.copy(name = value.take(MAX_TRIP_NAME_LENGTH)) }

    fun setStartDate(value: Long?) = update { it.copy(startDate = value) }

    fun setEndDate(value: Long?) = update { it.copy(endDate = value) }

    fun setMyName(value: String) = update { it.copy(myName = value.take(MAX_NAME_LENGTH)) }

    fun setMyUpi(value: String) = update { it.copy(myUpi = value.filterNot { c -> c.isWhitespace() }.take(80)) }

    fun setFriendInput(value: String) {
        friendError.value = null
        update { it.copy(friendInput = value.take(MAX_NAME_LENGTH)) }
    }

    fun setBudget(rupeesText: String) = update { it.copy(budgetText = Money.sanitizeInput(rupeesText)) }

    fun setAccent(argb: Int) = update { it.copy(accent = argb) }

    fun setKittyEnabled(enabled: Boolean) = update { it.copy(kittyEnabled = enabled) }

    fun setKittyHolder(memberId: String) = update { it.copy(kittyHolderId = memberId) }

    /** Adds the typed friend. Returns false (and shows why) when the name can't be added. */
    fun addFriend(): Boolean {
        val current = _draft.value
        val name = cleanName(current.friendInput)
        if (name.isEmpty()) return false
        val error = duplicateError(name, current)
        if (error != null) {
            friendError.value = error
            return false
        }
        friendError.value = null
        update {
            it.copy(
                friends = it.friends + DraftPerson(UUID.randomUUID().toString(), name),
                friendInput = "",
            )
        }
        return true
    }

    fun removeFriend(id: String) = update { d ->
        d.copy(
            friends = d.friends.filterNot { it.id == id },
            kittyHolderId = d.kittyHolderId?.takeIf { it != id },
        )
    }

    // ------------------------------------------------------------------ create

    fun create() {
        if (saving.value) return
        // A name typed but not added yet is added now (stop if it's a duplicate).
        if (_draft.value.friendInput.isNotBlank() && !addFriend()) return
        val current = _draft.value
        if (buildState(current, false, null).blockedReason != null) return
        saving.value = true
        viewModelScope.launch {
            try {
                val tripId = current.tripId
                val me = Member(
                    id = current.meId,
                    tripId = tripId,
                    name = cleanName(current.myName),
                    upiId = current.myUpi.trim().ifBlank { null },
                )
                val friends = current.friends.map { Member(id = it.id, tripId = tripId, name = cleanName(it.name)) }
                val members = listOf(me) + friends
                val trip = Trip(
                    id = tripId,
                    name = cleanName(current.name, MAX_TRIP_NAME_LENGTH),
                    createdAt = System.currentTimeMillis(),
                    memberIds = members.map { it.id },
                    startDate = current.startDate,
                    endDate = current.endDate,
                    budget = Money.parseToPaise(current.budgetText)?.takeIf { it > 0 },
                    accentColor = current.accent,
                )
                repository.createTrip(trip, members, me.id)
                if (current.kittyEnabled) {
                    val holder = current.kittyHolderId?.takeIf { id -> members.any { it.id == id } } ?: me.id
                    // The trip exists now; a kitty hiccup must not make a retry create it twice.
                    // The kitty can still be turned on from Edit trip.
                    try {
                        repository.setKittyHolder(tripId, holder)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Unit
                    }
                }
                if (prefs.displayName.value.isBlank()) prefs.setDisplayName(me.name)
                val upi = me.upiId
                if (prefs.upiId.value.isBlank() && upi != null) prefs.setUpiId(upi)
                // Stay in the saving state: the screen is about to close, so no second tap can sneak in.
                _events.send(SetupEvent.Created(tripId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: RepositoryException) {
                saving.value = false
                _events.send(SetupEvent.Message(e.message ?: SAVE_ERROR))
            } catch (e: Exception) {
                saving.value = false
                _events.send(SetupEvent.Message(SAVE_ERROR))
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun update(transform: (SetupDraft) -> SetupDraft) {
        val next = transform(_draft.value)
        _draft.value = next
        handle[KEY_DRAFT] = json.encodeToString(SetupDraft.serializer(), next)
    }

    private fun restoreDraft(): SetupDraft? {
        val saved = handle.get<String>(KEY_DRAFT) ?: return null
        return runCatching { json.decodeFromString(SetupDraft.serializer(), saved) }.getOrNull()
    }

    private fun newDraft(): SetupDraft {
        val tripId = UUID.randomUUID().toString()
        return SetupDraft(
            tripId = tripId,
            meId = UUID.randomUUID().toString(),
            startDate = Dates.localToPicker(System.currentTimeMillis()),
            myName = prefs.displayName.value.take(MAX_NAME_LENGTH),
            myUpi = prefs.upiId.value,
            accent = defaultAccentFor(tripId),
        )
    }

    private fun duplicateError(name: String, draft: SetupDraft): String? = when {
        name.equals(cleanName(draft.myName), ignoreCase = true) ->
            "You're already on the trip as $name. Add your friend with a different name, like a surname initial."
        draft.friends.any { it.name.equals(name, ignoreCase = true) } -> "$name is already on the list."
        else -> null
    }

    private fun buildState(draft: SetupDraft, saving: Boolean, friendError: String?): TripSetupUiState {
        val pendingFriend = cleanName(draft.friendInput)
        val pendingFriendOk = pendingFriend.isNotEmpty() && duplicateError(pendingFriend, draft) == null
        val missing = buildList {
            if (draft.name.isBlank()) add("a trip name")
            if (draft.myName.isBlank()) add("your name")
            if (draft.friends.isEmpty() && !pendingFriendOk) add("at least one friend")
        }
        val start = draft.startDate
        val end = draft.endDate
        val dateError = if (start != null && end != null && end < start) {
            "The end date must be on or after the start date."
        } else {
            null
        }
        val upiError = if (!isValidUpi(draft.myUpi)) "Use the format name@bank, for example priya@okaxis." else null
        // Your name can be edited after friends were added, so check it against them here too.
        val myClean = cleanName(draft.myName)
        val nameClash = myClean.isNotEmpty() && draft.friends.any { it.name.equals(myClean, ignoreCase = true) }
        val blocked = when {
            missing.isNotEmpty() -> "Add ${joinNatural(missing)} to create the trip."
            dateError != null -> "Check the trip dates."
            upiError != null -> "Check your UPI ID."
            friendError != null -> "Check the friend's name."
            nameClash -> "You and a friend have the same name. Change one of them."
            else -> null
        }
        return TripSetupUiState(
            draft = draft,
            saving = saving,
            friendError = friendError,
            dateError = dateError,
            upiError = upiError,
            blockedReason = blocked,
            hasUnsavedInput = draft.name.isNotBlank() || draft.friends.isNotEmpty() ||
                draft.friendInput.isNotBlank() || draft.budgetText.isNotBlank() || draft.kittyEnabled ||
                draft.endDate != null,
        )
    }

    private companion object {
        const val KEY_DRAFT = "trip_setup_draft"
        val json = Json { ignoreUnknownKeys = true }
    }
}
