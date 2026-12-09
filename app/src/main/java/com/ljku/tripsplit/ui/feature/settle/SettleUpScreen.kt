package com.ljku.tripsplit.ui.feature.settle

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.common.shareText
import com.ljku.tripsplit.ui.design.AmountInput
import com.ljku.tripsplit.ui.design.AmountText
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.GlassButton
import com.ljku.tripsplit.ui.design.GlassChip
import com.ljku.tripsplit.ui.design.GlassDialog
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassSheet
import com.ljku.tripsplit.ui.design.GlassTopBar
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.MinTouchTarget
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.SurfaceCard
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.TsTextField
import com.ljku.tripsplit.ui.design.rememberHaptics
import kotlinx.coroutines.delay
import nl.dionsegijn.konfetti.compose.KonfettiView
import nl.dionsegijn.konfetti.core.Party
import nl.dionsegijn.konfetti.core.Position
import nl.dionsegijn.konfetti.core.emitter.Emitter
import java.util.concurrent.TimeUnit

private const val CELEBRATION_MS = 3_500L
private const val UPI_NOTE_MAX = 50

@Composable
fun SettleUpRoute(tripId: String, focusMemberId: String?, onBack: () -> Unit) {
    val viewModel = appViewModel { container, handle ->
        SettleUpViewModel(tripId, focusMemberId, container, handle)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    SettleUpScreen(state = state, viewModel = viewModel, onBack = onBack)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettleUpScreen(
    state: SettleUiState,
    viewModel: SettleUpViewModel,
    onBack: () -> Unit,
) {
    val colors = Ts.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptics = rememberHaptics()
    val reducedMotion = Ts.reducedMotion
    val snackbarHostState = remember { SnackbarHostState() }
    SnackEffect(viewModel.messages, snackbarHostState)

    val data = state.data
    var removeTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var confirmBringDiscard by rememberSaveable { mutableStateOf(false) }

    // Celebrate only when the WHOLE trip goes from unsettled to settled while this screen is open.
    // The first value seen is just the baseline, so revisiting a settled trip never replays it.
    var settledBaseline by remember { mutableStateOf<Boolean?>(null) }
    var celebrating by remember { mutableStateOf(false) }
    LaunchedEffect(state.loading, state.tripGone, data.allSettled) {
        if (state.loading || state.tripGone) return@LaunchedEffect
        val before = settledBaseline
        settledBaseline = data.allSettled
        if (before == false && data.allSettled) {
            haptics.success()
            if (!reducedMotion) celebrating = true
        }
    }
    if (celebrating) {
        LaunchedEffect(Unit) {
            delay(CELEBRATION_MS)
            celebrating = false
        }
    }

    val upiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        viewModel.onUpiResult(parseUpiResponse(result.data))
    }
    val payWithUpi: (DebtUi, Long) -> Unit = { debt, amount ->
        val upi = debt.creditorUpi
        if (upi != null && Money.toRupees(amount) > 0) {
            haptics.tap()
            viewModel.beginUpiPayment(debt.fromId, debt.toId, amount)
            val note = "TripSplit ${data.tripName}".trim().take(UPI_NOTE_MAX)
            val uri = buildUpiUri(upi, debt.payeeName, amount, note)
            try {
                upiLauncher.launch(Intent(Intent.ACTION_VIEW, uri))
            } catch (e: ActivityNotFoundException) {
                clipboard.setText(AnnotatedString(upi))
                viewModel.onUpiUnavailable()
            }
        }
    }
    val remind: (DebtUi) -> Unit = { debt ->
        shareText(
            context = context,
            text = reminderText(debt.fromName, debt.amount, data.tripName, data.myUpiId),
            title = "Send reminder",
        )
    }

    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = "Settle up",
                subtitle = data.tripName.ifBlank { null },
                onBack = onBack,
            )
        },
        snackbarHostState = snackbarHostState,
        overlay = {
            // Amount sheet
            val sheet = state.sheet
            val shownSheet = rememberLastNonNull(sheet)
            GlassSheet(
                visible = sheet != null,
                onDismissRequest = {
                    if (sheet?.dirty == true) confirmDiscard = true else viewModel.closeSheet()
                },
                title = shownSheet?.title,
            ) {
                val current = shownSheet ?: return@GlassSheet
                AmountSheetContent(
                    sheet = current,
                    saving = state.saving,
                    onDraftChange = viewModel::setDraft,
                    onPickContributor = viewModel::setContributor,
                    onConfirm = {
                        val open = state.sheet
                        if (open != null && open.canSubmit && !state.saving) {
                            if (open.mode == SheetMode.PayOther) {
                                val debt = data.debts.firstOrNull { it.fromId == open.fromId && it.toId == open.toId }
                                val amount = open.amountPaise
                                if (debt != null && amount != null) payWithUpi(debt, amount) else viewModel.closeSheet()
                            } else {
                                viewModel.confirmSheet()
                            }
                        }
                    },
                )
            }

            // Bring in old balance
            val bringIn = state.bringIn
            val shownBringIn = rememberLastNonNull(bringIn)
            GlassSheet(
                visible = bringIn != null,
                onDismissRequest = {
                    if (bringIn?.dirty == true) confirmBringDiscard = true else viewModel.closeBringIn()
                },
                title = shownBringIn?.title,
            ) {
                val current = shownBringIn ?: return@GlassSheet
                BringInSheetContent(
                    ui = current,
                    saving = state.saving,
                    onPickTrip = viewModel::bringFromTrip,
                    onByHand = viewModel::bringByHand,
                    onPickLine = viewModel::bringLine,
                    onPayer = viewModel::setBringPayer,
                    onPayee = viewModel::setBringPayee,
                    onDraftChange = viewModel::setBringDraft,
                    onNoteChange = viewModel::setBringNote,
                    onBack = viewModel::bringBack,
                    onConfirm = {
                        if (state.bringIn?.canSubmit == true && !state.saving) viewModel.confirmBringIn()
                    },
                )
            }
            GlassDialog(
                visible = confirmBringDiscard && state.bringIn != null,
                title = "Discard this?",
                message = "What you entered won't be saved.",
                confirmText = "Discard",
                destructive = true,
                onConfirm = {
                    confirmBringDiscard = false
                    viewModel.closeBringIn()
                },
                onDismiss = { confirmBringDiscard = false },
            )

            // "Did the payment go through?" after an unclear UPI result
            val askPaid = state.askPaid
            val shownAsk = rememberLastNonNull(askPaid)
            GlassDialog(
                visible = askPaid != null,
                title = "Did the payment go through?",
                message = shownAsk?.let { payment ->
                    val payee = data.members[payment.toId].objectName(data.myMemberId)
                    val next = if (data.isManager) "we'll record it." else "we'll ask the manager to confirm it."
                    "Check your UPI app. If $payee received ${Money.format(payment.amount)}, $next"
                }.orEmpty(),
                confirmText = "Yes",
                dismissText = "No",
                onConfirm = { viewModel.answerPaid(true) },
                onDismiss = { viewModel.answerPaid(false) },
            )

            // Remove a recorded payment
            val removeTarget = removeTargetId?.let { id -> data.history.firstOrNull { it.id == id } }
            val shownRemove = rememberLastNonNull(removeTarget)
            GlassDialog(
                visible = removeTarget != null,
                title = "Remove this payment?",
                message = shownRemove?.let {
                    val linked = it.linkedTripName?.let { trip -> " It's removed from $trip too." }.orEmpty()
                    "${it.title} ${Money.format(it.amount)}. Balances go back to how they were before it.$linked"
                }.orEmpty(),
                confirmText = "Remove",
                destructive = true,
                onConfirm = {
                    removeTargetId?.let(viewModel::removePayment)
                    removeTargetId = null
                },
                onDismiss = { removeTargetId = null },
            )

            // Unsaved amount
            GlassDialog(
                visible = confirmDiscard && state.sheet != null,
                title = "Discard this amount?",
                message = "What you entered won't be saved.",
                confirmText = "Discard",
                destructive = true,
                onConfirm = {
                    confirmDiscard = false
                    viewModel.closeSheet()
                },
                onDismiss = { confirmDiscard = false },
            )

            if (celebrating) {
                val confettiColors = listOf(colors.accent.toArgb(), colors.positive.toArgb(), colors.warning.toArgb())
                val parties = remember(confettiColors) {
                    listOf(
                        Party(
                            speed = 0f,
                            maxSpeed = 28f,
                            damping = 0.9f,
                            spread = 360,
                            colors = confettiColors,
                            emitter = Emitter(duration = 200, TimeUnit.MILLISECONDS).max(90),
                            position = Position.Relative(0.5, 0.25),
                        ),
                    )
                }
                KonfettiView(modifier = Modifier.fillMaxSize(), parties = parties)
            }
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
                    SkeletonList(rows = 4)
                }
                state.tripGone -> item(key = "gone", contentType = "empty") {
                    TripMissing(onBack = onBack)
                }
                else -> {
                    val focusName = data.focusName
                    if (focusName != null) {
                        item(key = "focus", contentType = "focus") {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = Spacing.md),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                GlassChip(
                                    text = "Showing $focusName only",
                                    selected = true,
                                    onClick = viewModel::clearFocus,
                                    leadingIcon = Icons.Rounded.Close,
                                )
                                LinkButton(
                                    text = "Show everyone",
                                    onClick = viewModel::clearFocus,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                            }
                        }
                    }

                    when {
                        data.allSettled -> item(key = "settled", contentType = "status") {
                            StatusCard(
                                icon = Icons.Rounded.Celebration,
                                title = "Everyone is settled up",
                                message = "Nobody owes anything on this trip.",
                                modifier = Modifier.padding(bottom = Spacing.xl),
                            )
                        }
                        data.debts.isEmpty() && focusName != null -> item(key = "focusSettled", contentType = "status") {
                            StatusCard(
                                icon = Icons.Rounded.TaskAlt,
                                title = if (data.focusIsMe) "You're settled up" else "$focusName is settled up",
                                message = "Others in the trip still have payments to make.",
                                actionText = "Show everyone",
                                onAction = viewModel::clearFocus,
                                modifier = Modifier.padding(bottom = Spacing.xl),
                            )
                        }
                        data.debts.isEmpty() -> item(key = "nothing", contentType = "status") {
                            StatusCard(
                                icon = Icons.Rounded.TaskAlt,
                                title = "No payments needed right now",
                                message = "What's left is less than a rupee.",
                                modifier = Modifier.padding(bottom = Spacing.xl),
                            )
                        }
                        else -> {
                            item(key = "debtsHeader", contentType = "header") {
                                GroupHeader(if (data.debts.size == 1) "1 payment to settle" else "${data.debts.size} payments to settle")
                            }
                            items(data.debts, key = { it.key }, contentType = { "debt" }) { debt ->
                                DebtCard(
                                    debt = debt,
                                    isManager = data.isManager,
                                    saving = state.saving,
                                    onPayUpi = { payWithUpi(debt, debt.amount) },
                                    onPayOther = { viewModel.openSheet(SheetMode.PayOther, debt.fromId, debt.toId, debt.amount) },
                                    onClaimPaid = { viewModel.openSheet(SheetMode.Claim, debt.fromId, debt.toId, debt.amount) },
                                    onRecord = { viewModel.openSheet(SheetMode.Record, debt.fromId, debt.toId, debt.amount) },
                                    onRemind = { remind(debt) },
                                    onClaimReceived = { viewModel.openSheet(SheetMode.ClaimReceived, debt.fromId, debt.toId, debt.amount) },
                                    // Needs a third person to hand the payment to; kitty lines keep their own rules.
                                    onChangePayer = if (data.isManager && !debt.toKitty && !debt.fromKitty && data.people.size > 2) {
                                        { viewModel.openSheet(SheetMode.ChangePayer, debt.fromId, debt.toId, debt.amount) }
                                    } else {
                                        null
                                    },
                                    onCopyUpi = {
                                        debt.creditorUpi?.let { upi ->
                                            clipboard.setText(AnnotatedString(upi))
                                            haptics.tap()
                                            viewModel.showMessage("UPI ID copied")
                                        }
                                    },
                                    modifier = Modifier.padding(bottom = Spacing.lg),
                                )
                            }
                            item(key = "debtsGap", contentType = "gap") {
                                Spacer(Modifier.height(Spacing.sm))
                            }
                        }
                    }

                    if (data.isManager) {
                        item(key = "bringIn", contentType = "action") {
                            GlassButton(
                                text = "Bring in old balance",
                                onClick = viewModel::openBringIn,
                                icon = Icons.Rounded.Add,
                                enabled = !state.saving,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = Spacing.xl),
                            )
                        }
                    }

                    val kitty = data.kitty
                    if (kitty != null) {
                        item(key = "kitty", contentType = "kitty") {
                            KittyCard(
                                kitty = kitty,
                                isManager = data.isManager,
                                canAddMine = data.myMemberId != null,
                                saving = state.saving,
                                onAddContribution = { viewModel.openSheet(SheetMode.Contribute, "", kitty.id, 0L) },
                                onAddedMine = {
                                    val me = data.myMemberId
                                    if (me != null) viewModel.openSheet(SheetMode.KittyMine, me, kitty.id, 0L)
                                },
                                modifier = Modifier.padding(bottom = Spacing.xl),
                            )
                        }
                    }

                    if (data.history.isNotEmpty()) {
                        item(key = "historyHeader", contentType = "header") {
                            GroupHeader("Payment history")
                        }
                        val count = data.history.size
                        itemsIndexed(data.history, key = { _, p -> p.id }, contentType = { _, _ -> "payment" }) { index, payment ->
                            PaymentRow(
                                payment = payment,
                                isKitty = payment.toKitty || data.members[payment.fromId]?.isKitty == true,
                                shape = groupedRowShape(index, count),
                                showDivider = index < count - 1,
                                canRemove = data.isManager,
                                enabled = !state.saving,
                                onRemove = { removeTargetId = payment.id },
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Cards and rows
// ---------------------------------------------------------------------------------------------

@Composable
private fun StatusCard(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    SurfaceCard(modifier = modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        EmptyState(
            icon = icon,
            title = title,
            message = message,
            actionText = actionText,
            onAction = onAction,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DebtCard(
    debt: DebtUi,
    isManager: Boolean,
    saving: Boolean,
    onPayUpi: () -> Unit,
    onPayOther: () -> Unit,
    onClaimPaid: () -> Unit,
    onRecord: () -> Unit,
    onRemind: () -> Unit,
    onClaimReceived: () -> Unit,
    onCopyUpi: () -> Unit,
    onChangePayer: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val canUpi = debt.iAmDebtor && debt.creditorUpi != null
    val showClaimPaid = debt.iAmDebtor && !isManager && !canUpi
    val showRemind = debt.iAmCreditor && !debt.toKitty && !debt.fromKitty
    val showButtons = showClaimPaid || isManager || showRemind
    val showLinks = canUpi || (debt.iAmCreditor && !isManager) || onChangePayer != null

    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        // The amount sits on its own line so large amounts never clip at bigger font sizes.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {},
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Avatar(name = debt.fromName, key = debt.fromAvatarKey)
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Avatar(name = debt.toName, key = debt.toAvatarKey)
                Text(
                    text = debt.sentence,
                    style = Ts.type.headline,
                    color = colors.textPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = Spacing.sm),
                )
            }
            AmountText(
                paise = debt.amount,
                style = Ts.type.amountLarge,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }

        if (debt.awaitingConfirmation > 0) {
            Row(
                modifier = Modifier.padding(top = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "${Money.format(debt.awaitingConfirmation)} waiting for the manager to confirm",
                    style = Ts.type.footnote,
                    color = colors.textSecondary,
                )
            }
        }

        if (canUpi) {
            GlassButton(
                text = "Pay ${Money.format(debt.amount)} with UPI",
                onClick = onPayUpi,
                icon = Icons.Rounded.Payments,
                prominent = true,
                enabled = !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.lg),
            )
        }
        if (showButtons) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (canUpi) Spacing.sm else Spacing.lg),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                if (showClaimPaid) {
                    GlassButton(text = "I've paid", onClick = onClaimPaid, icon = Icons.Rounded.Check, enabled = !saving)
                }
                if (isManager) {
                    GlassButton(
                        text = if (debt.iAmDebtor && !canUpi) "I've paid" else "Mark as paid",
                        onClick = onRecord,
                        icon = Icons.Rounded.Check,
                        enabled = !saving,
                    )
                }
                if (showRemind) {
                    GlassButton(text = "Remind", onClick = onRemind, icon = Icons.Rounded.NotificationsActive)
                }
            }
        }
        if (showLinks) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (canUpi) {
                    LinkButton(text = "Pay a different amount", onClick = onPayOther, enabled = !saving)
                    LinkButton(text = "Copy UPI ID", onClick = onCopyUpi)
                    if (!isManager) LinkButton(text = "I paid another way", onClick = onClaimPaid, enabled = !saving)
                }
                if (debt.iAmCreditor && !isManager) {
                    LinkButton(text = "I got paid", onClick = onClaimReceived, enabled = !saving)
                }
                if (onChangePayer != null) {
                    LinkButton(text = "Change who pays", onClick = onChangePayer, enabled = !saving)
                }
            }
        }
    }
}

