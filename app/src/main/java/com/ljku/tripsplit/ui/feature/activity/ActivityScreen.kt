package com.ljku.tripsplit.ui.feature.activity

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.ActivityType
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassTopBar
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.TsColors
import com.ljku.tripsplit.ui.feature.settle.GroupHeader
import com.ljku.tripsplit.ui.feature.settle.GroupedRow
import com.ljku.tripsplit.ui.feature.settle.IconTile
import com.ljku.tripsplit.ui.feature.settle.RowChevron
import com.ljku.tripsplit.ui.feature.settle.TripMissing
import com.ljku.tripsplit.ui.feature.settle.groupedRowShape

@Composable
fun ActivityRoute(
    tripId: String,
    onBack: () -> Unit,
    onOpenExpense: (String) -> Unit,
) {
    val viewModel = appViewModel { container, _ -> ActivityViewModel(tripId, container) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ActivityScreen(state = state, onBack = onBack, onOpenExpense = onOpenExpense)
}

@Composable
private fun ActivityScreen(
    state: ActivityUiState,
    onBack: () -> Unit,
    onOpenExpense: (String) -> Unit,
) {
    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = "Activity",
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
                    SkeletonList(rows = 6)
                }
                state.tripGone -> item(key = "gone", contentType = "empty") {
                    TripMissing(onBack = onBack)
                }
                state.days.isEmpty() && state.hasExpenses -> item(key = "empty", contentType = "empty") {
                    EmptyState(
                        icon = Icons.Rounded.History,
                        title = "No activity recorded yet",
                        message = "Changes are recorded from this version of the app on. " +
                            "Earlier expenses and payments are still in the trip.",
                    )
                }
                state.days.isEmpty() -> item(key = "empty", contentType = "empty") {
                    EmptyState(
                        icon = Icons.Rounded.History,
                        title = "Nothing has happened yet",
                        message = "Expenses, payments and changes to the trip show up here.",
                    )
                }
                else -> state.days.forEachIndexed { dayIndex, day ->
                    if (dayIndex > 0) {
                        item(key = "gap:${day.title}", contentType = "gap") {
                            Spacer(Modifier.height(Spacing.xl))
                        }
                    }
                    item(key = "day:${day.title}", contentType = "header") {
                        GroupHeader(day.title)
                    }
                    val count = day.entries.size
                    itemsIndexed(day.entries, key = { _, e -> e.id }, contentType = { _, _ -> "entry" }) { index, entry ->
                        val expenseId = entry.expenseId
                        ActivityRow(
                            entry = entry,
                            shape = groupedRowShape(index, count),
                            showDivider = index < count - 1,
                            onClick = if (expenseId != null) ({ onOpenExpense(expenseId) }) else null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityRow(
    entry: ActivityRowUi,
    shape: Shape,
    showDivider: Boolean,
    onClick: (() -> Unit)?,
) {
    val colors = Ts.colors
    val clickModifier = if (onClick != null) {
        Modifier.clickable(onClickLabel = "Open expense", role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    GroupedRow(shape = shape, showDivider = showDivider) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(clickModifier)
                .padding(horizontal = Spacing.lg, vertical = Spacing.md)
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            IconTile(icon = iconFor(entry.type), tint = tintFor(entry.type, colors))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.message,
                    style = Ts.type.body.copy(fontFeatureSettings = "tnum"),
                    color = colors.textPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${entry.actor} · ${entry.time}",
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onClick != null) RowChevron()
        }
    }
}

private fun iconFor(type: ActivityType): ImageVector = when (type) {
    ActivityType.EXPENSE_ADDED -> Icons.Rounded.AddCircle
    ActivityType.EXPENSE_EDITED -> Icons.Rounded.Edit
    ActivityType.EXPENSE_DELETED -> Icons.Rounded.Delete
    ActivityType.SETTLEMENT_RECORDED -> Icons.Rounded.SwapHoriz
    ActivityType.SETTLEMENT_UNDONE -> Icons.Rounded.RemoveCircleOutline
    ActivityType.REQUEST_SUBMITTED -> Icons.Rounded.Inbox
    ActivityType.REQUEST_APPROVED -> Icons.Rounded.CheckCircle
    ActivityType.REQUEST_REJECTED -> Icons.Rounded.Cancel
    ActivityType.MEMBER_JOINED -> Icons.Rounded.PersonAdd
    ActivityType.MEMBERS_CHANGED -> Icons.Rounded.Group
    ActivityType.TRIP_UPDATED -> Icons.Rounded.Settings
    ActivityType.COMMENT_ADDED -> Icons.Rounded.ChatBubble
    ActivityType.KITTY_CONTRIBUTION -> Icons.Rounded.Savings
}

private fun tintFor(type: ActivityType, colors: TsColors): Color = when (type) {
    ActivityType.EXPENSE_DELETED,
    ActivityType.SETTLEMENT_UNDONE,
    ActivityType.REQUEST_REJECTED -> colors.negative
    ActivityType.SETTLEMENT_RECORDED,
    ActivityType.REQUEST_APPROVED,
    ActivityType.KITTY_CONTRIBUTION -> colors.positive
    ActivityType.REQUEST_SUBMITTED -> colors.warning
    ActivityType.TRIP_UPDATED,
    ActivityType.MEMBERS_CHANGED -> colors.textSecondary
    ActivityType.EXPENSE_ADDED,
    ActivityType.EXPENSE_EDITED,
    ActivityType.MEMBER_JOINED,
    ActivityType.COMMENT_ADDED -> colors.accent
}
