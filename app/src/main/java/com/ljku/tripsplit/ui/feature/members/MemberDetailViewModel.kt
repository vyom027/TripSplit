package com.ljku.tripsplit.ui.feature.members

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.TripBundle
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.SettlementEngine
import com.ljku.tripsplit.domain.SpendTotals
import com.ljku.tripsplit.domain.describeMove
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.avatarKey
import com.ljku.tripsplit.ui.feature.settle.label
import com.ljku.tripsplit.ui.feature.settle.objectName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class MemberDetailUiState(
    val loading: Boolean = true,
    /** The trip is no longer on this phone. */
    val tripMissing: Boolean = false,
    /** The person was removed from the trip. */
    val memberMissing: Boolean = false,
    val tripName: String = "",
    val memberId: String = "",
    /** Name without "(you)", for avatars and messages. */
    val name: String = "",
    val avatarKey: String = "",
    val displayName: String = "",
    val isMe: Boolean = false,
    val isKitty: Boolean = false,
    val isManagerRole: Boolean = false,
    val upiId: String? = null,
    val balance: Long = 0L,
    /** Paid for group expenses. */
    val paid: Long = 0L,
    /** Their share of every expense, personal ones included. */
    val share: Long = 0L,
    /** More than zero when this person owes me (from the simplified payments). */
    val owesMe: Long = 0L,
    /** More than zero when I owe this person. */
    val iOwe: Long = 0L,
    val myUpiId: String? = null,
    val expenses: List<MemberExpenseUi> = emptyList(),
    val payments: List<MemberPaymentUi> = emptyList(),
)

data class MemberExpenseUi(
    val id: String,
    val title: String,
    val category: String,
    /** "12 Mar · Paid ₹500" or "12 Mar · Personal". */
    val subtitle: String,
    /** This person's share of the expense. */
    val share: Long,
)

data class MemberPaymentUi(
    val id: String,
    /** "Paid Rahul", "Received from you", "Added to the kitty". */
    val title: String,
    val subtitle: String,
    val amount: Long,
    val upiRef: String?,
    val kitty: Boolean,
)

class MemberDetailViewModel(
    private val tripId: String,
    private val memberId: String,
    container: AppContainer,
) : ViewModel() {
    private val repository = container.repository
    private val prefs = container.userPreferences

    private val me = prefs.identities
        .map { repository.myMemberId(tripId) }
        .distinctUntilChanged()

    val state: StateFlow<MemberDetailUiState> = combine(
        repository.observeTripBundle(tripId),
        me,
        prefs.upiId,
    ) { bundle, myId, profileUpi ->
        build(bundle, myId, profileUpi)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MemberDetailUiState())

    private fun build(bundle: TripBundle?, me: String?, profileUpi: String): MemberDetailUiState {
        if (bundle == null) return MemberDetailUiState(loading = false, tripMissing = true)
        val member = bundle.member(memberId)
            ?: return MemberDetailUiState(loading = false, memberMissing = true, tripName = bundle.trip.name)
        val byId = bundle.members.associateBy { it.id }

        val expenseRows = ArrayList<MemberExpenseUi>()
        var shareTotal = 0L
        for (expense in bundle.expenses.sortedByDescending { it.date }) {
            val ownPersonal = expense.isPersonal && expense.personalMemberId == memberId
            // Someone else's personal spending has nothing to do with this person.
            if (expense.isPersonal && !ownPersonal) continue
            val splitShare = expense.splitAmong.filter { it.memberId == memberId }.sumOf { it.amountOwed }
            val share = if (ownPersonal && splitShare == 0L) expense.totalAmount else splitShare
            val paid = expense.paidBy.filter { it.memberId == memberId }.sumOf { it.amountPaid }
            if (share == 0L && paid == 0L && !ownPersonal) continue
            shareTotal += share
            val detail = when {
                ownPersonal -> "Personal"
                paid > 0 -> "Paid ${Money.format(paid)}"
                else -> null
            }
            expenseRows += MemberExpenseUi(
                id = expense.id,
                title = expense.description.ifBlank { "Expense" },
                category = expense.category,
                subtitle = listOfNotNull(Dates.shortDate(expense.date), detail).joinToString(" · "),
                share = share,
            )
        }

        val payments = bundle.settlements
            .filter { it.fromMemberId == memberId || it.toMemberId == memberId }
            .sortedByDescending { it.settledAt }
            .map { s ->
                val outgoing = s.fromMemberId == memberId
                val other = byId[if (outgoing) s.toMemberId else s.fromMemberId]
                val otherIsKitty = other?.isKitty == true
                MemberPaymentUi(
                    id = s.id,
                    title = s.describeMove({ byId[it].label() }, me) ?: when {
                        outgoing && otherIsKitty -> "Added to the kitty"
                        outgoing -> "Paid ${other.objectName(me)}"
                        otherIsKitty -> "Paid from the kitty"
                        else -> "Received from ${other.objectName(me)}"
                    },
                    subtitle = Dates.dateTime(s.settledAt),
                    amount = s.amount,
                    upiRef = s.upiRef?.takeIf { it.isNotBlank() },
                    kitty = otherIsKitty || member.isKitty,
                )
            }

        // Positive = they owe me, negative = I owe them (from the simplified payments).
        val net = if (me != null && me != memberId) SettlementEngine.netBetween(me, memberId, bundle.debts) else 0L
        val myUpi = byId[me]?.upiId?.trim()?.takeIf { it.isNotEmpty() } ?: profileUpi.trim().takeIf { it.isNotEmpty() }

        return MemberDetailUiState(
            loading = false,
            tripName = bundle.trip.name,
            memberId = member.id,
            name = if (member.isKitty) "Kitty" else member.cleanName,
            avatarKey = member.avatarKey(),
            displayName = if (member.isKitty) "Kitty" else member.displayName(me),
            isMe = member.id == me,
            isKitty = member.isKitty,
            isManagerRole = member.isManager || member.id == bundle.trip.managerMemberId,
            upiId = member.upiId?.trim()?.takeIf { it.isNotEmpty() },
            balance = bundle.balances[member.id] ?: 0L,
            paid = SpendTotals.amountPaid(bundle.expenses, member.id),
            share = shareTotal,
            owesMe = net.coerceAtLeast(0L),
            iOwe = (-net).coerceAtLeast(0L),
            myUpiId = myUpi,
            expenses = expenseRows,
            payments = payments,
        )
    }
}
