package com.ljku.tripsplit.ui.feature.profile

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.RepositoryException
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.domain.TripIdentity
import com.ljku.tripsplit.sync.SyncState
import com.ljku.tripsplit.ui.design.ThemeMode
import com.ljku.tripsplit.ui.feature.insights.FriendKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ProfileUiState(
    val loading: Boolean = true,
    /** What the name field shows: the unsaved draft, or the saved name. */
    val nameText: String = "",
    val savedName: String = "",
    val nameError: String? = null,
    /** What the UPI field shows: the unsaved draft, or the saved UPI ID. */
    val upiText: String = "",
    val savedUpi: String = "",
    val upiError: String? = null,
    val savingUpi: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val notificationsEnabled: Boolean = true,
    val syncState: SyncState = SyncState.IDLE,
    val pendingUploads: Int = 0,
    /** Null until the trips have loaded. */
    val stats: ProfileStats? = null,
) {
    val upiDirty: Boolean get() = upiText.trim() != savedUpi
}

@Immutable
data class ProfileStats(val trips: Int, val friends: Int, val expenses: Int)

/** One-off message for the snackbar. [openSettings] adds a "Settings" action (notification settings). */
data class ProfileMessage(val text: String, val openSettings: Boolean = false)

private data class FormFlags(
    val nameErrorShown: Boolean = false,
    val upiErrorShown: Boolean = false,
    val savingUpi: Boolean = false,
)

private data class FormPart(
    val nameText: String,
    val savedName: String,
    val nameError: String?,
    val upiText: String,
    val savedUpi: String,
    val upiError: String?,
    val savingUpi: Boolean,
)

private data class SettingsPart(
    val themeMode: ThemeMode,
    val notificationsEnabled: Boolean,
    val syncState: SyncState,
    val pendingUploads: Int,
)

