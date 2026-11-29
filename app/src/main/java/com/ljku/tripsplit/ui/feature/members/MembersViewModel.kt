package com.ljku.tripsplit.ui.feature.members

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.TripBundle
import com.ljku.tripsplit.domain.InviteLinks
import com.ljku.tripsplit.ui.design.avatarKey
import com.ljku.tripsplit.ui.feature.settle.FeatureViewModel
import com.ljku.tripsplit.ui.feature.settle.isValidUpiId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class MembersUiState(
    val loading: Boolean = true,
    val tripGone: Boolean = false,
    val tripName: String = "",
    val isManager: Boolean = false,
    val myMemberId: String? = null,
    /** Real people only; the kitty is shown separately. Me first. */
    val people: List<PersonUi> = emptyList(),
    val kitty: KittySummaryUi? = null,
    /** Manager only: link that makes another phone the manager. Null until known. */
    val managerLink: String? = null,
    val myUpiMissing: Boolean = false,
    val hasDebts: Boolean = false,
    val upiEdit: UpiEditUi? = null,
    val saving: Boolean = false,
)

data class PersonUi(
    val id: String,
    /** Name without "(you)", for avatars and messages. */
    val name: String,
    val avatarKey: String,
    /** Name with "(you)" for this phone's person. */
    val displayName: String,
    val isMe: Boolean,
    val isManagerRole: Boolean,
    val balance: Long,
    val upiId: String?,
    val joined: Boolean,
    /** Personal invite token; only known on the manager's phone, blank until created. */
    val inviteToken: String,
)

data class KittySummaryUi(val id: String, val holderName: String, val remaining: Long)

data class UpiEditUi(
    val memberId: String,
    val name: String,
    val isMe: Boolean,
    val draft: String,
    val initial: String,
) {
    val error: String?
        get() {
            val value = draft.trim()
            return if (value.isNotEmpty() && !isValidUpiId(value)) "Enter a UPI ID like name@okhdfcbank" else null
        }

    val dirty: Boolean get() = draft.trim() != initial.trim()

    val canSave: Boolean get() = dirty && error == null
}

private data class UpiDraft(val memberId: String, val draft: String, val initial: String)

