package com.ljku.tripsplit.domain

/**
 * One sentence, without the amount, for a payment record that moves a debt instead of paying it:
 * "K pays instead of Devang", "Devang's payment to you moved to Manali", "K owes you · from Goa".
 * [nameOf] gives a member's name; the member [me] is written as "you". Plain payments return null,
 * so each screen keeps its own wording for them.
 */
fun Settlement.describeMove(nameOf: (String) -> String, me: String? = null): String? {
    fun subject(id: String) = if (id == me) "You" else nameOf(id)
    fun obj(id: String) = if (id == me) "you" else nameOf(id)
    fun owner(id: String) = if (id == me) "Your" else "${nameOf(id)}'s"
    val otherTrip = linkedTripName?.takeIf { it.isNotBlank() }
    return when (kind) {
        SettlementKind.PAYMENT -> null
        // "to" took over what "from" owed.
        SettlementKind.HANDOVER ->
            "${subject(toMemberId)} ${if (toMemberId == me) "pay" else "pays"} instead of ${obj(fromMemberId)}"
        SettlementKind.MOVED_OUT ->
            "${owner(fromMemberId)} payment to ${obj(toMemberId)} moved to ${otherTrip ?: "another trip"}"
        // "to" owes "from".
        SettlementKind.CARRIED_IN -> {
            val origin = otherTrip?.let { "from $it" } ?: note?.takeIf { it.isNotBlank() } ?: "added by hand"
            "${subject(toMemberId)} ${if (toMemberId == me) "owe" else "owes"} ${obj(fromMemberId)} · $origin"
        }
    }
}

/**
 * The line under "Your balance" saying what of [me]'s [balance] came from or went to other
 * trips: "₹167 brought in from test", "Includes ₹467 brought in from test, Goa",
 * "₹300 added by hand", "₹167 moved to New". Null when nothing of [me]'s was carried.
 * "Changing who pays" stays inside the trip, so it isn't mentioned here.
 */
fun carryOverNote(settlements: List<Settlement>, me: String, balance: Long): String? {
    // What came in: +amount when someone owes me, -amount when I owe.
    val carriedIn = settlements.filter { it.kind == SettlementKind.CARRIED_IN && (it.fromMemberId == me || it.toMemberId == me) }
    val inNet = carriedIn.sumOf { if (it.fromMemberId == me) it.amount else -it.amount }
    val inPart = if (carriedIn.isEmpty() || inNet == 0L) {
        null
    } else {
        val trips = carriedIn.mapNotNull { it.linkedTripName?.takeIf { name -> name.isNotBlank() } }.distinct()
        val byHand = carriedIn.any { it.linkedTripName.isNullOrBlank() }
        val amount = Money.format(kotlin.math.abs(inNet))
        val text = when {
            trips.isEmpty() -> "$amount added by hand"
            !byHand -> "$amount brought in from ${namesList(trips)}"
            else -> "$amount brought in from ${namesList(trips + "by hand")}"
        }
        // Only part of the balance when the trip's own expenses or payments add to it.
        if (inNet == balance) text else "Includes ${text.replaceFirstChar { it.lowercase() }}"
    }

    val movedOut = settlements.filter { it.kind == SettlementKind.MOVED_OUT && (it.fromMemberId == me || it.toMemberId == me) }
    val outPart = if (movedOut.isEmpty()) {
        null
    } else {
        val trips = movedOut.map { it.linkedTripName?.takeIf { name -> name.isNotBlank() } ?: "another trip" }.distinct()
        "${Money.format(movedOut.sumOf { it.amount })} moved to ${namesList(trips)}"
    }

    return listOfNotNull(inPart, outPart).joinToString(" · ").ifEmpty { null }
}

/** "test", "test, Goa", or "test and 2 more". */
private fun namesList(names: List<String>): String = when {
    names.size <= 2 -> names.joinToString(", ")
    else -> "${names.first()} and ${names.size - 1} more"
}