class ProfileViewModel(
    private val container: AppContainer,
    private val handle: SavedStateHandle,
) : ViewModel() {

    private val prefs = container.userPreferences
    private val repository = container.repository
    private val themePreferences = container.themePreferences

    /** Unsaved edits survive rotation and process death; null means "not editing". */
    private val nameDraft: StateFlow<String?> = handle.getStateFlow(KEY_NAME_DRAFT, null)
    private val upiDraft: StateFlow<String?> = handle.getStateFlow(KEY_UPI_DRAFT, null)
    private val flags = MutableStateFlow(FormFlags())

    private val _messages = Channel<ProfileMessage>(Channel.BUFFERED)
    val messages: Flow<ProfileMessage> = _messages.receiveAsFlow()

    private val form: Flow<FormPart> = combine(
        prefs.displayName,
        nameDraft,
        prefs.upiId,
        upiDraft,
        flags,
    ) { savedName, nameEdit, savedUpi, upiEdit, f ->
        val nameText = nameEdit ?: savedName
        val upiText = upiEdit ?: savedUpi
        FormPart(
            nameText = nameText,
            savedName = savedName,
            nameError = if (f.nameErrorShown && nameText.isBlank()) "Enter your name" else null,
            upiText = upiText,
            savedUpi = savedUpi,
            upiError = if (f.upiErrorShown && upiText.isNotBlank() && !isValidUpi(upiText.trim())) {
                "Enter a UPI ID like name@bank"
            } else {
                null
            },
            savingUpi = f.savingUpi,
        )
    }

    private val settings: Flow<SettingsPart> = combine(
        themePreferences.themeMode,
        prefs.notificationsEnabled,
        container.sync.state,
        repository.observePendingSyncCount(),
    ) { theme, notifications, sync, pending ->
        SettingsPart(theme, notifications, sync, pending)
    }

    private val stats: Flow<ProfileStats?> = combine(
        repository.observeTrips(),
        repository.observeAllMembers(),
        repository.observeAllExpenses(),
        prefs.identities,
    ) { trips, members, expenses, identities ->
        computeStats(trips, members, expenses, identities)
    }
        .flowOn(Dispatchers.Default)
        .onStart { emit(null) }

    val state: StateFlow<ProfileUiState> = combine(form, settings, stats) { f, s, st ->
        ProfileUiState(
            loading = false,
            nameText = f.nameText,
            savedName = f.savedName,
            nameError = f.nameError,
            upiText = f.upiText,
            savedUpi = f.savedUpi,
            upiError = f.upiError,
            savingUpi = f.savingUpi,
            themeMode = s.themeMode,
            notificationsEnabled = s.notificationsEnabled,
            syncState = s.syncState,
            pendingUploads = s.pendingUploads,
            stats = st,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileUiState())

    // ------------------------------------------------------------------ name

    fun onNameChange(value: String) {
        setDraft(KEY_NAME_DRAFT, value.take(MAX_NAME_LENGTH))
        if (flags.value.nameErrorShown) flags.update { it.copy(nameErrorShown = false) }
    }

    /** Called on IME Done and when the field loses focus. */
    fun saveName() {
        val draft = nameDraft.value ?: return
        val trimmed = draft.trim()
        when {
            trimmed.isEmpty() -> flags.update { it.copy(nameErrorShown = true) }
            trimmed == prefs.displayName.value -> setDraft(KEY_NAME_DRAFT, null)
            else -> {
                prefs.setDisplayName(trimmed)
                setDraft(KEY_NAME_DRAFT, null)
                send(ProfileMessage("Name saved"))
            }
        }
    }

    // ------------------------------------------------------------------- UPI

    fun onUpiChange(value: String) {
        setDraft(KEY_UPI_DRAFT, value.filterNot { it.isWhitespace() }.take(MAX_UPI_LENGTH))
        if (flags.value.upiErrorShown) flags.update { it.copy(upiErrorShown = false) }
    }

    /** Called on IME Done, the Save button and when the field loses focus. Clearing the field removes the UPI ID. */
    fun saveUpi() {
        val draft = upiDraft.value ?: return
        val trimmed = draft.trim()
        if (trimmed == prefs.upiId.value) {
            setDraft(KEY_UPI_DRAFT, null)
            return
        }
        if (trimmed.isNotEmpty() && !isValidUpi(trimmed)) {
            flags.update { it.copy(upiErrorShown = true) }
            return
        }
        if (flags.value.savingUpi) return
        flags.update { it.copy(savingUpi = true) }
        // App scope (on the main thread, for SavedStateHandle): leaving the tab mid-save must not
        // cancel it halfway through updating the trips.
        container.appScope.launch(Dispatchers.Main.immediate) {
            try {
                repository.updateMyUpiEverywhere(trimmed)
                setDraft(KEY_UPI_DRAFT, null)
                val tripCount = prefs.identities.value.size
                val text = when {
                    trimmed.isEmpty() -> "UPI ID removed"
                    tripCount == 0 -> "UPI ID saved"
                    tripCount == 1 -> "UPI ID saved and updated in your trip"
                    else -> "UPI ID saved and updated in your $tripCount trips"
                }
                send(ProfileMessage(text))
            } catch (e: CancellationException) {
                throw e
            } catch (e: RepositoryException) {
                send(ProfileMessage(e.message ?: SAVE_ERROR))
            } catch (e: Exception) {
                send(ProfileMessage(SAVE_ERROR))
            } finally {
                flags.update { it.copy(savingUpi = false) }
            }
        }
    }

    fun onUpiCopied() = send(ProfileMessage("UPI ID copied"))

    /**
     * The screen is going away for real (not a rotation): keep valid edits instead of leaving them
     * half-done. Invalid edits stay as drafts so nothing is silently thrown away.
     */
    fun saveOnLeave() {
        nameDraft.value?.trim()?.let { name ->
            when {
                name.isEmpty() -> setDraft(KEY_NAME_DRAFT, null)
                name != prefs.displayName.value -> {
                    prefs.setDisplayName(name)
                    setDraft(KEY_NAME_DRAFT, null)
                }
                else -> setDraft(KEY_NAME_DRAFT, null)
            }
        }
        val upi = upiDraft.value?.trim() ?: return
        if (flags.value.savingUpi) return
        when {
            upi == prefs.upiId.value -> setDraft(KEY_UPI_DRAFT, null)
            upi.isEmpty() || isValidUpi(upi) -> {
                setDraft(KEY_UPI_DRAFT, null)
                // App scope: the save must finish even if this screen's ViewModel is cleared.
                container.appScope.launch { runCatching { repository.updateMyUpiEverywhere(upi) } }
            }
        }
    }

    // ------------------------------------------------------------ appearance

    fun setThemeMode(mode: ThemeMode) = themePreferences.setThemeMode(mode)

    // --------------------------------------------------------- notifications

    fun turnNotificationsOff() = prefs.setNotificationsEnabled(false)

    /** Permission was already granted (or isn't needed on this Android version). */
    fun turnNotificationsOn(systemAllowsNotifications: Boolean) {
        prefs.setNotificationsEnabled(true)
        if (!systemAllowsNotifications) {
            send(ProfileMessage("Notifications are turned off for TripSplit in your phone's settings.", openSettings = true))
        }
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        // Answered here, so the one-time card on the trips screen never asks again.
        prefs.setNotificationPromptHandled()
        prefs.setNotificationsEnabled(granted)
        if (granted) {
            send(ProfileMessage("Notifications turned on"))
        } else {
            send(
                ProfileMessage(
                    "Notifications are blocked. To allow them, open Settings, then Notifications.",
                    openSettings = true,
                ),
            )
        }
    }

    fun onSettingsUnavailable() = send(ProfileMessage("Couldn't open Settings on this phone."))

    // ------------------------------------------------------------------- sync

    fun syncNow() {
        container.sync.requestSync()
        if (container.sync.state.value == SyncState.OFFLINE) {
            send(ProfileMessage("You're offline. Changes upload when you're back online."))
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun setDraft(key: String, value: String?) {
        handle[key] = value
    }

    private fun send(message: ProfileMessage) {
        _messages.trySend(message)
    }

    companion object {
        private const val KEY_NAME_DRAFT = "profile_name_draft"
        private const val KEY_UPI_DRAFT = "profile_upi_draft"
        private const val MAX_NAME_LENGTH = 40
        private const val MAX_UPI_LENGTH = 320
        private const val SAVE_ERROR = "Couldn't save. Check your connection and try again."

        private val UPI_REGEX = Regex("^[a-zA-Z0-9._-]{2,256}@[a-zA-Z][a-zA-Z0-9]{1,63}$")

        fun isValidUpi(value: String): Boolean = UPI_REGEX.matches(value)

        /** Only trips where this phone knows who I am count as mine. */
        internal fun computeStats(
            trips: List<Trip>,
            members: List<Member>,
            expenses: List<Expense>,
            identities: Map<String, TripIdentity>,
        ): ProfileStats? {
            val myTripIds = trips.map { it.id }.filter { identities.containsKey(it) }.toSet()
            val friends = members.filter { member ->
                member.tripId in myTripIds && !member.isKitty && member.id != identities[member.tripId]?.memberId
            }
            val friendKeys = FriendKeys(identities)
            return ProfileStats(
                trips = myTripIds.size,
                friends = friends.map { friendKeys.keyOf(it) }.distinct().size,
                expenses = expenses.count { it.tripId in myTripIds },
            )
        }
    }
}
