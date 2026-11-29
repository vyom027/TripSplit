package com.ljku.tripsplit.ui.feature.expense

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ljku.tripsplit.data.RepositoryException
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.SplitMode
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.CapsuleShape
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.GlassDefaults
import com.ljku.tripsplit.ui.design.MinTouchTarget
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.liquidGlass
import com.ljku.tripsplit.ui.design.glassPress
import com.ljku.tripsplit.ui.design.rememberGlassPressState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * Small UI helpers shared by the dashboard and expense screens. Everything here uses only the
 * design tokens (Ts / Spacing / Radius) and the design-system glass primitives.
 */

// ---------------------------------------------------------------------------------------------
// Cross-screen result (form / detail -> dashboard)
// ---------------------------------------------------------------------------------------------

/** A one-off result a screen leaves for the trip dashboard to show once it is visible again. */
data class ExpenseFormResult(
    val tripId: String,
    val message: String,
    /** Set when the result is a deletion the dashboard can offer to undo. */
    val undoExpense: Expense? = null,
    val at: Long = System.currentTimeMillis(),
)

/**
 * Holds the latest result of the expense form or detail screen ("Expense added", "Request
 * sent"). The dashboard consumes it; anything older than [MAX_AGE_MS] is ignored.
 */
object ExpenseFormResults {
    const val MAX_AGE_MS = 15_000L

    private val _latest = MutableStateFlow<ExpenseFormResult?>(null)
    val latest: StateFlow<ExpenseFormResult?> = _latest.asStateFlow()

    fun post(tripId: String, message: String, undoExpense: Expense? = null) {
        _latest.value = ExpenseFormResult(tripId, message, undoExpense)
    }

    fun consume(result: ExpenseFormResult) {
        _latest.compareAndSet(result, null)
    }
}

/** One person's amount in a "paid by" or "split" list. [name] already carries "(you)". */
@Immutable
data class ShareLine(
    val id: String,
    val name: String,
    val avatarKey: String,
    val amount: Long,
    val isMe: Boolean,
    val isKitty: Boolean = false,
)

// ---------------------------------------------------------------------------------------------
// Text helpers
// ---------------------------------------------------------------------------------------------

internal const val GENERIC_SAVE_ERROR = "Couldn't save. Check your connection and try again."

/** Suffix Member.displayName adds for this device's member. */
private const val YOU_SUFFIX = " (you)"

/** RepositoryException carries a message written for people; anything else gets a calm fallback. */
internal fun friendlyError(e: Throwable, fallback: String = GENERIC_SAVE_ERROR): String =
    if (e is RepositoryException) e.message?.takeIf { it.isNotBlank() } ?: fallback else fallback

/** "Just now", "5 min ago", "3 h ago", "Yesterday, 4:10 PM", "12 Mar". */
internal fun relativeTime(millis: Long, now: Long = System.currentTimeMillis()): String {
    val diff = now - millis
    return when {
        diff < 0L -> Dates.time(millis)
        diff < 60_000L -> "Just now"
        diff < 3_600_000L -> "${diff / 60_000L} min ago"
        diff < 12 * 3_600_000L -> "${diff / 3_600_000L} h ago"
        diff < 6 * 86_400_000L -> "${Dates.dayHeader(millis)}, ${Dates.time(millis)}"
        else -> Dates.shortDate(millis)
    }
}

/** Whole rupees as plain digits for an input field ("" for zero). */
internal fun rupeesInput(paise: Long): String {
    val rupees = Money.toRupees(paise)
    return if (rupees > 0) rupees.toString() else ""
}

internal fun splitModeLabel(mode: SplitMode): String = when (mode) {
    SplitMode.EQUAL -> "Split equally"
    SplitMode.EXACT -> "Exact amounts"
    SplitMode.PERCENTAGE -> "By percentage"
    SplitMode.SHARES -> "By shares"
    SplitMode.ITEMIZED -> "Itemized bill"
    SplitMode.PERSONAL -> "Personal expense"
}

internal fun plural(count: Int, one: String, many: String = one + "s"): String =
    if (count == 1) "1 $one" else "$count $many"

// ---------------------------------------------------------------------------------------------
// Category tile
// ---------------------------------------------------------------------------------------------

/** Rounded tile with the category icon in its colour. Decorative: the label is shown nearby. */
@Composable
internal fun CategoryTile(
    category: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val style = Categories.of(category)
    val tint = style.color()
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(Radius.md))
            .background(tint.copy(alpha = if (Ts.colors.isDark) 0.18f else 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = style.icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size / 2),
        )
    }
}

/**
 * A person's avatar, or a savings tile for the trip's kitty. Decorative: the name is shown nearby.
 * [name] may be a display name ("Asha (you)"); the suffix is dropped so the initials stay right.
 * [key] is the member's avatarKey(), so the colour matches every other screen.
 */
@Composable
internal fun PersonAvatar(
    name: String,
    key: String,
    isKitty: Boolean = false,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    if (!isKitty) {
        Avatar(name = name.removeSuffix(YOU_SUFFIX), key = key, size = size, modifier = modifier)
        return
    }
    val colors = Ts.colors
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(percent = 35))
            .background(colors.positive.copy(alpha = if (colors.isDark) 0.2f else 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Savings,
            contentDescription = null,
            tint = colors.positive,
            modifier = Modifier.size(size / 2),
        )
    }
}

