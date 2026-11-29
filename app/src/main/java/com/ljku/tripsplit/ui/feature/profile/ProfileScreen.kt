package com.ljku.tripsplit.ui.feature.profile

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.BuildConfig
import com.ljku.tripsplit.notifications.Notifications
import com.ljku.tripsplit.sync.SyncState
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.CapsuleShape
import com.ljku.tripsplit.ui.design.GlassLargeTitle
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassSegmentedControl
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.MinTouchTarget
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.SectionHeader
import com.ljku.tripsplit.ui.design.SkeletonBlock
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.SurfaceCard
import com.ljku.tripsplit.ui.design.ThemeMode
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.TsTextField
import com.ljku.tripsplit.ui.design.rememberHaptics
import com.ljku.tripsplit.ui.feature.stats.bleedHorizontally
import kotlinx.coroutines.launch

@Composable
fun ProfileRoute(bottomBar: @Composable () -> Unit) {
    val vm = appViewModel { container, handle -> ProfileViewModel(container, handle) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var systemAllowsNotifications by remember { mutableStateOf(notificationsAllowed(context)) }
    // Android 13+: the setting defaults to on, but the permission may never have been asked for.
    var permissionMissing by remember { mutableStateOf(needsNotificationPermission(context)) }

    // The user may change notification access in Settings and come back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        systemAllowsNotifications = notificationsAllowed(context)
        permissionMissing = needsNotificationPermission(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        systemAllowsNotifications = notificationsAllowed(context)
        permissionMissing = needsNotificationPermission(context)
        vm.onNotificationPermissionResult(granted)
    }

    LaunchedEffect(vm) {
        vm.messages.collect { message ->
            launch {
                val result = snackbar.showSnackbar(
                    message = message.text,
                    actionLabel = if (message.openSettings) "Settings" else null,
                    duration = if (message.openSettings) SnackbarDuration.Long else SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed && message.openSettings) {
                    if (!openNotificationSettings(context)) vm.onSettingsUnavailable()
                }
            }
        }
    }

    // Leaving the tab keeps valid edits; a rotation keeps them as drafts instead.
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(vm, activity) {
        onDispose {
            if (activity?.isChangingConfigurations != true) vm.saveOnLeave()
        }
    }

    val actions = remember(vm, context, permissionLauncher, systemAllowsNotifications) {
        ProfileActions(
            onNameChange = vm::onNameChange,
            onSaveName = vm::saveName,
            onUpiChange = vm::onUpiChange,
            onSaveUpi = vm::saveUpi,
            onUpiCopied = {
                // Android 13+ shows its own clipboard confirmation.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) vm.onUpiCopied()
            },
            onThemeChange = vm::setThemeMode,
            onNotificationsChange = { enable ->
                when {
                    !enable -> vm.turnNotificationsOff()
                    needsNotificationPermission(context) ->
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else -> vm.turnNotificationsOn(systemAllowsNotifications)
                }
            },
            onOpenNotificationSettings = {
                when {
                    // Ask first; if it was denied for good, the result offers Settings instead.
                    needsNotificationPermission(context) ->
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    !openNotificationSettings(context) -> vm.onSettingsUnavailable()
                }
            },
            onSyncNow = vm::syncNow,
        )
    }

    ProfileScreen(
        state = state,
        bottomBar = bottomBar,
        snackbar = snackbar,
        systemAllowsNotifications = systemAllowsNotifications,
        permissionMissing = permissionMissing,
        actions = actions,
    )
}

/** Stable bundle of callbacks so the screen doesn't take a dozen lambdas. */
private class ProfileActions(
    val onNameChange: (String) -> Unit,
    val onSaveName: () -> Unit,
    val onUpiChange: (String) -> Unit,
    val onSaveUpi: () -> Unit,
    val onUpiCopied: () -> Unit,
    val onThemeChange: (ThemeMode) -> Unit,
    val onNotificationsChange: (Boolean) -> Unit,
    val onOpenNotificationSettings: () -> Unit,
    val onSyncNow: () -> Unit,
)

@Composable
private fun ProfileScreen(
    state: ProfileUiState,
    bottomBar: @Composable () -> Unit,
    snackbar: SnackbarHostState,
    systemAllowsNotifications: Boolean,
    permissionMissing: Boolean,
    actions: ProfileActions,
) {
    GlassScaffold(bottomBar = bottomBar, snackbarHostState = snackbar) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentPadding = PaddingValues(
                start = Spacing.lg,
                end = Spacing.lg,
                top = padding.calculateTopPadding() + Spacing.sm,
                bottom = padding.calculateBottomPadding() + Spacing.xl,
            ),
        ) {
            item(key = "title", contentType = "title") {
                GlassLargeTitle(title = "Profile", modifier = Modifier.bleedHorizontally(Spacing.lg))
            }

            if (state.loading) {
                item(key = "loading", contentType = "loading") {
                    Column(
                        modifier = Modifier.padding(top = Spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
                    ) {
                        SkeletonBlock(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(96.dp),
                            shape = RoundedCornerShape(Radius.xl),
                        )
                        SkeletonList(rows = 4)
                    }
                }
                return@LazyColumn
            }

            item(key = "identity", contentType = "identity") {
                val clipboard = LocalClipboardManager.current
                IdentityCard(
                    state = state,
                    onCopyUpi = {
                        clipboard.setText(AnnotatedString(state.savedUpi))
                        actions.onUpiCopied()
                    },
                    modifier = Modifier.padding(top = Spacing.lg),
                )
            }

            item(key = "details-header", contentType = "header") {
                SectionHeader(title = "Your details", modifier = Modifier.padding(top = Spacing.xl))
            }
            item(key = "details", contentType = "details") {
                DetailsCard(state, actions)
            }

            item(key = "appearance-header", contentType = "header") {
                SectionHeader(title = "Appearance", modifier = Modifier.padding(top = Spacing.xl))
            }
            item(key = "appearance", contentType = "appearance") {
                AppearanceCard(themeMode = state.themeMode, onThemeChange = actions.onThemeChange)
            }

            item(key = "notifications-header", contentType = "header") {
                SectionHeader(title = "Notifications", modifier = Modifier.padding(top = Spacing.xl))
            }
            item(key = "notifications", contentType = "notifications") {
                NotificationsGroup(
                    enabled = state.notificationsEnabled,
                    systemAllows = systemAllowsNotifications,
                    permissionMissing = permissionMissing,
                    onChange = actions.onNotificationsChange,
                    onOpenSettings = actions.onOpenNotificationSettings,
                )
            }

            item(key = "sync-header", contentType = "header") {
                SectionHeader(title = "Sync", modifier = Modifier.padding(top = Spacing.xl))
            }
            item(key = "sync", contentType = "sync") {
                SyncGroup(syncState = state.syncState, pending = state.pendingUploads, onSyncNow = actions.onSyncNow)
            }

            item(key = "stats-header", contentType = "header") {
                SectionHeader(title = "Your stats", modifier = Modifier.padding(top = Spacing.xl))
            }
            item(key = "stats", contentType = "stats") {
                StatsCard(state.stats)
            }

            item(key = "privacy-header", contentType = "header") {
                SectionHeader(title = "Privacy", modifier = Modifier.padding(top = Spacing.xl))
            }
            item(key = "privacy", contentType = "privacy") {
                PrivacyGroup()
            }

            item(key = "about-header", contentType = "header") {
                SectionHeader(title = "About", modifier = Modifier.padding(top = Spacing.xl))
            }
            item(key = "about", contentType = "about") {
                ListGroup {
                    InfoRow(
                        icon = Icons.Rounded.Info,
                        title = "TripSplit ${BuildConfig.VERSION_NAME}",
                        body = "Split group trip costs with friends and settle up over UPI.",
                        showDivider = false,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Identity and details
// ---------------------------------------------------------------------------------------------

@Composable
private fun IdentityCard(state: ProfileUiState, onCopyUpi: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Avatar(name = state.savedName.ifBlank { "You" }, size = 64.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
            ) {
                Text(
                    text = state.savedName.ifBlank { "Add your name" },
                    style = Ts.type.title2,
                    color = if (state.savedName.isBlank()) colors.textSecondary else colors.textPrimary,
                    maxLines = 2,
                )
                Text(
                    text = state.savedUpi.ifBlank { "No UPI ID yet" },
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                    maxLines = 2,
                )
            }
            if (state.savedUpi.isNotEmpty()) {
                IconButton(onClick = onCopyUpi) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy UPI ID",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailsCard(state: ProfileUiState, actions: ProfileActions) {
    val colors = Ts.colors
    val focusManager = LocalFocusManager.current
    var nameFocused by remember { mutableStateOf(false) }
    var upiFocused by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        SurfaceCard(modifier = Modifier.fillMaxWidth()) {
            TsTextField(
                value = state.nameText,
                onValueChange = actions.onNameChange,
                label = "Your name",
                placeholder = "What friends call you",
                isError = state.nameError != null,
                supportingText = state.nameError
                    ?: "Your default name when you create a new trip. Trips you're already in keep their names.",
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = {
                    actions.onSaveName()
                    focusManager.clearFocus()
                }),
                leadingIcon = Icons.Rounded.Person,
                modifier = Modifier.onFocusChanged { focus ->
                    if (nameFocused && !focus.isFocused) actions.onSaveName()
                    nameFocused = focus.isFocused
                },
            )

            Spacer(Modifier.height(Spacing.lg))

            TsTextField(
                value = state.upiText,
                onValueChange = actions.onUpiChange,
                label = "UPI ID",
                placeholder = "name@bank",
                isError = state.upiError != null,
                supportingText = state.upiError
                    ?: "Friends pay you here when settling up. Saving also updates you in every trip you're in. " +
                    "Leave it empty to remove it.",
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = {
                    actions.onSaveUpi()
                    focusManager.clearFocus()
                }),
                leadingIcon = Icons.Rounded.AccountBalanceWallet,
                trailing = {
                    if (state.savingUpi) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(20.dp)
                                .semantics { stateDescription = "Saving" },
                            color = colors.accent,
                            strokeWidth = 2.dp,
                        )
                    }
                },
                modifier = Modifier.onFocusChanged { focus ->
                    if (upiFocused && !focus.isFocused) actions.onSaveUpi()
                    upiFocused = focus.isFocused
                },
            )
        }
        Text(
            text = "Changes save when you tap Done on the keyboard or move to another field.",
            style = Ts.type.footnote,
            color = colors.textSecondary,
            modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Settings groups
// ---------------------------------------------------------------------------------------------

private val ThemeOptions = listOf(
    ThemeMode.SYSTEM to "System",
    ThemeMode.LIGHT to "Light",
    ThemeMode.DARK to "Dark",
)

@Composable
private fun AppearanceCard(themeMode: ThemeMode, onThemeChange: (ThemeMode) -> Unit) {
    val colors = Ts.colors
    val haptics = rememberHaptics()
    val labels = remember { ThemeOptions.map { it.second } }
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = "Theme", style = Ts.type.headline, color = colors.textPrimary)
        Spacer(Modifier.height(Spacing.sm))
        GlassSegmentedControl(
            options = labels,
            selectedIndex = ThemeOptions.indexOfFirst { it.first == themeMode },
            onSelect = { index ->
                val mode = ThemeOptions[index].first
                if (mode != themeMode) {
                    haptics.tap()
                    onThemeChange(mode)
                }
            },
        )
        Text(
            text = "System follows your phone's light or dark setting.",
            style = Ts.type.footnote,
            color = colors.textSecondary,
            modifier = Modifier.padding(top = Spacing.sm),
        )
    }
}

@Composable
private fun NotificationsGroup(
    enabled: Boolean,
    systemAllows: Boolean,
    permissionMissing: Boolean,
    onChange: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = Ts.colors
    val haptics = rememberHaptics()
    // The switch shows what will really happen: on only when the setting is on AND the phone allows them
    // (on Android 13+ that includes the permission). Turning it on asks for whatever is missing.
    val on = enabled && systemAllows
    val blocked = enabled && !systemAllows
    ListGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = on,
                    role = Role.Switch,
                    onValueChange = { value ->
                        haptics.tap()
                        onChange(value)
                    },
                )
                .heightIn(min = 56.dp)
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            SettingIcon(
                icon = if (on) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                tint = if (on) colors.accent else colors.textSecondary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Trip updates", style = Ts.type.body, color = colors.textPrimary)
                Text(
                    text = "New expenses, payments, requests and budget alerts from your trips.",
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                )
            }
            // The row is the toggle; the switch only shows its state.
            Switch(checked = on, onCheckedChange = null)
        }
        if (blocked) {
            ListRow(
                title = if (permissionMissing) "Allow notifications" else "Open notification settings",
                subtitle = if (permissionMissing) {
                    "TripSplit needs your permission to show trip updates."
                } else {
                    "Notifications are off for TripSplit in your phone's settings."
                },
                titleColor = colors.accent,
                onClick = onOpenSettings,
                showDivider = false,
            )
        }
    }
}

