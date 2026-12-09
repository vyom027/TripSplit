package com.ljku.tripsplit.data.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ljku.tripsplit.domain.ExpenseItem
import com.ljku.tripsplit.domain.PaidShare
import com.ljku.tripsplit.domain.SplitShare

@Entity(tableName = "trips")
data class TripEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val startDate: Long? = null,
    val endDate: Long? = null,
    val budget: Long? = null,
    val accentColor: Int? = null,
    val managerMemberId: String? = null,
    val managerRecoveryToken: String? = null,
    val locked: Boolean = false,
    val archived: Boolean = false,
    val unlocked: Boolean = false,
    val categoryBudgets: Map<String, Long> = emptyMap(),
    val kittyHolderId: String? = null
)

@Entity(
    tableName = "members",
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tripId"), Index("inviteToken")]
)
data class MemberEntity(
    @PrimaryKey val id: String,
    val tripId: String,
    val name: String,
    val upiId: String? = null,
    val inviteToken: String = "",
    val role: String = "MEMBER",
    val claimedBy: String? = null
)

@Entity(
    tableName = "expenses",
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tripId")]
)
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val tripId: String,
    val description: String,
    val totalAmount: Long,
    val date: Long,
    val paidBy: List<PaidShare>,
    val splitAmong: List<SplitShare>,
    val splitMode: String = "EQUAL",
    val category: String = "Other",
    val notes: String? = null,
    val isPersonal: Boolean = false,
    val personalMemberId: String? = null,
    val items: List<ExpenseItem> = emptyList(),
    val extraAmount: Long = 0,
    val createdBy: String? = null,
    val updatedAt: Long = 0
)

@Entity(
    tableName = "settlements",
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tripId")]
)
data class SettlementEntity(
    @PrimaryKey val id: String,
    val tripId: String,
    val fromMemberId: String,
    val toMemberId: String,
    val amount: Long,
    val settledAt: Long,
    val note: String? = null,
    val upiRef: String? = null,
    val kind: String = "PAYMENT",
    val linkId: String? = null,
    val linkedTripName: String? = null
)

@Entity(
    tableName = "expense_requests",
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tripId"), Index("status")]
)
data class ExpenseRequestEntity(
    @PrimaryKey val id: String,
    val tripId: String,
    val fromMemberId: String,
    val description: String,
    val totalAmount: Long,
    val date: Long,
    val paidBy: List<PaidShare>,
    val splitAmong: List<SplitShare>,
    val splitMode: String = "EQUAL",
    val category: String = "Other",
    val notes: String? = null,
    val isPersonal: Boolean = false,
    val personalMemberId: String? = null,
    val receiptUri: String? = null,
    val status: String = "PENDING",
    val createdAt: Long = System.currentTimeMillis(),
    val items: List<ExpenseItem> = emptyList(),
    val extraAmount: Long = 0
)

@Entity(
    tableName = "comments",
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tripId"), Index("expenseId")]
)
data class CommentEntity(
    @PrimaryKey val id: String,
    val tripId: String,
    val expenseId: String,
    val memberId: String,
    val text: String,
    val createdAt: Long
)

@Entity(
    tableName = "activity",
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tripId"), Index("createdAt")]
)
data class ActivityEntity(
    @PrimaryKey val id: String,
    val tripId: String,
    val memberId: String?,
    val type: String,
    val message: String,
    val refId: String?,
    val createdAt: Long
)

/**
 * Outbox of local changes that still have to reach Firestore. A row only says "this document
 * changed"; when flushing, the current local row is uploaded, or the remote document is deleted
 * if the local row no longer exists. No foreign key: the outbox must survive a trip deletion.
 */
@Entity(tableName = "pending_sync", primaryKeys = ["collection", "docId"])
data class PendingSyncEntity(
    val tripId: String,
    /** "trip", "members", "expenses", "settlements", "requests", "comments", "activity". */
    val collection: String,
    val docId: String,
    val queuedAt: Long
)
