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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.common.shareText
import com.ljku.tripsplit.ui.design.AmountText
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.BalanceBadge
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.GlassButton
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassTopBar
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.SurfaceCard
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.feature.settle.GroupFooter
import com.ljku.tripsplit.ui.feature.settle.GroupHeader
import com.ljku.tripsplit.ui.feature.settle.GroupedRow
import com.ljku.tripsplit.ui.feature.settle.IconTile
import com.ljku.tripsplit.ui.feature.settle.InfoBadge
import com.ljku.tripsplit.ui.feature.settle.RoleBadge
import com.ljku.tripsplit.ui.feature.settle.RowChevron
import com.ljku.tripsplit.ui.feature.settle.TripMissing
import com.ljku.tripsplit.ui.feature.settle.groupedRowShape
import com.ljku.tripsplit.ui.feature.settle.isValidUpiId
import com.ljku.tripsplit.ui.feature.settle.reminderText

@Composable
fun MemberDetailRoute(
    tripId: String,
    memberId: String,
    onBack: () -> Unit,
    onOpenExpense: (String) -> Unit,
    onOpenSettleUp: (String) -> Unit,
) {
    val viewModel = appViewModel { container, _ -> MemberDetailViewModel(tripId, memberId, container) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    MemberDetailScreen(
        state = state,
        onBack = onBack,
        onOpenExpense = onOpenExpense,
        onOpenSettleUp = { onOpenSettleUp(memberId) },
    )
}

@Composable
private fun MemberDetailScreen(
    state: MemberDetailUiState,
    onBack: () -> Unit,
    onOpenExpense: (String) -> Unit,
    onOpenSettleUp: () -> Unit,
) {
    val context = LocalContext.current
    val sendReminder = {
        shareText(
            context = context,
            text = reminderText(state.name, state.owesMe, state.tripName, state.myUpiId),
            title = "Send reminder",
        )
    }

    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = state.displayName.ifBlank { "Person" },
                subtitle = state.tripName.ifBlank { null },
                onBack = onBack,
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
                state.tripMissing -> item(key = "gone", contentType = "empty") {
                    TripMissing(onBack = onBack)
                }
                state.memberMissing -> item(key = "memberGone", contentType = "empty") {
                    EmptyState(
                        icon = Icons.Rounded.PersonOff,
                        title = "This person isn't in the trip anymore",
                        message = "The manager may have removed them.",
                        actionText = "Go back",
                        onAction = onBack,
                    )
                }
                else -> {
                    item(key = "header", contentType = "header") {
                        HeaderCard(state = state, modifier = Modifier.padding(bottom = Spacing.lg))
                    }
                    item(key = "summary", contentType = "summary") {
                        SummaryGroup(state = state, modifier = Modifier.padding(bottom = Spacing.lg))
                    }
                    item(key = "actions", contentType = "actions") {
                        ActionsBlock(
                            state = state,
                            onSettleUp = onOpenSettleUp,
                            onRemind = sendReminder,
                            modifier = Modifier.padding(bottom = Spacing.xl),
                        )
                    }

                    // Expenses
                    item(key = "expensesHeader", contentType = "sectionHeader") {
                        GroupHeader(if (state.expenses.size == 1) "1 expense" else "${state.expenses.size} expenses")
                    }
                    if (state.expenses.isEmpty()) {
                        item(key = "expensesEmpty", contentType = "emptyRow") {
                            EmptyRow(
                                text = if (state.isMe) "You're not part of any expense yet." else "${state.name} isn't part of any expense yet.",
                            )
                        }
                    } else {
                        val count = state.expenses.size
                        itemsIndexed(state.expenses, key = { _, e -> "e:${e.id}" }, contentType = { _, _ -> "expense" }) { index, expense ->
                            ExpenseRow(
                                expense = expense,
                                shape = groupedRowShape(index, count),
                                showDivider = index < count - 1,
                                onClick = { onOpenExpense(expense.id) },
                            )
                        }
                        item(key = "expensesFooter", contentType = "footer") {
                            GroupFooter(
                                when {
                                    state.isKitty -> "Amounts are what the kitty paid toward each expense."
                                    state.isMe -> "Amounts are your share of each expense."
                                    else -> "Amounts are ${state.name}'s share of each expense."
                                },
                            )
                        }
                    }
                    item(key = "expensesGap", contentType = "gap") {
                        Spacer(Modifier.height(Spacing.xl))
                    }

                    // Payments
                    item(key = "paymentsHeader", contentType = "sectionHeader") {
                        GroupHeader("Payments")
                    }
                    if (state.payments.isEmpty()) {
                        item(key = "paymentsEmpty", contentType = "emptyRow") {
                            EmptyRow(text = "No payments yet.")
                        }
                    } else {
                        val count = state.payments.size
                        itemsIndexed(state.payments, key = { _, p -> "p:${p.id}" }, contentType = { _, _ -> "payment" }) { index, payment ->
                            PaymentRow(
                                payment = payment,
                                shape = groupedRowShape(index, count),
                                showDivider = index < count - 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Header, summary and actions
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeaderCard(state: MemberDetailUiState, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            if (state.isKitty) {
                IconTile(icon = Icons.Rounded.Savings, tint = colors.positive)
            } else {
                Avatar(name = state.name, key = state.avatarKey, size = 64.dp)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    text = state.displayName,
                    style = Ts.type.title2,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    if (state.isManagerRole) RoleBadge(text = "Manager")
                    if (!state.isKitty) BalanceBadge(balancePaise = state.balance)
                }
                if (!state.isKitty) {
                    Text(
                        text = state.upiId?.let { "UPI ID $it" } ?: "No UPI ID",
                        style = Ts.type.subheadline,
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryGroup(state: MemberDetailUiState, modifier: Modifier = Modifier) {
    val footer = if (state.payments.isNotEmpty() && !state.isKitty) "Net balance includes payments already made." else null
    ListGroup(modifier = modifier, footer = footer) {
        if (state.isKitty) {
            ListRow(
                title = "Spent from the kitty",
                trailing = { AmountText(paise = state.paid) },
            )
            ListRow(
                title = if (state.balance <= 0) "Left in the kitty" else "Overspent",
                trailing = { AmountText(paise = if (state.balance <= 0) -state.balance else state.balance) },
                showDivider = false,
            )
        } else {
            ListRow(
                title = "Paid for the group",
                trailing = { AmountText(paise = state.paid) },
            )
            ListRow(
                title = if (state.isMe) "Your share" else "Their share",
                subtitle = "Personal expenses included",
                trailing = { AmountText(paise = state.share) },
            )
            ListRow(
                title = "Net balance",
                subtitle = when {
                    Money.isSettled(state.balance) -> "Settled"
                    state.balance > 0 -> "Gets back"
                    else -> "Owes"
                },
                trailing = { AmountText(paise = state.balance, signed = true, colored = true) },
                showDivider = false,
            )
        }
    }
}

@Composable
private fun ActionsBlock(
    state: MemberDetailUiState,
    onSettleUp: () -> Unit,
    onRemind: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    // Same check as settle up, so the button only appears when that screen can open a UPI app.
    val canPayUpi = !state.isKitty && state.iOwe > 0 && isValidUpiId(state.upiId)
    val canRemind = !state.isKitty && state.owesMe > 0
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        val relation = when {
            state.isKitty || state.isMe -> null
            state.owesMe > 0 -> "${state.name} owes you ${Money.format(state.owesMe)}"
            state.iOwe > 0 -> "You owe ${state.name} ${Money.format(state.iOwe)}"
            else -> null
        }
        if (relation != null) {
            Text(
                text = relation,
                style = Ts.type.headline,
                color = colors.textPrimary,
                modifier = Modifier.padding(start = Spacing.xs, bottom = Spacing.xs),
            )
        }
        if (canPayUpi) {
            GlassButton(
                text = "Pay ${Money.format(state.iOwe)} with UPI",
                onClick = onSettleUp,
                icon = Icons.Rounded.Payments,
                prominent = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        GlassButton(
            text = "Settle up",
            onClick = onSettleUp,
            icon = Icons.Rounded.SwapHoriz,
            prominent = !canPayUpi && (state.iOwe > 0 || state.owesMe > 0),
            modifier = Modifier.fillMaxWidth(),
        )
        if (canRemind) {
            GlassButton(
                text = "Send reminder",
                onClick = onRemind,
                icon = Icons.Rounded.NotificationsActive,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Rows
// ---------------------------------------------------------------------------------------------

@Composable
private fun ExpenseRow(
    expense: MemberExpenseUi,
    shape: Shape,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val colors = Ts.colors
    val category = Categories.of(expense.category)
    GroupedRow(shape = shape, showDivider = showDivider) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "Open expense", role = Role.Button, onClick = onClick)
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            IconTile(icon = category.icon, tint = category.color())
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = expense.title,
                    style = Ts.type.body,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = expense.subtitle,
                    style = Ts.type.subheadline.copy(fontFeatureSettings = "tnum"),
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AmountText(paise = expense.share)
            RowChevron()
        }
    }
}

@Composable
private fun PaymentRow(
    payment: MemberPaymentUi,
    shape: Shape,
    showDivider: Boolean,
) {
    val colors = Ts.colors
    val settlement = Categories.Settlement
    GroupedRow(shape = shape, showDivider = showDivider) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.md)
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            IconTile(
                icon = if (payment.kitty) Icons.Rounded.Savings else settlement.icon,
                tint = if (payment.kitty) colors.positive else settlement.color(),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = payment.title,
                    style = Ts.type.body,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = payment.subtitle,
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                )
                val ref = payment.upiRef
                if (ref != null) {
                    InfoBadge(text = "UPI ref $ref", modifier = Modifier.padding(top = Spacing.xs))
                }
            }
            AmountText(paise = payment.amount)
        }
    }
}

@Composable
private fun EmptyRow(text: String) {
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = Ts.type.subheadline,
            color = Ts.colors.textSecondary,
        )
    }
}
