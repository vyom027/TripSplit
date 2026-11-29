package com.ljku.tripsplit.ui.feature.members

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.InviteLinks
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.common.shareText
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.BalanceBadge
import com.ljku.tripsplit.ui.design.GlassButton
import com.ljku.tripsplit.ui.design.GlassDialog
import com.ljku.tripsplit.ui.design.GlassIconButton
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassSheet
import com.ljku.tripsplit.ui.design.GlassTopBar
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.SurfaceCard
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.TsTextField
import com.ljku.tripsplit.ui.design.rememberHaptics
import com.ljku.tripsplit.ui.feature.settle.GroupFooter
import com.ljku.tripsplit.ui.feature.settle.GroupHeader
import com.ljku.tripsplit.ui.feature.settle.GroupedRow
import com.ljku.tripsplit.ui.feature.settle.IconTile
import com.ljku.tripsplit.ui.feature.settle.LinkButton
import com.ljku.tripsplit.ui.feature.settle.RoleBadge
import com.ljku.tripsplit.ui.feature.settle.RowChevron
import com.ljku.tripsplit.ui.feature.settle.RowIconButton
import com.ljku.tripsplit.ui.feature.settle.SnackEffect
import com.ljku.tripsplit.ui.feature.settle.TripMissing
import com.ljku.tripsplit.ui.feature.settle.groupedRowShape
import com.ljku.tripsplit.ui.feature.settle.rememberLastNonNull