@Composable
private fun KittyCard(
    kitty: KittyUi,
    isManager: Boolean,
    canAddMine: Boolean,
    saving: Boolean,
    onAddContribution: () -> Unit,
    onAddedMine: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            IconTile(icon = Icons.Rounded.Savings, tint = colors.accent)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Kitty",
                    style = Ts.type.title3,
                    color = colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "Held by ${kitty.holderName}",
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                )
            }
        }

        Column(
            modifier = Modifier
                .padding(top = Spacing.lg)
                .semantics(mergeDescendants = true) {},
        ) {
            if (kitty.remaining >= 0) {
                AmountText(paise = kitty.remaining, style = Ts.type.amountLarge)
                Text(text = "left in the kitty", style = Ts.type.subheadline, color = colors.textSecondary)
            } else {
                AmountText(paise = -kitty.remaining, style = Ts.type.amountLarge, color = colors.negative)
                Text(
                    text = "spent more than was put in",
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                )
            }
            Text(
                text = buildString {
                    append("Added ${Money.format(kitty.added)} · Spent ${Money.format(kitty.spent)}")
                    if (kitty.paidOut > 0) append(" · Paid out ${Money.format(kitty.paidOut)}")
                },
                style = Ts.type.footnote.copy(fontFeatureSettings = "tnum"),
                color = colors.textSecondary,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }

        if (kitty.contributions.isNotEmpty()) {
            Text(
                text = "Contributions",
                style = Ts.type.footnote,
                color = colors.textSecondary,
                modifier = Modifier
                    .padding(top = Spacing.lg, bottom = Spacing.xs)
                    .semantics { heading() },
            )
            kitty.contributions.forEach { contribution ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTouchTarget)
                        .semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Avatar(name = contribution.cleanName, key = contribution.avatarKey, size = 32.dp)
                    Text(
                        text = contribution.name,
                        style = Ts.type.body,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    AmountText(
                        paise = contribution.amount,
                        color = if (contribution.amount == 0L) colors.textSecondary else Color.Unspecified,
                    )
                }
            }
        }

        if (isManager) {
            GlassButton(
                text = "Add contribution",
                onClick = onAddContribution,
                icon = Icons.Rounded.Add,
                enabled = !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.lg),
            )
        } else if (canAddMine) {
            GlassButton(
                text = "I added money to the kitty",
                onClick = onAddedMine,
                icon = Icons.Rounded.Add,
                enabled = !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.lg),
            )
        }
    }
}

