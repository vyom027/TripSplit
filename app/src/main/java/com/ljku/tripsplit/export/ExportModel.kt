package com.ljku.tripsplit.export

import com.ljku.tripsplit.data.TripBundle
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.SpendTotals
import com.ljku.tripsplit.domain.Transaction
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.ui.common.Dates

/** Everything the CSV, PDF and image exports show, computed once from a [TripBundle]. */
internal class ExportModel(bundle: TripBundle) {
    val trip: Trip = bundle.trip
    val members: List<Member> = bundle.members
    private val byId: Map<String, Member> = members.associateBy { it.id }

    /** Oldest first, so exports read like a diary of the trip. */
    val expenses: List<Expense> = bundle.expenses.sortedWith(compareBy<Expense>({ it.date }, { it.description }))
    val groupTotal: Long = SpendTotals.group(bundle.expenses)
    val personalTotal: Long = SpendTotals.personal(bundle.expenses)
    val debts: List<Transaction> = bundle.debts
    val dateRange: String? = Dates.pickerRange(trip.startDate, trip.endDate)
    val peopleCount: Int = members.count { !it.isKitty }

    /** People first (in member order), then the kitty when the trip has one. */
    val balanceRows: List<BalanceRow> = run {
        val group = bundle.expenses.filter { !it.isPersonal }
        val paid = HashMap<String, Long>()
        val share = HashMap<String, Long>()
        for (expense in group) {
            expense.paidBy.forEach { paid[it.memberId] = (paid[it.memberId] ?: 0L) + it.amountPaid }
            expense.splitAmong.forEach { share[it.memberId] = (share[it.memberId] ?: 0L) + it.amountOwed }
        }
        (members.filter { !it.isKitty } + members.filter { it.isKitty }).map { member ->
            BalanceRow(
                name = nameOf(member),
                isKitty = member.isKitty,
                paid = paid[member.id] ?: 0L,
                share = share[member.id] ?: 0L,
                balance = bundle.balances[member.id] ?: 0L
            )
        }
    }

    fun name(memberId: String?): String = byId[memberId]?.let(::nameOf) ?: "Someone"

    fun paidByText(expense: Expense): String =
        if (expense.paidBy.size == 1) {
            name(expense.paidBy.first().memberId)
        } else {
            expense.paidBy.joinToString("; ") { "${name(it.memberId)}: ${Money.format(it.amountPaid)}" }
        }

    fun splitText(expense: Expense): String =
        expense.splitAmong.joinToString("; ") { "${name(it.memberId)}: ${Money.format(it.amountOwed)}" }

    private fun nameOf(member: Member): String =
        if (member.isKitty) "Kitty" else member.cleanName.ifBlank { "Someone" }
}

internal data class BalanceRow(
    val name: String,
    val isKitty: Boolean,
    val paid: Long,
    val share: Long,
    val balance: Long
)

/** "Gets back ₹500", "Owes ₹200" or "Settled" — the same words the app uses. */
internal fun balanceStatus(balance: Long): String = when {
    Money.isSettled(balance) -> "Settled"
    balance > 0 -> "Gets back ${Money.format(balance)}"
    else -> "Owes ${Money.format(-balance)}"
}
