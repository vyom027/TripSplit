package com.ljku.tripsplit.domain

import kotlinx.serialization.Serializable

enum class SplitMode {
    EQUAL,
    EXACT,
    PERCENTAGE,
    SHARES,
    ITEMIZED,
    PERSONAL
}

enum class MemberRole {
    MANAGER,
    MEMBER,

    /** Virtual member that represents the trip's common pool of money (the "kitty"). */
    KITTY
}

enum class ExpenseRequestStatus {
    PENDING,
    APPROVED,
    REJECTED
}

enum class ActivityType {
    EXPENSE_ADDED,
    EXPENSE_EDITED,
    EXPENSE_DELETED,
    SETTLEMENT_RECORDED,
    SETTLEMENT_UNDONE,
    REQUEST_SUBMITTED,
    REQUEST_APPROVED,
    REQUEST_REJECTED,
    MEMBER_JOINED,
    MEMBERS_CHANGED,
    TRIP_UPDATED,
    COMMENT_ADDED,
    KITTY_CONTRIBUTION
}

const val SETTLEMENT_CATEGORY = "Settlement"

data class Trip(
    val id: String,
    val name: String,
    val createdAt: Long,
    val memberIds: List<String>,
    val startDate: Long? = null,
    val endDate: Long? = null,
    val budget: Long? = null,
    val accentColor: Int? = null,
    val managerMemberId: String? = null,
    /** Only known on the manager's device. */
    val managerRecoveryToken: String? = null,
    val locked: Boolean = false,
    val archived: Boolean = false,
    val unlocked: Boolean = false,
    val categoryBudgets: Map<String, Long> = emptyMap(),
    /** Member who physically holds the kitty money; null when the trip has no kitty. */
    val kittyHolderId: String? = null
) {
    /** endDate is the last day of the trip, so it locks only after that whole day has passed. */
    fun isEffectivelyLocked(now: Long = System.currentTimeMillis()): Boolean {
        if (archived || locked) return true
        val ended = endDate != null && endOfDay(endDate) < now
        return ended && !unlocked
    }

    fun hasEnded(now: Long = System.currentTimeMillis()): Boolean =
        endDate != null && endOfDay(endDate) < now

    val hasKitty: Boolean get() = kittyHolderId != null

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** Dates are stored as UTC midnight (from the date picker); treat the end as the end of that day plus a timezone margin. */
        fun endOfDay(dateMillis: Long): Long = dateMillis + DAY_MS + 14L * 60 * 60 * 1000
    }
}

data class Member(
    val id: String,
    val tripId: String,
    val name: String,
    val upiId: String? = null,
    /** Personal invite token. Only known on the manager's device. */
    val inviteToken: String = "",
    val role: MemberRole = MemberRole.MEMBER,
    /** Anonymous auth uid of the device that claimed this member (used to recognise the same friend across trips). */
    val claimedBy: String? = null
) {
    val isKitty: Boolean get() = role == MemberRole.KITTY
    val isManager: Boolean get() = role == MemberRole.MANAGER

    /** Name without any legacy "(You)" suffix. */
    val cleanName: String get() = name.replace(YOU_SUFFIX, "").trim()

    fun displayName(currentMemberId: String?): String =
        if (currentMemberId != null && id == currentMemberId) "$cleanName (you)" else cleanName

    companion object {
        private val YOU_SUFFIX = Regex("\\s*\\([Yy]ou\\)$")
    }
}

fun List<Member>.nameOf(memberId: String?, currentMemberId: String? = null, fallback: String = "Someone"): String {
    if (memberId == null) return fallback
    return firstOrNull { it.id == memberId }?.displayName(currentMemberId) ?: fallback
}

data class Expense(
    val id: String,
    val tripId: String,
    val description: String,
    val totalAmount: Long,
    val date: Long,
    val paidBy: List<PaidShare>,
    val splitAmong: List<SplitShare>,
    val splitMode: SplitMode = SplitMode.EQUAL,
    val category: String = "Other",
    val notes: String? = null,
    val isPersonal: Boolean = false,
    val personalMemberId: String? = null,
    val items: List<ExpenseItem> = emptyList(),
    /** Tax / tip / service charge added on top of itemized items, shared in proportion to each person's items. */
    val extraAmount: Long = 0,
    val createdBy: String? = null,
    val updatedAt: Long = 0
)

