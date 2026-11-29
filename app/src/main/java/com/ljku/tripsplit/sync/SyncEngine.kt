package com.ljku.tripsplit.sync

import android.util.Log
import androidx.room.withTransaction
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.ljku.tripsplit.data.AppDatabase
import com.ljku.tripsplit.data.SyncCollections
import com.ljku.tripsplit.data.SyncScheduler
import com.ljku.tripsplit.data.UserPreferences
import com.ljku.tripsplit.data.toDomain
import com.ljku.tripsplit.data.toEntity
import com.ljku.tripsplit.data.entities.PendingSyncEntity
import com.ljku.tripsplit.domain.InviteLinks
import com.ljku.tripsplit.domain.MemberRole
import com.ljku.tripsplit.domain.TripIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class SyncState { IDLE, SYNCING, OFFLINE, ERROR }

/**
 * Why a trip on this phone stopped syncing for good. Kept in memory only (the Room schema is fixed);
 * after a restart the first sync finds the same answer again with one server check.
 */
enum class TripRemoteState {
    /** The manager deleted the trip (seen while this phone still had access). */
    DELETED,
    /** The server refused this phone's access: removed, link reset, or a restored phone with a new sign-in. */
    NO_ACCESS
}

/** A one-off message for the trip's screen, e.g. a change the server refused and that was undone. */
data class SyncNotice(val tripId: String, val message: String)

sealed interface JoinResult {
    /** [alreadyMember]: this phone was already this person in the trip (e.g. it opened its own link again). */
    data class Joined(val tripId: String, val memberName: String, val isManager: Boolean, val alreadyMember: Boolean = false) : JoinResult
    /** This phone is already someone else ([myName]) in the trip, so the link was not used. */
    data class AlreadyInTrip(val tripId: String, val linkName: String, val myName: String?, val managerLink: Boolean) : JoinResult
    data class AlreadyClaimed(val memberName: String) : JoinResult
    data object NotFound : JoinResult
    data object Offline : JoinResult
    data class Failed(val message: String) : JoinResult
}

/**
 * Keeps Room and Firestore in step.
 *
 * - Uploads: the repository writes Room + an outbox row; [flush] uploads each changed document
 *   (no whole-trip overwrites, so nobody can delete someone else's data by being stale), one
 *   WriteBatch per trip. A batch the rules refuse is retried one document at a time, and each
 *   refused document is put back to the server's copy with a [SyncNotice].
 * - A trip the server refuses for good (deleted, or this phone lost access) stops syncing and is
 *   reported in [tripStates]; its local data stays until the person removes it.
 * - Downloads: live listeners while the app is open ([startListening]), one-shot [pullTrip] from the
 *   background worker. Documents with local, not-yet-uploaded changes are never overwritten.
 * - Access: each device registers itself under /trips/{id}/access/{uid} with its invite token;
 *   Firestore rules only let registered devices read or write a trip (see firestore.rules).
 */