class MembersViewModel(
    private val tripId: String,
    container: AppContainer,
    private val handle: SavedStateHandle,
) : FeatureViewModel() {
    private val repository = container.repository

    private val identity: Flow<Pair<String?, Boolean>> = container.userPreferences.identities
        .map { repository.myMemberId(tripId) to repository.isManager(tripId) }
        .distinctUntilChanged()

    private val content: Flow<MembersUiState?> = combine(
        repository.observeTripBundle(tripId),
        identity,
    ) { bundle, id ->
        bundle?.let { build(it, id.first, id.second) }
    }.flowOn(Dispatchers.Default)

    private val draft: Flow<UpiDraft?> = combine(
        handle.getStateFlow(KEY_UPI_MEMBER, ""),
        handle.getStateFlow(KEY_UPI_DRAFT, ""),
        handle.getStateFlow(KEY_UPI_INITIAL, ""),
    ) { memberId, text, initial ->
        if (memberId.isEmpty()) null else UpiDraft(memberId, text, initial)
    }

    val state: StateFlow<MembersUiState> = combine(content, draft, busy) { c, d, saving ->
        if (c == null) {
            MembersUiState(loading = false, tripGone = true)
        } else {
            val edit = d?.let { e ->
                c.people.firstOrNull { it.id == e.memberId }?.let { person ->
                    UpiEditUi(e.memberId, person.name, person.isMe, e.draft, e.initial)
                }
            }
            c.copy(upiEdit = edit, saving = saving)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MembersUiState())

    fun openUpiEdit(memberId: String, current: String?) {
        handle[KEY_UPI_MEMBER] = memberId
        handle[KEY_UPI_DRAFT] = current.orEmpty()
        handle[KEY_UPI_INITIAL] = current.orEmpty()
    }

    fun setUpiDraft(text: String) {
        handle[KEY_UPI_DRAFT] = text.filterNot { it.isWhitespace() }.take(MAX_UPI_LENGTH)
    }

    fun closeUpiEdit() {
        handle[KEY_UPI_MEMBER] = ""
        handle[KEY_UPI_DRAFT] = ""
        handle[KEY_UPI_INITIAL] = ""
    }

    fun saveUpi() {
        val edit = state.value.upiEdit ?: return
        if (!edit.canSave) return
        val value = edit.draft.trim()
        runAction {
            repository.updateMemberUpi(edit.memberId, value.ifEmpty { null })
            closeUpiEdit()
            snack(if (value.isEmpty()) "UPI ID removed" else "UPI ID saved")
        }
    }

    /** Clears the UPI ID being edited, with Undo. */
    fun removeUpi() {
        val edit = state.value.upiEdit ?: return
        val previous = edit.initial.trim().ifEmpty { null } ?: return
        runAction {
            repository.updateMemberUpi(edit.memberId, null)
            closeUpiEdit()
            snack("UPI ID removed", "Undo") {
                runAction(ignoreIfBusy = false) { repository.updateMemberUpi(edit.memberId, previous) }
            }
        }
    }

    fun resetInvite(memberId: String) = runAction {
        val updated = repository.regenerateInvite(memberId)
        if (updated == null) {
            snack("That person is no longer in this trip.")
        } else {
            snack("New link ready. Send it to ${updated.cleanName}.")
        }
    }

    fun resetManagerLink() = runAction {
        repository.regenerateManagerRecovery(tripId)
        snack("New manager link ready. Other manager phones lose access after the next sync.")
    }

    /** For confirmations that happen in the UI, such as copying a link. */
    fun showMessage(text: String) = snack(text)

    private fun build(bundle: TripBundle, me: String?, isManager: Boolean): MembersUiState {
        val trip = bundle.trip
        val balances = bundle.balances
        val people = bundle.members
            .filter { !it.isKitty }
            .map { member ->
                PersonUi(
                    id = member.id,
                    name = member.cleanName,
                    avatarKey = member.avatarKey(),
                    displayName = member.displayName(me),
                    isMe = member.id == me,
                    isManagerRole = member.isManager || member.id == trip.managerMemberId,
                    balance = balances[member.id] ?: 0L,
                    upiId = member.upiId?.trim()?.takeIf { it.isNotEmpty() },
                    joined = member.claimedBy != null,
                    inviteToken = member.inviteToken,
                )
            }
            .sortedByDescending { it.isMe }

        val kittyMember = bundle.members.firstOrNull { it.isKitty }
        val kitty = if (trip.hasKitty && kittyMember != null) {
            KittySummaryUi(
                id = kittyMember.id,
                holderName = bundle.member(trip.kittyHolderId)?.displayName(me) ?: "No one yet",
                remaining = -(balances[kittyMember.id] ?: 0L),
            )
        } else {
            null
        }

        return MembersUiState(
            loading = false,
            tripName = trip.name,
            isManager = isManager,
            myMemberId = me,
            people = people,
            kitty = kitty,
            managerLink = if (isManager) {
                trip.managerRecoveryToken?.takeIf { it.isNotBlank() }?.let(InviteLinks::httpsJoin)
            } else {
                null
            },
            myUpiMissing = people.firstOrNull { it.isMe }?.let { it.upiId == null } ?: false,
            hasDebts = bundle.debts.isNotEmpty(),
        )
    }

    private companion object {
        const val KEY_UPI_MEMBER = "members.upiMember"
        const val KEY_UPI_DRAFT = "members.upiDraft"
        const val KEY_UPI_INITIAL = "members.upiInitial"
        const val MAX_UPI_LENGTH = 320
    }
}