@Composable
fun MembersRoute(
    tripId: String,
    onBack: () -> Unit,
    onOpenMember: (String) -> Unit,
    onOpenSettleUp: (String?) -> Unit,
    onEditTrip: () -> Unit,
) {
    val viewModel = appViewModel { container, handle -> MembersViewModel(tripId, container, handle) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    MembersScreen(
        state = state,
        viewModel = viewModel,
        onBack = onBack,
        onOpenMember = onOpenMember,
        onOpenSettleUp = onOpenSettleUp,
        onEditTrip = onEditTrip,
    )
}

@Immutable
private class RowAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@Composable
private fun MembersScreen(
    state: MembersUiState,
    viewModel: MembersViewModel,
    onBack: () -> Unit,
    onOpenMember: (String) -> Unit,
    onOpenSettleUp: (String?) -> Unit,
    onEditTrip: () -> Unit,
) {
    val colors = Ts.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptics = rememberHaptics()
    val snackbarHostState = remember { SnackbarHostState() }
    SnackEffect(viewModel.messages, snackbarHostState)

    var actionsForId by rememberSaveable { mutableStateOf<String?>(null) }
    var resetLinkForId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmManagerReset by rememberSaveable { mutableStateOf(false) }
    var confirmDiscardUpi by rememberSaveable { mutableStateOf(false) }

    val copyLink: (String, String) -> Unit = { link, message ->
        clipboard.setText(AnnotatedString(link))
        haptics.tap()
        viewModel.showMessage(message)
    }
    val shareInvite: (PersonUi) -> Unit = { person ->
        shareText(
            context = context,
            text = InviteLinks.shareMessage(person.name, state.tripName, person.inviteToken),
            title = "Invite ${person.name}",
        )
    }
    val shareManagerLink: (String) -> Unit = { link ->
        shareText(
            context = context,
            text = "Manager link for \"${state.tripName}\" on TripSplit:\n$link\n\n" +
                "Keep this private. Anyone with this link can manage the trip.",
            title = "Manager link",
        )
    }

    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = "People",
                subtitle = state.tripName.ifBlank { null },
                onBack = onBack,
                actions = {
                    if (state.isManager) {
                        GlassIconButton(
                            icon = Icons.Rounded.GroupAdd,
                            contentDescription = "Add or remove people",
                            onClick = onEditTrip,
                        )
                    }
                },
            )
        },
        snackbarHostState = snackbarHostState,
        overlay = {
            // Manager's actions for one person
            val actionsPerson = actionsForId?.let { id -> state.people.firstOrNull { it.id == id } }
            val shownActions = rememberLastNonNull(actionsPerson)
            GlassSheet(
                visible = actionsPerson != null,
                onDismissRequest = { actionsForId = null },
                title = shownActions?.name,
            ) {
                val person = shownActions ?: return@GlassSheet
                PersonActions(
                    person = person,
                    onShare = {
                        actionsForId = null
                        shareInvite(person)
                    },
                    onCopy = {
                        actionsForId = null
                        copyLink(InviteLinks.httpsJoin(person.inviteToken), "Link copied. Send it only to ${person.name}.")
                    },
                    onEditUpi = {
                        actionsForId = null
                        viewModel.openUpiEdit(person.id, person.upiId)
                    },
                    onReset = {
                        actionsForId = null
                        resetLinkForId = person.id
                    },
                )
            }

            // UPI ID editor
            val edit = state.upiEdit
            val shownEdit = rememberLastNonNull(edit)
            GlassSheet(
                visible = edit != null,
                onDismissRequest = {
                    if (edit?.dirty == true) confirmDiscardUpi = true else viewModel.closeUpiEdit()
                },
                title = shownEdit?.let { if (it.isMe) "Your UPI ID" else "${it.name}'s UPI ID" },
            ) {
                val current = shownEdit ?: return@GlassSheet
                UpiEditContent(
                    edit = current,
                    saving = state.saving,
                    onChange = viewModel::setUpiDraft,
                    onSave = viewModel::saveUpi,
                    onRemove = viewModel::removeUpi,
                )
            }

            // Reset one person's invite link
            val resetPerson = resetLinkForId?.let { id -> state.people.firstOrNull { it.id == id } }
            val shownReset = rememberLastNonNull(resetPerson)
            GlassDialog(
                visible = resetPerson != null,
                title = "Reset ${shownReset?.name.orEmpty()}'s link?",
                message = "The old link stops working, and the phone that used it loses access to this trip. " +
                    "You'll need to send ${shownReset?.name.orEmpty()} the new link.",
                confirmText = "Reset link",
                destructive = true,
                onConfirm = {
                    resetLinkForId?.let(viewModel::resetInvite)
                    resetLinkForId = null
                },
                onDismiss = { resetLinkForId = null },
            )

            // Reset the manager link
            GlassDialog(
                visible = confirmManagerReset,
                title = "Reset the manager link?",
                message = "The old manager link stops working, and any other phone that manages this trip loses access " +
                    "once this phone syncs. This phone stays the manager. Share the new link only with phones you use yourself.",
                confirmText = "Reset link",
                destructive = true,
                onConfirm = {
                    confirmManagerReset = false
                    viewModel.resetManagerLink()
                },
                onDismiss = { confirmManagerReset = false },
            )

            // Unsaved UPI ID
            GlassDialog(
                visible = confirmDiscardUpi && state.upiEdit != null,
                title = "Discard changes?",
                message = "The UPI ID you typed won't be saved.",
                confirmText = "Discard",
                destructive = true,
                onConfirm = {
                    confirmDiscardUpi = false
                    viewModel.closeUpiEdit()
                },
                onDismiss = { confirmDiscardUpi = false },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Spacing.lg,
                end = Spacing.lg,
                top = padding.calculateTopPadding() + Spacing.sm,
                bottom = padding.calculateBottomPadding() + Spacing.xl,
            ),
        ) {
            when {
                state.loading -> item(key = "loading", contentType = "loading") {
                    SkeletonList(rows = 5)
                }
                state.tripGone -> item(key = "gone", contentType = "empty") {
                    TripMissing(onBack = onBack)
                }
                else -> {
                    val me = state.people.firstOrNull { it.isMe }
                    if (me != null && me.upiId == null) {
                        item(key = "upiHint", contentType = "hint") {
                            UpiHintCard(
                                onAdd = { viewModel.openUpiEdit(me.id, null) },
                                modifier = Modifier.padding(bottom = Spacing.xl),
                            )
                        }
                    }

                    item(key = "peopleHeader", contentType = "header") {
                        GroupHeader(if (state.people.size == 1) "1 person" else "${state.people.size} people")
                    }
                    val count = state.people.size
                    itemsIndexed(state.people, key = { _, p -> p.id }, contentType = { _, _ -> "person" }) { index, person ->
                        val action = when {
                            person.isMe -> RowAction(Icons.Rounded.Edit, "Edit my UPI ID") {
                                viewModel.openUpiEdit(person.id, person.upiId)
                            }
                            state.isManager -> RowAction(Icons.Rounded.MoreHoriz, "More options for ${person.name}") {
                                actionsForId = person.id
                            }
                            else -> null
                        }
                        PersonRow(
                            person = person,
                            showJoinStatus = state.isManager,
                            shape = groupedRowShape(index, count),
                            showDivider = index < count - 1,
                            onOpen = { onOpenMember(person.id) },
                            action = action,
                        )
                    }
                    if (state.isManager) {
                        item(key = "inviteTip", contentType = "footer") {
                            GroupFooter(
                                "Send each person their own invite link in a private chat. Anyone who opens a link " +
                                    "joins as that person, so don't post links in a group chat.",
                            )
                        }
                    }
                    item(key = "peopleGap", contentType = "gap") {
                        Spacer(Modifier.height(Spacing.xl))
                    }

                    item(key = "money", contentType = "money") {
                        val kitty = state.kitty
                        ListGroup(modifier = Modifier.padding(bottom = Spacing.xl)) {
                            ListRow(
                                title = "Settle up",
                                subtitle = if (state.hasDebts) "See who pays whom" else "Everyone is settled up",
                                leading = { IconTile(icon = Icons.Rounded.SwapHoriz, tint = colors.accent) },
                                trailing = { RowChevron() },
                                onClick = { onOpenSettleUp(null) },
                                showDivider = kitty != null,
                            )
                            if (kitty != null) {
                                ListRow(
                                    title = "Kitty",
                                    subtitle = "Held by ${kitty.holderName} · ${kittyLeftText(kitty.remaining)}",
                                    leading = { IconTile(icon = Icons.Rounded.Savings, tint = colors.positive) },
                                    trailing = { RowChevron() },
                                    onClick = { onOpenSettleUp(kitty.id) },
                                    showDivider = false,
                                )
                            }
                        }
                    }

                    if (state.isManager) {
                        item(key = "managerLink", contentType = "managerLink") {
                            ManagerLinkCard(
                                link = state.managerLink,
                                saving = state.saving,
                                onShare = { link -> shareManagerLink(link) },
                                onCopy = { link -> copyLink(link, "Manager link copied. Keep it private.") },
                                onReset = { confirmManagerReset = true },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun kittyLeftText(remaining: Long): String =
    if (remaining >= 0) "${Money.format(remaining)} left" else "Overspent by ${Money.format(-remaining)}"

// ---------------------------------------------------------------------------------------------
// Rows and cards
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonRow(
    person: PersonUi,
    showJoinStatus: Boolean,
    shape: Shape,
    showDivider: Boolean,
    onOpen: () -> Unit,
    action: RowAction?,
) {
    val colors = Ts.colors
    val status = buildList {
        add(if (person.upiId != null) "UPI added" else "No UPI ID")
        if (showJoinStatus && !person.isMe && !person.isManagerRole) {
            add(if (person.joined) "Joined" else "Not joined yet")
        }
    }.joinToString(" · ")

    GroupedRow(shape = shape, showDivider = showDivider) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClickLabel = "Open details", role = Role.Button, onClick = onOpen)
                    .padding(
                        start = Spacing.lg,
                        end = if (action != null) Spacing.xs else Spacing.lg,
                        top = Spacing.md,
                        bottom = Spacing.md,
                    )
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Avatar(name = person.name, key = person.avatarKey)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        text = person.displayName,
                        style = Ts.type.headline,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        if (person.isManagerRole) RoleBadge(text = "Manager")
                        BalanceBadge(balancePaise = person.balance)
                    }
                    Text(
                        text = status,
                        style = Ts.type.subheadline,
                        color = colors.textSecondary,
                    )
                }
            }
            if (action != null) {
                RowIconButton(
                    icon = action.icon,
                    contentDescription = action.label,
                    onClick = action.onClick,
                    modifier = Modifier.padding(end = Spacing.xs),
                )
            }
        }
    }
}