@Serializable
data class PaidShare(
    val memberId: String,
    val amountPaid: Long
)

@Serializable
data class SplitShare(
    val memberId: String,
    val amountOwed: Long
)

@Serializable
data class ExpenseItem(
    val name: String,
    /** Paise, always a whole number of rupees. */
    val amount: Long,
    val memberIds: List<String>
)

/**
 * What a payment record stands for. Every kind moves balances the same way (the "from" balance
 * goes up, the "to" balance goes down), so only the wording differs.
 */
enum class SettlementKind {
    /** Money that was actually paid. */
    PAYMENT,

    /** "Change who pays": "to" now owes what "from" owed. */
    HANDOVER,

    /** Old trip: what "from" owed "to" was carried into another trip. */
    MOVED_OUT,

    /** "to" owes "from": carried in from another trip, or added by hand. */
    CARRIED_IN;

    companion object {
        /** Records from older app versions have no kind: they are plain payments. */
        fun parse(raw: String?): SettlementKind = entries.firstOrNull { it.name == raw } ?: PAYMENT
    }
}

data class Settlement(
    val id: String,
    val tripId: String,
    val fromMemberId: String,
    val toMemberId: String,
    val amount: Long,
    val settledAt: Long,
    val note: String? = null,
    /** UPI transaction reference when the payment came back from a UPI app. */
    val upiRef: String? = null,
    val kind: SettlementKind = SettlementKind.PAYMENT,
    /** Same id on the MOVED_OUT and CARRIED_IN halves of one carry-over. */
    val linkId: String? = null,
    /** The other trip's name, kept as text: friends may not have that trip on their phone. */
    val linkedTripName: String? = null
)

data class Transaction(
    val fromMemberId: String,
    val toMemberId: String,
    val amount: Long
)

data class ExpenseRequest(
    val id: String,
    val tripId: String,
    val fromMemberId: String,
    val description: String,
    val totalAmount: Long,
    val date: Long,
    val paidBy: List<PaidShare>,
    val splitAmong: List<SplitShare>,
    val splitMode: SplitMode = SplitMode.EQUAL,
    val category: String = "Other",
    val notes: String? = null,
    val isPersonal: Boolean = false,
    val personalMemberId: String? = null,
    val receiptUri: String? = null,
    val status: ExpenseRequestStatus = ExpenseRequestStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    val items: List<ExpenseItem> = emptyList(),
    val extraAmount: Long = 0
) {
    val isSettlement: Boolean get() = category == SETTLEMENT_CATEGORY

    fun toExpense(): Expense = Expense(
        id = id,
        tripId = tripId,
        description = description,
        totalAmount = totalAmount,
        date = date,
        paidBy = paidBy,
        splitAmong = splitAmong,
        splitMode = splitMode,
        category = category,
        notes = notes,
        isPersonal = isPersonal,
        personalMemberId = personalMemberId,
        items = items,
        extraAmount = extraAmount,
        createdBy = fromMemberId,
        updatedAt = System.currentTimeMillis()
    )
}

fun Expense.toRequest(fromMemberId: String) = ExpenseRequest(
    id = id,
    tripId = tripId,
    fromMemberId = fromMemberId,
    description = description,
    totalAmount = totalAmount,
    date = date,
    paidBy = paidBy,
    splitAmong = splitAmong,
    splitMode = splitMode,
    category = category,
    notes = notes,
    isPersonal = isPersonal,
    personalMemberId = personalMemberId,
    items = items,
    extraAmount = extraAmount
)

data class Comment(
    val id: String,
    val tripId: String,
    val expenseId: String,
    val memberId: String,
    val text: String,
    val createdAt: Long
)

data class ActivityEntry(
    val id: String,
    val tripId: String,
    /** Member who did the action (null when unknown). */
    val memberId: String?,
    val type: ActivityType,
    /** Human readable sentence, e.g. "Added Dinner · ₹1,200". */
    val message: String,
    /** Id of the expense / settlement / request the entry is about. */
    val refId: String? = null,
    val createdAt: Long
)

data class TripIdentity(
    val tripId: String,
    val memberId: String,
    val role: MemberRole,
    val token: String
)
