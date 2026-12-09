package com.ljku.tripsplit.data.daos

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.ljku.tripsplit.data.entities.ActivityEntity
import com.ljku.tripsplit.data.entities.CommentEntity
import com.ljku.tripsplit.data.entities.ExpenseEntity
import com.ljku.tripsplit.data.entities.ExpenseRequestEntity
import com.ljku.tripsplit.data.entities.MemberEntity
import com.ljku.tripsplit.data.entities.PendingSyncEntity
import com.ljku.tripsplit.data.entities.SettlementEntity
import com.ljku.tripsplit.data.entities.TripEntity
import kotlinx.coroutines.flow.Flow

@Dao
abstract class TripDao {
    // ---- Upserts ----
    @Upsert abstract suspend fun upsertTrip(trip: TripEntity)
    @Upsert abstract suspend fun upsertMembers(members: List<MemberEntity>)
    @Upsert abstract suspend fun upsertExpense(expense: ExpenseEntity)
    @Upsert abstract suspend fun upsertExpenses(expenses: List<ExpenseEntity>)
    @Upsert abstract suspend fun upsertSettlement(settlement: SettlementEntity)
    @Upsert abstract suspend fun upsertSettlements(settlements: List<SettlementEntity>)
    @Upsert abstract suspend fun upsertRequest(request: ExpenseRequestEntity)
    @Upsert abstract suspend fun upsertRequests(requests: List<ExpenseRequestEntity>)
    @Upsert abstract suspend fun upsertComment(comment: CommentEntity)
    @Upsert abstract suspend fun upsertComments(comments: List<CommentEntity>)
    @Upsert abstract suspend fun upsertActivity(entry: ActivityEntity)
    @Upsert abstract suspend fun upsertActivities(entries: List<ActivityEntity>)
    @Upsert abstract suspend fun upsertPending(pending: List<PendingSyncEntity>)

    // ---- Trips ----
    @Query("SELECT * FROM trips ORDER BY createdAt DESC")
    abstract fun observeTrips(): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips ORDER BY createdAt DESC")
    abstract suspend fun getTrips(): List<TripEntity>

    @Query("SELECT * FROM trips WHERE id = :tripId")
    abstract fun observeTrip(tripId: String): Flow<TripEntity?>

    @Query("SELECT * FROM trips WHERE id = :tripId")
    abstract suspend fun getTrip(tripId: String): TripEntity?

    @Query("DELETE FROM trips WHERE id = :tripId")
    abstract suspend fun deleteTrip(tripId: String)

    // ---- Members ----
    @Query("SELECT * FROM members ORDER BY name COLLATE NOCASE ASC")
    abstract fun observeAllMembers(): Flow<List<MemberEntity>>

    @Query("SELECT * FROM members WHERE tripId = :tripId ORDER BY name COLLATE NOCASE ASC")
    abstract fun observeMembers(tripId: String): Flow<List<MemberEntity>>

    @Query("SELECT * FROM members WHERE tripId = :tripId ORDER BY name COLLATE NOCASE ASC")
    abstract suspend fun getMembers(tripId: String): List<MemberEntity>

    @Query("SELECT * FROM members WHERE id = :memberId LIMIT 1")
    abstract suspend fun getMember(memberId: String): MemberEntity?

    @Query("SELECT * FROM members WHERE inviteToken = :token AND inviteToken != '' LIMIT 1")
    abstract suspend fun getMemberByInviteToken(token: String): MemberEntity?

    @Query("SELECT * FROM trips WHERE managerRecoveryToken = :token LIMIT 1")
    abstract suspend fun getTripByRecoveryToken(token: String): TripEntity?

    @Query("DELETE FROM members WHERE id = :memberId")
    abstract suspend fun deleteMember(memberId: String)

    // ---- Expenses ----
    @Query("SELECT * FROM expenses ORDER BY date DESC")
    abstract fun observeAllExpenses(): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE tripId = :tripId ORDER BY date DESC")
    abstract fun observeExpenses(tripId: String): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE tripId = :tripId ORDER BY date DESC")
    abstract suspend fun getExpenses(tripId: String): List<ExpenseEntity>

    @Query("SELECT * FROM expenses WHERE id = :expenseId")
    abstract fun observeExpense(expenseId: String): Flow<ExpenseEntity?>

    @Query("SELECT * FROM expenses WHERE id = :expenseId")
    abstract suspend fun getExpense(expenseId: String): ExpenseEntity?

    @Query("DELETE FROM expenses WHERE id = :expenseId")
    abstract suspend fun deleteExpense(expenseId: String)

