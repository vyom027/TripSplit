package com.ljku.tripsplit.data

import com.ljku.tripsplit.data.entities.ActivityEntity
import com.ljku.tripsplit.data.entities.CommentEntity
import com.ljku.tripsplit.data.entities.ExpenseEntity
import com.ljku.tripsplit.data.entities.ExpenseRequestEntity
import com.ljku.tripsplit.data.entities.MemberEntity
import com.ljku.tripsplit.data.entities.SettlementEntity
import com.ljku.tripsplit.data.entities.TripEntity
import com.ljku.tripsplit.domain.ActivityEntry
import com.ljku.tripsplit.domain.ActivityType
import com.ljku.tripsplit.domain.Comment
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.ExpenseRequest
import com.ljku.tripsplit.domain.ExpenseRequestStatus
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.MemberRole
import com.ljku.tripsplit.domain.Settlement
import com.ljku.tripsplit.domain.SettlementKind
import com.ljku.tripsplit.domain.SplitMode
import com.ljku.tripsplit.domain.Trip

internal fun TripEntity.toDomain(memberIds: List<String> = emptyList()) = Trip(
    id = id,
    name = name,
    createdAt = createdAt,
    memberIds = memberIds,
    startDate = startDate,
    endDate = endDate,
    budget = budget,
    accentColor = accentColor,
    managerMemberId = managerMemberId,
    managerRecoveryToken = managerRecoveryToken,
    locked = locked,
    archived = archived,
    unlocked = unlocked,
    categoryBudgets = categoryBudgets,
    kittyHolderId = kittyHolderId
)

internal fun Trip.toEntity() = TripEntity(
    id = id,
    name = name,
    createdAt = createdAt,
    startDate = startDate,
    endDate = endDate,
    budget = budget,
    accentColor = accentColor,
    managerMemberId = managerMemberId,
    managerRecoveryToken = managerRecoveryToken,
    locked = locked,
    archived = archived,
    unlocked = unlocked,
    categoryBudgets = categoryBudgets,
    kittyHolderId = kittyHolderId
)

internal fun MemberEntity.toDomain() = Member(
    id = id,
    tripId = tripId,
    name = name,
    upiId = upiId,
    inviteToken = inviteToken,
    role = runCatching { MemberRole.valueOf(role) }.getOrDefault(MemberRole.MEMBER),
    claimedBy = claimedBy
)

internal fun Member.toEntity() = MemberEntity(
    id = id,
    tripId = tripId,
    name = name,
    upiId = upiId,
    inviteToken = inviteToken,
    role = role.name,
    claimedBy = claimedBy
)

internal fun ExpenseEntity.toDomain() = Expense(
    id = id,
    tripId = tripId,
    description = description,
    totalAmount = totalAmount,
    date = date,
    paidBy = paidBy,
    splitAmong = splitAmong,
    splitMode = runCatching { SplitMode.valueOf(splitMode) }.getOrDefault(SplitMode.EQUAL),
    category = category,
    notes = notes,
    isPersonal = isPersonal,
    personalMemberId = personalMemberId,
    items = items,
    extraAmount = extraAmount,
    createdBy = createdBy,
    updatedAt = updatedAt
)

internal fun Expense.toEntity() = ExpenseEntity(
    id = id,
    tripId = tripId,
    description = description,
    totalAmount = totalAmount,
    date = date,
    paidBy = paidBy,
    splitAmong = splitAmong,
    splitMode = splitMode.name,
    category = category,
    notes = notes,
    isPersonal = isPersonal,
    personalMemberId = personalMemberId,
    items = items,
    extraAmount = extraAmount,
    createdBy = createdBy,
    updatedAt = updatedAt
)

internal fun SettlementEntity.toDomain() = Settlement(
    id = id,
    tripId = tripId,
    fromMemberId = fromMemberId,
    toMemberId = toMemberId,
    amount = amount,
    settledAt = settledAt,
    note = note,
    upiRef = upiRef,
    kind = SettlementKind.parse(kind),
    linkId = linkId,
    linkedTripName = linkedTripName
)

internal fun Settlement.toEntity() = SettlementEntity(
    id = id,
    tripId = tripId,
    fromMemberId = fromMemberId,
    toMemberId = toMemberId,
    amount = amount,
    settledAt = settledAt,
    note = note,
    upiRef = upiRef,
    kind = kind.name,
    linkId = linkId,
    linkedTripName = linkedTripName
)

internal fun ExpenseRequestEntity.toDomain() = ExpenseRequest(
    id = id,
    tripId = tripId,
    fromMemberId = fromMemberId,
    description = description,
    totalAmount = totalAmount,
    date = date,
    paidBy = paidBy,
    splitAmong = splitAmong,
    splitMode = runCatching { SplitMode.valueOf(splitMode) }.getOrDefault(SplitMode.EQUAL),
    category = category,
    notes = notes,
    isPersonal = isPersonal,
    personalMemberId = personalMemberId,
    receiptUri = receiptUri,
    status = runCatching { ExpenseRequestStatus.valueOf(status) }.getOrDefault(ExpenseRequestStatus.PENDING),
    createdAt = createdAt,
    items = items,
    extraAmount = extraAmount
)

internal fun ExpenseRequest.toEntity() = ExpenseRequestEntity(
    id = id,
    tripId = tripId,
    fromMemberId = fromMemberId,
    description = description,
    totalAmount = totalAmount,
    date = date,
    paidBy = paidBy,
    splitAmong = splitAmong,
    splitMode = splitMode.name,
    category = category,
    notes = notes,
    isPersonal = isPersonal,
    personalMemberId = personalMemberId,
    receiptUri = receiptUri,
    status = status.name,
    createdAt = createdAt,
    items = items,
    extraAmount = extraAmount
)

internal fun CommentEntity.toDomain() = Comment(id, tripId, expenseId, memberId, text, createdAt)

internal fun Comment.toEntity() = CommentEntity(id, tripId, expenseId, memberId, text, createdAt)

internal fun ActivityEntity.toDomain() = ActivityEntry(
    id = id,
    tripId = tripId,
    memberId = memberId,
    type = runCatching { ActivityType.valueOf(type) }.getOrDefault(ActivityType.TRIP_UPDATED),
    message = message,
    refId = refId,
    createdAt = createdAt
)

internal fun ActivityEntry.toEntity() = ActivityEntity(id, tripId, memberId, type.name, message, refId, createdAt)
