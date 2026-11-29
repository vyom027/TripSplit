package com.ljku.tripsplit.ui.feature.requests

import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.TripBundle
import com.ljku.tripsplit.domain.ExpenseRequest
import com.ljku.tripsplit.domain.ExpenseRequestStatus
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.SplitMode
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.avatarKey
import com.ljku.tripsplit.ui.feature.settle.FeatureViewModel
import com.ljku.tripsplit.ui.feature.settle.objectName
import com.ljku.tripsplit.ui.feature.settle.subjectName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class RequestsUiState(
    val loading: Boolean = true,
    val tripGone: Boolean = false,
    val tripName: String = "",
    val isManager: Boolean = false,
    /** False when this phone isn't linked to anyone in the trip. */
    val linked: Boolean = true,
    /** Manager: every pending request. Member: only their own. Newest first. */
    val requests: List<RequestUi> = emptyList(),
    val saving: Boolean = false,
)

data class RequestUi(
    val id: String,
    val requesterId: String,
    /** Clean name for the avatar. */
    val requesterName: String,
    val requesterAvatarKey: String,
    /** "Asha" or "Asha (you)". */
    val requesterLabel: String,
    val isSettlement: Boolean,
    /** Expense description, or "Asha paid Rahul" for a payment. */
    val title: String,
    val amount: Long,
    /** "Sent 12 Mar 2025, 4:30 pm". */
    val sentAt: String,
    /** "Food · 12 Mar" for expenses, null for payments. */
    val meta: String?,
    /** Who paid and how it is split, in words. */
    val details: List<String>,
    val upiRef: String?,
    val notes: String?,
)

private data class Viewer(val me: String?, val isManager: Boolean)