    // ---- Settlements ----
    @Query("SELECT * FROM settlements ORDER BY settledAt DESC")
    abstract fun observeAllSettlements(): Flow<List<SettlementEntity>>

    @Query("SELECT * FROM settlements WHERE tripId = :tripId ORDER BY settledAt DESC")
    abstract fun observeSettlements(tripId: String): Flow<List<SettlementEntity>>

    @Query("SELECT * FROM settlements WHERE tripId = :tripId ORDER BY settledAt DESC")
    abstract suspend fun getSettlements(tripId: String): List<SettlementEntity>

    @Query("SELECT * FROM settlements WHERE id = :id")
    abstract suspend fun getSettlement(id: String): SettlementEntity?

    @Query("DELETE FROM settlements WHERE id = :settlementId")
    abstract suspend fun deleteSettlement(settlementId: String)

    /** Both halves of one carry-over, across trips. */
    @Query("SELECT * FROM settlements WHERE linkId = :linkId")
    abstract suspend fun getSettlementsByLink(linkId: String): List<SettlementEntity>

    // ---- Requests ----
    @Query("SELECT * FROM expense_requests WHERE tripId = :tripId ORDER BY createdAt DESC")
    abstract fun observeRequests(tripId: String): Flow<List<ExpenseRequestEntity>>

    @Query("SELECT * FROM expense_requests WHERE tripId = :tripId ORDER BY createdAt DESC")
    abstract suspend fun getRequests(tripId: String): List<ExpenseRequestEntity>

    @Query("SELECT * FROM expense_requests WHERE id = :requestId")
    abstract fun observeRequest(requestId: String): Flow<ExpenseRequestEntity?>

    @Query("SELECT * FROM expense_requests WHERE id = :requestId")
    abstract suspend fun getRequest(requestId: String): ExpenseRequestEntity?

    @Query("DELETE FROM expense_requests WHERE id = :requestId")
    abstract suspend fun deleteRequest(requestId: String)

    // ---- Comments ----
    @Query("SELECT * FROM comments WHERE expenseId = :expenseId ORDER BY createdAt ASC")
    abstract fun observeComments(expenseId: String): Flow<List<CommentEntity>>

    @Query("SELECT * FROM comments WHERE tripId = :tripId")
    abstract suspend fun getComments(tripId: String): List<CommentEntity>

    @Query("SELECT * FROM comments WHERE id = :id")
    abstract suspend fun getComment(id: String): CommentEntity?

    @Query("SELECT expenseId, COUNT(*) AS count FROM comments WHERE tripId = :tripId GROUP BY expenseId")
    abstract fun observeCommentCounts(tripId: String): Flow<List<CommentCount>>

    @Query("DELETE FROM comments WHERE id = :id")
    abstract suspend fun deleteComment(id: String)

    // ---- Activity ----
    @Query("SELECT * FROM activity WHERE tripId = :tripId ORDER BY createdAt DESC LIMIT :limit")
    abstract fun observeActivity(tripId: String, limit: Int): Flow<List<ActivityEntity>>

    @Query("SELECT * FROM activity WHERE tripId = :tripId")
    abstract suspend fun getActivity(tripId: String): List<ActivityEntity>

    @Query("SELECT * FROM activity WHERE id = :id")
    abstract suspend fun getActivityEntry(id: String): ActivityEntity?

    @Query("SELECT * FROM activity WHERE createdAt > :since ORDER BY createdAt ASC")
    abstract suspend fun getActivitySince(since: Long): List<ActivityEntity>

    @Query("DELETE FROM activity WHERE id = :id")
    abstract suspend fun deleteActivity(id: String)

    // ---- Outbox ----
    @Query("SELECT * FROM pending_sync ORDER BY queuedAt ASC")
    abstract suspend fun getPending(): List<PendingSyncEntity>

    @Query("SELECT docId FROM pending_sync WHERE collection = :collection")
    abstract suspend fun getPendingIds(collection: String): List<String>

    @Query("SELECT COUNT(*) FROM pending_sync")
    abstract fun observePendingCount(): Flow<Int>

    @Query("DELETE FROM pending_sync WHERE collection = :collection AND docId = :docId AND queuedAt <= :queuedAt")
    abstract suspend fun clearPending(collection: String, docId: String, queuedAt: Long)

    @Query("DELETE FROM pending_sync WHERE tripId = :tripId")
    abstract suspend fun clearPendingForTrip(tripId: String)
}

data class CommentCount(val expenseId: String, val count: Int)
