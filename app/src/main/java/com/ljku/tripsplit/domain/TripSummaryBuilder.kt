package com.ljku.tripsplit.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object TripSummaryBuilder {

  private const val DATE_PATTERN = "MMM dd, yyyy"

  fun buildShareText(
    trip: Trip,
    members: List<Member>,
    expenses: List<Expense>,
    settlements: List<Settlement>
  ): String {
    // Made per call: the phone's language can change while the app runs, and SimpleDateFormat
    // isn't thread-safe. Trip dates are date-picker values (UTC midnight), so they are formatted
    // in UTC to keep the same calendar day everywhere; settlement times are real local moments.
    val locale = Locale.getDefault()
    val dateFormat = SimpleDateFormat(DATE_PATTERN, locale)
    val tripDateFormat = SimpleDateFormat(DATE_PATTERN, locale).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val balances = SettlementEngine.calculateBalances(members, expenses, settlements)
    val pending = SettlementEngine.simplifyDebts(balances)
    val totalSpent = SpendTotals.group(expenses)
    val personalSpent = SpendTotals.personal(expenses)

    val builder = StringBuilder()
    builder.appendLine("TripSplit summary")
    builder.appendLine("Trip: ${trip.name}")
    if (trip.startDate != null || trip.endDate != null) {
      val start = trip.startDate?.let { tripDateFormat.format(Date(it)) } ?: "—"
      val end = trip.endDate?.let { tripDateFormat.format(Date(it)) } ?: "—"
      builder.appendLine("Dates: $start → $end")
    }
    builder.appendLine("Group spent: ${format(totalSpent)}")
    if (personalSpent > 0) builder.appendLine("Personal spent: ${format(personalSpent)}")
    builder.appendLine()

    if (expenses.isEmpty()) {
      builder.appendLine("No expenses recorded yet.")
    } else {
      builder.appendLine("Expenses:")
      expenses.sortedByDescending { it.date }.forEach { expense ->
        val payers = expense.paidBy.joinToString(", ") { paid ->
          val name = members.nameFor(paid.memberId)
          "$name ${format(paid.amountPaid)}"
        }
        builder.appendLine("• ${expense.description} — ${format(expense.totalAmount)} ($payers)")
      }
      builder.appendLine()
    }

    builder.appendLine("Balances:")
    members.forEach { member ->
      val balance = balances[member.id] ?: 0L
      val label = when {
        Money.isSettled(balance) -> "settled"
        balance > 0 -> "gets back ${format(balance)}"
        balance < 0 -> "owes ${format(-balance)}"
        else -> "settled"
      }
      builder.appendLine("• ${member.cleanName}: $label")
    }
    builder.appendLine()

    if (pending.isEmpty()) {
      builder.appendLine("Everyone is settled up.")
    } else {
      builder.appendLine("Who owes who:")
      pending.forEach { tx ->
        builder.appendLine(
          "• ${members.nameFor(tx.fromMemberId)} pays ${members.nameFor(tx.toMemberId)} ${format(tx.amount)}"
        )
      }
    }

    if (settlements.isNotEmpty()) {
      builder.appendLine()
      builder.appendLine("Settlement history:")
      settlements.sortedByDescending { it.settledAt }.forEach { settlement ->
        builder.appendLine(
          "• ${dateFormat.format(Date(settlement.settledAt))}: " +
            (settlement.describeMove({ members.nameFor(it) })?.let { "$it · " }
              ?: "${members.nameFor(settlement.fromMemberId)} → ${members.nameFor(settlement.toMemberId)} ") +
            format(settlement.amount)
        )
      }
    }

    return builder.toString().trim()
  }

  private fun format(paise: Long): String = Money.format(paise)

  private fun List<Member>.nameFor(memberId: String): String =
    find { it.id == memberId }?.cleanName ?: "Someone"
}