private class SyncInfo(val icon: ImageVector, val tint: Color, val title: String, val body: String)

@Composable
private fun SyncGroup(syncState: SyncState, pending: Int, onSyncNow: () -> Unit) {
    val colors = Ts.colors
    val changes = if (pending == 1) "1 change" else "$pending changes"
    val info: SyncInfo = when (syncState) {
        SyncState.SYNCING -> SyncInfo(
            icon = Icons.Rounded.Sync,
            tint = colors.accent,
            title = "Syncing",
            body = if (pending > 0) "Uploading $changes." else "Checking for changes.",
        )
        SyncState.OFFLINE -> SyncInfo(
            icon = Icons.Rounded.CloudOff,
            tint = colors.warning,
            title = "Waiting for a connection",
            body = if (pending > 0) {
                "$changes will upload when you're back online."
            } else {
                "Changes upload when you're back online."
            },
        )
        SyncState.ERROR -> SyncInfo(
            icon = Icons.Rounded.SyncProblem,
            tint = colors.negative,
            title = "Couldn't sync some changes",
            body = "Try again. If it keeps happening, ask the trip manager for a new invite link.",
        )
        SyncState.IDLE -> if (pending > 0) {
            SyncInfo(
                icon = Icons.Rounded.CloudUpload,
                tint = colors.accent,
                title = "$changes waiting to upload",
                body = "They upload automatically when you're online.",
            )
        } else {
            SyncInfo(
                icon = Icons.Rounded.CloudDone,
                tint = colors.positive,
                title = "Up to date",
                body = "Your trips are synced with everyone in them.",
            )
        }
    }
    val icon = info.icon
    val tint = info.tint
    val title = info.title
    val body = info.body
    val syncing = syncState == SyncState.SYNCING
    ListGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.md, bottom = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            SettingIcon(icon = icon, tint = tint)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
            ) {
                Text(text = title, style = Ts.type.body, color = colors.textPrimary)
                Text(text = body, style = Ts.type.subheadline, color = colors.textSecondary)
            }
            if (syncing) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(horizontal = Spacing.md)
                        .size(20.dp)
                        .semantics { stateDescription = "Syncing" },
                    color = colors.accent,
                    strokeWidth = 2.dp,
                )
            } else {
                TextAction(text = "Sync now", onClick = onSyncNow)
            }
        }
    }
}