class RequestInboxViewModel(
    private val tripId: String,
    container: AppContainer,
) : FeatureViewModel() {
    private val repository = container.repository

    private val viewer = container.userPreferences.identities
        .map { Viewer(repository.myMemberId(tripId), repository.isManager(tripId)) }
        .distinctUntilChanged()

    private val content = combine(repository.observeTripBundle(tripId), viewer) { bundle, v ->
        bundle?.let { build(it, v) }
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<RequestsUiState> = combine(content, busy) { c, saving ->
        c?.copy(saving = saving) ?: RequestsUiState(loading = false, tripGone = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RequestsUiState())

    fun approve(requestId: String) = runAction {
        val request = find(requestId) ?: return@runAction snack(ALREADY_HANDLED)
        repository.approveRequest(request)
        snack(if (request.isSettlement) "Payment recorded" else "Expense added")
    }

    fun decline(requestId: String) = runAction {
        val request = find(requestId) ?: return@runAction snack(ALREADY_HANDLED)
        repository.rejectRequest(request)
        snack("Request declined")
    }

    fun withdraw(requestId: String) = runAction {
        val request = find(requestId) ?: return@runAction snack(ALREADY_HANDLED)
        repository.rejectRequest(request)
        snack("Request withdrawn")
    }

    private suspend fun find(requestId: String): ExpenseRequest? =
        repository.observeRequest(requestId).first()?.takeIf { it.status == ExpenseRequestStatus.PENDING }

    private fun build(bundle: TripBundle, viewer: Viewer): RequestsUiState {
        val me = viewer.me
        val byId = bundle.members.associateBy { it.id }
        val visible = bundle.requests
            .filter { it.status == ExpenseRequestStatus.PENDING }
            .filter { viewer.isManager || (me != null && it.fromMemberId == me) }
            .sortedByDescending { it.createdAt }
        return RequestsUiState(
            loading = false,
            tripName = bundle.trip.name,
            isManager = viewer.isManager,
            linked = viewer.isManager || me != null,
            requests = visible.map { toUi(it, byId, me) },
        )
    }

    private fun toUi(r: ExpenseRequest, byId: Map<String, Member>, me: String?): RequestUi {
        val requester = byId[r.fromMemberId]
        if (r.isSettlement) {
            val from = byId[r.paidBy.firstOrNull()?.memberId]
            val to = byId[r.splitAmong.firstOrNull()?.memberId]
            return RequestUi(
                id = r.id,
                requesterId = r.fromMemberId,
                requesterName = requester?.cleanName ?: "Someone",
                requesterAvatarKey = requester?.avatarKey() ?: avatarKey("Someone"),
                requesterLabel = requester?.displayName(me) ?: "Someone",
                isSettlement = true,
                title = if (to?.isKitty == true) {
                    "${from.subjectName(me)} added money to the kitty"
                } else {
                    "${from.subjectName(me)} paid ${to.objectName(me)}"
                },
                amount = r.totalAmount,
                sentAt = "Sent ${Dates.dateTime(r.createdAt)}",
                meta = null,
                details = emptyList(),
                upiRef = r.receiptUri?.takeIf { it.isNotBlank() },
                notes = r.notes?.takeIf { it.isNotBlank() },
            )
        }
        return RequestUi(
            id = r.id,
            requesterId = r.fromMemberId,
            requesterName = requester?.cleanName ?: "Someone",
            requesterAvatarKey = requester?.avatarKey() ?: avatarKey("Someone"),
            requesterLabel = requester?.displayName(me) ?: "Someone",
            isSettlement = false,
            title = r.description.ifBlank { "Expense" },
            amount = r.totalAmount,
            sentAt = "Sent ${Dates.dateTime(r.createdAt)}",
            meta = "${Categories.of(r.category).label} · ${Dates.shortDate(r.date)}",
            details = listOfNotNull(paidByText(r, byId, me), splitText(r, byId, me)),
            upiRef = null,
            notes = r.notes?.takeIf { it.isNotBlank() },
        )
    }

    private fun shortName(member: Member?, me: String?): String = when {
        member == null -> "Someone"
        member.id == me -> "You"
        member.isKitty -> "Kitty"
        else -> member.cleanName
    }

    private fun paidByText(r: ExpenseRequest, byId: Map<String, Member>, me: String?): String? {
        val payers = r.paidBy.filter { it.amountPaid > 0 }
        return when {
            payers.isEmpty() -> null
            payers.size == 1 && byId[payers[0].memberId]?.isKitty == true -> "Paid from the kitty"
            payers.size == 1 -> "Paid by ${byId[payers[0].memberId].objectName(me)}"
            payers.size == 2 ->
                "Paid by ${byId[payers[0].memberId].objectName(me)} and ${byId[payers[1].memberId].objectName(me)}"
            else -> "Paid by ${payers.size} people"
        }
    }

    private fun splitText(r: ExpenseRequest, byId: Map<String, Member>, me: String?): String? {
        if (r.isPersonal) {
            return "Personal expense for ${byId[r.personalMemberId ?: r.fromMemberId].objectName(me)}"
        }
        if (r.splitMode == SplitMode.ITEMIZED || r.items.isNotEmpty()) {
            val n = r.items.size
            return if (n == 1) "Itemized bill · 1 item" else "Itemized bill · $n items"
        }
        val shares = r.splitAmong.filter { it.amountOwed > 0 }
        if (shares.isEmpty()) return null
        if (shares.size == 1) return "All for ${byId[shares[0].memberId].objectName(me)}"
        if (r.splitMode == SplitMode.EQUAL) return "Split equally between ${shares.size} people"
        val shown = shares.take(MAX_NAMED_SHARES).joinToString(", ") { share ->
            "${shortName(byId[share.memberId], me)} ${Money.format(share.amountOwed)}"
        }
        val more = shares.size - MAX_NAMED_SHARES
        return if (more > 0) "Split: $shown and $more more" else "Split: $shown"
    }

    private companion object {
        const val ALREADY_HANDLED = "This request was already handled."
        const val MAX_NAMED_SHARES = 3
    }
}