class SyncEngine(
    private val db: AppDatabase,
    private val prefs: UserPreferences,
    private val appScope: CoroutineScope,
    private val onNeedsRetry: () -> Unit = {},
    /** Whether the phone has a working internet connection, so a failed sync isn't called "offline" while online. */
    private val isOnline: () -> Boolean = { true }
) : SyncScheduler {

    private val dao = db.tripDao()
    private val firestore: FirebaseFirestore? = runCatching { FirebaseFirestore.getInstance() }.getOrNull()
    private val auth: FirebaseAuth? = runCatching { FirebaseAuth.getInstance() }.getOrNull()

    val available: Boolean get() = firestore != null && auth != null

    private val _state = MutableStateFlow(SyncState.IDLE)
    val state: StateFlow<SyncState> = _state.asStateFlow()

    private val _tripStates = MutableStateFlow<Map<String, TripRemoteState>>(emptyMap())
    /** Trips that stopped syncing for good, by trip id. Trips that sync normally are absent. */
    val tripStates: StateFlow<Map<String, TripRemoteState>> = _tripStates.asStateFlow()

    private val _retryingTrips = MutableStateFlow<Set<String>>(emptySet())
    /** Trips whose last upload failed and will be retried (offline, timeouts, server errors). */
    val retryingTrips: StateFlow<Set<String>> = _retryingTrips.asStateFlow()

    private val _notices = MutableSharedFlow<SyncNotice>(extraBufferCapacity = 16)
    val notices: SharedFlow<SyncNotice> = _notices.asSharedFlow()

    private val flushMutex = Mutex()
    /** One access registration at a time, so a join and a listener can't both try to register. */
    private val accessMutex = Mutex()
    private val flushRequests = Channel<Unit>(Channel.CONFLATED)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val applyDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val listeners = mutableMapOf<String, List<ListenerRegistration>>()
    private var listening = false
    private var identitiesJob: Job? = null

    init {
        appScope.launch(Dispatchers.IO) {
            for (request in flushRequests) {
                val ok = runCatching { flush() }.getOrElse { e ->
                    Log.w(TAG, "flush failed", e)
                    false
                }
                if (!ok) onNeedsRetry()
            }
        }
    }

    override fun requestSync() {
        flushRequests.trySend(Unit)
    }

    // ------------------------------------------------------------------ auth

    suspend fun ensureSignedIn(): String? {
        val a = auth ?: return null
        a.currentUser?.let { return it.uid }
        return withTimeoutOrNull(15_000) {
            runCatching { a.signInAnonymously().await().user?.uid }
                .onFailure { Log.w(TAG, "anonymous sign-in failed", it) }
                .getOrNull()
        }
    }

    // ---------------------------------------------------------------- upload

    /** Uploads the outbox. Returns false when something must be retried later (offline or a server error). */
    suspend fun flush(): Boolean = flushMutex.withLock {
        val fs = firestore ?: return@withLock true
        val pending = dao.getPending()
        if (pending.isEmpty()) {
            _retryingTrips.value = emptySet()
            _state.value = SyncState.IDLE
            return@withLock true
        }
        _state.value = SyncState.SYNCING
        val uid = ensureSignedIn()
        if (uid == null) {
            _retryingTrips.value = pending.map { it.tripId }.toSet()
            _state.value = failedState()
            return@withLock false
        }
        val failed = mutableSetOf<String>()
        for ((tripId, rows) in pending.groupBy { it.tripId }) {
            val ok = runCatching { flushTrip(fs, uid, tripId, rows) }.getOrElse { e ->
                Log.w(TAG, "flushTrip $tripId failed", e)
                false
            }
            if (!ok) failed += tripId
        }
        _retryingTrips.value = failed
        _state.value = if (failed.isEmpty()) SyncState.IDLE else failedState()
        failed.isEmpty()
    }

    /** "Offline" only when the phone really has no connection; otherwise the server or a timeout failed. */
    private fun failedState(): SyncState =
        if (runCatching { isOnline() }.getOrDefault(true)) SyncState.ERROR else SyncState.OFFLINE

    /** One outbox document, ready to be added to a WriteBatch. */
    private class PendingWrite(val row: PendingSyncEntity, val write: (WriteBatch) -> Unit)

    private suspend fun flushTrip(fs: FirebaseFirestore, uid: String, tripId: String, rows: List<PendingSyncEntity>): Boolean {
        val tripRef = fs.collection(TRIPS).document(tripId)

        rows.firstOrNull { it.collection == SyncCollections.ACCESS }?.let { row ->
            // Left the trip: drop this device's access.
            val ok = remote { tripRef.collection(ACCESS).document(uid).delete().await() }
            if (ok != RemoteResult.Retry) dao.clearPending(row.collection, row.docId, row.queuedAt)
            return ok != RemoteResult.Retry
        }

        val localTrip = dao.getTrip(tripId)
        val tripRow = rows.firstOrNull { it.collection == SyncCollections.TRIP }
        if (localTrip == null && tripRow != null) {
            // Manager deleted the trip.
            val ok = deleteRemoteTrip(fs, uid, tripId)
            if (ok != RemoteResult.Retry) dao.clearPending(tripRow.collection, tripRow.docId, tripRow.queuedAt)
            return ok != RemoteResult.Retry
        }
        if (localTrip == null) {
            rows.forEach { dao.clearPending(it.collection, it.docId, it.queuedAt) }
            return true
        }
        // Deleted or no longer ours: nothing here can be uploaded, so stop trying.
        if (tripId in _tripStates.value) {
            dao.clearPendingForTrip(tripId)
            return true
        }

        when (ensureAccess(fs, uid, tripId)) {
            AccessResult.OK, AccessResult.REGISTERED -> Unit
            AccessResult.RETRY -> return false
            AccessResult.NO_ACCESS -> return true // markGone already cleared the outbox for this trip
        }
        val isManager = prefs.isManager(tripId)

        val ordered = rows.sortedBy { ORDER.indexOf(it.collection).let { i -> if (i < 0) ORDER.size else i } }
        // Invites first: the member batch below removes version 1 tokens from member documents, so the
        // invites that replace them must already exist, or a version 1 member can't register in between.
        ordered.firstOrNull { it.collection == SyncCollections.INVITES }?.let { row ->
            val result = if (isManager) remote { reconcileInvites(fs, uid, tripId) } else RemoteResult.Ok
            when (result) {
                RemoteResult.Ok -> dao.clearPending(row.collection, row.docId, row.queuedAt)
                RemoteResult.Denied -> {
                    Log.w(TAG, "invite changes for $tripId were refused; dropping")
                    dao.clearPending(row.collection, row.docId, row.queuedAt)
                }
                RemoteResult.Retry -> return false
            }
        }
        val writes = mutableListOf<PendingWrite>()
        for (row in ordered) {
            if (row.collection == SyncCollections.INVITES) continue
            val write = pendingWrite(tripRef, row, isManager, uid)
            if (write == null) dao.clearPending(row.collection, row.docId, row.queuedAt) else writes += write
        }

        // One batch per trip (chunked at Firestore's 500-write limit). Rules that use getAfter()
        // see the whole batch, the same as they did for single writes after access was registered.
        val denied = mutableListOf<PendingSyncEntity>()
        for (chunk in writes.chunked(MAX_BATCH_WRITES)) {
            val result = remote(BATCH_TIMEOUT_MS) {
                val batch = fs.batch()
                chunk.forEach { it.write(batch) }
                batch.commit().await()
            }
            when (result) {
                RemoteResult.Ok -> chunk.forEach { dao.clearPending(it.row.collection, it.row.docId, it.row.queuedAt) }
                RemoteResult.Retry -> return false
                RemoteResult.Denied -> {
                    // Find out which documents the rules refuse, one write each.
                    for (write in chunk) {
                        val single = remote {
                            val batch = fs.batch()
                            write.write(batch)
                            batch.commit().await()
                        }
                        when (single) {
                            RemoteResult.Ok -> dao.clearPending(write.row.collection, write.row.docId, write.row.queuedAt)
                            RemoteResult.Denied -> denied += write.row
                            RemoteResult.Retry -> return false
                        }
                    }
                }
            }
        }
        if (denied.isNotEmpty() && !handleDenied(fs, uid, tripId, denied)) return false
        return true
    }

    /** The write for one outbox row, or null when there is nothing for this phone to upload. */
    private suspend fun pendingWrite(tripRef: DocumentReference, row: PendingSyncEntity, isManager: Boolean, uid: String): PendingWrite? {
        if (row.collection == SyncCollections.TRIP) {
            if (!isManager) return null
            val trip = dao.getTrip(row.tripId)?.toDomain() ?: return null
            // The recovery token never lives on the trip document (legacy ones still had it).
            val data = trip.toFirestore(null) + ("managerRecoveryToken" to FieldValue.delete())
            return PendingWrite(row) { it.set(tripRef, data, SetOptions.merge()) }
        }
        val ref = tripRef.collection(row.collection).document(row.docId)
        val data: Map<String, Any?>? = when (row.collection) {
            SyncCollections.MEMBERS -> dao.getMember(row.docId)?.toDomain()?.toFirestore()
            SyncCollections.EXPENSES -> dao.getExpense(row.docId)?.toDomain()?.toFirestore()
            SyncCollections.SETTLEMENTS -> dao.getSettlement(row.docId)?.toDomain()?.toFirestore()
            SyncCollections.REQUESTS -> dao.getRequest(row.docId)?.toDomain()?.toFirestore()
            SyncCollections.COMMENTS -> dao.getComment(row.docId)?.toDomain()?.toFirestore()
            SyncCollections.ACTIVITY -> dao.getActivityEntry(row.docId)?.toDomain()?.toFirestore()
            else -> return null
        }
        return when {
            data == null -> PendingWrite(row) { it.delete(ref) }
            row.collection == SyncCollections.MEMBERS && isManager -> {
                val merged = data + mapOf("inviteToken" to FieldValue.delete(), "claimed" to FieldValue.delete())
                PendingWrite(row) { it.set(ref, merged, SetOptions.merge()) }
            }
            // Members may only change their own UPI ID, and claim their own member for this phone.
            row.collection == SyncCollections.MEMBERS -> {
                val own = buildMap<String, Any?> {
                    put("upiId", data["upiId"])
                    if (data["claimedBy"] == uid) put("claimedBy", uid)
                }
                PendingWrite(row) { it.set(ref, own, SetOptions.merge()) }
            }
            else -> PendingWrite(row) { it.set(ref, data) }
        }
    }

    /**
     * The rules refused [rows]. If this phone's access is gone, try to register again (which ends in
     * [TripRemoteState.NO_ACCESS] when that is refused too). Otherwise the change itself isn't allowed:
     * put the server's copy back on this phone and tell the person. Returns false to retry later.
     */
    private suspend fun handleDenied(fs: FirebaseFirestore, uid: String, tripId: String, rows: List<PendingSyncEntity>): Boolean {
        // Check the access doc against this phone's identity again (it may be missing or another member).
        prefs.setAccessRegistered(tripId, false)
        when (ensureAccess(fs, uid, tripId)) {
            AccessResult.OK -> Unit // access is fine, so these documents themselves were refused
            AccessResult.REGISTERED -> return false // access was missing and is back; upload again
            AccessResult.RETRY -> return false
            AccessResult.NO_ACCESS -> return true
        }
        val tripRef = fs.collection(TRIPS).document(tripId)
        var undone = false
        for (row in rows) {
            val ref = if (row.collection == SyncCollections.TRIP) tripRef else tripRef.collection(row.collection).document(row.docId)
            val server = withTimeoutOrNull(15_000) {
                runCatching { ref.get(Source.SERVER).await() }.getOrNull()
            } ?: return false // keep the row; try again (and restore) on the next sync
            Log.w(TAG, "permission denied for ${row.collection}/${row.docId}; restoring the server copy")
            withContext(applyDispatcher) {
                dao.clearPending(row.collection, row.docId, row.queuedAt)
                // A newer local change to the same document is still queued: leave it to its own upload.
                if (row.docId !in dao.getPendingIds(row.collection)) restoreServerCopy(tripId, row.collection, server)
            }
            if (row.collection != SyncCollections.ACTIVITY) undone = true
        }
        if (undone) {
            val name = dao.getTrip(tripId)?.name?.trim()?.ifBlank { null }
            _notices.tryEmit(
                SyncNotice(tripId, "A change to ${name ?: "this trip"} could not be saved and was undone.")
            )
        }
        return true
    }

    private suspend fun restoreServerCopy(tripId: String, collection: String, server: DocumentSnapshot) {
        val data = server.data
        when {
            collection == SyncCollections.TRIP -> if (data != null) applyTrip(server)
            data != null -> upsertLocal(tripId, collection, server.id, data)
            // Never drop this phone's own member here (see applyChanges).
            collection == SyncCollections.MEMBERS && server.id == prefs.memberIdFor(tripId) -> Unit
            else -> deleteLocal(collection, server.id)
        }
    }


    /**
     * Makes /invites match the manager's local tokens and revokes devices whose link was reset.
     * [uid] is this phone, which is never revoked.
     */
    private suspend fun reconcileInvites(fs: FirebaseFirestore, uid: String, tripId: String) {
        val trip = dao.getTrip(tripId) ?: return
        val members = dao.getMembers(tripId).map { it.toDomain() }
        val desired = mutableMapOf<String, Map<String, Any?>>()
        members.filter { !it.isKitty && it.id != trip.managerMemberId && it.inviteToken.isNotBlank() }.forEach { m ->
            desired[m.inviteToken] = mapOf(
                "tripId" to tripId, "memberId" to m.id, "role" to MemberRole.MEMBER.name, "memberName" to m.cleanName,
                // A recreated invite keeps the member's claim, so deleting an invite can't free up someone
                // who already joined (a reset link has claimedBy cleared locally, so it starts unclaimed).
                "claimedBy" to m.claimedBy?.takeIf { it.isNotBlank() }
            )
        }
        val managerName = members.firstOrNull { it.id == trip.managerMemberId }?.cleanName ?: "Manager"
        trip.managerRecoveryToken?.takeIf { it.isNotBlank() }?.let { token ->
            desired[token] = mapOf(
                "tripId" to tripId, "memberId" to (trip.managerMemberId ?: ""), "role" to MemberRole.MANAGER.name, "memberName" to managerName,
                "claimedBy" to null
            )
        }
        val existing = fs.collection(INVITES).whereEqualTo("tripId", tripId).get(Source.SERVER).await().documents
        val existingById = existing.associateBy { it.id }
        val managerLinkReset = existing.any { it.id !in desired && it.getString("role") == MemberRole.MANAGER.name }
        // Whoever held the old manager link saw every member link. Links nobody has claimed yet get new
        // tokens, so a removed co-manager can't come back as a member who hasn't joined.
        val rotated = mutableMapOf<String, String>()
        if (managerLinkReset) {
            desired.filterValues { it["role"] == MemberRole.MEMBER.name }.forEach { (token, data) ->
                val serverClaim = existingById[token]?.getString("claimedBy")
                val claimed = if (token in existingById) serverClaim != null else data["claimedBy"] != null
                if (!claimed) {
                    val fresh = InviteLinks.newToken()
                    desired.remove(token)
                    desired[fresh] = data + mapOf("claimedBy" to null)
                    rotated[data["memberId"] as String] = fresh
                }
            }
        }
        val batch = fs.batch()
        val revokedMembers = mutableSetOf<String>()
        existing.filter { it.id !in desired }.forEach { doc ->
            batch.delete(doc.reference)
            if (doc.getString("role") == MemberRole.MEMBER.name) doc.getString("memberId")?.let { revokedMembers += it }
        }
        desired.filterKeys { it !in existingById }.forEach { (token, data) ->
            batch.set(fs.collection(INVITES).document(token), data)
        }
        // A reset link (or a removed member) must also lose the device access that came with the old
        // link. Same batch as the invite changes, so a retry can't find the old invites gone and skip this.
        val accessCol = fs.collection(TRIPS).document(tripId).collection(ACCESS)
        val revokedAccess = mutableMapOf<String, com.google.firebase.firestore.DocumentReference>()
        revokedMembers.forEach { memberId ->
            accessCol.whereEqualTo("memberId", memberId).get(Source.SERVER).await().documents
                .filter { it.id != uid }
                .forEach { revokedAccess[it.id] = it.reference }
        }
        // Manager link reset: every other phone registered as manager with an older token loses access.
        val currentManagerToken = trip.managerRecoveryToken
        if (managerLinkReset && !currentManagerToken.isNullOrBlank()) {
            accessCol.whereEqualTo("role", MemberRole.MANAGER.name).get(Source.SERVER).await().documents
                .filter { it.id != uid && it.getString("token") != currentManagerToken }
                .forEach { revokedAccess[it.id] = it.reference }
        }
        revokedAccess.values.forEach { batch.delete(it) }
        // Before the commit: if the commit is retried, the next run sees these tokens and rotates again
        // instead of recreating the old, known ones.
        if (rotated.isNotEmpty()) {
            db.withTransaction {
                rotated.forEach { (memberId, token) ->
                    dao.getMember(memberId)?.let { dao.upsertMembers(listOf(it.copy(inviteToken = token))) }
                }
            }
        }
        batch.commit().await()
    }

    /**
     * Deletes the trip for everyone. The trip document goes first, while members can still read it,
     * so their phones see "deleted" (instead of their data vanishing piece by piece and then losing
     * access); this phone's own access goes last so a retry can still read what is left.
     */
    private suspend fun deleteRemoteTrip(fs: FirebaseFirestore, uid: String, tripId: String): RemoteResult = remote {
        val tripRef = fs.collection(TRIPS).document(tripId)
        tripRef.delete().await()
        for (sub in listOf(SyncCollections.MEMBERS, SyncCollections.EXPENSES, SyncCollections.SETTLEMENTS, SyncCollections.REQUESTS, SyncCollections.COMMENTS, SyncCollections.ACTIVITY)) {
            val docs = tripRef.collection(sub).get(Source.SERVER).await().documents
            docs.chunked(MAX_BATCH_WRITES).forEach { chunk ->
                val batch = fs.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }
        fs.collection(INVITES).whereEqualTo("tripId", tripId).get(Source.SERVER).await().documents.chunked(MAX_BATCH_WRITES).forEach { chunk ->
            val batch = fs.batch()
            chunk.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }
        tripRef.collection(ACCESS).get(Source.SERVER).await().documents.filter { it.id != uid }.chunked(MAX_BATCH_WRITES).forEach { chunk ->
            val batch = fs.batch()
            chunk.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }
        tripRef.collection(ACCESS).document(uid).delete().await()
    }

    // ---------------------------------------------------------------- access

    private enum class AccessResult {
        /** Already registered (flag set, or the server already had this phone). */
        OK,
        /** Registered just now. */
        REGISTERED,
        /** Offline, timed out or incomplete; try again later. */
        RETRY,
        /** The server refused registration: this phone can't use the trip any more. */
        NO_ACCESS
    }

    /**
     * Registers this device under /trips/{tripId}/access/{uid} once. Works for brand-new trips,
     * invite links and trips created by version 1 of the app (legacy tokens).
     *
     * If the device is already registered as a different member or role than its local identity,
     * the server's record wins: the local identity goes back to it and nothing is re-registered.
     */
    private suspend fun ensureAccess(fs: FirebaseFirestore, uid: String, tripId: String): AccessResult {
        val result = if (prefs.isAccessRegistered(tripId)) AccessResult.OK
        else accessMutex.withLock { registerAccess(fs, uid, tripId) }
        if (result == AccessResult.OK || result == AccessResult.REGISTERED) claimOwnMember(tripId, uid)
        return result
    }

    private suspend fun registerAccess(fs: FirebaseFirestore, uid: String, tripId: String): AccessResult {
        // Another caller may have registered while this one waited for the lock.
        if (prefs.isAccessRegistered(tripId)) return AccessResult.OK
        val stored = prefs.identityFor(tripId)
        if (stored == null) {
            // A trip on this phone without a link for it: there is nothing to register with.
            if (dao.getTrip(tripId) != null) markGone(tripId, TripRemoteState.NO_ACCESS)
            return AccessResult.NO_ACCESS
        }
        // A version 1 manager phone may hold a different token than its trip's recovery token (the one the
        // rules accept). Until the trip is migrated (TripRepository.queueLegacyMigration), use the trip's.
        val legacyTripToken = if (stored.role == MemberRole.MANAGER && !prefs.isLegacyMigrated(tripId)) {
            dao.getTrip(tripId)?.managerRecoveryToken?.takeIf { it.isNotBlank() && it != stored.token }
        } else null
        val identity = if (legacyTripToken == null) stored else stored.copy(token = legacyTripToken).also { prefs.claim(it) }
        val tripRef = fs.collection(TRIPS).document(tripId)
        val accessRef = tripRef.collection(ACCESS).document(uid)

        val existing = withTimeoutOrNull(15_000) {
            runCatching { accessRef.get(Source.SERVER).await() }.getOrNull()
        } ?: return AccessResult.RETRY
        if (existing.exists()) {
            val memberId = existing.getString("memberId")
            val role = MemberRole.entries.firstOrNull { it.name == existing.getString("role") }
            if (memberId.isNullOrBlank() || role == null) {
                Log.w(TAG, "access doc for $tripId is incomplete")
                return AccessResult.RETRY
            }
            if (memberId != identity.memberId || role != identity.role) {
                Log.w(TAG, "access for $tripId is registered as another member; keeping the registered one")
                prefs.claim(TripIdentity(tripId, memberId, role, existing.getString("token") ?: identity.token))
            }
            prefs.setAccessRegistered(tripId)
            clearGone(tripId)
            return AccessResult.OK
        }

        val result = remote {
            val batch = fs.batch()
            val accessData = mapOf(
                "memberId" to identity.memberId,
                "role" to identity.role.name,
                "token" to identity.token,
                "joinedAt" to System.currentTimeMillis()
            )
            if (identity.role == MemberRole.MANAGER) {
                // The trip goes with the registration only when the rules need it (a brand-new trip; version 1
                // trips keep it too). Through a manager invite it would put this phone's possibly old settings,
                // e.g. from a backup, over the server's. Not wrapped, as for members below.
                val invite = fs.collection(INVITES).document(identity.token).get(Source.SERVER).await()
                val viaInvite = invite.exists() && invite.getString("tripId") == tripId &&
                    invite.getString("role") == MemberRole.MANAGER.name
                val localTrip = if (viaInvite) null else dao.getTrip(tripId)?.toDomain()
                batch.set(accessRef, accessData)
                if (localTrip != null) batch.set(tripRef, localTrip.toFirestore(uid), SetOptions.merge())
            } else {
                val inviteRef = fs.collection(INVITES).document(identity.token)
                // Not wrapped: if this read fails the whole attempt is retried, instead of sending a
                // batch without the claim that the rules would refuse (which would look like lost access).
                val invite = inviteRef.get(Source.SERVER).await()
                if (invite.exists() && invite.getString("claimedBy") == null) {
                    batch.update(inviteRef, "claimedBy", uid)
                }
                batch.set(accessRef, accessData)
                batch.set(tripRef.collection(SyncCollections.MEMBERS).document(identity.memberId), mapOf("claimedBy" to uid), SetOptions.merge())
            }
            batch.commit().await()
        }
        return when (result) {
            RemoteResult.Ok -> {
                prefs.setAccessRegistered(tripId)
                clearGone(tripId)
                AccessResult.REGISTERED
            }
            RemoteResult.Denied -> {
                // Definitive: the server answered and refused (not offline, not a timeout).
                Log.w(TAG, "access to $tripId was refused")
                markGone(tripId, TripRemoteState.NO_ACCESS)
                AccessResult.NO_ACCESS
            }
            RemoteResult.Retry -> AccessResult.RETRY
        }
    }

    /**
     * Links this phone's member in the trip to its sign-in ([uid]) when nobody has claimed it yet,
     * so the same person can be matched across trips. Members may set claimedBy on their own member
     * document (firestore.rules), the manager on any; the outbox uploads it.
     */
    private suspend fun claimOwnMember(tripId: String, uid: String) {
        val memberId = prefs.memberIdFor(tripId) ?: return
        val member = dao.getMember(memberId) ?: return
        if (member.tripId != tripId || !member.claimedBy.isNullOrBlank()) return
        db.withTransaction {
            dao.upsertMembers(listOf(member.copy(claimedBy = uid)))
            dao.upsertPending(listOf(PendingSyncEntity(tripId, SyncCollections.MEMBERS, memberId, System.currentTimeMillis())))
        }
        requestSync()
    }

    /**
     * The trip stopped syncing for good: stop its listeners, drop its outbox (nothing in it can be
     * uploaded) and let the UI say so. Local data stays until the person removes the trip.
     */
    private suspend fun markGone(tripId: String, state: TripRemoteState) {
        // Not on this phone (just deleted or left here, or a join that failed): its outbox rows are
        // this phone's own delete/leave and must still be uploaded.
        if (dao.getTrip(tripId) == null) {
            clearGone(tripId)
            return
        }
        _tripStates.update { it + (tripId to state) }
        prefs.setAccessRegistered(tripId, false)
        dao.clearPendingForTrip(tripId)
        _retryingTrips.update { it - tripId }
        withContext(Dispatchers.Main) { listeners.remove(tripId)?.forEach { it.remove() } }
    }

    private fun clearGone(tripId: String) {
        if (tripId in _tripStates.value) _tripStates.update { it - tripId }
    }

    // ---------------------------------------------------------------- join

    /** Redeems an invite or manager-recovery token, downloads the trip and links this device to it. */
    suspend fun join(token: String): JoinResult = withContext(Dispatchers.IO) {
        val fs = firestore ?: return@withContext JoinResult.Failed("Sync is not available on this device.")
        val uid = ensureSignedIn() ?: return@withContext JoinResult.Offline
        try {
            val invite = withTimeoutOrNull(15_000) {
                runCatching { fs.collection(INVITES).document(token).get(Source.SERVER).await() }.getOrNull()
            }
            var tripId: String? = null
            var memberId: String? = null
            var role = MemberRole.MEMBER
            var memberName = "Member"

            if (invite != null && invite.exists()) {
                tripId = invite.getString("tripId")
                memberId = invite.getString("memberId")
                role = if (invite.getString("role") == MemberRole.MANAGER.name) MemberRole.MANAGER else MemberRole.MEMBER
                memberName = invite.getString("memberName") ?: memberName
                val claimedBy = invite.getString("claimedBy")
                if (role == MemberRole.MEMBER && claimedBy != null && claimedBy != uid) {
                    return@withContext JoinResult.AlreadyClaimed(memberName)
                }
            } else {
                // Version 1 links: tokens stored on member / trip documents. Only works until the
                // manager's device upgrades the trip (or with the old open rules).
                val legacy = findLegacyToken(fs, token)
                if (legacy != null) {
                    tripId = legacy.tripId
                    memberId = legacy.memberId
                    role = legacy.role
                    memberName = legacy.memberName
                    if (legacy.claimedElsewhere) return@withContext JoinResult.AlreadyClaimed(memberName)
                }
            }
            if (tripId.isNullOrBlank() || memberId.isNullOrBlank()) {
                return@withContext if (invite == null) JoinResult.Offline else JoinResult.NotFound
            }

            // A link never changes who this phone is in a trip it already belongs to.
            val current = prefs.identityFor(tripId)
            if (current != null && (current.memberId != memberId || current.role != role)) {
                return@withContext alreadyInTrip(tripId, memberName, role, current.memberId)
            }

            prefs.claim(TripIdentity(tripId, memberId, role, token))
            prefs.setAccessRegistered(tripId, false)
            val access = ensureAccess(fs, uid, tripId)
            if (access == AccessResult.RETRY || access == AccessResult.NO_ACCESS) {
                // Put back the identity this phone had (same person, older token), or drop the new one.
                // Either way the next sync checks access again with that identity.
                if (current != null) prefs.claim(current) else prefs.forget(tripId)
                prefs.setAccessRegistered(tripId, false)
                clearGone(tripId)
                return@withContext JoinResult.Failed(
                    if (access == AccessResult.RETRY) "Couldn't join right now. Check your connection and try again."
                    else "Couldn't join this trip. Ask the manager to send a new link."
                )
            }
            // The server already has this phone as someone else in the trip; ensureAccess kept that.
            val registered = prefs.identityFor(tripId)
            if (registered != null && (registered.memberId != memberId || registered.role != role)) {
                pullTrip(tripId)
                return@withContext alreadyInTrip(tripId, memberName, role, registered.memberId)
            }
            if (!pullTrip(tripId)) {
                return@withContext JoinResult.Failed("Joined, but the trip couldn't be downloaded yet. It will appear when you're online.")
            }
            val name = dao.getMember(memberId)?.toDomain()?.cleanName ?: memberName
            JoinResult.Joined(tripId, name, role == MemberRole.MANAGER, alreadyMember = current != null)
        } catch (e: Exception) {
            Log.w(TAG, "join failed", e)
            JoinResult.Failed("Couldn't join right now. Check your connection and try again.")
        }
    }

    private suspend fun alreadyInTrip(tripId: String, linkName: String, linkRole: MemberRole, myMemberId: String): JoinResult =
        JoinResult.AlreadyInTrip(
            tripId = tripId,
            linkName = linkName,
            myName = dao.getMember(myMemberId)?.toDomain()?.cleanName,
            managerLink = linkRole == MemberRole.MANAGER
        )

    private data class LegacyToken(val tripId: String, val memberId: String, val role: MemberRole, val memberName: String, val claimedElsewhere: Boolean)

    private suspend fun findLegacyToken(fs: FirebaseFirestore, token: String): LegacyToken? {
        val members = runCatching {
            fs.collectionGroup(SyncCollections.MEMBERS).whereEqualTo("inviteToken", token).limit(1).get(Source.SERVER).await().documents
        }.getOrNull().orEmpty()
        members.firstOrNull()?.let { doc ->
            val tripId = doc.getString("tripId") ?: doc.reference.parent.parent?.id ?: return null
            val name = doc.getString("name")?.replace(Regex("\\s*\\([Yy]ou\\)$"), "")?.trim() ?: "Member"
            val isManagerDoc = doc.getString("role") == MemberRole.MANAGER.name
            val claimedBy = doc.getString("claimedBy")
            return LegacyToken(
                tripId = tripId,
                memberId = doc.id,
                role = if (isManagerDoc) MemberRole.MANAGER else MemberRole.MEMBER,
                memberName = name,
                claimedElsewhere = !isManagerDoc && claimedBy != null && claimedBy != auth?.currentUser?.uid
            )
        }
        val trips = runCatching {
            fs.collection(TRIPS).whereEqualTo("managerRecoveryToken", token).limit(1).get(Source.SERVER).await().documents
        }.getOrNull().orEmpty()
        trips.firstOrNull()?.let { doc ->
            return LegacyToken(doc.id, doc.getString("managerMemberId") ?: return null, MemberRole.MANAGER, "Manager", false)
        }
        return null
    }

    // -------------------------------------------------------------- download

    private enum class PullResult { OK, RETRY, GONE }

    /** One-shot download of a whole trip. Returns false when offline, not allowed, or the trip is gone. */
    suspend fun pullTrip(tripId: String): Boolean = pull(tripId) == PullResult.OK

    private suspend fun pull(tripId: String): PullResult = withContext(Dispatchers.IO) {
        if (tripId in _tripStates.value) return@withContext PullResult.GONE
        val fs = firestore ?: return@withContext PullResult.RETRY
        val uid = ensureSignedIn() ?: return@withContext PullResult.RETRY
        when (ensureAccess(fs, uid, tripId)) {
            AccessResult.OK, AccessResult.REGISTERED -> Unit
            AccessResult.RETRY -> return@withContext PullResult.RETRY
            AccessResult.NO_ACCESS -> return@withContext PullResult.GONE
        }
        val tripRef = fs.collection(TRIPS).document(tripId)
        var denied = false
        val result = withTimeoutOrNull(30_000) {
            runCatching {
                val tripSnap = tripRef.get(Source.SERVER).await()
                if (!tripSnap.exists()) {
                    // Readable but missing: the manager deleted it while this phone still had access.
                    markGone(tripId, TripRemoteState.DELETED)
                    return@runCatching PullResult.GONE
                }
                applyTrip(tripSnap)
                for (sub in SUBCOLLECTIONS) {
                    applyCollection(tripId, sub, tripRef.collection(sub).get(Source.SERVER).await(), full = true)
                }
                if (prefs.isManager(tripId)) {
                    applyInvites(tripId, fs.collection(INVITES).whereEqualTo("tripId", tripId).get(Source.SERVER).await())
                }
                PullResult.OK
            }.getOrElse { e ->
                Log.w(TAG, "pullTrip $tripId failed", e)
                denied = e.isPermissionDenied()
                PullResult.RETRY
            }
        } ?: PullResult.RETRY
        if (!denied) return@withContext result
        // Refused although access was registered: check again (re-register, or end in NO_ACCESS).
        prefs.setAccessRegistered(tripId, false)
        if (ensureAccess(fs, uid, tripId) == AccessResult.NO_ACCESS) PullResult.GONE else PullResult.RETRY
    }

    /**
     * Pulls every trip this device belongs to. Used by the background worker. Returns false only
     * when something should be retried; trips that are gone for good don't count.
     */
    suspend fun pullAll(): Boolean {
        var ok = true
        for (tripId in prefs.identities.value.keys) {
            if (pull(tripId) == PullResult.RETRY) ok = false
        }
        return ok
    }

    /** Live updates while the app is visible. */
    fun startListening() {
        listening = true
        if (identitiesJob?.isActive == true) return
        identitiesJob = appScope.launch(Dispatchers.Main) {
            prefs.identities.collect { identities ->
                if (!listening) return@collect
                updateListeners(identities.keys)
            }
        }
        requestSync()
    }

    /** Call on the main thread. */
    fun stopListening() {
        listening = false
        identitiesJob?.cancel()
        identitiesJob = null
        listeners.values.flatten().forEach { it.remove() }
        listeners.clear()
    }

    private fun updateListeners(tripIds: Set<String>) {
        (listeners.keys - tripIds).forEach { id -> listeners.remove(id)?.forEach { it.remove() } }
        (tripIds - listeners.keys).forEach { tripId -> attach(tripId) }
    }

    private fun attach(tripId: String) {
        val fs = firestore ?: return
        if (tripId in _tripStates.value) return
        listeners[tripId] = emptyList()
        appScope.launch(Dispatchers.IO) {
            val uid = ensureSignedIn()
            val access = if (uid == null) AccessResult.RETRY else ensureAccess(fs, uid, tripId)
            if (access != AccessResult.OK && access != AccessResult.REGISTERED) {
                withContext(Dispatchers.Main) { listeners.remove(tripId) }
                return@launch
            }
            withContext(Dispatchers.Main) {
                if (!listening || tripId !in prefs.identities.value || tripId in _tripStates.value) {
                    listeners.remove(tripId)
                    return@withContext
                }
                val tripRef = fs.collection(TRIPS).document(tripId)
                val regs = mutableListOf<ListenerRegistration>()
                regs += tripRef.addSnapshotListener { snap, error ->
                    if (error != null) return@addSnapshotListener handleListenError(tripId, error)
                    if (snap == null || snap.metadata.isFromCache) return@addSnapshotListener
                    if (snap.exists()) {
                        appScope.launch(applyDispatcher) { applyTrip(snap) }
                    } else if (tripId in prefs.identities.value) {
                        // Deleted by the manager. Mark it now so the subcollection deletes that follow
                        // aren't applied (the local copy stays until the person removes it).
                        _tripStates.update { it + (tripId to TripRemoteState.DELETED) }
                        appScope.launch(applyDispatcher) { markGone(tripId, TripRemoteState.DELETED) }
                    }
                }
                SUBCOLLECTIONS.forEach { sub ->
                    regs += tripRef.collection(sub).addSnapshotListener { snap, error ->
                        if (error != null) return@addSnapshotListener handleListenError(tripId, error)
                        if (snap == null) return@addSnapshotListener
                        appScope.launch(applyDispatcher) { applyChanges(tripId, sub, snap) }
                    }
                }
                if (prefs.isManager(tripId)) {
                    regs += fs.collection(INVITES).whereEqualTo("tripId", tripId).addSnapshotListener { snap, error ->
                        if (error != null || snap == null) return@addSnapshotListener
                        appScope.launch(applyDispatcher) { applyInvites(tripId, snap) }
                    }
                }
                listeners[tripId] = regs
            }
        }
    }

    private fun handleListenError(tripId: String, error: FirebaseFirestoreException) {
        Log.w(TAG, "listener error for $tripId", error)
        if (error.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) return
        // Every listener of the trip fails at once; only the first one handles it.
        val regs = listeners.remove(tripId) ?: return
        regs.forEach { it.remove() }
        prefs.setAccessRegistered(tripId, false)
        appScope.launch(Dispatchers.IO) {
            val fs = firestore ?: return@launch
            val uid = ensureSignedIn() ?: return@launch
            // Access is gone: register again with this phone's link, or end in NO_ACCESS.
            // Listen again only when the access is new, so a refusal can't loop.
            if (ensureAccess(fs, uid, tripId) == AccessResult.REGISTERED) {
                withContext(Dispatchers.Main) {
                    if (listening && tripId in prefs.identities.value && tripId !in listeners) attach(tripId)
                }
            }
        }
    }

    // ------------------------------------------------------------- apply

    private suspend fun applyTrip(snap: DocumentSnapshot) {
        val remote = (snap.data ?: return).toTrip(snap.id)
        if (snap.id in dao.getPendingIds(SyncCollections.TRIP)) return
        val local = dao.getTrip(snap.id)
        dao.upsertTrip(
            remote.toEntity().copy(
                // The recovery token only lives on the manager's device (and in legacy docs).
                managerRecoveryToken = local?.managerRecoveryToken ?: remote.managerRecoveryToken.takeIf { prefs.isManager(snap.id) }
            )
        )
    }

    private suspend fun applyChanges(tripId: String, collection: String, snap: QuerySnapshot) {
        if (tripId in _tripStates.value || dao.getTrip(tripId) == null) return
        val pending = dao.getPendingIds(collection).toSet()
        val mine = prefs.memberIdFor(tripId)
        for (change in snap.documentChanges) {
            val doc = change.document
            if (doc.id in pending) continue
            // This phone's own member being removed means access is about to go: keep it, so the trip
            // still reads as "you" here and can say "no longer has access" instead of losing its owner.
            if (change.type == com.google.firebase.firestore.DocumentChange.Type.REMOVED &&
                collection == SyncCollections.MEMBERS && doc.id == mine
            ) continue
            when (change.type) {
                com.google.firebase.firestore.DocumentChange.Type.REMOVED -> deleteLocal(collection, doc.id)
                else -> upsertLocal(tripId, collection, doc.id, doc.data)
            }
        }
    }

    private suspend fun applyCollection(tripId: String, collection: String, snap: QuerySnapshot, full: Boolean) {
        if (tripId in _tripStates.value || dao.getTrip(tripId) == null) return
        val pending = dao.getPendingIds(collection).toSet()
        val remoteIds = snap.documents.map { it.id }.toSet()
        snap.documents.forEach { doc ->
            if (doc.id !in pending) upsertLocal(tripId, collection, doc.id, doc.data ?: return@forEach)
        }
        if (full) {
            val mine = prefs.memberIdFor(tripId).takeIf { collection == SyncCollections.MEMBERS }
            localIds(tripId, collection).filter { it !in remoteIds && it !in pending && it != mine }.forEach { deleteLocal(collection, it) }
        }
    }

    private suspend fun applyInvites(tripId: String, snap: QuerySnapshot) {
        if (SyncCollections.INVITES.let { tripId in dao.getPendingIds(it) }) return
        val trip = dao.getTrip(tripId) ?: return
        val members = dao.getMembers(tripId)
        // This phone keeps its own token while the server still has it, so an extra invite another manager
        // adds can't replace it. Only a token the server no longer has (reset on another manager's phone,
        // or none here yet) is replaced by the server's.
        val docs = snap.documents.filter { it.getString("memberId") != null }
        val (managerDocs, memberDocs) = docs.partition { it.getString("role") == MemberRole.MANAGER.name }
        val managerTokens = managerDocs.map { it.id }
        if (managerTokens.isNotEmpty() && trip.managerRecoveryToken !in managerTokens) {
            dao.upsertTrip(trip.copy(managerRecoveryToken = managerTokens.first()))
        }
        memberDocs.groupBy({ it.getString("memberId")!! }, { it.id }).forEach { (memberId, tokens) ->
            val member = members.firstOrNull { it.id == memberId } ?: return@forEach
            if (member.inviteToken !in tokens) dao.upsertMembers(listOf(member.copy(inviteToken = tokens.first())))
        }
    }

    private suspend fun upsertLocal(tripId: String, collection: String, id: String, data: Map<String, Any?>) {
        when (collection) {
            SyncCollections.MEMBERS -> {
                val remote = data.toMember(id, tripId)
                val local = dao.getMember(id)
                dao.upsertMembers(listOf(remote.copy(inviteToken = local?.inviteToken?.takeIf { it.isNotBlank() } ?: remote.inviteToken.takeIf { prefs.isManager(tripId) } ?: "").toEntity()))
            }
            SyncCollections.EXPENSES -> dao.upsertExpense(data.toExpense(id, tripId).toEntity())
            SyncCollections.SETTLEMENTS -> dao.upsertSettlement(data.toSettlement(id, tripId).toEntity())
            SyncCollections.REQUESTS -> dao.upsertRequest(data.toRequest(id, tripId).toEntity())
            SyncCollections.COMMENTS -> dao.upsertComment(data.toComment(id, tripId).toEntity())
            SyncCollections.ACTIVITY -> dao.upsertActivity(data.toActivity(id, tripId).toEntity())
        }
    }

    private suspend fun deleteLocal(collection: String, id: String) {
        when (collection) {
            SyncCollections.MEMBERS -> dao.deleteMember(id)
            SyncCollections.EXPENSES -> dao.deleteExpense(id)
            SyncCollections.SETTLEMENTS -> dao.deleteSettlement(id)
            SyncCollections.REQUESTS -> dao.deleteRequest(id)
            SyncCollections.COMMENTS -> dao.deleteComment(id)
            SyncCollections.ACTIVITY -> dao.deleteActivity(id)
        }
    }

    private suspend fun localIds(tripId: String, collection: String): List<String> = when (collection) {
        SyncCollections.MEMBERS -> dao.getMembers(tripId).map { it.id }
        SyncCollections.EXPENSES -> dao.getExpenses(tripId).map { it.id }
        SyncCollections.SETTLEMENTS -> dao.getSettlements(tripId).map { it.id }
        SyncCollections.REQUESTS -> dao.getRequests(tripId).map { it.id }
        SyncCollections.COMMENTS -> dao.getComments(tripId).map { it.id }
        SyncCollections.ACTIVITY -> dao.getActivity(tripId).map { it.id }
        else -> emptyList()
    }

    // ------------------------------------------------------------- helpers

    private enum class RemoteResult { Ok, Denied, Retry }

    /** Runs a Firestore call with a timeout. Offline / timeouts → Retry; permission errors → Denied. */
    private suspend fun remote(timeoutMs: Long = 20_000, block: suspend () -> Unit): RemoteResult {
        val outcome = withTimeoutOrNull(timeoutMs) { runCatching { block() } } ?: return RemoteResult.Retry
        val error = outcome.exceptionOrNull() ?: return RemoteResult.Ok
        Log.w(TAG, "remote call failed", error)
        return if (error.isPermissionDenied() || error.isNotFound()) RemoteResult.Denied else RemoteResult.Retry
    }

    private fun Throwable.isPermissionDenied(): Boolean =
        (this as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED

    private fun Throwable.isNotFound(): Boolean =
        (this as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.NOT_FOUND

    companion object {
        private const val TAG = "SyncEngine"
        const val TRIPS = "trips"
        const val INVITES = "invites"
        const val ACCESS = "access"
        /** Firestore's limit on writes in one batch. */
        private const val MAX_BATCH_WRITES = 500
        private const val BATCH_TIMEOUT_MS = 30_000L
        private val SUBCOLLECTIONS = listOf(
            SyncCollections.MEMBERS,
            SyncCollections.EXPENSES,
            SyncCollections.SETTLEMENTS,
            SyncCollections.REQUESTS,
            SyncCollections.COMMENTS,
            SyncCollections.ACTIVITY
        )
        private val ORDER = listOf(
            SyncCollections.TRIP,
            SyncCollections.MEMBERS,
            SyncCollections.EXPENSES,
            SyncCollections.SETTLEMENTS,
            SyncCollections.REQUESTS,
            SyncCollections.COMMENTS,
            SyncCollections.ACTIVITY,
            SyncCollections.INVITES
        )
    }
}