@Composable
private fun StatsCard(stats: ProfileStats?) {
    if (stats == null) {
        SkeletonBlock(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp),
            shape = RoundedCornerShape(Radius.xl),
        )
        return
    }
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            StatCell(value = stats.trips, label = if (stats.trips == 1) "Trip" else "Trips", modifier = Modifier.weight(1f))
            StatCell(value = stats.friends, label = if (stats.friends == 1) "Friend" else "Friends", modifier = Modifier.weight(1f))
            StatCell(value = stats.expenses, label = if (stats.expenses == 1) "Expense" else "Expenses", modifier = Modifier.weight(1f))
        }
        Text(
            text = "Counts trips on this phone that you're part of.",
            style = Ts.type.footnote,
            color = Ts.colors.textSecondary,
            modifier = Modifier.padding(top = Spacing.md),
        )
    }
}

@Composable
private fun StatCell(value: Int, label: String, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = value.toString(),
            style = Ts.type.amountLarge,
            color = colors.textPrimary,
            maxLines = 1,
        )
        Text(text = label, style = Ts.type.footnote, color = colors.textSecondary, maxLines = 1)
    }
}

@Composable
private fun PrivacyGroup() {
    ListGroup {
        InfoRow(
            icon = Icons.Rounded.PhoneAndroid,
            title = "Stored on this phone, synced for your group",
            body = "Your trips are stored on this phone and synced through Firebase so people in the same trip can see them.",
        )
        InfoRow(
            icon = Icons.Rounded.Link,
            title = "Invite only",
            body = "Only people with an invite link can join a trip.",
        )
        InfoRow(
            icon = Icons.Rounded.VerifiedUser,
            title = "No account needed",
            body = "TripSplit signs in anonymously, so there's no email, phone number or password to share.",
        )
        InfoRow(
            icon = Icons.Rounded.Payments,
            title = "Payments stay in your UPI app",
            body = "TripSplit opens your UPI app to pay. It never sees your bank details or UPI PIN.",
        )
        InfoRow(
            icon = Icons.Rounded.Block,
            title = "No ads or tracking",
            body = "TripSplit shows no ads and doesn't track what you do.",
            showDivider = false,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Small parts
// ---------------------------------------------------------------------------------------------

/** Icon on a soft accent tile (decorative: the row's text says everything). */
@Composable
private fun SettingIcon(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(Radius.md))
            .background(tint.copy(alpha = if (Ts.colors.isDark) 0.18f else 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Row with a title and a paragraph that is never cut off (ListRow limits subtitles to two lines). */
@Composable
private fun InfoRow(
    icon: ImageVector,
    title: String,
    body: String,
    showDivider: Boolean = true,
) {
    val colors = Ts.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            SettingIcon(icon = icon, tint = colors.accent)
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = Ts.type.body, color = colors.textPrimary)
                Text(text = body, style = Ts.type.subheadline, color = colors.textSecondary)
            }
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.lg + 40.dp + Spacing.md)
                    .height(1.dp)
                    .background(colors.separator),
            )
        }
    }
}

/** Accent text button with a 48dp touch target. */
@Composable
private fun TextAction(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    val colors = Ts.colors
    Box(
        modifier = Modifier
            .heightIn(min = MinTouchTarget)
            .clip(CapsuleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Ts.type.headline,
            color = if (enabled) colors.accent else colors.textTertiary,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Platform helpers
// ---------------------------------------------------------------------------------------------

private fun notificationsAllowed(context: Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled()

private fun needsNotificationPermission(context: Context): Boolean = Notifications.needsPermission(context)

/** Opens this app's notification settings (or its app info page). Returns false when neither exists. */
private fun openNotificationSettings(context: Context): Boolean {
    val appDetails = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    )
    val notificationSettings = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        appDetails
    }
    return tryStart(context, notificationSettings) || tryStart(context, appDetails)
}

private fun tryStart(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (e: ActivityNotFoundException) {
    false
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
