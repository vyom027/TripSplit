package com.ljku.tripsplit.domain

import kotlin.math.abs
import kotlin.math.min

/**
 * All split builders work in whole rupees and return paise (rupees * 100), so every share is a
 * whole number of rupees and the shares always add up exactly to the (whole-rupee) total.
 */
object SettlementEngine {

    fun calculateBalances(
        members: List<Member>,
        expenses: List<Expense>,
        settlements: List<Settlement> = emptyList()
    ): Map<String, Long> {
        val balances = mutableMapOf<String, Long>()
        members.forEach { balances[it.id] = 0L }

        for (expense in expenses) {
            if (expense.isPersonal) continue
            for (paid in expense.paidBy) {
                balances[paid.memberId] = (balances[paid.memberId] ?: 0L) + paid.amountPaid
            }
            for (split in expense.splitAmong) {
                balances[split.memberId] = (balances[split.memberId] ?: 0L) - split.amountOwed
            }
        }

        for (settlement in settlements) {
            balances[settlement.fromMemberId] = (balances[settlement.fromMemberId] ?: 0L) + settlement.amount
            balances[settlement.toMemberId] = (balances[settlement.toMemberId] ?: 0L) - settlement.amount
        }

        return normalizeBalances(balances)
    }

    /**
     * Rounds balances to whole rupees so they still add up to zero. Data from the first version of
     * the app can hold stray paise, e.g. +₹1.50, −₹0.75, −₹0.75: treating each balance under a
     * rupee as settled on its own suggested no payment while A still showed ₹2 owed. Largest
     * remainder instead: every balance goes down to the rupee below it, then the rupees still
     * missing go to the balances with the most paise left over (debts first on a tie, so an even
     * 50 paise each way settles to zero).
     *
     * Only paise move, so whole-rupee balances come back unchanged, and whenever the stored amounts
     * are off by less than a rupee in total the result adds up to exactly zero. Displayed balances
     * ([calculateBalances]), [simplifyDebts] and [isAllSettled] all go through this, so they agree.
     */
    fun normalizeBalances(balances: Map<String, Long>): Map<String, Long> {
        if (balances.values.all { it % Money.PAISE_PER_RUPEE == 0L }) return balances
        val floors = LinkedHashMap<String, Long>(balances.size)
        val leftover = HashMap<String, Long>(balances.size)
        for ((id, paise) in balances) {
            floors[id] = paise.floorDiv(Money.PAISE_PER_RUPEE)
            leftover[id] = paise.mod(Money.PAISE_PER_RUPEE)
        }
        val candidates = balances.keys
            .filter { leftover.getValue(it) > 0L }
            .sortedWith(
                compareByDescending<String> { leftover.getValue(it) }
                    .thenBy { if (balances.getValue(it) < 0L) 0 else 1 }
                    .thenBy { it },
            )
        val roundUp = (-floors.values.sum()).coerceIn(0L, candidates.size.toLong()).toInt()
        candidates.take(roundUp).forEach { floors[it] = floors.getValue(it) + 1 }
        return floors.mapValues { Money.fromRupees(it.value) }
    }