@Composable
private fun UpiHintCard(onAdd: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            IconTile(icon = Icons.Rounded.AccountBalanceWallet, tint = colors.accent)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Add your UPI ID",
                    style = Ts.type.headline,
                    color = colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "Friends can then pay you in one tap when they settle up.",
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                )
            }
        }
        GlassButton(
            text = "Add UPI ID",
            onClick = onAdd,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Spacing.lg),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManagerLinkCard(
    link: String?,
    saving: Boolean,
    onShare: (String) -> Unit,
    onCopy: (String) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            IconTile(icon = Icons.Rounded.AdminPanelSettings, tint = colors.accent)
            Text(
                text = "Use TripSplit as manager on another phone",
                style = Ts.type.headline,
                color = colors.textPrimary,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
        }
        Text(
            text = "Open this link on your other phone to manage the trip there too.",
            style = Ts.type.body,
            color = colors.textSecondary,
            modifier = Modifier.padding(top = Spacing.md),
        )
        Row(
            modifier = Modifier
                .padding(top = Spacing.md)
                .semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = colors.warning,
                modifier = Modifier
                    .padding(top = Spacing.xxs)
                    .size(16.dp),
            )
            Text(
                text = "Keep it private. Anyone with this link can add, change and delete everything in this trip.",
                style = Ts.type.footnote,
                color = colors.warning,
            )
        }

        if (link == null) {
            Text(
                text = "The manager link will be ready after the next sync.",
                style = Ts.type.subheadline,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = Spacing.lg),
            )
        } else {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.lg),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                GlassButton(text = "Share link", onClick = { onShare(link) }, icon = Icons.Rounded.Share)
                GlassButton(text = "Copy link", onClick = { onCopy(link) }, icon = Icons.Rounded.ContentCopy)
            }
            LinkButton(
                text = "Reset manager link",
                onClick = onReset,
                destructive = true,
                enabled = !saving,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sheets
// ---------------------------------------------------------------------------------------------

@Composable
private fun PersonActions(
    person: PersonUi,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onEditUpi: () -> Unit,
    onReset: () -> Unit,
) {
    val colors = Ts.colors
    val hasLink = person.inviteToken.isNotBlank()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        Text(
            text = when {
                person.isManagerRole -> "${person.name} manages this trip."
                person.joined -> "${person.name} has joined on their phone."
                else -> "${person.name} hasn't joined yet. Send them their own link."
            },
            style = Ts.type.body,
            color = colors.textSecondary,
        )
        if (!hasLink) {
            Text(
                text = "Their invite link will be ready after the next sync.",
                style = Ts.type.subheadline,
                color = colors.textSecondary,
            )
        }
        ListGroup {
            if (hasLink) {
                ListRow(
                    title = "Share invite link",
                    leading = { SheetIcon(Icons.Rounded.Share, colors.accent) },
                    onClick = onShare,
                )
                ListRow(
                    title = "Copy link",
                    leading = { SheetIcon(Icons.Rounded.ContentCopy, colors.accent) },
                    onClick = onCopy,
                )
            }
            ListRow(
                title = if (person.upiId == null) "Add UPI ID" else "Edit UPI ID",
                subtitle = person.upiId ?: "No UPI ID yet",
                leading = { SheetIcon(Icons.Rounded.AccountBalanceWallet, colors.accent) },
                onClick = onEditUpi,
                showDivider = hasLink,
            )
            if (hasLink) {
                ListRow(
                    title = "Reset link",
                    subtitle = "Use this if the link reached the wrong person",
                    titleColor = colors.negative,
                    leading = { SheetIcon(Icons.Rounded.LinkOff, colors.negative) },
                    onClick = onReset,
                    showDivider = false,
                )
            }
        }
    }
}

@Composable
private fun SheetIcon(icon: ImageVector, tint: Color) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(24.dp),
    )
}

@Composable
private fun UpiEditContent(
    edit: UpiEditUi,
    saving: Boolean,
    onChange: (String) -> Unit,
    onSave: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = Ts.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        Text(
            text = if (edit.isMe) {
                "Friends use this to pay you with any UPI app."
            } else {
                "${edit.name} gets paid here when someone taps Pay with UPI."
            },
            style = Ts.type.body,
            color = colors.textSecondary,
        )
        TsTextField(
            value = edit.draft,
            onValueChange = onChange,
            label = "UPI ID",
            placeholder = "name@okhdfcbank",
            isError = edit.error != null,
            supportingText = edit.error ?: "It looks like name@bank",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (edit.canSave && !saving) onSave() }),
            leadingIcon = Icons.Rounded.AlternateEmail,
        )
        GlassButton(
            text = "Save",
            onClick = onSave,
            prominent = true,
            enabled = edit.canSave && !saving,
            loading = saving,
            modifier = Modifier.fillMaxWidth(),
        )
        if (edit.initial.isNotBlank()) {
            LinkButton(
                text = "Remove UPI ID",
                onClick = onRemove,
                destructive = true,
                enabled = !saving,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}
