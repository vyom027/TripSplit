package com.ljku.tripsplit.ui.feature.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.CapsuleShape
import com.ljku.tripsplit.ui.design.GlassDefaults
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.MinTouchTarget
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.TripAccents
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.liquidGlass
import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------------------------
// Shared copy and validation for the trip forms
// ---------------------------------------------------------------------------------------------

internal const val SAVE_ERROR = "Couldn't save. Please try again."
internal const val GENERIC_ERROR = "Something went wrong. Please try again."
internal const val MAX_NAME_LENGTH = 40
internal const val MAX_TRIP_NAME_LENGTH = 60

private val UpiPattern = Regex("^[^@\\s]+@[^@\\s]+$")
private val Whitespace = Regex("\\s+")

/** Empty is fine (UPI is optional); otherwise it must loosely look like something@something. */
internal fun isValidUpi(raw: String): Boolean {
    val trimmed = raw.trim()
    return trimmed.isEmpty() || UpiPattern.matches(trimmed)
}

/** Trims, collapses inner whitespace and caps the length. */
internal fun cleanName(raw: String, max: Int = MAX_NAME_LENGTH): String =
    raw.trim().replace(Whitespace, " ").take(max)

/** "a", "a and b", "a, b and c". */
internal fun joinNatural(items: List<String>): String = when (items.size) {
    0 -> ""
    1 -> items[0]
    else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
}

/** A person in a form draft (ids are generated up front so they become the real member ids). */
@Serializable
internal data class DraftPerson(val id: String, val name: String)

/** Accent picked for a brand new trip: stable for its id, so the draft keeps it. */
internal fun defaultAccentFor(id: String): Int {
    val all = TripAccents.all
    val index = id.hashCode().mod(all.size)
    return all[index].first
}

// ---------------------------------------------------------------------------------------------
// Layout pieces
// ---------------------------------------------------------------------------------------------

/** Solid grouped block for form fields; header/footer match ListGroup. */
@Composable
internal fun FormCard(
    modifier: Modifier = Modifier,
    header: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Ts.colors
    Column(modifier.fillMaxWidth()) {
        if (header != null) {
            Text(
                text = header,
                style = Ts.type.footnote,
                color = colors.textSecondary,
                modifier = Modifier
                    .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.sm)
                    .semantics { heading() },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.xl))
                .background(colors.surface)
                .padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
            content = content,
        )
        if (footer != null) {
            Text(
                text = footer,
                style = Ts.type.footnote,
                color = colors.textSecondary,
                modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm),
            )
        }
    }
}

/** Inline error line: icon + words in the negative colour, announced politely. */
@Composable
internal fun InlineError(text: String, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = colors.negative,
            modifier = Modifier.size(Spacing.lg),
        )
        Text(text = text, style = Ts.type.footnote, color = colors.negative)
    }
}

/** Plain (non-glass) 48dp icon button for use inside content rows and cards. */
@Composable
internal fun RowIconButton(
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
            tint = if (enabled) tint else Ts.colors.textTertiary,
            modifier = Modifier.size(Spacing.xl),
        )
    }
}

/** Small text button (48dp tall) for inline actions such as "Paste". */
@Composable
internal fun InlineTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = Ts.colors
    Box(
        modifier = modifier
            .heightIn(min = MinTouchTarget)
            .clip(CapsuleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = Ts.type.callout, color = if (enabled) colors.accent else colors.textTertiary, maxLines = 1)
    }
}

/** A ListRow that toggles (Role.Switch) with a Switch on the trailing side. */
@Composable
internal fun ToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    showDivider: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    ListRow(
        title = title,
        subtitle = subtitle,
        modifier = modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        ),
        leading = leading,
        trailing = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        showDivider = showDivider,
        titleColor = if (enabled) Ts.colors.textPrimary else Ts.colors.textSecondary,
    )
}

/** A ListRow that is one option of a single choice (Role.RadioButton). */
@Composable
internal fun ChoiceRow(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    showDivider: Boolean = true,
) {
    ListRow(
        title = title,
        subtitle = subtitle,
        modifier = modifier.selectable(
            selected = selected,
            enabled = enabled,
            role = Role.RadioButton,
            onClick = onSelect,
        ),
        leading = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
        showDivider = showDivider,
    )
}

