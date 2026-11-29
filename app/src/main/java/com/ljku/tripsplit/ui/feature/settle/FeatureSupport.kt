package com.ljku.tripsplit.ui.feature.settle

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.data.RepositoryException
import com.ljku.tripsplit.domain.ExpenseRequest
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.PaidShare
import com.ljku.tripsplit.domain.SETTLEMENT_CATEGORY
import com.ljku.tripsplit.domain.SplitMode
import com.ljku.tripsplit.domain.SplitShare
import com.ljku.tripsplit.ui.design.CapsuleShape
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.MinTouchTarget
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.Ts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/*
 * Small pieces shared by the members, settle up, requests and activity screens
 * (all owned by the same feature area, so they live next to the settle-up code).
 */

// ---------------------------------------------------------------------------------------------
// One-off messages and repository calls
// ---------------------------------------------------------------------------------------------

/** One-off snackbar message. [action] runs when the person taps [actionLabel]. */
class Snack(
    val message: String,
    val actionLabel: String? = null,
    val action: (() -> Unit)? = null,
)

const val GENERIC_ERROR = "Couldn't save that. Please try again."

/** RepositoryException messages are written for people; anything else gets a calm generic line. */
fun Throwable.toUserMessage(): String =
    (this as? RepositoryException)?.message?.takeIf { it.isNotBlank() } ?: GENERIC_ERROR

/** Base for screens that change data: a snackbar channel and a guarded way to run changes. */
abstract class FeatureViewModel : ViewModel() {
    private val snackChannel = Channel<Snack>(Channel.BUFFERED)

    /** Collect with [SnackEffect]. */
    val messages: Flow<Snack> = snackChannel.receiveAsFlow()

    private val running = MutableStateFlow(0)

    /** True while a change started with [runAction] is still running. */
    protected val busy: Flow<Boolean> = running.map { it > 0 }.distinctUntilChanged()

    protected fun snack(message: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        snackChannel.trySend(Snack(message, actionLabel, action))
    }

    /**
     * Runs a repository change. Taps while another change is running are ignored (no double
     * submits) unless [ignoreIfBusy] is false, e.g. for results that must never be dropped.
     */
    protected fun runAction(ignoreIfBusy: Boolean = true, block: suspend () -> Unit) {
        if (ignoreIfBusy && running.value > 0) return
        running.update { it + 1 }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                snack(e.toUserMessage())
            } finally {
                running.update { it - 1 }
            }
        }
    }
}

/** Shows [messages] one at a time in [hostState] and runs the action when it is tapped. */
@Composable
fun SnackEffect(messages: Flow<Snack>, hostState: SnackbarHostState) {
    LaunchedEffect(messages, hostState) {
        messages.collect { snack ->
            val result = hostState.showSnackbar(
                message = snack.message,
                actionLabel = snack.actionLabel,
                withDismissAction = false,
                duration = if (snack.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) snack.action?.invoke()
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Money texts and requests
// ---------------------------------------------------------------------------------------------

/** "Hi Asha, a reminder from TripSplit: you owe me ₹500 for Goa. You can pay to my UPI ID me@bank." */
fun reminderText(debtorName: String, amountPaise: Long, tripName: String, myUpiId: String?): String {
    val base = "Hi $debtorName, a reminder from TripSplit: you owe me ${Money.format(amountPaise)} for $tripName."
    val upi = myUpiId?.trim().orEmpty()
    return if (upi.isEmpty()) base else "$base You can pay to my UPI ID $upi."
}

/**
 * A member's "please record this payment" request: [fromId] paid [toId] the full [amountPaise].
 * The manager approves it into a settlement.
 */
fun settlementRequest(
    tripId: String,
    requesterId: String,
    fromId: String,
    toId: String,
    amountPaise: Long,
    description: String,
    notes: String? = null,
    upiRef: String? = null,
): ExpenseRequest {
    val amount = Money.roundToRupee(amountPaise)
    return ExpenseRequest(
        id = UUID.randomUUID().toString(),
        tripId = tripId,
        fromMemberId = requesterId,
        description = description,
        totalAmount = amount,
        date = System.currentTimeMillis(),
        paidBy = listOf(PaidShare(fromId, amount)),
        splitAmong = listOf(SplitShare(toId, amount)),
        splitMode = SplitMode.EXACT,
        category = SETTLEMENT_CATEGORY,
        notes = notes,
        receiptUri = upiRef?.takeIf { it.isNotBlank() },
    )
}

/** Name at the start of a sentence: "You", "The kitty", "Asha". */
fun Member?.subjectName(me: String?): String = when {
    this == null -> "Someone"
    id == me -> "You"
    isKitty -> "The kitty"
    else -> cleanName
}

/** Name inside a sentence: "you", "the kitty", "Asha". */
fun Member?.objectName(me: String?): String = when {
    this == null -> "someone"
    id == me -> "you"
    isKitty -> "the kitty"
    else -> cleanName
}

/** Short label for titles and avatars: "Kitty" or the clean name. */
fun Member?.label(): String = when {
    this == null -> "Someone"
    isKitty -> "Kitty"
    else -> cleanName
}

// ---------------------------------------------------------------------------------------------
// Small composables
// ---------------------------------------------------------------------------------------------

private class LastValue<T>(var value: T?)

/** Keeps the last non-null [value] so sheets and dialogs keep their content while animating out. */
@Composable
fun <T : Any> rememberLastNonNull(value: T?): T? {
    val holder = remember { LastValue<T>(null) }
    if (value != null) holder.value = value
    return holder.value
}

/** Corner shape for row [index] of [count] rows drawn as one inset grouped list in a LazyColumn. */
fun groupedRowShape(index: Int, count: Int): Shape = when {
    count <= 1 -> RoundedCornerShape(Radius.xl)
    index == 0 -> RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl)
    index == count - 1 -> RoundedCornerShape(bottomStart = Radius.xl, bottomEnd = Radius.xl)
    else -> RectangleShape
}

/** Header above a lazily drawn grouped list (same look as ListGroup's header). */
@Composable
fun GroupHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = Ts.type.footnote,
        color = Ts.colors.textSecondary,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.sm)
            .semantics { heading() },
    )
}

