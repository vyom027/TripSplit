package com.ljku.tripsplit.sync

import com.ljku.tripsplit.domain.ActivityEntry
import com.ljku.tripsplit.domain.ActivityType
import com.ljku.tripsplit.domain.Comment
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.ExpenseItem
import com.ljku.tripsplit.domain.ExpenseRequest
import com.ljku.tripsplit.domain.ExpenseRequestStatus
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.MemberRole
import com.ljku.tripsplit.domain.PaidShare
import com.ljku.tripsplit.domain.Settlement
import com.ljku.tripsplit.domain.SettlementKind
import com.ljku.tripsplit.domain.SplitMode
import com.ljku.tripsplit.domain.SplitShare
import com.ljku.tripsplit.domain.Trip

/*
 * Firestore document <-> domain mapping. Field names match what version 1 of the app wrote,
 * so old documents still read correctly. Secrets (invite tokens, the manager recovery token)
 * are never written to trip or member documents; they live in /invites/{token}.
 */

internal fun Trip.toFirestore(createdByUid: String?): Map<String, Any?> = buildMap {
    put("name", name)
    put("createdAt", createdAt)
    put("startDate", startDate)
    put("endDate", endDate)
    put("budget", budget)
    put("accentColor", accentColor)
    put("managerMemberId", managerMemberId)
    put("locked", locked)
    put("archived", archived)
    put("unlocked", unlocked)
    put("categoryBudgets", categoryBudgets)
    put("kittyHolderId", kittyHolderId)
    put("updatedAt", System.currentTimeMillis())
    if (createdByUid != null) put("createdBy", createdByUid)
}

internal fun Member.toFirestore(): Map<String, Any?> = mapOf(
    "tripId" to tripId,
    "name" to name,
    "upiId" to upiId,
    "role" to role.name,
    "claimedBy" to claimedBy
)

internal fun Expense.toFirestore(): Map<String, Any?> = mapOf(
    "description" to description,
    "totalAmount" to totalAmount,
    "date" to date,
    "paidBy" to paidBy.map { mapOf("memberId" to it.memberId, "amountPaid" to it.amountPaid) },
    "splitAmong" to splitAmong.map { mapOf("memberId" to it.memberId, "amountOwed" to it.amountOwed) },
    "splitMode" to splitMode.name,
    "category" to category,
    "notes" to notes,
    "isPersonal" to isPersonal,
    "personalMemberId" to personalMemberId,
    "items" to items.map { mapOf("name" to it.name, "amount" to it.amount, "memberIds" to it.memberIds) },
    "extraAmount" to extraAmount,
    "createdBy" to createdBy,
    "updatedAt" to updatedAt
)

internal fun Settlement.toFirestore(): Map<String, Any?> = mapOf(
    "fromMemberId" to fromMemberId,
    "toMemberId" to toMemberId,
    "amount" to amount,
    "settledAt" to settledAt,
    "note" to note,
    "upiRef" to upiRef,
    "kind" to kind.name,
    "linkId" to linkId,
    "linkedTripName" to linkedTripName
)

internal fun ExpenseRequest.toFirestore(): Map<String, Any?> = mapOf(
    "fromMemberId" to fromMemberId,
    "description" to description,
    "totalAmount" to totalAmount,
    "date" to date,
    "paidBy" to paidBy.map { mapOf("memberId" to it.memberId, "amountPaid" to it.amountPaid) },
    "splitAmong" to splitAmong.map { mapOf("memberId" to it.memberId, "amountOwed" to it.amountOwed) },
    "splitMode" to splitMode.name,
    "category" to category,
    "notes" to notes,
    "isPersonal" to isPersonal,
    "personalMemberId" to personalMemberId,
    "receiptUri" to receiptUri,
    "status" to status.name,
    "createdAt" to createdAt,
    "items" to items.map { mapOf("name" to it.name, "amount" to it.amount, "memberIds" to it.memberIds) },
    "extraAmount" to extraAmount
)

internal fun Comment.toFirestore(): Map<String, Any?> = mapOf(
    "expenseId" to expenseId,
    "memberId" to memberId,
    "text" to text,
    "createdAt" to createdAt
)

internal fun ActivityEntry.toFirestore(): Map<String, Any?> = mapOf(
    "memberId" to memberId,
    "type" to type.name,
    "message" to message,
    "refId" to refId,
    "createdAt" to createdAt
)

private fun Map<String, Any?>.long(key: String): Long? = (this[key] as? Number)?.toLong()
private fun Map<String, Any?>.string(key: String): String? = this[key] as? String
private fun Map<String, Any?>.bool(key: String): Boolean = this[key] as? Boolean ?: false

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.maps(key: String): List<Map<String, Any?>> =
    (this[key] as? List<*>).orEmpty().mapNotNull { it as? Map<String, Any?> }

private fun Map<String, Any?>.items(): List<ExpenseItem> = maps("items").map { item ->
    ExpenseItem(
        name = item.string("name") ?: "",
        amount = item.long("amount") ?: 0L,
        memberIds = (item["memberIds"] as? List<*>).orEmpty().filterIsInstance<String>()
    )
}

