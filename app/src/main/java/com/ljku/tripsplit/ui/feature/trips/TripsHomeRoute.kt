package com.ljku.tripsplit.ui.feature.trips

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.notifications.Notifications
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.common.shareText
import com.ljku.tripsplit.ui.design.AmountText
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.BalanceBadge
import com.ljku.tripsplit.ui.design.CapsuleShape
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.GlassButton
import com.ljku.tripsplit.ui.design.GlassDialog
import com.ljku.tripsplit.ui.design.GlassFab
import com.ljku.tripsplit.ui.design.GlassIconButton
import com.ljku.tripsplit.ui.design.GlassLargeTitle
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassSheet
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.SectionHeader
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.SurfaceCard
import com.ljku.tripsplit.ui.design.TripAccents
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.TsTextField
import com.ljku.tripsplit.ui.design.liquidGlass
import kotlinx.coroutines.launch

@Composable
fun TripsHomeRoute(
    bottomBar: @Composable () -> Unit,
    onOpenTrip: (String) -> Unit,
    onCreateTrip: () -> Unit,
    onEditTrip: (String) -> Unit,
) {
    val viewModel = appViewModel { container, handle -> TripsHomeViewModel(container, handle) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val joinInput by viewModel.joinInput.collectAsStateWithLifecycle()
    val joinSheet by viewModel.joinSheet.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showJoin by rememberSaveable { mutableStateOf(false) }
    var actionsTripId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmTripId by rememberSaveable { mutableStateOf<String?>(null) }
    val currentOnOpenTrip by rememberUpdatedState(onOpenTrip)

    // One-time notifications ask (Android 13+). Re-checked on resume: the permission can change in Settings.
    val notificationPromptPending by viewModel.notificationPromptPending.collectAsStateWithLifecycle()
    var notificationPermissionMissing by remember { mutableStateOf(Notifications.needsPermission(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationPermissionMissing = Notifications.needsPermission(context)
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationPermissionMissing = Notifications.needsPermission(context)
        viewModel.onNotificationPermissionResult(granted)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is TripsHomeEvent.Message -> launch { snackbarHostState.showSnackbar(event.text) }
                is TripsHomeEvent.Share -> shareText(context, event.text, event.title)
                is TripsHomeEvent.OpenTrip -> {
                    showJoin = false
                    currentOnOpenTrip(event.tripId)
                }
            }
        }
    }

    val openJoin = { showJoin = true }
    val isEmpty = !state.loading && state.totalTrips == 0
    // Asked only once there is a trip to hear about.
    val showNotificationCard = notificationPromptPending && notificationPermissionMissing &&
        !state.loading && state.totalTrips > 0

    GlassScaffold(
        bottomBar = bottomBar,
        floatingActionButton = {
            if (!isEmpty) {
                GlassFab(
                    icon = Icons.Rounded.Add,
                    contentDescription = "New trip",
                    onClick = onCreateTrip,
                    text = "New trip",
                )
            }
        },
        snackbarHostState = snackbarHostState,
        overlay = {
            JoinTripSheet(
                visible = showJoin,
                input = joinInput,
                state = joinSheet,
                onInputChange = viewModel::setJoinInput,
                onPaste = { viewModel.onPasted(clipboard.getText()?.text) },
                onJoin = viewModel::join,
                onDismiss = {
                    showJoin = false
                    viewModel.clearJoinError()
                },
            )
            TripActionsSheet(
                card = state.find(actionsTripId),
                onDismiss = { actionsTripId = null },
                onOpen = { card ->
                    actionsTripId = null
                    onOpenTrip(card.id)
                },
                onEdit = { card ->
                    actionsTripId = null
                    onEditTrip(card.id)
                },
                onShare = { card ->
                    actionsTripId = null
                    viewModel.shareSummary(card.id)
                },
                onDelete = { card ->
                    actionsTripId = null
                    confirmTripId = card.id
                },
            )
            DeleteTripDialog(
                card = state.find(confirmTripId),
                onConfirm = { card ->
                    confirmTripId = null
                    viewModel.deleteOrLeave(card)
                },
                onDismiss = { confirmTripId = null },
            )
        },
    ) { padding ->
        TripsList(
            state = state,
            query = query,
            padding = padding,
            onQueryChange = viewModel::setQuery,
            onToggleArchived = viewModel::toggleArchived,
            onOpenTrip = onOpenTrip,
            onShowActions = { actionsTripId = it },
            onCreateTrip = onCreateTrip,
            onJoin = openJoin,
            showNotificationCard = showNotificationCard,
            onTurnOnNotifications = {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            onDismissNotifications = viewModel::dismissNotificationPrompt,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// List
// ---------------------------------------------------------------------------------------------

@Composable
private fun TripsList(
    state: TripsHomeUiState,
    query: String,
    padding: PaddingValues,
    onQueryChange: (String) -> Unit,
    onToggleArchived: () -> Unit,
    onOpenTrip: (String) -> Unit,
    onShowActions: (String) -> Unit,
    onCreateTrip: () -> Unit,
    onJoin: () -> Unit,
    showNotificationCard: Boolean,
    onTurnOnNotifications: () -> Unit,
    onDismissNotifications: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Spacing.lg,
            end = Spacing.lg,
            top = padding.calculateTopPadding(),
            bottom = padding.calculateBottomPadding() + Spacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        item(key = "title", contentType = "title") {
            TitleRow(onJoin = onJoin)
        }
        if (state.waitingToSync) {
            item(key = "sync", contentType = "sync") { WaitingToSyncBadge() }
        }
        when {
            state.loading -> item(key = "loading", contentType = "loading") { SkeletonList(rows = 3) }
            state.totalTrips == 0 -> item(key = "empty", contentType = "empty") {
                EmptyTrips(onCreateTrip = onCreateTrip, onJoin = onJoin)
            }
            else -> {
                if (showNotificationCard) {
                    item(key = "notifications", contentType = "notifications") {
                        NotificationsCard(onTurnOn = onTurnOnNotifications, onNotNow = onDismissNotifications)
                    }
                }
                item(key = "search", contentType = "search") {
                    TsTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        label = "Search trips",
                        placeholder = "Trip name",
                        leadingIcon = Icons.Rounded.Search,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        trailing = if (query.isNotEmpty()) {
                            {
                                RowIconButton(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    onClick = { onQueryChange("") },
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
                if (state.noMatches) {
                    item(key = "no-matches", contentType = "empty") {
                        EmptyState(
                            icon = Icons.Rounded.SearchOff,
                            title = "No matching trips",
                            message = "No trip names contain “${query.trim()}”.",
                        )
                    }
                }
                tripSection(key = "active", title = "Active", trips = state.active, onOpenTrip = onOpenTrip, onShowActions = onShowActions)
                tripSection(key = "past", title = "Past", trips = state.past, onOpenTrip = onOpenTrip, onShowActions = onShowActions)
                if (state.archived.isNotEmpty()) {
                    val searching = query.isNotBlank()
                    item(key = "header-archived", contentType = "header") {
                        SectionHeader(
                            title = "Archived (${state.archived.size})",
                            modifier = Modifier.padding(top = Spacing.sm),
                            actionText = when {
                                searching -> null
                                state.archivedExpanded -> "Hide"
                                else -> "Show"
                            },
                            onAction = onToggleArchived,
                        )
                    }
                    if (state.archivedExpanded) {
                        items(state.archived, key = { "trip-${it.id}" }, contentType = { "trip" }) { card ->
                            TripCard(card = card, onOpen = { onOpenTrip(card.id) }, onActions = { onShowActions(card.id) })
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.tripSection(
    key: String,
    title: String,
    trips: List<TripCardUi>,
    onOpenTrip: (String) -> Unit,
    onShowActions: (String) -> Unit,
) {
    if (trips.isEmpty()) return
    item(key = "header-$key", contentType = "header") {
        SectionHeader(title = title, modifier = Modifier.padding(top = Spacing.sm))
    }
    items(trips, key = { "trip-${it.id}" }, contentType = { "trip" }) { card ->
        TripCard(card = card, onOpen = { onOpenTrip(card.id) }, onActions = { onShowActions(card.id) })
    }
}

/** Large title with the Join button. The title bleeds into the list gutter so its text lines up with the cards. */
@Composable
private fun TitleRow(onJoin: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .bleedHorizontally(Spacing.lg)
            .padding(end = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassLargeTitle(title = "Trips", modifier = Modifier.weight(1f))
        GlassIconButton(
            icon = Icons.Rounded.Link,
            contentDescription = "Join a trip with a link",
            onClick = onJoin,
        )
    }
}

private fun Modifier.bleedHorizontally(amount: Dp): Modifier = layout { measurable, constraints ->
    val extra = (amount * 2).roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = constraints.minWidth + extra,
            maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth,
        ),
    )
    val width = (placeable.width - extra).coerceIn(constraints.minWidth, constraints.maxWidth)
    layout(width, placeable.height) {
        placeable.placeRelative(-extra / 2, 0)
    }
}

/** Small floating glass badge: local changes are waiting for the network. */
@Composable
private fun WaitingToSyncBadge() {
    val colors = Ts.colors
    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .liquidGlass(CapsuleShape)
                .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                .semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(Spacing.lg),
            )
            Text(text = "Waiting to sync", style = Ts.type.footnote, color = colors.textPrimary)
        }
    }
}

/** One-time ask for the Android 13+ notification permission. Answering either way hides it for good. */
@Composable
private fun NotificationsCard(onTurnOn: () -> Unit, onNotNow: () -> Unit) {
    val colors = Ts.colors
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Rounded.NotificationsActive,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(Spacing.xl),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Get a notification when someone adds an expense",
                    style = Ts.type.headline,
                    color = colors.textPrimary,
                )
                Text(
                    text = "You'll also hear about payments, requests and budget alerts in your trips. You can change this in Profile.",
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(top = Spacing.xxs),
                )
            }
        }
        Spacer(Modifier.height(Spacing.lg))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            GlassButton(text = "Not now", onClick = onNotNow, modifier = Modifier.weight(1f))
            GlassButton(text = "Turn on", onClick = onTurnOn, prominent = true, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun EmptyTrips(onCreateTrip: () -> Unit, onJoin: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EmptyState(
            icon = Icons.Rounded.Luggage,
            title = "No trips yet",
            message = "Create a trip for your group, or join one with the invite link your trip manager sent you.",
            actionText = "Create a trip",
            onAction = onCreateTrip,
        )
        GlassButton(text = "Join with a link", onClick = onJoin, icon = Icons.Rounded.Link)
    }
}

// ---------------------------------------------------------------------------------------------
// Trip card
// ---------------------------------------------------------------------------------------------

@Composable
private fun TripCard(card: TripCardUi, onOpen: () -> Unit, onActions: () -> Unit) {
    val colors = Ts.colors
    val accent = TripAccents.colorFor(card.accentColor, card.id)
    SurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpen,
        onLongClick = onActions,
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Box(
                modifier = Modifier
                    // Min size (not fixed) so the initial is never clipped at large font scales.
                    .sizeIn(minWidth = Spacing.huge, minHeight = Spacing.huge)
                    .clip(RoundedCornerShape(Radius.md))
                    .background(accent)
                    // Decorative: the trip name is read right after it.
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = card.initial,
                    style = Ts.type.title2,
                    color = TripAccents.contentColorFor(accent),
                    maxLines = 1,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = card.name,
                    style = Ts.type.headline,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (card.dateRange != null) {
                    Text(
                        text = card.dateRange,
                        style = Ts.type.subheadline,
                        color = colors.textSecondary,
                    )
                }
            }
            RowIconButton(
                icon = Icons.Rounded.MoreHoriz,
                contentDescription = "More actions for ${card.name}",
                onClick = onActions,
            )
        }
        Spacer(Modifier.height(Spacing.lg))
        Row(verticalAlignment = Alignment.CenterVertically) {
            AvatarStack(
                avatars = card.avatars,
                extra = card.extraMembers,
                peopleCount = card.peopleCount,
                modifier = Modifier.weight(1f),
            )
            Column(horizontalAlignment = Alignment.End) {
                Text(text = "Group spent", style = Ts.type.caption, color = colors.textSecondary)
                AmountText(paise = card.groupTotal, style = Ts.type.amount)
            }
        }
        Spacer(Modifier.height(Spacing.md))
        val balance = card.myBalance
        if (balance != null) {
            BalanceBadge(balancePaise = balance)
        } else {
            NotLinkedNote()
        }
    }
}

@Composable
private fun AvatarStack(
    avatars: List<AvatarUi>,
    extra: Int,
    peopleCount: Int,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val tileShape = RoundedCornerShape(percent = 35)
    val description = if (peopleCount == 1) "1 person" else "$peopleCount people"
    Box(modifier = modifier) {
        OverlapRow(
            overlap = Spacing.sm,
            modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        ) {
            avatars.forEach { avatar ->
                Box(
                    modifier = Modifier
                        .clip(tileShape)
                        .background(colors.surface)
                        .padding(Spacing.xxs),
                ) {
                    Avatar(name = avatar.name, key = avatar.key, size = Spacing.xxl)
                }
            }
            if (extra > 0) {
                Box(
                    modifier = Modifier
                        .clip(tileShape)
                        .background(colors.surface)
                        .padding(Spacing.xxs),
                ) {
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = Spacing.xxl, minHeight = Spacing.xxl)
                            .clip(tileShape)
                            .background(if (colors.isDark) colors.surfaceHigh else colors.separator)
                            .padding(horizontal = Spacing.xs),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "+$extra",
                            style = Ts.type.footnote.copy(fontFeatureSettings = "tnum"),
                            color = colors.textPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotLinkedNote() {
    val colors = Ts.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Rounded.LinkOff,
            contentDescription = null,
            tint = colors.warning,
            modifier = Modifier.size(Spacing.lg),
        )
        Column {
            Text(text = "Not linked", style = Ts.type.footnote, color = colors.textPrimary)
            Text(
                text = "This phone isn't linked to anyone in this trip. Open your invite link again to link it.",
                style = Ts.type.caption,
                color = colors.textSecondary,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sheets and dialogs (rendered in the scaffold overlay so they refract the list)
// ---------------------------------------------------------------------------------------------

@Composable
private fun JoinTripSheet(
    visible: Boolean,
    input: String,
    state: JoinSheetUi,
    onInputChange: (String) -> Unit,
    onPaste: () -> Unit,
    onJoin: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Ts.colors
    GlassSheet(visible = visible, onDismissRequest = onDismiss, title = "Join a trip") {
        Text(
            text = "Paste the invite link or code your trip manager sent you.",
            style = Ts.type.subheadline,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(Spacing.lg))
        TsTextField(
            value = input,
            onValueChange = onInputChange,
            label = "Invite link or code",
            placeholder = "Link or code",
            leadingIcon = Icons.Rounded.Link,
            isError = state.error != null,
            supportingText = state.error,
            enabled = !state.joining,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onJoin() }),
        )
        Spacer(Modifier.height(Spacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            GlassButton(
                text = "Paste",
                onClick = onPaste,
                icon = Icons.Rounded.ContentPaste,
                enabled = !state.joining,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = "Join",
                onClick = onJoin,
                prominent = true,
                enabled = input.isNotBlank(),
                loading = state.joining,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private class TripAction(val label: String, val icon: ImageVector, val destructive: Boolean = false, val run: () -> Unit)

@Composable
private fun TripActionsSheet(
    card: TripCardUi?,
    onDismiss: () -> Unit,
    onOpen: (TripCardUi) -> Unit,
    onEdit: (TripCardUi) -> Unit,
    onShare: (TripCardUi) -> Unit,
    onDelete: (TripCardUi) -> Unit,
) {
    // Keep the last card so the sheet doesn't go blank while it slides away.
    val last = remember { mutableStateOf<TripCardUi?>(null) }
    if (card != null) last.value = card
    val shown = last.value
    GlassSheet(visible = card != null, onDismissRequest = onDismiss, title = shown?.name) {
        if (shown != null) {
            val actions = buildList {
                add(TripAction("Open trip", Icons.Rounded.Luggage) { onOpen(shown) })
                if (shown.isManager) add(TripAction("Edit trip", Icons.Rounded.Edit) { onEdit(shown) })
                add(TripAction("Share summary", Icons.Rounded.IosShare) { onShare(shown) })
                add(
                    when {
                        shown.isManager -> TripAction("Delete trip", Icons.Rounded.Delete, destructive = true) { onDelete(shown) }
                        shown.linked -> TripAction("Leave trip", Icons.AutoMirrored.Rounded.Logout, destructive = true) { onDelete(shown) }
                        else -> TripAction("Remove from this phone", Icons.Rounded.RemoveCircleOutline, destructive = true) { onDelete(shown) }
                    },
                )
            }
            val colors = Ts.colors
            ListGroup {
                actions.forEachIndexed { index, action ->
                    val tint = if (action.destructive) colors.negative else colors.textPrimary
                    ListRow(
                        title = action.label,
                        titleColor = tint,
                        leading = {
                            Icon(
                                imageVector = action.icon,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(Spacing.xl),
                            )
                        },
                        onClick = action.run,
                        showDivider = index < actions.lastIndex,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeleteTripDialog(
    card: TripCardUi?,
    onConfirm: (TripCardUi) -> Unit,
    onDismiss: () -> Unit,
) {
    val last = remember { mutableStateOf<TripCardUi?>(null) }
    if (card != null) last.value = card
    val shown = last.value
    val title: String
    val message: String
    val confirm: String
    when {
        shown == null -> {
            title = ""
            message = ""
            confirm = ""
        }
        shown.isManager -> {
            title = "Delete ${shown.name}?"
            message = "This deletes the trip, its expenses and payments for everyone in it. This can't be undone."
            confirm = "Delete"
        }
        shown.linked -> {
            title = "Leave ${shown.name}?"
            message = "The trip will be removed from this phone. You can rejoin later with your invite link."
            confirm = "Leave"
        }
        else -> {
            title = "Remove ${shown.name}?"
            message = "The trip will be removed from this phone. Nothing changes for the rest of the group."
            confirm = "Remove"
        }
    }
    GlassDialog(
        visible = card != null,
        title = title,
        message = message,
        confirmText = confirm,
        onConfirm = { shown?.let(onConfirm) },
        onDismiss = onDismiss,
        destructive = true,
    )
}
