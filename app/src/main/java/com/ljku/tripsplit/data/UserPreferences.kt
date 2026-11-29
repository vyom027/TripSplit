package com.ljku.tripsplit.data

import android.content.Context
import androidx.core.content.edit
import com.ljku.tripsplit.domain.MemberRole
import com.ljku.tripsplit.domain.TripIdentity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Device-level settings and the per-trip identity ("which member am I in this trip").
 * Identity is always by member id, never by matching names.
 */
class UserPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("user_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _displayName = MutableStateFlow(prefs.getString(KEY_NAME, "") ?: "")
    /** The name this person usually goes by. Used as the default when creating a trip. */
    val displayName: StateFlow<String> = _displayName.asStateFlow()

    private val _upiId = MutableStateFlow(prefs.getString(KEY_UPI, "") ?: "")
    val upiId: StateFlow<String> = _upiId.asStateFlow()

    private val _notificationsEnabled = MutableStateFlow(prefs.getBoolean(KEY_NOTIFICATIONS, true))
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled.asStateFlow()

    private val _notificationPromptHandled = MutableStateFlow(prefs.getBoolean(KEY_NOTIFICATION_PROMPT, false))
    /** The one-time "turn on notifications" card on the trips screen was answered (Turn on or Not now). */
    val notificationPromptHandled: StateFlow<Boolean> = _notificationPromptHandled.asStateFlow()

    private val _identities = MutableStateFlow(loadIdentities())
    /** tripId → identity, updated whenever a trip is joined, created or left. */
    val identities: StateFlow<Map<String, TripIdentity>> = _identities.asStateFlow()

    fun setDisplayName(value: String) {
        prefs.edit { putString(KEY_NAME, value.trim()) }
        _displayName.value = value.trim()
    }

    fun setUpiId(value: String) {
        prefs.edit { putString(KEY_UPI, value.trim()) }
        _upiId.value = value.trim()
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_NOTIFICATIONS, enabled) }
        _notificationsEnabled.value = enabled
    }

    fun setNotificationPromptHandled() {
        prefs.edit { putBoolean(KEY_NOTIFICATION_PROMPT, true) }
        _notificationPromptHandled.value = true
    }

    fun lastPayerId(tripId: String): String? = prefs.getString("$KEY_PAYER$tripId", null)

    fun setLastPayerId(tripId: String, memberId: String) {
        prefs.edit { putString("$KEY_PAYER$tripId", memberId) }
    }

    fun identityFor(tripId: String): TripIdentity? = _identities.value[tripId]

    fun memberIdFor(tripId: String): String? = identityFor(tripId)?.memberId

    fun isManager(tripId: String): Boolean = identityFor(tripId)?.role == MemberRole.MANAGER

    /** Remembers which member this device is in [identity.tripId]. Fills the profile name/UPI only if still empty. */
    fun claim(identity: TripIdentity, memberName: String? = null, upi: String? = null) {
        prefs.edit {
            putString(
                "$KEY_ID${identity.tripId}",
                json.encodeToString(
                    StoredIdentity.serializer(),
                    StoredIdentity(identity.tripId, identity.memberId, identity.role.name, identity.token)
                )
            )
        }
        _identities.value = _identities.value + (identity.tripId to identity)
        if (_displayName.value.isBlank() && !memberName.isNullOrBlank()) setDisplayName(memberName)
        if (_upiId.value.isBlank() && !upi.isNullOrBlank()) setUpiId(upi)
    }

    fun forget(tripId: String) {
        prefs.edit {
            remove("$KEY_ID$tripId")
            remove("$KEY_PAYER$tripId")
            remove("$KEY_MIGRATED$tripId")
            remove("$KEY_LEGACY$tripId")
        }
        _identities.value = _identities.value - tripId
    }

    /** Whether this device already registered its Firestore access for the trip. */
    fun isAccessRegistered(tripId: String): Boolean = prefs.getBoolean("$KEY_MIGRATED$tripId", false)

    fun setAccessRegistered(tripId: String, registered: Boolean = true) {
        prefs.edit { putBoolean("$KEY_MIGRATED$tripId", registered) }
    }

    /** Whether a version 1 trip managed on this device has been queued for a full upload. */
    fun isLegacyMigrated(tripId: String): Boolean = prefs.getBoolean("$KEY_LEGACY$tripId", false)

    fun setLegacyMigrated(tripId: String) {
        prefs.edit { putBoolean("$KEY_LEGACY$tripId", true) }
    }

    /** Whether the one-time cleanup of identities without a local trip has run (see TripRepository). */
    fun isOrphanIdentityCleanupDone(): Boolean = prefs.getBoolean(KEY_ORPHAN_CLEANUP, false)

    fun setOrphanIdentityCleanupDone() {
        prefs.edit { putBoolean(KEY_ORPHAN_CLEANUP, true) }
    }

    /** Timestamp of the newest activity entry the user has been notified about. */
    var lastNotifiedActivityAt: Long
        get() = prefs.getLong(KEY_LAST_NOTIFIED, 0L)
        set(value) = prefs.edit { putLong(KEY_LAST_NOTIFIED, value) }

    /** Highest budget threshold (0, 80, 100) already announced for a trip + category. */
    fun budgetAlertLevel(tripId: String, category: String): Int =
        prefs.getInt("$KEY_BUDGET$tripId:$category", 0)

    fun setBudgetAlertLevel(tripId: String, category: String, level: Int) {
        prefs.edit { putInt("$KEY_BUDGET$tripId:$category", level) }
    }

    private fun loadIdentities(): Map<String, TripIdentity> =
        prefs.all.entries
            .filter { it.key.startsWith(KEY_ID) && it.value is String }
            .mapNotNull { entry ->
                runCatching { json.decodeFromString(StoredIdentity.serializer(), entry.value as String) }
                    .getOrNull()?.toDomain()
            }
            .associateBy { it.tripId }

    companion object {
        private const val KEY_NAME = "display_name"
        private const val KEY_UPI = "upi_id"
        private const val KEY_PAYER = "last_payer_"
        private const val KEY_ID = "identity_"
        private const val KEY_MIGRATED = "access_registered_"
        private const val KEY_NOTIFICATIONS = "notifications_enabled"
        private const val KEY_NOTIFICATION_PROMPT = "notification_prompt_handled"
        private const val KEY_LAST_NOTIFIED = "last_notified_activity_at"
        private const val KEY_BUDGET = "budget_alert_"
        private const val KEY_LEGACY = "legacy_migrated_"
        private const val KEY_ORPHAN_CLEANUP = "orphan_identity_cleanup_done"
    }
}

@Serializable
private data class StoredIdentity(
    val tripId: String,
    val memberId: String,
    val role: String,
    val token: String
) {
    fun toDomain() = TripIdentity(
        tripId = tripId,
        memberId = memberId,
        role = runCatching { MemberRole.valueOf(role) }.getOrDefault(MemberRole.MEMBER),
        token = token
    )
}