internal fun Map<String, Any?>.toTrip(id: String): Trip {
    @Suppress("UNCHECKED_CAST")
    val budgets = (this["categoryBudgets"] as? Map<String, Any?>)
        ?.mapNotNull { (k, v) -> (v as? Number)?.toLong()?.let { k to it } }
        ?.toMap() ?: emptyMap()
    return Trip(
        id = id,
        name = string("name") ?: "",
        createdAt = long("createdAt") ?: 0L,
        memberIds = emptyList(),
        startDate = long("startDate"),
        endDate = long("endDate"),
        budget = long("budget"),
        accentColor = long("accentColor")?.toInt(),
        managerMemberId = string("managerMemberId"),
        // Only legacy documents still carry this; new ones keep it in /invites.
        managerRecoveryToken = string("managerRecoveryToken"),
        locked = bool("locked"),
        archived = bool("archived"),
        unlocked = bool("unlocked"),
        categoryBudgets = budgets,
        kittyHolderId = string("kittyHolderId")
    )
}

internal fun Map<String, Any?>.toMember(id: String, tripId: String) = Member(
    id = id,
    tripId = string("tripId") ?: tripId,
    name = string("name") ?: "",
    upiId = string("upiId"),
    inviteToken = string("inviteToken") ?: "",
    role = runCatching { MemberRole.valueOf(string("role") ?: "MEMBER") }.getOrDefault(MemberRole.MEMBER),
    claimedBy = string("claimedBy")
)

internal fun Map<String, Any?>.toExpense(id: String, tripId: String) = Expense(
    id = id,
    tripId = tripId,
    description = string("description") ?: "",
    totalAmount = long("totalAmount") ?: 0L,
    date = long("date") ?: 0L,
    paidBy = maps("paidBy").map { PaidShare(it.string("memberId") ?: "", it.long("amountPaid") ?: 0L) },
    splitAmong = maps("splitAmong").map { SplitShare(it.string("memberId") ?: "", it.long("amountOwed") ?: 0L) },
    splitMode = runCatching { SplitMode.valueOf(string("splitMode") ?: "EQUAL") }.getOrDefault(SplitMode.EQUAL),
    category = string("category") ?: "Other",
    notes = string("notes"),
    isPersonal = bool("isPersonal"),
    personalMemberId = string("personalMemberId"),
    items = items(),
    extraAmount = long("extraAmount") ?: 0L,
    createdBy = string("createdBy"),
    updatedAt = long("updatedAt") ?: 0L
)

internal fun Map<String, Any?>.toSettlement(id: String, tripId: String) = Settlement(
    id = id,
    tripId = tripId,
    fromMemberId = string("fromMemberId") ?: "",
    toMemberId = string("toMemberId") ?: "",
    amount = long("amount") ?: 0L,
    settledAt = long("settledAt") ?: 0L,
    note = string("note"),
    upiRef = string("upiRef"),
    kind = SettlementKind.parse(string("kind")),
    linkId = string("linkId"),
    linkedTripName = string("linkedTripName")
)

internal fun Map<String, Any?>.toRequest(id: String, tripId: String) = ExpenseRequest(
    id = id,
    tripId = tripId,
    fromMemberId = string("fromMemberId") ?: "",
    description = string("description") ?: "",
    totalAmount = long("totalAmount") ?: 0L,
    date = long("date") ?: 0L,
    paidBy = maps("paidBy").map { PaidShare(it.string("memberId") ?: "", it.long("amountPaid") ?: 0L) },
    splitAmong = maps("splitAmong").map { SplitShare(it.string("memberId") ?: "", it.long("amountOwed") ?: 0L) },
    splitMode = runCatching { SplitMode.valueOf(string("splitMode") ?: "EQUAL") }.getOrDefault(SplitMode.EQUAL),
    category = string("category") ?: "Other",
    notes = string("notes"),
    isPersonal = bool("isPersonal"),
    personalMemberId = string("personalMemberId"),
    receiptUri = string("receiptUri"),
    status = runCatching { ExpenseRequestStatus.valueOf(string("status") ?: "PENDING") }.getOrDefault(ExpenseRequestStatus.PENDING),
    createdAt = long("createdAt") ?: 0L,
    items = items(),
    extraAmount = long("extraAmount") ?: 0L
)

internal fun Map<String, Any?>.toComment(id: String, tripId: String) = Comment(
    id = id,
    tripId = tripId,
    expenseId = string("expenseId") ?: "",
    memberId = string("memberId") ?: "",
    text = string("text") ?: "",
    createdAt = long("createdAt") ?: 0L
)

internal fun Map<String, Any?>.toActivity(id: String, tripId: String) = ActivityEntry(
    id = id,
    tripId = tripId,
    memberId = string("memberId"),
    type = runCatching { ActivityType.valueOf(string("type") ?: "") }.getOrDefault(ActivityType.TRIP_UPDATED),
    message = string("message") ?: "",
    refId = string("refId"),
    createdAt = long("createdAt") ?: 0L
)