/** Footer below a lazily drawn grouped list (same look as ListGroup's footer). */
@Composable
fun GroupFooter(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = Ts.type.footnote,
        color = Ts.colors.textSecondary,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm),
    )
}

/** 40dp rounded tile with a tinted icon, used as a list row's leading visual. */
@Composable
fun IconTile(icon: ImageVector, tint: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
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

/** Text-only action (accent or negative) with a 48dp touch target. */
@Composable
fun LinkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = Ts.colors
    Box(
        modifier = modifier
            .heightIn(min = MinTouchTarget)
            .clip(CapsuleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Ts.type.callout,
            color = when {
                !enabled -> colors.textTertiary
                destructive -> colors.negative
                else -> colors.accent
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Plain 48dp icon button for rows inside content (glass stays on the navigation layer). */
@Composable
fun RowIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Ts.colors.textSecondary,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(MinTouchTarget)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * One row of an inset grouped list drawn item by item in a LazyColumn (use [groupedRowShape]).
 * The divider is inset to line up with text that follows a 40dp leading visual.
 */
@Composable
fun GroupedRow(
    shape: Shape,
    showDivider: Boolean,
    modifier: Modifier = Modifier,
    dividerInset: Dp = Spacing.lg + 40.dp + Spacing.md,
    content: @Composable () -> Unit,
) {
    val colors = Ts.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface),
    ) {
        content()
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = dividerInset),
                thickness = 0.5.dp,
                color = colors.separator,
            )
        }
    }
}

/** Trailing chevron for rows that open another screen (decorative). */
@Composable
fun RowChevron(modifier: Modifier = Modifier) {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = null,
        tint = Ts.colors.textTertiary,
        modifier = modifier.size(20.dp),
    )
}

/** Small neutral capsule, e.g. "UPI ref 4321…" or "Personal". */
@Composable
fun InfoBadge(text: String, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    Text(
        text = text,
        style = Ts.type.footnote.copy(fontFeatureSettings = "tnum"),
        color = colors.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(CapsuleShape)
            .background(colors.textSecondary.copy(alpha = 0.12f))
            .padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
    )
}

/** Accent capsule for roles such as "Manager". Meaning is in the word, not the colour. */
@Composable
fun RoleBadge(text: String, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    Text(
        text = text,
        style = Ts.type.footnote,
        color = colors.accent,
        maxLines = 1,
        modifier = modifier
            .clip(CapsuleShape)
            .background(colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f))
            .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
    )
}

/** Shown when the trip was deleted or left while one of its screens was open. */
@Composable
fun TripMissing(onBack: () -> Unit, modifier: Modifier = Modifier) {
    EmptyState(
        icon = Icons.Rounded.Luggage,
        title = "This trip isn't on this phone",
        message = "It may have been deleted, or you left it.",
        actionText = "Go back",
        onAction = onBack,
        modifier = modifier,
    )
}