@Composable
private fun PaymentRow(
    payment: PaymentUi,
    isKitty: Boolean,
    shape: Shape,
    showDivider: Boolean,
    canRemove: Boolean,
    enabled: Boolean,
    onRemove: () -> Unit,
) {
    val colors = Ts.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(
                    start = Spacing.lg,
                    end = if (canRemove) Spacing.xs else Spacing.lg,
                    top = Spacing.md,
                    bottom = Spacing.md,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                IconTile(
                    icon = if (isKitty) Icons.Rounded.Savings else Icons.Rounded.SwapHoriz,
                    tint = colors.positive,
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
            if (canRemove) {
                RowIconButton(
                    icon = Icons.Rounded.Delete,
                    contentDescription = "Remove payment",
                    onClick = onRemove,
                    enabled = enabled,
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = Spacing.lg + 40.dp + Spacing.md),
                thickness = 0.5.dp,
                color = colors.separator,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sheet
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonPicker(
    label: String,
    people: List<PersonOption>,
    selectedId: String?,
    onPick: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(text = label, style = Ts.type.footnote, color = Ts.colors.textSecondary)
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            people.forEach { person ->
                GlassChip(
                    text = person.name,
                    selected = person.id == selectedId,
                    onClick = { onPick(person.id) },
                )
            }
        }
    }
}

@Composable
private fun AmountSheetContent(
    sheet: AmountSheetUi,
    saving: Boolean,
    onDraftChange: (String) -> Unit,
    onPickContributor: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = Ts.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        sheet.message?.let { message ->
            Text(text = message, style = Ts.type.body, color = colors.textSecondary)
        }
        if (sheet.choices.isNotEmpty()) {
            PersonPicker(
                label = sheet.choicesLabel.orEmpty(),
                people = sheet.choices,
                selectedId = sheet.contributorId,
                onPick = onPickContributor,
            )
        }
        AmountInput(
            rupeesText = sheet.draft,
            onRupeesTextChange = onDraftChange,
            label = "Amount",
            isError = sheet.error != null,
            supportingText = sheet.error ?: if (sheet.maxPaise > 0) "Up to ${Money.format(sheet.maxPaise)}" else null,
            imeAction = ImeAction.Done,
            onImeAction = { if (sheet.canSubmit && !saving) onConfirm() },
            autoFocus = sheet.mode == SheetMode.PayOther || sheet.mode == SheetMode.KittyMine,
        )
        GlassButton(
            text = sheet.confirmText,
            onClick = onConfirm,
            prominent = true,
            enabled = sheet.canSubmit && !saving,
            loading = saving,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** "Bring in old balance": pick a trip, then one of its open payments, then who pays whom here. */
@Composable
private fun BringInSheetContent(
    ui: BringInUi,
    saving: Boolean,
    onPickTrip: (String) -> Unit,
    onByHand: () -> Unit,
    onPickLine: (BringLineUi) -> Unit,
    onPayer: (String) -> Unit,
    onPayee: (String) -> Unit,
    onDraftChange: (String) -> Unit,
    onNoteChange: (String) -> Unit,
    onBack: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = Ts.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        ui.message?.let { message ->
            Text(text = message, style = Ts.type.body, color = colors.textSecondary)
        }
        when (ui.page) {
            BringPage.Trips -> {
                when {
                    ui.loading -> SkeletonList(rows = 2)
                    ui.trips.isEmpty() -> Text(
                        text = "None of your other trips has anything left to settle.",
                        style = Ts.type.footnote,
                        color = colors.textSecondary,
                    )
                    else -> ListGroup(header = "From a trip") {
                        ui.trips.forEachIndexed { index, trip ->
                            ListRow(
                                title = trip.name,
                                subtitle = trip.subtitle,
                                trailing = { RowChevron() },
                                onClick = { onPickTrip(trip.id) },
                                showDivider = index < ui.trips.lastIndex,
                            )
                        }
                    }
                }
                GlassButton(
                    text = "Add by hand",
                    onClick = onByHand,
                    icon = Icons.Rounded.Edit,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            BringPage.Lines -> {
                if (ui.loading) {
                    SkeletonList(rows = 2)
                } else if (ui.lines.isNotEmpty()) {
                    ListGroup {
                        ui.lines.forEachIndexed { index, line ->
                            ListRow(
                                title = line.sentence,
                                trailing = { AmountText(paise = line.amount) },
                                onClick = { onPickLine(line) },
                                showDivider = index < ui.lines.lastIndex,
                            )
                        }
                    }
                }
                LinkButton(text = "Back", onClick = onBack)
            }
            BringPage.Confirm -> {
                PersonPicker(label = "Who pays", people = ui.people, selectedId = ui.payerId, onPick = onPayer)
                PersonPicker(label = "Who gets paid", people = ui.people, selectedId = ui.payeeId, onPick = onPayee)
                AmountInput(
                    rupeesText = ui.draft,
                    onRupeesTextChange = onDraftChange,
                    label = "Amount",
                    isError = ui.amountError != null,
                    supportingText = ui.amountError ?: if (ui.maxPaise > 0) "Up to ${Money.format(ui.maxPaise)}" else null,
                    imeAction = if (ui.byHand) ImeAction.Next else ImeAction.Done,
                    onImeAction = { if (!ui.byHand && ui.canSubmit && !saving) onConfirm() },
                )
                if (ui.byHand) {
                    TsTextField(
                        value = ui.note,
                        onValueChange = onNoteChange,
                        label = "Note (optional)",
                        placeholder = "Old loan",
                    )
                }
                ui.blockedReason?.let { reason ->
                    Text(text = reason, style = Ts.type.footnote, color = colors.textSecondary)
                }
                GlassButton(
                    text = ui.confirmText,
                    onClick = onConfirm,
                    prominent = true,
                    enabled = ui.canSubmit && !saving,
                    loading = saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                LinkButton(text = "Back", onClick = onBack)
            }
        }
    }
}
