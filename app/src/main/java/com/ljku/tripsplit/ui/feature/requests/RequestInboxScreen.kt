package com.ljku.tripsplit.ui.feature.requests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.design.AmountText
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.GlassButton
import com.ljku.tripsplit.ui.design.GlassDialog
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassTopBar
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.SurfaceCard
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.feature.settle.GroupHeader
import com.ljku.tripsplit.ui.feature.settle.InfoBadge
import com.ljku.tripsplit.ui.feature.settle.SnackEffect
import com.ljku.tripsplit.ui.feature.settle.TripMissing
import com.ljku.tripsplit.ui.feature.settle.rememberLastNonNull

@Composable
fun RequestInboxRoute(
    tripId: String,
    onBack: () -> Unit,
    onReview: (String) -> Unit,
) {
    val viewModel = appViewModel { container, _ -> RequestInboxViewModel(tripId, container) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    RequestInboxScreen(state = state, viewModel = viewModel, onBack = onBack, onReview = onReview)
}

@Composable
private fun RequestInboxScreen(
    state: RequestsUiState,
    viewModel: RequestInboxViewModel,
    onBack: () -> Unit,
    onReview: (String) -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    SnackEffect(viewModel.messages, snackbarHostState)

    var declineId by rememberSaveable { mutableStateOf<String?>(null) }
    var withdrawId by rememberSaveable { mutableStateOf<String?>(null) }

    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = "Requests",
                subtitle = state.tripName.ifBlank { null },
                onBack = onBack,
            )
        },
        snackbarHostState = snackbarHostState,
        overlay = {
            val declineTarget = declineId?.let { id -> state.requests.firstOrNull { it.id == id } }
            val shownDecline = rememberLastNonNull(declineTarget)
            GlassDialog(
                visible = declineTarget != null,
                title = "Decline this request?",
                message = shownDecline?.let {
                    if (it.isSettlement) {
                        "${it.title} · ${Money.format(it.amount)} won't be recorded. " +
                            "${it.requesterName} can send it again if needed."
                    } else {
                        "${it.title} · ${Money.format(it.amount)} from ${it.requesterName} won't be added. " +
                            "They can send it again if needed."
                    }
                }.orEmpty(),
                confirmText = "Decline",
                destructive = true,
                onConfirm = {
                    declineId?.let(viewModel::decline)
                    declineId = null
                },
                onDismiss = { declineId = null },
            )

            val withdrawTarget = withdrawId?.let { id -> state.requests.firstOrNull { it.id == id } }
            val shownWithdraw = rememberLastNonNull(withdrawTarget)
            GlassDialog(
                visible = withdrawTarget != null,
                title = "Withdraw this request?",
                message = shownWithdraw?.let {
                    "${it.title} · ${Money.format(it.amount)} will be removed and the manager won't see it."
                }.orEmpty(),
                confirmText = "Withdraw",
                destructive = true,
                onConfirm = {
                    withdrawId?.let(viewModel::withdraw)
                    withdrawId = null
                },
                onDismiss = { withdrawId = null },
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
                    SkeletonList(rows = 3)
                }
                state.tripGone -> item(key = "gone", contentType = "empty") {
                    TripMissing(onBack = onBack)
                }
                state.requests.isEmpty() -> item(key = "empty", contentType = "empty") {
                    when {
                        state.isManager -> EmptyState(
                            icon = Icons.Rounded.Inbox,
                            title = "No requests right now",
                            message = "When someone asks to add an expense or says they paid, it shows up here for you to approve.",
                        )
                        !state.linked -> EmptyState(
                            icon = Icons.Rounded.Inbox,
                            title = "No requests",
                            message = "This phone isn't linked to anyone in this trip, so it can't send requests.",
                        )
                        else -> EmptyState(
                            icon = Icons.Rounded.Inbox,
                            title = "You have no pending requests",
                            message = "Requests you send to the manager show up here until they're reviewed.",
                        )
                    }
                }
                else -> {
                    item(key = "header", contentType = "header") {
                        Column {
                            if (!state.isManager) {
                                Text(
                                    text = "The manager will review these. You can withdraw a request until then.",
                                    style = Ts.type.subheadline,
                                    color = Ts.colors.textSecondary,
                                    modifier = Modifier.padding(start = Spacing.xs, end = Spacing.xs, bottom = Spacing.lg),
                                )
                            }
                            val count = state.requests.size
                            GroupHeader(
                                when {
                                    state.isManager && count == 1 -> "1 request waiting"
                                    state.isManager -> "$count requests waiting"
                                    count == 1 -> "1 request sent"
                                    else -> "$count requests sent"
                                },
                            )
                        }
                    }
                    items(state.requests, key = { it.id }, contentType = { "request" }) { request ->
                        RequestCard(
                            request = request,
                            isManager = state.isManager,
                            saving = state.saving,
                            onApprove = { viewModel.approve(request.id) },
                            onReview = { onReview(request.id) },
                            onDecline = { declineId = request.id },
                            onWithdraw = { withdrawId = request.id },
                            modifier = Modifier.padding(bottom = Spacing.lg),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequestCard(
    request: RequestUi,
    isManager: Boolean,
    saving: Boolean,
    onApprove: () -> Unit,
    onReview: () -> Unit,
    onDecline: () -> Unit,
    onWithdraw: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Avatar(name = request.requesterName, key = request.requesterAvatarKey)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = request.requesterLabel,
                    style = Ts.type.headline,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = request.sentAt,
                    style = Ts.type.footnote,
                    color = colors.textSecondary,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Spacing.lg)
                .semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                text = request.title,
                style = Ts.type.title3,
                color = colors.textPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            AmountText(paise = request.amount, style = Ts.type.amountLarge)
            request.meta?.let { meta ->
                Text(text = meta, style = Ts.type.subheadline, color = colors.textSecondary)
            }
            request.details.forEach { line ->
                Text(
                    text = line,
                    style = Ts.type.subheadline.copy(fontFeatureSettings = "tnum"),
                    color = colors.textSecondary,
                )
            }
            request.notes?.let { notes ->
                Text(
                    text = "Note: $notes",
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            request.upiRef?.let { ref ->
                InfoBadge(text = "UPI ref $ref", modifier = Modifier.padding(top = Spacing.xs))
            }
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (isManager) {
                GlassButton(
                    text = "Approve",
                    onClick = onApprove,
                    icon = Icons.Rounded.Check,
                    prominent = true,
                    enabled = !saving,
                )
                if (!request.isSettlement) {
                    GlassButton(
                        text = "Review",
                        onClick = onReview,
                        icon = Icons.Rounded.RateReview,
                        enabled = !saving,
                    )
                }
                GlassButton(
                    text = "Decline",
                    onClick = onDecline,
                    icon = Icons.Rounded.Close,
                    destructive = true,
                    enabled = !saving,
                )
            } else {
                GlassButton(
                    text = "Withdraw",
                    onClick = onWithdraw,
                    icon = Icons.Rounded.Close,
                    destructive = true,
                    enabled = !saving,
                )
            }
        }
    }
}
