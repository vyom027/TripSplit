package com.ljku.tripsplit.data

import androidx.room.withTransaction
import com.ljku.tripsplit.data.entities.PendingSyncEntity
import com.ljku.tripsplit.domain.ActivityEntry
import com.ljku.tripsplit.domain.ActivityType
import com.ljku.tripsplit.domain.Comment
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.ExpenseRequest
import com.ljku.tripsplit.domain.InviteLinks
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.MemberRole
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.Settlement
import com.ljku.tripsplit.domain.SettlementEngine
import com.ljku.tripsplit.domain.SettlementKind
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.domain.describeMove
import com.ljku.tripsplit.domain.TripIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.UUID

/** Names of the Firestore collections, also used as outbox keys. */
object SyncCollections {
    const val TRIP = "trip"
    const val MEMBERS = "members"
    const val EXPENSES = "expenses"
    const val SETTLEMENTS = "settlements"
    const val REQUESTS = "requests"
    const val COMMENTS = "comments"
    const val ACTIVITY = "activity"

    /** Manager only: make Firestore invites match the local member tokens. docId = tripId. */
    const val INVITES = "invites"

    /** Remove this device's access to a trip it left. docId = tripId. */
    const val ACCESS = "access"
}

/** Something that uploads the outbox. Implemented by the sync engine. */
fun interface SyncScheduler {
    fun requestSync()
}

data class TripBundle(
    val trip: Trip,
    val members: List<Member>,
    val expenses: List<Expense>,
    val settlements: List<Settlement>,
    val requests: List<ExpenseRequest>
) {
    val balances: Map<String, Long> by lazy { SettlementEngine.calculateBalances(members, expenses, settlements) }
    val debts by lazy { SettlementEngine.simplifyDebts(balances) }
    fun member(id: String?): Member? = members.firstOrNull { it.id == id }
}

class RepositoryException(message: String) : Exception(message)

/**
 * Single entry point for reading and changing trip data. Every change is written to Room and
 * queued in the outbox in one transaction, then the sync engine uploads it when online.
 */
