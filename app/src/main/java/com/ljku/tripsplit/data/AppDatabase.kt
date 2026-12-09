package com.ljku.tripsplit.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.ljku.tripsplit.data.daos.TripDao
import com.ljku.tripsplit.data.entities.ActivityEntity
import com.ljku.tripsplit.data.entities.CommentEntity
import com.ljku.tripsplit.data.entities.ExpenseEntity
import com.ljku.tripsplit.data.entities.ExpenseRequestEntity
import com.ljku.tripsplit.data.entities.MemberEntity
import com.ljku.tripsplit.data.entities.PendingSyncEntity
import com.ljku.tripsplit.data.entities.SettlementEntity
import com.ljku.tripsplit.data.entities.TripEntity

@Database(
    entities = [
        TripEntity::class,
        MemberEntity::class,
        ExpenseEntity::class,
        SettlementEntity::class,
        ExpenseRequestEntity::class,
        CommentEntity::class,
        ActivityEntity::class,
        PendingSyncEntity::class
    ],
    version = 7,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "tripsplit_db")
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                // Only the very first prototype schemas (v1, v2) are thrown away; every later version migrates.
                .fallbackToDestructiveMigrationFrom(true, 1, 2)
                .build()

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN budget INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE trips ADD COLUMN accentColor INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE expenses ADD COLUMN notes TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE expenses ADD COLUMN isPersonal INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN personalMemberId TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN managerMemberId TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE trips ADD COLUMN managerRecoveryToken TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE trips ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN unlocked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN categoryBudgets TEXT NOT NULL DEFAULT '{}'")
                db.execSQL("ALTER TABLE members ADD COLUMN upiId TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE members ADD COLUMN inviteToken TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE members ADD COLUMN role TEXT NOT NULL DEFAULT 'MEMBER'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS expense_requests (
                        id TEXT NOT NULL PRIMARY KEY,
                        tripId TEXT NOT NULL,
                        fromMemberId TEXT NOT NULL,
                        description TEXT NOT NULL,
                        totalAmount INTEGER NOT NULL,
                        date INTEGER NOT NULL,
                        paidBy TEXT NOT NULL,
                        splitAmong TEXT NOT NULL,
                        splitMode TEXT NOT NULL DEFAULT 'EQUAL',
                        category TEXT NOT NULL DEFAULT 'Other',
                        notes TEXT,
                        isPersonal INTEGER NOT NULL DEFAULT 0,
                        personalMemberId TEXT,
                        receiptUri TEXT,
                        status TEXT NOT NULL DEFAULT 'PENDING',
                        createdAt INTEGER NOT NULL,
                        FOREIGN KEY(tripId) REFERENCES trips(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_expense_requests_tripId ON expense_requests(tripId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_expense_requests_status ON expense_requests(status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_members_inviteToken ON members(inviteToken)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN kittyHolderId TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE members ADD COLUMN claimedBy TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE expenses ADD COLUMN items TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE expenses ADD COLUMN extraAmount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN createdBy TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE expenses ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE settlements ADD COLUMN note TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE settlements ADD COLUMN upiRef TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE expense_requests ADD COLUMN items TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE expense_requests ADD COLUMN extraAmount INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS comments (
                        id TEXT NOT NULL PRIMARY KEY,
                        tripId TEXT NOT NULL,
                        expenseId TEXT NOT NULL,
                        memberId TEXT NOT NULL,
                        text TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        FOREIGN KEY(tripId) REFERENCES trips(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_comments_tripId ON comments(tripId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_comments_expenseId ON comments(expenseId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS activity (
                        id TEXT NOT NULL PRIMARY KEY,
                        tripId TEXT NOT NULL,
                        memberId TEXT,
                        type TEXT NOT NULL,
                        message TEXT NOT NULL,
                        refId TEXT,
                        createdAt INTEGER NOT NULL,
                        FOREIGN KEY(tripId) REFERENCES trips(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_activity_tripId ON activity(tripId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_activity_createdAt ON activity(createdAt)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_sync (
                        tripId TEXT NOT NULL,
                        collection TEXT NOT NULL,
                        docId TEXT NOT NULL,
                        queuedAt INTEGER NOT NULL,
                        PRIMARY KEY(collection, docId)
                    )
                    """.trimIndent()
                )
            }
        }

        /** Payment tags for carry-overs and "change who pays". Only adds columns: existing rows stay plain payments. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE settlements ADD COLUMN kind TEXT NOT NULL DEFAULT 'PAYMENT'")
                db.execSQL("ALTER TABLE settlements ADD COLUMN linkId TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE settlements ADD COLUMN linkedTripName TEXT DEFAULT NULL")
            }
        }
    }
}