    /**
     * Greedy debt simplification: largest debtor pays largest creditor. Produces at most n-1
     * transfers. Balances are normalised to whole rupees first, so every transfer is a whole number
     * of rupees and no transfers means everyone is settled.
     */
    fun simplifyDebts(balances: Map<String, Long>): List<Transaction> {
        val open = normalizeBalances(balances).filterValues { it != 0L }
        val creditors = open
            .map { (id, b) -> id to Money.toRupees(b) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .toMutableList()
        val debtors = open
            .map { (id, b) -> id to Money.toRupees(b) }
            .filter { it.second < 0 }
            .sortedBy { it.second }
            .toMutableList()

        val transactions = mutableListOf<Transaction>()
        var c = 0
        var d = 0
        while (c < creditors.size && d < debtors.size) {
            val creditor = creditors[c]
            val debtor = debtors[d]
            val amount = min(creditor.second, -debtor.second)
            if (amount > 0) {
                transactions.add(Transaction(debtor.first, creditor.first, Money.fromRupees(amount)))
            }
            creditors[c] = creditor.copy(second = creditor.second - amount)
            debtors[d] = debtor.copy(second = debtor.second + amount)
            if (creditors[c].second == 0L) c++
            if (debtors[d].second == 0L) d++
        }
        return transactions
    }

    fun isAllSettled(balances: Map<String, Long>): Boolean = normalizeBalances(balances).values.all { it == 0L }

    fun buildEqualSplits(totalPaise: Long, memberIds: List<String>): List<SplitShare> {
        if (memberIds.isEmpty() || totalPaise <= 0) return emptyList()
        val weights = memberIds.distinct().associateWith { 1L }
        return distribute(Money.toRupees(totalPaise), weights, memberIds.distinct())
    }

    /** Percentages may be fractional; they are used as weights, so they don't have to add up to exactly 100. */
    fun buildPercentageSplits(totalPaise: Long, percentages: Map<String, Double>): List<SplitShare> {
        if (totalPaise <= 0) return emptyList()
        val weights = percentages.filter { it.value > 0 }.mapValues { (it.value * 1000).toLong() }
        if (weights.isEmpty()) return emptyList()
        return distribute(Money.toRupees(totalPaise), weights, weights.keys.toList())
    }

    fun buildShareSplits(totalPaise: Long, shares: Map<String, Int>): List<SplitShare> {
        if (totalPaise <= 0) return emptyList()
        val weights = shares.filter { it.value > 0 }.mapValues { it.value.toLong() }
        if (weights.isEmpty()) return emptyList()
        return distribute(Money.toRupees(totalPaise), weights, weights.keys.toList())
    }

    /**
     * Itemized bill: each item is shared equally by the people on it, then the extra amount
     * (tax / tip / service charge) is shared in proportion to each person's item subtotal.
     */
    fun buildItemizedSplits(items: List<ExpenseItem>, extraPaise: Long): List<SplitShare> {
        val owed = linkedMapOf<String, Long>()
        for (item in items) {
            if (item.amount <= 0 || item.memberIds.isEmpty()) continue
            val ids = item.memberIds.distinct()
            distribute(Money.toRupees(item.amount), ids.associateWith { 1L }, ids).forEach { share ->
                owed[share.memberId] = (owed[share.memberId] ?: 0L) + share.amountOwed
            }
        }
        val extraRupees = Money.toRupees(extraPaise)
        if (extraRupees > 0 && owed.isNotEmpty()) {
            val weights = owed.mapValues { it.value.coerceAtLeast(1L) }
            distribute(extraRupees, weights, owed.keys.toList()).forEach { share ->
                owed[share.memberId] = (owed[share.memberId] ?: 0L) + share.amountOwed
            }
        }
        return owed.filter { it.value > 0 }.map { SplitShare(it.key, it.value) }
    }

    fun itemizedTotal(items: List<ExpenseItem>, extraPaise: Long): Long =
        items.sumOf { Money.roundToRupee(it.amount) } + Money.roundToRupee(extraPaise)

    /**
     * Version 1 stored shares with paise (₹129.60 each of ₹648). Rounding each row on its own
     * would show rows that don't add up to the total, so stray paise are spread by largest
     * remainder instead. [me] wins ties, so your own row matches the rounded "You lent" and
     * "Your share" amounts elsewhere. Whole-rupee shares come back unchanged.
     */
    fun displayShares(shares: List<Pair<String, Long>>, me: String?): List<Pair<String, Long>> {
        if (shares.all { it.second % Money.PAISE_PER_RUPEE == 0L }) return shares
        val ids = shares.map { it.first }
        if (ids.toSet().size != ids.size) return shares
        val totalRupees = Money.toRupees(shares.sumOf { it.second })
        val rounded = distribute(totalRupees, shares.toMap(), ids.sortedBy { it != me })
            .associate { it.memberId to it.amountOwed }
        return shares.mapNotNull { (id, _) -> rounded[id]?.let { id to it } }
    }

    /**
     * Largest-remainder distribution of [totalRupees] by [weights], in the given [order].
     * Returns paise. Shares always add up to exactly totalRupees * 100.
     */
    fun distribute(totalRupees: Long, weights: Map<String, Long>, order: List<String>): List<SplitShare> {
        val ids = order.filter { (weights[it] ?: 0L) > 0 }
        if (totalRupees <= 0 || ids.isEmpty()) return emptyList()
        val weightSum = ids.sumOf { weights.getValue(it) }.toDouble()
        val exact = ids.map { id -> id to totalRupees * (weights.getValue(id) / weightSum) }
        val base = exact.map { (id, value) -> id to value.toLong() }.toMutableList()
        var remainder = totalRupees - base.sumOf { it.second }
        val byFraction = exact.indices.sortedByDescending { exact[it].second - exact[it].second.toLong() }
        var i = 0
        while (remainder > 0 && byFraction.isNotEmpty()) {
            val index = byFraction[i % byFraction.size]
            base[index] = base[index].first to base[index].second + 1
            remainder--
            i++
        }
        return base.filter { it.second > 0 }.map { SplitShare(it.first, Money.fromRupees(it.second)) }
    }

    /**
     * After removing members, drop their shares and re-split what is left so every expense still
     * adds up. Expenses that only involved removed members are dropped.
     */
    fun sanitizeExpensesAfterMemberRemoval(
        expenses: List<Expense>,
        remainingMemberIds: List<String>,
        removedIds: Set<String>
    ): List<Expense> {
        if (removedIds.isEmpty()) return expenses
        return expenses.mapNotNull { expense ->
            if (expense.isPersonal && expense.personalMemberId in removedIds) return@mapNotNull null
            if (remainingMemberIds.isEmpty()) return@mapNotNull null
            val paid = expense.paidBy.filter { it.memberId !in removedIds }
            val split = expense.splitAmong.filter { it.memberId !in removedIds }
            val nextPaid = if (paid.sumOf { it.amountPaid } == expense.totalAmount) paid
            else listOf(PaidShare((paid.firstOrNull()?.memberId ?: remainingMemberIds.first()), expense.totalAmount))
            val nextSplit = when {
                expense.isPersonal -> expense.splitAmong
                split.isNotEmpty() && split.sumOf { it.amountOwed } == expense.totalAmount -> split
                split.isNotEmpty() -> buildEqualSplits(expense.totalAmount, split.map { it.memberId })
                else -> buildEqualSplits(expense.totalAmount, remainingMemberIds)
            }
            val nextItems = expense.items.mapNotNull { item ->
                val ids = item.memberIds.filter { it !in removedIds }
                if (ids.isEmpty()) null else item.copy(memberIds = ids)
            }
            expense.copy(paidBy = nextPaid, splitAmong = nextSplit, items = nextItems)
        }
    }

    /** Net amount between two people from a list of simplified transfers. Positive = [other] owes [me]. */
    fun netBetween(me: String, other: String, transactions: List<Transaction>): Long =
        transactions.sumOf { tx ->
            when {
                tx.fromMemberId == other && tx.toMemberId == me -> tx.amount
                tx.fromMemberId == me && tx.toMemberId == other -> -tx.amount
                else -> 0L
            }
        }

    /** True when the split adds up to the total and every share is a whole number of rupees. */
    fun isValidSplit(totalPaise: Long, splits: List<SplitShare>): Boolean =
        splits.isNotEmpty() && splits.sumOf { it.amountOwed } == totalPaise &&
            splits.all { it.amountOwed >= 0 && abs(it.amountOwed) % Money.PAISE_PER_RUPEE == 0L }
}