class TripRepository(
    private val db: AppDatabase,
    private val prefs: UserPreferences,
    private val scheduler: SyncScheduler
) {
    private val dao = db.tripDao()

    // ------------------------------------------------------------------ reads

    fun observeTrips(): Flow<List<Trip>> =
        combine(dao.observeTrips(), dao.observeAllMembers()) { trips, members ->
            val byTrip = members.groupBy { it.tripId }
            trips.map { it.toDomain(byTrip[it.id].orEmpty().map { m -> m.id }) }
        }

    fun observeTrip(tripId: String): Flow<Trip?> =
        combine(dao.observeTrip(tripId), dao.observeMembers(tripId)) { trip, members ->
            trip?.toDomain(members.map { it.id })
        }

    fun observeTripBundle(tripId: String): Flow<TripBundle?> =
        combine(
            observeTrip(tripId),
            observeMembers(tripId),
            observeExpenses(tripId),
            observeSettlements(tripId),
            observeRequests(tripId)
        ) { trip, members, expenses, settlements, requests ->
            trip?.let { TripBundle(it, members, expenses, settlements, requests) }
        }.distinctUntilChanged()

    fun observeMembers(tripId: String): Flow<List<Member>> =
        dao.observeMembers(tripId).map { list -> list.map { it.toDomain() } }

    fun observeAllMembers(): Flow<List<Member>> =
        dao.observeAllMembers().map { list -> list.map { it.toDomain() } }

    fun observeExpenses(tripId: String): Flow<List<Expense>> =
        dao.observeExpenses(tripId).map { list -> list.map { it.toDomain() } }

    fun observeAllExpenses(): Flow<List<Expense>> =
        dao.observeAllExpenses().map { list -> list.map { it.toDomain() } }

    fun observeExpense(expenseId: String): Flow<Expense?> =
        dao.observeExpense(expenseId).map { it?.toDomain() }

    fun observeSettlements(tripId: String): Flow<List<Settlement>> =
        dao.observeSettlements(tripId).map { list -> list.map { it.toDomain() } }

    fun observeAllSettlements(): Flow<List<Settlement>> =
        dao.observeAllSettlements().map { list -> list.map { it.toDomain() } }

    fun observeRequests(tripId: String): Flow<List<ExpenseRequest>> =
        dao.observeRequests(tripId).map { list -> list.map { it.toDomain() } }

    fun observeRequest(requestId: String): Flow<ExpenseRequest?> =
        dao.observeRequest(requestId).map { it?.toDomain() }

    fun observeComments(expenseId: String): Flow<List<Comment>> =
        dao.observeComments(expenseId).map { list -> list.map { it.toDomain() } }

    fun observeCommentCounts(tripId: String): Flow<Map<String, Int>> =
        dao.observeCommentCounts(tripId).map { list -> list.associate { it.expenseId to it.count } }

    fun observeActivity(tripId: String, limit: Int = 300): Flow<List<ActivityEntry>> =
        dao.observeActivity(tripId, limit).map { list -> list.map { it.toDomain() } }

    /** Number of local changes not yet uploaded. */
    fun observePendingSyncCount(): Flow<Int> = dao.observePendingCount()

    /** Number of local changes to [tripId] not yet uploaded (re-counted whenever the outbox changes). */
    fun observePendingSyncCount(tripId: String): Flow<Int> =
        dao.observePendingCount().map { _ -> dao.getPending().count { row -> row.tripId == tripId } }.distinctUntilChanged()

    suspend fun getTrip(tripId: String): Trip? =
        dao.getTrip(tripId)?.toDomain(dao.getMembers(tripId).map { it.id })

    suspend fun getTrips(): List<Trip> = dao.getTrips().map { it.toDomain() }

    suspend fun getMembers(tripId: String): List<Member> = dao.getMembers(tripId).map { it.toDomain() }

    suspend fun getMember(memberId: String): Member? = dao.getMember(memberId)?.toDomain()

    suspend fun getExpense(expenseId: String): Expense? = dao.getExpense(expenseId)?.toDomain()

    suspend fun getExpenses(tripId: String): List<Expense> = dao.getExpenses(tripId).map { it.toDomain() }

    suspend fun getSettlements(tripId: String): List<Settlement> = dao.getSettlements(tripId).map { it.toDomain() }

    suspend fun getBundle(tripId: String): TripBundle? {
        val trip = getTrip(tripId) ?: return null
        return TripBundle(
            trip = trip,
            members = getMembers(tripId),
            expenses = getExpenses(tripId),
            settlements = getSettlements(tripId),
            requests = dao.getRequests(tripId).map { it.toDomain() }
        )
    }

    // ------------------------------------------------------------- identity

    fun myMemberId(tripId: String): String? = prefs.memberIdFor(tripId)

    fun isManager(tripId: String): Boolean = prefs.isManager(tripId)

    private fun requireManager(tripId: String) {
        if (!isManager(tripId)) throw RepositoryException("Only the trip manager can do this.")
    }

    // ---------------------------------------------------------------- trips

    /**
     * Creates a trip with [members]. [creatorMemberId] must be one of the members; that member
     * becomes the manager and this device is linked to it.
     */
    suspend fun createTrip(trip: Trip, members: List<Member>, creatorMemberId: String) {
        require(members.any { it.id == creatorMemberId }) { "Creator must be a member" }
        val recoveryToken = InviteLinks.newToken()
        val prepared = members.map { member ->
            member.copy(
                tripId = trip.id,
                inviteToken = member.inviteToken.ifBlank { InviteLinks.newToken() },
                role = if (member.id == creatorMemberId) MemberRole.MANAGER else if (member.isKitty) MemberRole.KITTY else MemberRole.MEMBER
            )
        }
        val preparedTrip = trip.copy(
            managerMemberId = creatorMemberId,
            managerRecoveryToken = recoveryToken,
            memberIds = prepared.map { it.id }
        )
        val creator = prepared.first { it.id == creatorMemberId }
        prefs.claim(TripIdentity(trip.id, creatorMemberId, MemberRole.MANAGER, recoveryToken), creator.cleanName, creator.upiId)
        prefs.setAccessRegistered(trip.id, false)
        write(trip.id) {
            dao.upsertTrip(preparedTrip.toEntity())
            dao.upsertMembers(prepared.map { it.toEntity() })
            queue(trip.id, SyncCollections.TRIP, trip.id)
            prepared.forEach { queue(trip.id, SyncCollections.MEMBERS, it.id) }
            queue(trip.id, SyncCollections.INVITES, trip.id)
        }
    }

    /** Saves trip settings and the member list. Removed members' shares are re-split. Manager only. */
    suspend fun updateTrip(trip: Trip, members: List<Member>, removedMemberIds: Set<String> = emptySet()) {
        requireManager(trip.id)
        val existing = dao.getMembers(trip.id).associateBy { it.id }
        val prepared = members.map { member ->
            val old = existing[member.id]
            member.copy(
                tripId = trip.id,
                inviteToken = member.inviteToken.ifBlank { old?.inviteToken?.takeIf { it.isNotBlank() } ?: InviteLinks.newToken() },
                claimedBy = member.claimedBy ?: old?.claimedBy
            )
        }
        val expenses = dao.getExpenses(trip.id).map { it.toDomain() }
        val sanitized = SettlementEngine.sanitizeExpensesAfterMemberRemoval(
            expenses = expenses,
            remainingMemberIds = prepared.filter { !it.isKitty }.map { it.id },
            removedIds = removedMemberIds
        )
        val sanitizedById = sanitized.associateBy { it.id }
        val me = myMemberId(trip.id)
        write(trip.id) {
            dao.upsertTrip(trip.copy(memberIds = prepared.map { it.id }).toEntity())
            removedMemberIds.forEach {
                dao.deleteMember(it)
                queue(trip.id, SyncCollections.MEMBERS, it)
            }
            dao.upsertMembers(prepared.map { it.toEntity() })
            prepared.forEach { queue(trip.id, SyncCollections.MEMBERS, it.id) }
            expenses.forEach { old ->
                val next = sanitizedById[old.id]
                if (next == null) {
                    dao.deleteExpense(old.id)
                    queue(trip.id, SyncCollections.EXPENSES, old.id)
                } else if (next != old) {
                    dao.upsertExpense(next.copy(updatedAt = System.currentTimeMillis()).toEntity())
                    queue(trip.id, SyncCollections.EXPENSES, old.id)
                }
            }
            queue(trip.id, SyncCollections.TRIP, trip.id)
            queue(trip.id, SyncCollections.INVITES, trip.id)
            log(
                trip.id, me,
                if (removedMemberIds.isNotEmpty() || prepared.size != existing.size) ActivityType.MEMBERS_CHANGED else ActivityType.TRIP_UPDATED,
                if (removedMemberIds.isNotEmpty() || prepared.size != existing.size) "Updated the member list" else "Updated trip settings"
            )
        }
    }

    /** Lock, archive or reopen a trip without touching members. Manager only. */
    suspend fun saveTripSettings(trip: Trip) {
        requireManager(trip.id)
        write(trip.id) {
            val current = dao.getTrip(trip.id)
            dao.upsertTrip(trip.toEntity().copy(managerRecoveryToken = current?.managerRecoveryToken ?: trip.managerRecoveryToken))
            queue(trip.id, SyncCollections.TRIP, trip.id)
            log(trip.id, myMemberId(trip.id), ActivityType.TRIP_UPDATED, "Updated trip settings")
        }
    }

    /** Manager: deletes the trip for everyone. Member: leaves the trip on this device. */
    suspend fun deleteOrLeaveTrip(tripId: String) {
        val manager = isManager(tripId)
        db.withTransaction {
            dao.deleteTrip(tripId)
            dao.clearPendingForTrip(tripId)
            val now = System.currentTimeMillis()
            dao.upsertPending(
                listOf(
                    PendingSyncEntity(tripId, if (manager) SyncCollections.TRIP else SyncCollections.ACCESS, tripId, now)
                )
            )
        }
        prefs.forget(tripId)
        scheduler.requestSync()
    }

    /**
     * Removes a trip that no longer syncs (deleted by the manager, or this phone lost access) from this
     * phone only. Nothing is sent to the server: there is nothing this phone is allowed to change there.
     */
    suspend fun removeFromThisPhone(tripId: String) {
        db.withTransaction {
            dao.deleteTrip(tripId)
            dao.clearPendingForTrip(tripId)
        }
        prefs.forget(tripId)
    }

    // ------------------------------------------------------------- expenses

    /** Adds or edits an expense. Manager only (members submit requests instead). */
    suspend fun saveExpense(expense: Expense) {
        requireManager(expense.tripId)
        val existing = dao.getExpense(expense.id)
        val me = myMemberId(expense.tripId)
        val toSave = expense.copy(
            createdBy = existing?.createdBy ?: expense.createdBy ?: me,
            updatedAt = System.currentTimeMillis()
        )
        expense.paidBy.firstOrNull()?.memberId?.let { prefs.setLastPayerId(expense.tripId, it) }
        write(expense.tripId) {
            dao.upsertExpense(toSave.toEntity())
            queue(expense.tripId, SyncCollections.EXPENSES, expense.id)
            log(
                expense.tripId, me,
                if (existing == null) ActivityType.EXPENSE_ADDED else ActivityType.EXPENSE_EDITED,
                "${if (existing == null) "Added" else "Edited"} ${expense.description} · ${Money.format(expense.totalAmount)}",
                expense.id
            )
        }
    }

    /** Deletes an expense and returns it so the UI can offer Undo. Manager only. */
    suspend fun deleteExpense(expenseId: String): Expense? {
        val expense = dao.getExpense(expenseId)?.toDomain() ?: return null
        requireManager(expense.tripId)
        write(expense.tripId) {
            dao.deleteExpense(expenseId)
            queue(expense.tripId, SyncCollections.EXPENSES, expenseId)
            log(
                expense.tripId, myMemberId(expense.tripId), ActivityType.EXPENSE_DELETED,
                "Deleted ${expense.description} · ${Money.format(expense.totalAmount)}", expenseId
            )
        }
        return expense
    }

    suspend fun restoreExpense(expense: Expense) = saveExpense(expense)

    // ---------------------------------------------------------- settlements

    /** Records that [fromMemberId] paid [toMemberId]. Manager only. */
    suspend fun recordSettlement(
        tripId: String,
        fromMemberId: String,
        toMemberId: String,
        amount: Long,
        note: String? = null,
        upiRef: String? = null
    ): Settlement {
        requireManager(tripId)
        val settlement = Settlement(
            id = UUID.randomUUID().toString(),
            tripId = tripId,
            fromMemberId = fromMemberId,
            toMemberId = toMemberId,
            amount = Money.roundToRupee(amount),
            settledAt = System.currentTimeMillis(),
            note = note,
            upiRef = upiRef
        )
        val members = dao.getMembers(tripId).map { it.toDomain() }
        val toKitty = members.firstOrNull { it.id == toMemberId }?.isKitty == true
        write(tripId) {
            dao.upsertSettlement(settlement.toEntity())
            queue(tripId, SyncCollections.SETTLEMENTS, settlement.id)
            log(
                tripId, myMemberId(tripId),
                if (toKitty) ActivityType.KITTY_CONTRIBUTION else ActivityType.SETTLEMENT_RECORDED,
                if (toKitty) "${nameIn(members, fromMemberId)} added ${Money.format(settlement.amount)} to the kitty"
                else "${nameIn(members, fromMemberId)} paid ${nameIn(members, toMemberId)} ${Money.format(settlement.amount)}",
                settlement.id
            )
        }
        return settlement
    }

    /**
     * "Change who pays": [newPayerId] takes over [amount] of what [fromMemberId] owes. One record
     * from the old payer to the new one moves the debt. Manager only.
     */
    suspend fun changeWhoPays(tripId: String, fromMemberId: String, newPayerId: String, amount: Long): Settlement {
        requireManager(tripId)
        val members = dao.getMembers(tripId).map { it.toDomain() }
        requirePerson(members, newPayerId)
        if (newPayerId == fromMemberId) throw RepositoryException("Pick someone else to pay.")
        val settlement = Settlement(
            id = UUID.randomUUID().toString(),
            tripId = tripId,
            fromMemberId = fromMemberId,
            toMemberId = newPayerId,
            amount = Money.roundToRupee(amount),
            settledAt = System.currentTimeMillis(),
            kind = SettlementKind.HANDOVER
        )
        write(tripId) {
            dao.upsertSettlement(settlement.toEntity())
            queue(tripId, SyncCollections.SETTLEMENTS, settlement.id)
            log(tripId, myMemberId(tripId), ActivityType.SETTLEMENT_RECORDED, moveSentence(settlement, members), settlement.id)
        }
        return settlement
    }

    /**
     * Carries [amount] of the old trip's open payment [oldFromId] → [oldToId] into [tripId], where
     * [payerId] now owes [payeeId]. Closes it in the old trip (MOVED_OUT) and opens it here
     * (CARRIED_IN) in one transaction; both halves share a link id. Manager of both trips only.
     * Returns the half in [tripId].
     */
    suspend fun carryOver(
        oldTripId: String,
        oldFromId: String,
        oldToId: String,
        tripId: String,
        payerId: String,
        payeeId: String,
        amount: Long
    ): Settlement {
        requireManager(oldTripId)
        requireManager(tripId)
        if (oldTripId == tripId) throw RepositoryException("Pick a different trip.")
        val oldTrip = dao.getTrip(oldTripId) ?: throw RepositoryException("That trip is no longer on this phone.")
        val trip = dao.getTrip(tripId) ?: throw RepositoryException("This trip is no longer on this phone.")
        val oldMembers = dao.getMembers(oldTripId).map { it.toDomain() }
        val members = dao.getMembers(tripId).map { it.toDomain() }
        requirePerson(members, payerId)
        requirePerson(members, payeeId)
        if (payerId == payeeId) throw RepositoryException("Pick two different people.")
        val now = System.currentTimeMillis()
        val linkId = UUID.randomUUID().toString()
        val rounded = Money.roundToRupee(amount)
        val movedOut = Settlement(
            id = UUID.randomUUID().toString(),
            tripId = oldTripId,
            fromMemberId = oldFromId,
            toMemberId = oldToId,
            amount = rounded,
            settledAt = now,
            kind = SettlementKind.MOVED_OUT,
            linkId = linkId,
            linkedTripName = trip.name
        )
        val carriedIn = Settlement(
            id = UUID.randomUUID().toString(),
            tripId = tripId,
            // "to" owes "from".
            fromMemberId = payeeId,
            toMemberId = payerId,
            amount = rounded,
            settledAt = now,
            kind = SettlementKind.CARRIED_IN,
            linkId = linkId,
            linkedTripName = oldTrip.name
        )
        write(tripId) {
            dao.upsertSettlement(movedOut.toEntity())
            queue(oldTripId, SyncCollections.SETTLEMENTS, movedOut.id)
            log(oldTripId, myMemberId(oldTripId), ActivityType.SETTLEMENT_RECORDED, moveSentence(movedOut, oldMembers), movedOut.id)
            dao.upsertSettlement(carriedIn.toEntity())
            queue(tripId, SyncCollections.SETTLEMENTS, carriedIn.id)
            log(tripId, myMemberId(tripId), ActivityType.SETTLEMENT_RECORDED, moveSentence(carriedIn, members), carriedIn.id)
        }
        return carriedIn
    }

    /** Adds a debt that didn't come from a trip: [payerId] owes [payeeId] [amount]. Manager only. */
    suspend fun addOwedByHand(tripId: String, payerId: String, payeeId: String, amount: Long, note: String?): Settlement {
        requireManager(tripId)
        val members = dao.getMembers(tripId).map { it.toDomain() }
        requirePerson(members, payerId)
        requirePerson(members, payeeId)
        if (payerId == payeeId) throw RepositoryException("Pick two different people.")
        val settlement = Settlement(
            id = UUID.randomUUID().toString(),
            tripId = tripId,
            // "to" owes "from".
            fromMemberId = payeeId,
            toMemberId = payerId,
            amount = Money.roundToRupee(amount),
            settledAt = System.currentTimeMillis(),
            note = note?.trim()?.take(MAX_NOTE_LENGTH)?.ifBlank { null },
            kind = SettlementKind.CARRIED_IN
        )
        write(tripId) {
            dao.upsertSettlement(settlement.toEntity())
            queue(tripId, SyncCollections.SETTLEMENTS, settlement.id)
            log(tripId, myMemberId(tripId), ActivityType.SETTLEMENT_RECORDED, moveSentence(settlement, members), settlement.id)
        }
        return settlement
    }

    /**
     * Removes a recorded payment. For a carry-over the other half goes too (when it is in a trip
     * this phone manages), so the debt is back in the old trip. Returns everything removed, for
     * Undo. Manager only.
     */
    suspend fun undoSettlement(settlementId: String): List<Settlement> {
        val settlement = dao.getSettlement(settlementId)?.toDomain() ?: return emptyList()
        requireManager(settlement.tripId)
        val twins = settlement.linkId
            ?.let { link -> dao.getSettlementsByLink(link).map { it.toDomain() } }
            .orEmpty()
            .filter { it.id != settlement.id && isManager(it.tripId) }
        val removed = listOf(settlement) + twins
        val membersByTrip = removed.map { it.tripId }.distinct().associateWith { id -> dao.getMembers(id).map { it.toDomain() } }
        write(settlement.tripId) {
            removed.forEach { s ->
                val members = membersByTrip.getValue(s.tripId)
                dao.deleteSettlement(s.id)
                queue(s.tripId, SyncCollections.SETTLEMENTS, s.id)
                log(
                    s.tripId, myMemberId(s.tripId), ActivityType.SETTLEMENT_UNDONE,
                    if (s.kind == SettlementKind.PAYMENT) {
                        "Removed payment ${nameIn(members, s.fromMemberId)} → ${nameIn(members, s.toMemberId)} · ${Money.format(s.amount)}"
                    } else {
                        "Removed: ${moveSentence(s, members)}"
                    },
                    s.id
                )
            }
        }
        return removed
    }

    /** Puts back what [undoSettlement] removed. */
    suspend fun restoreSettlements(settlements: List<Settlement>) {
        if (settlements.isEmpty()) return
        settlements.forEach { requireManager(it.tripId) }
        write(settlements.first().tripId) {
            settlements.forEach { s ->
                dao.upsertSettlement(s.toEntity())
                queue(s.tripId, SyncCollections.SETTLEMENTS, s.id)
            }
        }
    }

    // --------------------------------------------------------------- kitty

    /** Turns the kitty on (creating the virtual kitty member) or changes who holds it. Manager only. */
    suspend fun setKittyHolder(tripId: String, holderMemberId: String?) {
        requireManager(tripId)
        val trip = dao.getTrip(tripId) ?: return
        val kittyId = kittyMemberId(tripId)
        write(tripId) {
            if (holderMemberId != null && dao.getMember(kittyId) == null) {
                dao.upsertMembers(listOf(Member(kittyId, tripId, "Kitty", role = MemberRole.KITTY).toEntity()))
                queue(tripId, SyncCollections.MEMBERS, kittyId)
            }
            dao.upsertTrip(trip.copy(kittyHolderId = holderMemberId))
            queue(tripId, SyncCollections.TRIP, tripId)
            log(tripId, myMemberId(tripId), ActivityType.TRIP_UPDATED, if (holderMemberId == null) "Turned off the kitty" else "Updated the kitty")
        }
    }

    /** A member puts money into the kitty. Manager only. */
    suspend fun contributeToKitty(tripId: String, memberId: String, amount: Long, upiRef: String? = null): Settlement =
        recordSettlement(tripId, memberId, kittyMemberId(tripId), amount, note = "Kitty contribution", upiRef = upiRef)

    fun kittyMemberId(tripId: String) = "kitty-$tripId"

    // ------------------------------------------------------------- requests

    /** Any member can ask the manager to add an expense or confirm a payment. */
    suspend fun submitRequest(request: ExpenseRequest) {
        val members = dao.getMembers(request.tripId).map { it.toDomain() }
        write(request.tripId) {
            dao.upsertRequest(request.toEntity())
            queue(request.tripId, SyncCollections.REQUESTS, request.id)
            log(
                request.tripId, request.fromMemberId, ActivityType.REQUEST_SUBMITTED,
                if (request.isSettlement) {
                    "${nameIn(members, request.paidBy.firstOrNull()?.memberId)} says they paid ${nameIn(members, request.splitAmong.firstOrNull()?.memberId)} ${Money.format(request.totalAmount)}"
                } else {
                    "${nameIn(members, request.fromMemberId)} requested ${request.description} · ${Money.format(request.totalAmount)}"
                },
                request.id
            )
        }
    }

    /** Approves a request, optionally with the manager's edits ([edited]). Manager only. */
    suspend fun approveRequest(request: ExpenseRequest, edited: Expense? = null) {
        requireManager(request.tripId)
        val members = dao.getMembers(request.tripId).map { it.toDomain() }
        val me = myMemberId(request.tripId)
        write(request.tripId) {
            if (request.isSettlement) {
                val from = request.paidBy.firstOrNull()?.memberId
                val to = request.splitAmong.firstOrNull()?.memberId
                if (from != null && to != null) {
                    val settlement = Settlement(
                        id = UUID.randomUUID().toString(),
                        tripId = request.tripId,
                        fromMemberId = from,
                        toMemberId = to,
                        amount = Money.roundToRupee(request.totalAmount),
                        settledAt = System.currentTimeMillis(),
                        note = request.notes,
                        upiRef = request.receiptUri
                    )
                    dao.upsertSettlement(settlement.toEntity())
                    queue(request.tripId, SyncCollections.SETTLEMENTS, settlement.id)
                }
            } else {
                val expense = (edited ?: request.toExpense()).copy(
                    createdBy = request.fromMemberId,
                    updatedAt = System.currentTimeMillis()
                )
                dao.upsertExpense(expense.toEntity())
                queue(request.tripId, SyncCollections.EXPENSES, expense.id)
            }
            dao.deleteRequest(request.id)
            queue(request.tripId, SyncCollections.REQUESTS, request.id)
            log(
                request.tripId, me, ActivityType.REQUEST_APPROVED,
                "Approved ${nameIn(members, request.fromMemberId)}'s request: ${request.description} · ${Money.format(request.totalAmount)}",
                request.id
            )
        }
    }

    /** Rejects a request. Manager, or the member who sent it (to withdraw it). */
    suspend fun rejectRequest(request: ExpenseRequest) {
        val me = myMemberId(request.tripId)
        if (!isManager(request.tripId) && me != request.fromMemberId) {
            throw RepositoryException("Only the trip manager can reject requests.")
        }
        val members = dao.getMembers(request.tripId).map { it.toDomain() }
        write(request.tripId) {
            dao.deleteRequest(request.id)
            queue(request.tripId, SyncCollections.REQUESTS, request.id)
            log(
                request.tripId, me, ActivityType.REQUEST_REJECTED,
                if (me == request.fromMemberId) "Withdrew a request: ${request.description}"
                else "Declined ${nameIn(members, request.fromMemberId)}'s request: ${request.description}",
                request.id
            )
        }
    }

    // -------------------------------------------------------------- comments

    suspend fun addComment(tripId: String, expenseId: String, text: String): Comment? {
        val me = myMemberId(tripId) ?: return null
        val trimmed = text.trim().take(500)
        if (trimmed.isEmpty()) return null
        val comment = Comment(UUID.randomUUID().toString(), tripId, expenseId, me, trimmed, System.currentTimeMillis())
        val expense = dao.getExpense(expenseId)
        write(tripId) {
            dao.upsertComment(comment.toEntity())
            queue(tripId, SyncCollections.COMMENTS, comment.id)
            log(tripId, me, ActivityType.COMMENT_ADDED, "Commented on ${expense?.description ?: "an expense"}: \"${trimmed.take(60)}\"", expenseId)
        }
        return comment
    }

    /** Deletes a comment. Its author or the manager. */
    suspend fun deleteComment(commentId: String) {
        val comment = dao.getComment(commentId) ?: return
        if (comment.memberId != myMemberId(comment.tripId) && !isManager(comment.tripId)) {
            throw RepositoryException("You can only delete your own comments.")
        }
        write(comment.tripId) {
            dao.deleteComment(commentId)
            queue(comment.tripId, SyncCollections.COMMENTS, commentId)
        }
    }

    // --------------------------------------------------------------- members

    /** Updates a member's UPI ID. The manager can edit anyone; members only themselves. */
    suspend fun updateMemberUpi(memberId: String, upiId: String?) {
        val member = dao.getMember(memberId)?.toDomain()
            ?: throw RepositoryException("This person is no longer in the trip, so their UPI ID can't be changed.")
        if (!isManager(member.tripId) && myMemberId(member.tripId) != memberId) {
            throw RepositoryException("You can only change your own UPI ID.")
        }
        write(member.tripId) {
            dao.upsertMembers(listOf(member.copy(upiId = upiId?.trim()?.ifBlank { null }).toEntity()))
            queue(member.tripId, SyncCollections.MEMBERS, memberId)
        }
    }

    /** Sets the profile UPI ID and copies it to "me" in every trip. */
    suspend fun updateMyUpiEverywhere(upiId: String) {
        prefs.setUpiId(upiId)
        prefs.identities.value.forEach { (tripId, identity) ->
            val member = dao.getMember(identity.memberId) ?: return@forEach
            if (member.upiId != upiId.trim()) {
                write(tripId) {
                    dao.upsertMembers(listOf(member.copy(upiId = upiId.trim().ifBlank { null })))
                    queue(tripId, SyncCollections.MEMBERS, member.id)
                }
            }
        }
    }

    /** Gives a member a fresh invite link; the old link stops working and the claim is reset. Manager only. */
    suspend fun regenerateInvite(memberId: String): Member? {
        val member = dao.getMember(memberId)?.toDomain() ?: return null
        requireManager(member.tripId)
        val updated = member.copy(inviteToken = InviteLinks.newToken(), claimedBy = null)
        write(member.tripId) {
            dao.upsertMembers(listOf(updated.toEntity()))
            queue(member.tripId, SyncCollections.MEMBERS, memberId)
            queue(member.tripId, SyncCollections.INVITES, member.tripId)
        }
        return updated
    }

    /** New manager recovery link; the old one stops working. Manager only. */
    suspend fun regenerateManagerRecovery(tripId: String): String? {
        requireManager(tripId)
        val trip = dao.getTrip(tripId) ?: return null
        val token = InviteLinks.newToken()
        write(tripId) {
            dao.upsertTrip(trip.copy(managerRecoveryToken = token))
            queue(tripId, SyncCollections.INVITES, tripId)
        }
        val identity = prefs.identityFor(tripId)
        if (identity != null) prefs.claim(identity.copy(token = token))
        return token
    }

    /** Local lookup used when a link for a trip already on this device is opened. */
    suspend fun findByInviteToken(token: String): Pair<Trip, Member>? {
        dao.getMemberByInviteToken(token)?.let { member ->
            val trip = dao.getTrip(member.tripId) ?: return null
            return trip.toDomain() to member.toDomain()
        }
        dao.getTripByRecoveryToken(token)?.let { trip ->
            val manager = dao.getMembers(trip.id).firstOrNull { it.id == trip.managerMemberId } ?: return null
            return trip.toDomain() to manager.toDomain().copy(role = MemberRole.MANAGER)
        }
        return null
    }

    // ------------------------------------------------------------- migration

    /**
     * Runs once per install, at app start before any sync: forgets identities whose trip is not in
     * Room. Version 1 deleted trips on this phone only and kept their identities, and the trips
     * still exist online, so the first pull would download them again. Fresh installs have no
     * identities, so this does nothing there. It must not run again later: creating or joining a
     * trip saves the identity before the trip row, and a join can finish before the trip downloads,
     * so the flag is set after the first run whatever it found.
     */
    suspend fun forgetIdentitiesWithoutLocalTrip() {
        if (prefs.isOrphanIdentityCleanupDone()) return
        val localTripIds = dao.getTrips().mapTo(HashSet()) { it.id }
        prefs.identities.value.keys
            .filter { it !in localTripIds }
            .forEach { prefs.forget(it) }
        prefs.setOrphanIdentityCleanupDone()
    }

    /**
     * Trips managed on this device that were created by version 1 of the app: upload them once in
     * full so invite tokens move into /invites and the manager's access gets registered.
     */
    suspend fun queueLegacyMigration() {
        val now = System.currentTimeMillis()
        prefs.identities.value.values.filter { it.role == MemberRole.MANAGER }.forEach { identity ->
            val tripId = identity.tripId
            if (prefs.isLegacyMigrated(tripId)) return@forEach
            val trip = dao.getTrip(tripId) ?: return@forEach
            val members = dao.getMembers(tripId)
            // Version 1 phones may hold a different token than the trip's recovery token, which is the one the
            // rules accept for registering; the phone and the trip must use the same one.
            val tripToken = trip.managerRecoveryToken?.takeIf { it.isNotBlank() } ?: identity.token.ifBlank { InviteLinks.newToken() }
            db.withTransaction {
                if (trip.managerRecoveryToken != tripToken) {
                    dao.upsertTrip(trip.copy(managerRecoveryToken = tripToken))
                }
                val patched = members.map { if (it.inviteToken.isBlank()) it.copy(inviteToken = InviteLinks.newToken()) else it }
                dao.upsertMembers(patched)
                dao.upsertPending(
                    listOf(PendingSyncEntity(tripId, SyncCollections.TRIP, tripId, now)) +
                        patched.map { PendingSyncEntity(tripId, SyncCollections.MEMBERS, it.id, now) } +
                        PendingSyncEntity(tripId, SyncCollections.INVITES, tripId, now)
                )
            }
            if (identity.token != tripToken) prefs.claim(identity.copy(token = tripToken))
            prefs.setLegacyMigrated(tripId)
        }
        scheduler.requestSync()
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun write(tripId: String, block: suspend WriteScope.() -> Unit) {
        val scope = WriteScope()
        db.withTransaction {
            scope.block()
            dao.upsertPending(scope.pending)
            scope.activity.forEach { dao.upsertActivity(it.toEntity()) }
            // Each entry's own trip: a carry-over writes to two trips in one transaction.
            dao.upsertPending(scope.activity.map { PendingSyncEntity(it.tripId, SyncCollections.ACTIVITY, it.id, System.currentTimeMillis()) })
        }
        scheduler.requestSync()
    }

    private inner class WriteScope {
        val pending = mutableListOf<PendingSyncEntity>()
        val activity = mutableListOf<ActivityEntry>()

        fun queue(tripId: String, collection: String, docId: String) {
            pending += PendingSyncEntity(tripId, collection, docId, System.currentTimeMillis())
        }

        fun log(tripId: String, memberId: String?, type: ActivityType, message: String, refId: String? = null) {
            activity += ActivityEntry(UUID.randomUUID().toString(), tripId, memberId, type, message, refId, System.currentTimeMillis())
        }
    }

    private fun nameIn(members: List<Member>, id: String?): String =
        members.firstOrNull { it.id == id }?.cleanName ?: "Someone"

    /** Activity sentence for a carry-over or change of payer, e.g. "K pays instead of Devang · ₹500". */
    private fun moveSentence(settlement: Settlement, members: List<Member>): String {
        val text = settlement.describeMove({ nameIn(members, it) })
            ?: "${nameIn(members, settlement.fromMemberId)} paid ${nameIn(members, settlement.toMemberId)}"
        return "$text · ${Money.format(settlement.amount)}"
    }

    /** A real person in the trip (not the kitty), so a debt can be put on them. */
    private fun requirePerson(members: List<Member>, memberId: String) {
        val member = members.firstOrNull { it.id == memberId }
        if (member == null || member.isKitty) throw RepositoryException("That person isn't in this trip anymore.")
    }

    private companion object {
        const val MAX_NOTE_LENGTH = 60
    }
}