/** Corners for one row of a list that looks grouped but is made of separate lazy items. */
internal fun groupedRowShape(first: Boolean, last: Boolean): Shape = RoundedCornerShape(
    topStart = if (first) Radius.xl else 0.dp,
    topEnd = if (first) Radius.xl else 0.dp,
    bottomStart = if (last) Radius.xl else 0.dp,
    bottomEnd = if (last) Radius.xl else 0.dp,
)

// ---------------------------------------------------------------------------------------------
// Pill chips (glass controls with correct semantics)
// ---------------------------------------------------------------------------------------------

internal enum class PillKind { Radio, Checkbox, Button }

/**
 * Capsule control: 40dp glass pill inside a 48dp touch target. [PillKind.Radio] uses
 * Role.RadioButton + selected, [PillKind.Checkbox] uses toggleable, [PillKind.Button] is a plain
 * button. Selection shows a check mark as well as the accent fill, so it never relies on colour.
 */
@Composable
internal fun PillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: PillKind = PillKind.Radio,
    leadingIcon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    val colors = Ts.colors
    val interactionSource = remember { MutableInteractionSource() }
    val press = rememberGlassPressState()
    val style = GlassDefaults.chip(selected)
    val contentColor = if (selected) colors.onAccent else colors.textPrimary
    val interaction = when (kind) {
        PillKind.Radio -> Modifier.selectable(
            selected = selected,
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = Role.RadioButton,
            onClick = onClick,
        )
        PillKind.Checkbox -> Modifier.toggleable(
            value = selected,
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = { onClick() },
        )
        PillKind.Button -> Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = onClick,
        )
    }
    Box(
        modifier = modifier
            .heightIn(min = MinTouchTarget)
            .then(interaction),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 40.dp)
                .glassPress(press, swell = 3.dp, reducedMotion = Ts.reducedMotion || !enabled)
                .liquidGlass(CapsuleShape, style, press)
                .padding(
                    start = if (leading != null) Spacing.xs else Spacing.lg,
                    end = Spacing.lg,
                    top = Spacing.xs,
                    bottom = Spacing.xs,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (leading != null) leading()
            if (selected && kind != PillKind.Button) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = Ts.type.callout,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Switch row
// ---------------------------------------------------------------------------------------------

/** Whole row toggles (Role.Switch); the Switch itself is just the visual. */
@Composable
internal fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val colors = Ts.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = Ts.type.body, color = colors.textPrimary)
            if (subtitle != null) {
                Text(text = subtitle, style = Ts.type.subheadline, color = colors.textSecondary)
            }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

// ---------------------------------------------------------------------------------------------
// Compact whole-number field (per-person amounts, percentages)
// ---------------------------------------------------------------------------------------------

/**
 * Small digits-only field for per-person values. Input goes through Money.sanitizeInput, so it
 * can never hold a decimal point. [accessibilityLabel] names the field for screen readers.
 */
@Composable
internal fun CompactNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    accessibilityLabel: String,
    modifier: Modifier = Modifier,
    prefix: String? = "₹",
    suffix: String? = null,
    maxDigits: Int = 9,
    isError: Boolean = false,
    width: Dp = 128.dp,
) {
    val colors = Ts.colors
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(Radius.md)
    val borderColor = when {
        isError -> colors.negative
        focused -> colors.accent
        else -> colors.separator
    }
    BasicTextField(
        value = value,
        onValueChange = { raw -> onValueChange(Money.sanitizeInput(raw).take(maxDigits)) },
        modifier = modifier
            .width(width)
            .semantics { contentDescription = accessibilityLabel },
        textStyle = Ts.type.amount.copy(color = colors.textPrimary, textAlign = TextAlign.End),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
        singleLine = true,
        interactionSource = interactionSource,
        cursorBrush = SolidColor(colors.accent),
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .heightIn(min = MinTouchTarget)
                    .clip(shape)
                    .background(colors.surfaceSecondary)
                    .border(width = if (focused || isError) 2.dp else 1.dp, color = borderColor, shape = shape)
                    .padding(horizontal = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (prefix != null) {
                    Text(text = prefix, style = Ts.type.amount, color = colors.textSecondary)
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) {
                        Text(
                            text = "0",
                            style = Ts.type.amount.copy(textAlign = TextAlign.End),
                            color = colors.textTertiary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    inner()
                }
                if (suffix != null) {
                    Text(text = suffix, style = Ts.type.amount, color = colors.textSecondary)
                }
            }
        },
    )
}

// ---------------------------------------------------------------------------------------------
// Sheet rows
// ---------------------------------------------------------------------------------------------

/** Full-width action row for menus inside a GlassSheet. */
@Composable
internal fun SheetActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
) {
    val colors = Ts.colors
    val tint = if (destructive) colors.negative else colors.textPrimary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(Radius.lg))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.sm, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Text(text = label, style = Ts.type.body, color = tint, modifier = Modifier.weight(1f))
    }
}

// ---------------------------------------------------------------------------------------------
// Date picker
// ---------------------------------------------------------------------------------------------

/**
 * Material date picker dialog. Takes and returns date-picker values (UTC midnight); convert with
 * Dates.localToPicker / Dates.pickerToLocal so the calendar day never shifts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickerDateDialog(
    initialPickerMillis: Long?,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initialPickerMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val selected = state.selectedDateMillis
                    if (selected != null) onConfirm(selected)
                    onDismiss()
                },
                enabled = state.selectedDateMillis != null,
            ) {
                Text(text = "Done", style = Ts.type.headline)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel", style = Ts.type.headline)
            }
        },
    ) {
        DatePicker(state = state)
    }
}