/** Glass capsule hint, used above the bottom action button (refracts the content under it). */
@Composable
internal fun HintCapsule(text: String, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    Row(
        modifier = modifier
            .liquidGlass(CapsuleShape, GlassDefaults.bar())
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Info,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(Spacing.lg),
        )
        Text(text = text, style = Ts.type.footnote, color = colors.textPrimary)
    }
}

/** Floating bottom area for a form's primary action; rides above the keyboard. */
@Composable
internal fun BottomActionBar(hint: String?, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (hint != null) HintCapsule(hint)
        content()
    }
}

// ---------------------------------------------------------------------------------------------
// Dates
// ---------------------------------------------------------------------------------------------

/** Start / end rows in a grouped list, with an inline error underneath. */
@Composable
internal fun TripDatesGroup(
    start: Long?,
    end: Long?,
    error: String?,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onClearStart: () -> Unit,
    onClearEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        ListGroup(header = "Dates") {
            DateRow(label = "Starts", value = start, onPick = onPickStart, onClear = onClearStart, showDivider = true)
            DateRow(label = "Ends", value = end, onPick = onPickEnd, onClear = onClearEnd, showDivider = false)
        }
        if (error != null) InlineError(error)
    }
}

@Composable
private fun DateRow(label: String, value: Long?, onPick: () -> Unit, onClear: () -> Unit, showDivider: Boolean) {
    val colors = Ts.colors
    ListRow(
        title = label,
        onClick = onPick,
        showDivider = showDivider,
        leading = {
            Icon(
                imageVector = Icons.Rounded.CalendarMonth,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(Spacing.xl),
            )
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = value?.let(Dates::pickerDate) ?: "Add date",
                    style = Ts.type.body,
                    color = if (value == null) colors.accent else colors.textSecondary,
                    maxLines = 1,
                )
                if (value != null) {
                    RowIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Clear ${label.lowercase()} date",
                        onClick = onClear,
                    )
                }
            }
        },
    )
}

/**
 * Material date picker dialog. Returns the picker's UTC-midnight value. [notBefore] greys out
 * earlier days (used for the end date).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripDatePickerDialog(
    initial: Long?,
    notBefore: Long?,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    val selectableDates = remember(notBefore) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                notBefore == null || utcTimeMillis >= notBefore
        }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial ?: notBefore ?: Dates.localToPicker(System.currentTimeMillis()),
        selectableDates = selectableDates,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val picked = state.selectedDateMillis
                    if (picked != null) onConfirm(picked) else onDismiss()
                },
                enabled = state.selectedDateMillis != null,
            ) { Text("Done") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    ) {
        DatePicker(state = state)
    }
}

// ---------------------------------------------------------------------------------------------
// Accent colour picker
// ---------------------------------------------------------------------------------------------

/** Trip colour swatches as a radio group. [selected] is the effective accent (resolved by the caller). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccentPicker(
    selected: Color,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        TripAccents.all.forEach { (argb, label) ->
            val swatch = Color(argb)
            val isSelected = swatch == selected
            Box(
                modifier = Modifier
                    .size(MinTouchTarget)
                    .clip(CircleShape)
                    .then(
                        if (isSelected) Modifier.border(Spacing.xxs, colors.textPrimary, CircleShape) else Modifier,
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(argb) },
                    )
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(swatch),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Overlapping row (stacked avatars)
// ---------------------------------------------------------------------------------------------

/** Lays children left to right, each overlapping the previous one by [overlap]. */
@Composable
internal fun OverlapRow(
    overlap: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val overlapPx = overlap.roundToPx()
        var width = 0
        placeables.forEachIndexed { index, placeable ->
            width += if (index == 0) placeable.width else placeable.width - overlapPx
        }
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(width.coerceAtLeast(0), height) {
            var x = 0
            placeables.forEach { placeable ->
                placeable.placeRelative(x, (height - placeable.height) / 2)
                x += placeable.width - overlapPx
            }
        }
    }
}
