package com.ljku.tripsplit.ui.feature.expense

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TaskAlt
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.SplitMode
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.design.AmountInput
import com.ljku.tripsplit.ui.design.AmountText
import com.ljku.tripsplit.ui.design.CapsuleShape
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.CategoryStyle
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.GlassButton
import com.ljku.tripsplit.ui.design.GlassDefaults
import com.ljku.tripsplit.ui.design.GlassDialog
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassSegmentedControl
import com.ljku.tripsplit.ui.design.GlassTopBar
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.MinTouchTarget
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.SkeletonBlock
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.SurfaceCard
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.TsTextField
import com.ljku.tripsplit.ui.design.liquidGlass
import com.ljku.tripsplit.ui.design.rememberHaptics
import kotlinx.coroutines.launch

@Composable
fun ExpenseFormRoute(
    tripId: String,
    expenseId: String?,
    requestId: String?,
    asRequest: Boolean,
    onDone: () -> Unit,
    onBack: () -> Unit,
) {
    val vm = appViewModel { container, handle ->
        ExpenseFormViewModel(tripId, expenseId, requestId, asRequest, container, handle)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val draft = vm.draft
    val snackbar = remember { SnackbarHostState() }
    val haptics = rememberHaptics()
    val currentOnDone by rememberUpdatedState(onDone)

    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var confirmDecline by rememberSaveable { mutableStateOf(false) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }

    val ready = state as? ExpenseFormUiState.Ready
    val saving = ready?.saving == true
    val dirty = ready != null && vm.isDirty
    val requestBack: () -> Unit = {
        when {
            saving -> Unit
            dirty -> confirmDiscard = true
            else -> onBack()
        }
    }
    // Ask before throwing edits away, and never leave mid-save (the write would be cancelled).
    BackHandler(enabled = saving || dirty) { requestBack() }

    LaunchedEffect(vm, snackbar) {
        vm.events.collect { event ->
            when (event) {
                is FormEvent.Message -> launch {
                    haptics.warning()
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(event.text)
                }
                is FormEvent.Done -> {
                    haptics.success()
                    currentOnDone()
                }
            }
        }
    }

    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = ready?.title ?: vm.placeholderTitle,
                subtitle = ready?.subtitle,
                onBack = requestBack,
            )
        },
        bottomBar = {
            if (ready != null) {
                FormActionBar(state = ready, onSave = vm::save, onDecline = { confirmDecline = true })
            }
        },
        snackbarHostState = snackbar,
        overlay = {
            GlassDialog(
                visible = confirmDiscard,
                title = "Discard changes?",
                message = ready?.discardMessage ?: "Your changes won't be saved.",
                confirmText = "Discard",
                dismissText = "Keep editing",
                destructive = true,
                onConfirm = {
                    confirmDiscard = false
                    onBack()
                },
                onDismiss = { confirmDiscard = false },
            )
            GlassDialog(
                visible = confirmDecline && ready?.declineMessage != null,
                title = "Decline this request?",
                message = ready?.declineMessage.orEmpty(),
                confirmText = "Decline",
                destructive = true,
                onConfirm = {
                    confirmDecline = false
                    vm.decline()
                },
                onDismiss = { confirmDecline = false },
            )
        },
    ) { padding ->
        when (val s = state) {
            ExpenseFormUiState.Loading -> FormLoading(padding)
            is ExpenseFormUiState.Unavailable -> FormUnavailable(s, padding, onBack)
            is ExpenseFormUiState.Ready -> if (draft != null) {
                FormContent(
                    state = s,
                    draft = draft,
                    padding = padding,
                    actions = vm,
                    onPickDate = { pickingDate = true },
                )
            } else {
                FormLoading(padding)
            }
        }
    }

    if (pickingDate && draft != null) {
        PickerDateDialog(
            initialPickerMillis = Dates.localToPicker(draft.date),
            onDismiss = { pickingDate = false },
            onConfirm = vm::setDateFromPicker,
        )
    }
}

private fun listPadding(padding: PaddingValues) = PaddingValues(
    start = Spacing.lg,
    end = Spacing.lg,
    top = padding.calculateTopPadding() + Spacing.sm,
    bottom = padding.calculateBottomPadding() + Spacing.xl,
)

// ---------------------------------------------------------------------------------------------
// Loading / unavailable
// ---------------------------------------------------------------------------------------------

@Composable
private fun FormLoading(padding: PaddingValues) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = listPadding(padding),
        userScrollEnabled = false,
    ) {
        item(key = "amount-skeleton", contentType = "skeleton") {
            SkeletonBlock(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp),
                shape = RoundedCornerShape(Radius.xl),
            )
        }
        item(key = "list-skeleton", contentType = "skeleton") {
            SkeletonList(rows = 4, modifier = Modifier.padding(top = Spacing.xl))
        }
    }
}

@Composable
private fun FormUnavailable(state: ExpenseFormUiState.Unavailable, padding: PaddingValues, onBack: () -> Unit) {
    val icon = when (state.kind) {
        UnavailableKind.NOT_FOUND -> Icons.Rounded.SearchOff
        UnavailableKind.NOT_LINKED -> Icons.Rounded.LinkOff
        UnavailableKind.DELETED -> Icons.Rounded.DeleteOutline
        UnavailableKind.HANDLED -> Icons.Rounded.TaskAlt
        UnavailableKind.PAYMENT -> Icons.Rounded.SwapHoriz
        UnavailableKind.LOCKED -> Icons.Rounded.Lock
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = listPadding(padding)) {
        item(key = "unavailable", contentType = "empty") {
            EmptyState(
                icon = icon,
                title = state.title,
                message = state.message,
                actionText = "Go back",
                onAction = onBack,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Form
// ---------------------------------------------------------------------------------------------

@Composable
private fun FormContent(
    state: ExpenseFormUiState.Ready,
    draft: ExpenseDraft,
    padding: PaddingValues,
    actions: ExpenseFormActions,
    onPickDate: () -> Unit,
) {
    // One-shot: new forms open with the keyboard on the amount. Cleared after the first focus so
    // the lazy "amount" item doesn't grab focus again whenever it scrolls back into view.
    var autoFocusAmount by rememberSaveable {
        mutableStateOf(state.isNew && draft.amount.isEmpty() && !draft.itemized)
    }
    val participants = remember(state.people, draft.participants) {
        state.people.filter { it.id in draft.participants }
    }

    LazyColumn(
        // imePadding keeps the focused field above the keyboard.
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = listPadding(padding),
    ) {
        state.intro?.let { intro ->
            item(key = "intro", contentType = "intro") {
                IntroCard(text = intro, modifier = Modifier.padding(bottom = Spacing.lg))
            }
        }
        item(key = "amount", contentType = "amount") {
            if (draft.itemized) {
                ItemizedTotalCard(total = state.total)
            } else {
                AmountInput(
                    rupeesText = draft.amount,
                    onRupeesTextChange = actions::setAmount,
                    autoFocus = autoFocusAmount,
                )
                // Launched after AmountInput's own focus effect, so the focus request runs first.
                if (autoFocusAmount) LaunchedEffect(Unit) { autoFocusAmount = false }
            }
        }
        item(key = "description", contentType = "description") {
            DescriptionCard(
                description = draft.description,
                recent = state.recent,
                onDescription = actions::setDescription,
                onPick = actions::pickRecent,
                modifier = Modifier.padding(top = Spacing.lg),
            )
        }
        item(key = "category", contentType = "section") {
            FormSection(title = "Category", modifier = Modifier.padding(top = Spacing.xl)) {
                CategoryPicker(selected = draft.category, onSelect = actions::setCategory)
            }
        }
        item(key = "details", contentType = "details") {
            ListGroup(modifier = Modifier.padding(top = Spacing.xl)) {
                ListRow(
                    title = "Date",
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.CalendarToday,
                            contentDescription = null,
                            tint = Ts.colors.textSecondary,
                            modifier = Modifier.size(24.dp),
                        )
                    },
                    trailing = {
                        Text(text = Dates.dayHeader(draft.date), style = Ts.type.body, color = Ts.colors.accent)
                    },
                    onClick = onPickDate,
                )
                SwitchRow(
                    title = "Personal expense",
                    subtitle = "For one person only. It doesn't change anyone's balance.",
                    checked = draft.personal,
                    onCheckedChange = actions::setPersonal,
                    modifier = Modifier.padding(horizontal = Spacing.lg),
                )
            }
        }

        if (draft.personal) {
            item(key = "personal-who", contentType = "section") {
                FormSection(title = "Whose expense", modifier = Modifier.padding(top = Spacing.xl)) {
                    PersonRadioChips(
                        people = state.people,
                        selectedId = draft.personalMemberId,
                        onSelect = actions::setPersonalMember,
                    )
                }
            }
        } else {
            item(key = "payer", contentType = "section") {
                FormSection(title = "Paid by", modifier = Modifier.padding(top = Spacing.xl)) {
                    PayerSection(state = state, draft = draft, actions = actions)
                }
            }
            item(key = "split-mode", contentType = "section") {
                FormSection(
                    title = "Split",
                    modifier = Modifier.padding(top = Spacing.xl),
                    footer = splitModeHint(draft.splitMode),
                ) {
                    SplitModePicker(selected = draft.splitMode, onSelect = actions::setSplitMode)
                }
            }
            if (!draft.itemized) {
                item(key = "participants", contentType = "participants") {
                    ParticipantsCard(
                        people = state.people,
                        selected = draft.participants,
                        onToggle = actions::toggleParticipant,
                        onAll = actions::setAllParticipants,
                        modifier = Modifier.padding(top = Spacing.lg),
                    )
                }
                when (draft.splitMode) {
                    SplitMode.EXACT -> item(key = "exact", contentType = "split-inputs") {
                        ExactCard(
                            participants = participants,
                            values = draft.exact,
                            status = state.splitStatus,
                            remaining = state.exactRemaining,
                            onValue = actions::setExact,
                            onSplitRest = actions::splitRestEqually,
                            modifier = Modifier.padding(top = Spacing.lg),
                        )
                    }
                    SplitMode.SHARES -> item(key = "shares", contentType = "split-inputs") {
                        SharesCard(
                            participants = participants,
                            draft = draft,
                            amounts = state.shareAmounts,
                            status = state.splitStatus,
                            onChange = actions::changeShares,
                            modifier = Modifier.padding(top = Spacing.lg),
                        )
                    }
                    SplitMode.PERCENTAGE -> item(key = "percent", contentType = "split-inputs") {
                        PercentCard(
                            participants = participants,
                            values = draft.percents,
                            amounts = state.shareAmounts,
                            status = state.splitStatus,
                            onValue = actions::setPercent,
                            onEven = actions::splitPercentEvenly,
                            modifier = Modifier.padding(top = Spacing.lg),
                        )
                    }
                    else -> Unit
                }
            } else {
                itemsIndexed(
                    items = draft.items,
                    key = { _, item -> "item-${item.key}" },
                    contentType = { _, _ -> "item" },
                ) { index, item ->
                    ItemCard(
                        index = index,
                        item = item,
                        people = state.people,
                        error = state.itemErrors[item.key],
                        canRemove = draft.items.size > 1,
                        actions = actions,
                        modifier = Modifier.padding(top = Spacing.lg),
                    )
                }
                item(key = "add-item", contentType = "button") {
                    GlassButton(
                        text = "Add item",
                        onClick = actions::addItem,
                        icon = Icons.Rounded.Add,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = Spacing.lg),
                    )
                }
                item(key = "extra", contentType = "extra") {
                    ExtraCard(value = draft.extra, onValue = actions::setExtra, modifier = Modifier.padding(top = Spacing.lg))
                }
            }
        }

        item(key = "preview", contentType = "preview") {
            PreviewGroup(lines = state.preview, personal = draft.personal, modifier = Modifier.padding(top = Spacing.xl))
        }
        item(key = "notes", contentType = "notes") {
            SurfaceCard(modifier = Modifier.fillMaxWidth().padding(top = Spacing.xl)) {
                TsTextField(
                    value = draft.notes,
                    onValueChange = actions::setNotes,
                    label = "Notes",
                    placeholder = "Optional. Anything the group should know.",
                    singleLine = false,
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sections
// ---------------------------------------------------------------------------------------------

/** Small heading above a solid card, iOS grouped-form style. */
@Composable
private fun FormSection(
    title: String,
    modifier: Modifier = Modifier,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Ts.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = Ts.type.footnote,
            color = colors.textSecondary,
            modifier = Modifier
                .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.sm)
                .semantics { heading() },
        )
        SurfaceCard(modifier = Modifier.fillMaxWidth(), content = content)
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

@Composable
private fun IntroCard(text: String, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(20.dp),
            )
            Text(text = text, style = Ts.type.subheadline, color = colors.textSecondary, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ItemizedTotalCard(total: Long) {
    val colors = Ts.colors
    SurfaceCard(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(text = "Total", style = Ts.type.footnote, color = colors.textSecondary)
        AmountText(paise = total, style = Ts.type.amountHero, modifier = Modifier.padding(top = Spacing.xs))
        Text(text = "Worked out from the items below", style = Ts.type.footnote, color = colors.textSecondary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DescriptionCard(
    description: String,
    recent: List<RecentPick>,
    onDescription: (String) -> Unit,
    onPick: (RecentPick) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        TsTextField(
            value = description,
            onValueChange = onDescription,
            label = "Description",
            placeholder = "Dinner, cab, tickets",
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Done,
            ),
        )
        if (recent.isNotEmpty()) {
            Text(
                text = "Recent",
                style = Ts.type.footnote,
                color = colors.textSecondary,
                modifier = Modifier.padding(start = Spacing.xs, top = Spacing.md),
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                recent.forEach { pick ->
                    PillChip(
                        text = pick.description,
                        selected = false,
                        onClick = { onPick(pick) },
                        kind = PillKind.Button,
                        leadingIcon = Categories.of(pick.category).icon,
                        modifier = Modifier.widthIn(max = 240.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryPicker(selected: String, onSelect: (String) -> Unit) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        maxItemsInEachRow = 3,
    ) {
        Categories.all.forEach { style ->
            CategoryChoice(
                style = style,
                selected = selected == style.key,
                onClick = { onSelect(style.key) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** Selectable category tile. Selection shows a check icon and a border, not just colour. */
@Composable
private fun CategoryChoice(
    style: CategoryStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val tint = style.color()
    val shape = RoundedCornerShape(Radius.lg)
    Column(
        modifier = modifier
            .heightIn(min = 72.dp)
            .clip(shape)
            .background(if (selected) tint.copy(alpha = if (colors.isDark) 0.22f else 0.12f) else colors.surfaceSecondary)
            .border(width = if (selected) 2.dp else 1.dp, color = if (selected) tint else colors.separator, shape = shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = Spacing.sm, vertical = Spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = if (selected) Icons.Rounded.CheckCircle else style.icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = style.label,
            style = Ts.type.footnote,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonRadioChips(people: List<FormPerson>, selectedId: String?, onSelect: (String) -> Unit) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        people.forEach { person ->
            PillChip(
                text = person.name,
                selected = person.id == selectedId,
                onClick = { onSelect(person.id) },
                leading = { PersonAvatar(name = person.name, key = person.avatarKey, isKitty = person.isKitty, size = 28.dp) },
            )
        }
    }
}

@Composable
private fun PayerSection(state: ExpenseFormUiState.Ready, draft: ExpenseDraft, actions: ExpenseFormActions) {
    if (!draft.multiPayer) {
        PersonRadioChips(people = state.payers, selectedId = draft.payerId, onSelect = actions::setPayer)
    }
    SwitchRow(
        title = "Several people paid",
        subtitle = if (draft.multiPayer) "Enter what each person paid" else null,
        checked = draft.multiPayer,
        onCheckedChange = actions::setMultiPayer,
    )
    if (draft.multiPayer) {
        state.payers.forEach { person ->
            PersonAmountRow(
                person = person,
                value = draft.payerAmounts[person.id].orEmpty(),
                onValueChange = { actions.setPayerAmount(person.id, it) },
                accessibilityLabel = "Amount ${person.name} paid",
            )
        }
        state.payerStatus?.let { StatusLine(status = it, modifier = Modifier.padding(top = Spacing.sm)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SplitModePicker(selected: SplitMode, onSelect: (SplitMode) -> Unit) {
    val labels = remember { FormSplitModes.map(::splitModeShortLabel) }
    val measurer = rememberTextMeasurer()
    val style = Ts.type.callout
    val density = LocalDensity.current
    val widestLabelPx = remember(measurer, style, density) {
        labels.maxOf { measurer.measure(AnnotatedString(it), style = style).size.width }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        // Segment text room = (track - inner padding) / count - label padding on both sides.
        val segmentTextPx = with(density) { (maxWidth - Spacing.sm).toPx() / labels.size - (Spacing.sm * 2).toPx() }
        if (widestLabelPx <= segmentTextPx) {
            GlassSegmentedControl(
                options = labels,
                selectedIndex = FormSplitModes.indexOf(selected),
                onSelect = { onSelect(FormSplitModes[it]) },
            )
        } else {
            // Large text or a narrow screen: chips wrap instead of truncating the labels.
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                FormSplitModes.forEachIndexed { index, mode ->
                    PillChip(text = labels[index], selected = mode == selected, onClick = { onSelect(mode) })
                }
            }
        }
    }
}

private fun splitModeShortLabel(mode: SplitMode): String = when (mode) {
    SplitMode.EQUAL -> "Equal"
    SplitMode.EXACT -> "Exact"
    SplitMode.SHARES -> "Shares"
    SplitMode.PERCENTAGE -> "Percent"
    SplitMode.ITEMIZED -> "Items"
    SplitMode.PERSONAL -> "Personal"
}

private fun splitModeHint(mode: SplitMode): String = when (mode) {
    SplitMode.EQUAL -> "Everyone selected pays the same. An odd rupee goes to one person."
    SplitMode.EXACT -> "Type exactly what each person owes."
    SplitMode.SHARES -> "Give a bigger share to people who had more, like 2 for a couple."
    SplitMode.PERCENTAGE -> "Give each person a whole percentage. They must add up to 100%."
    SplitMode.ITEMIZED -> "Add each item and who shared it. Tax and tips are shared in proportion."
    SplitMode.PERSONAL -> "Only one person, not counted in balances."
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParticipantsCard(
    people: List<FormPerson>,
    selected: List<String>,
    onToggle: (String) -> Unit,
    onAll: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val allSelected = people.isNotEmpty() && people.all { it.id in selected }
    val count = people.count { it.id in selected }
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                Text(text = "Split between", style = Ts.type.headline, color = colors.textPrimary)
                Text(
                    text = "$count of ${people.size} ${if (people.size == 1) "person" else "people"}",
                    style = Ts.type.footnote,
                    color = colors.textSecondary,
                )
            }
            TextAction(text = if (allSelected) "Select none" else "Select all", onClick = { onAll(!allSelected) })
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            people.forEach { person ->
                PillChip(
                    text = person.name,
                    selected = person.id in selected,
                    onClick = { onToggle(person.id) },
                    kind = PillKind.Checkbox,
                    leading = { PersonAvatar(name = person.name, key = person.avatarKey, size = 28.dp) },
                )
            }
        }
    }
}

@Composable
private fun ExactCard(
    participants: List<FormPerson>,
    values: Map<String, String>,
    status: FormStatus?,
    remaining: Long,
    onValue: (String, String) -> Unit,
    onSplitRest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        CardTitle("Amounts")
        if (participants.isEmpty()) {
            ChoosePeopleFirst()
        }
        participants.forEach { person ->
            PersonAmountRow(
                person = person,
                value = values[person.id].orEmpty(),
                onValueChange = { onValue(person.id, it) },
                accessibilityLabel = "Amount for ${person.name}",
            )
        }
        if (participants.isNotEmpty()) {
            status?.let { StatusLine(status = it, modifier = Modifier.padding(top = Spacing.sm)) }
        }
        if (remaining > 0 && participants.isNotEmpty()) {
            GlassButton(
                text = "Split the rest equally",
                onClick = onSplitRest,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.md),
            )
        }
    }
}

@Composable
private fun SharesCard(
    participants: List<FormPerson>,
    draft: ExpenseDraft,
    amounts: Map<String, Long>,
    status: FormStatus?,
    onChange: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        CardTitle("Shares")
        if (participants.isEmpty()) {
            ChoosePeopleFirst()
        }
        participants.forEach { person ->
            ShareStepperRow(
                person = person,
                count = draft.sharesOf(person.id),
                amount = amounts[person.id] ?: 0L,
                onMinus = { onChange(person.id, -1) },
                onPlus = { onChange(person.id, 1) },
            )
        }
        if (participants.isNotEmpty()) {
            status?.let { StatusLine(status = it, modifier = Modifier.padding(top = Spacing.sm)) }
        }
    }
}

@Composable
private fun PercentCard(
    participants: List<FormPerson>,
    values: Map<String, String>,
    amounts: Map<String, Long>,
    status: FormStatus?,
    onValue: (String, String) -> Unit,
    onEven: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        CardTitle("Percentages")
        if (participants.isEmpty()) {
            ChoosePeopleFirst()
        }
        participants.forEach { person ->
            PersonAmountRow(
                person = person,
                value = values[person.id].orEmpty(),
                onValueChange = { onValue(person.id, it) },
                accessibilityLabel = "Percentage for ${person.name}",
                prefix = null,
                suffix = "%",
                maxDigits = 3,
                fieldWidth = 104.dp,
                caption = amounts[person.id]?.let { Money.format(it) },
            )
        }
        if (participants.isNotEmpty()) {
            status?.let { StatusLine(status = it, modifier = Modifier.padding(top = Spacing.sm)) }
            if (status?.tone != StatusTone.DONE) {
                GlassButton(
                    text = "Split evenly",
                    onClick = onEven,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.md),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemCard(
    index: Int,
    item: ItemDraft,
    people: List<FormPerson>,
    error: String?,
    canRemove: Boolean,
    actions: ExpenseFormActions,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val label = item.name.trim().ifBlank { "item ${index + 1}" }
    val priceMissing = error != null && (Money.parseToPaise(item.price) ?: 0L) <= 0L
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Item ${index + 1}",
                style = Ts.type.headline,
                color = colors.textPrimary,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            if (canRemove) {
                Box(
                    modifier = Modifier
                        .size(MinTouchTarget)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { actions.removeItem(item.key) }
                        .semantics { contentDescription = "Remove $label" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        TsTextField(
            value = item.name,
            onValueChange = { actions.setItemName(item.key, it) },
            label = "What was it",
            placeholder = "Paneer tikka",
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.padding(top = Spacing.sm),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(text = "Price", style = Ts.type.body, color = colors.textPrimary, modifier = Modifier.weight(1f))
            CompactNumberField(
                value = item.price,
                onValueChange = { actions.setItemPrice(item.key, it) },
                accessibilityLabel = "Price of $label",
                isError = priceMissing,
            )
        }
        Text(
            text = "Shared by",
            style = Ts.type.footnote,
            color = colors.textSecondary,
            modifier = Modifier.padding(start = Spacing.xs, top = Spacing.md),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            people.forEach { person ->
                PillChip(
                    text = person.name,
                    selected = person.id in item.memberIds,
                    onClick = { actions.toggleItemMember(item.key, person.id) },
                    kind = PillKind.Checkbox,
                )
            }
        }
        if (error != null) {
            StatusLine(status = FormStatus(error, StatusTone.OVER), modifier = Modifier.padding(top = Spacing.sm))
        }
    }
}

@Composable
private fun ExtraCard(value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Tax, tip or service", style = Ts.type.body, color = colors.textPrimary)
                Text(
                    text = "Shared in proportion to what each person had",
                    style = Ts.type.footnote,
                    color = colors.textSecondary,
                )
            }
            CompactNumberField(value = value, onValueChange = onValue, accessibilityLabel = "Tax, tip or service charge")
        }
    }
}

@Composable
private fun PreviewGroup(lines: List<ShareLine>, personal: Boolean, modifier: Modifier = Modifier) {
    ListGroup(
        modifier = modifier,
        header = if (personal) "Personal expense" else "Who owes what",
        footer = if (personal) "Personal expenses are only for keeping track. They don't change anyone's balance." else null,
    ) {
        if (lines.isEmpty()) {
            ListRow(
                title = "Nothing to show yet",
                subtitle = "Enter the amount and choose people to see each share.",
                showDivider = false,
            )
        } else {
            lines.forEachIndexed { index, line ->
                ListRow(
                    title = line.name,
                    leading = { PersonAvatar(name = line.name, key = line.avatarKey, size = 32.dp) },
                    trailing = { AmountText(paise = line.amount) },
                    showDivider = index < lines.lastIndex,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Rows and small parts
// ---------------------------------------------------------------------------------------------

@Composable
private fun CardTitle(text: String) {
    Text(
        text = text,
        style = Ts.type.headline,
        color = Ts.colors.textPrimary,
        modifier = Modifier
            .padding(bottom = Spacing.xs)
            .semantics { heading() },
    )
}

@Composable
private fun ChoosePeopleFirst() {
    Text(
        text = "Choose who's sharing this above first.",
        style = Ts.type.subheadline,
        color = Ts.colors.textSecondary,
        modifier = Modifier.padding(vertical = Spacing.sm),
    )
}

@Composable
private fun TextAction(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = MinTouchTarget)
            .clip(CapsuleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = Ts.type.callout, color = Ts.colors.accent)
    }
}

@Composable
private fun PersonAmountRow(
    person: FormPerson,
    value: String,
    onValueChange: (String) -> Unit,
    accessibilityLabel: String,
    prefix: String? = "₹",
    suffix: String? = null,
    maxDigits: Int = 9,
    fieldWidth: Dp = 128.dp,
    caption: String? = null,
) {
    val colors = Ts.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        PersonAvatar(name = person.name, key = person.avatarKey, isKitty = person.isKitty)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = person.name,
                style = Ts.type.body,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (caption != null) {
                Text(
                    text = caption,
                    style = Ts.type.footnote.copy(fontFeatureSettings = "tnum"),
                    color = colors.textSecondary,
                )
            }
        }
        CompactNumberField(
            value = value,
            onValueChange = onValueChange,
            accessibilityLabel = accessibilityLabel,
            prefix = prefix,
            suffix = suffix,
            maxDigits = maxDigits,
            width = fieldWidth,
        )
    }
}

@Composable
private fun ShareStepperRow(
    person: FormPerson,
    count: Int,
    amount: Long,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    val colors = Ts.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        PersonAvatar(name = person.name, key = person.avatarKey, size = 32.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = person.name,
                style = Ts.type.body,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = Money.format(amount),
                style = Ts.type.footnote.copy(fontFeatureSettings = "tnum"),
                color = colors.textSecondary,
            )
        }
        StepButton(
            icon = Icons.Rounded.Remove,
            description = "Fewer shares for ${person.name}",
            enabled = count > 0,
            onClick = onMinus,
        )
        Text(
            text = count.toString(),
            style = Ts.type.amount,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .widthIn(min = Spacing.xl)
                .clearAndSetSemantics {
                    contentDescription = if (count == 1) "1 share for ${person.name}" else "$count shares for ${person.name}"
                    liveRegion = LiveRegionMode.Polite
                },
        )
        StepButton(
            icon = Icons.Rounded.Add,
            description = "More shares for ${person.name}",
            enabled = count < MAX_SHARES,
            onClick = onPlus,
        )
    }
}

@Composable
private fun StepButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = Ts.colors
    Box(
        modifier = Modifier
            .size(MinTouchTarget)
            .clip(CircleShape)
            .background(colors.surfaceSecondary)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) colors.accent else colors.textTertiary,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Live status with an icon and words, so meaning never depends on colour alone. */
@Composable
private fun StatusLine(status: FormStatus, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    val icon = when (status.tone) {
        StatusTone.DONE -> Icons.Rounded.CheckCircle
        StatusTone.PENDING -> Icons.Rounded.Info
        StatusTone.OVER -> Icons.Rounded.ErrorOutline
    }
    val color = when (status.tone) {
        StatusTone.DONE -> colors.positive
        StatusTone.PENDING -> colors.textSecondary
        StatusTone.OVER -> colors.negative
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(
            text = status.text,
            style = Ts.type.callout.copy(fontFeatureSettings = "tnum"),
            color = color,
            modifier = Modifier.weight(1f),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Bottom bar
// ---------------------------------------------------------------------------------------------

@Composable
private fun FormActionBar(
    state: ExpenseFormUiState.Ready,
    onSave: () -> Unit,
    onDecline: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        val reason = state.blockingReason
        if (reason != null && !state.saving) {
            ReasonPill(reason)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (state.mode == FormMode.REVIEW_REQUEST) {
                GlassButton(
                    text = "Decline",
                    onClick = onDecline,
                    destructive = true,
                    enabled = !state.saving,
                    modifier = Modifier.weight(1f),
                )
            }
            GlassButton(
                text = state.saveLabel,
                onClick = onSave,
                prominent = true,
                enabled = state.blockingReason == null,
                loading = state.saving,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** Why the save button is disabled, on glass so it stays readable over scrolling content. */
@Composable
private fun ReasonPill(reason: String) {
    val colors = Ts.colors
    Row(
        modifier = Modifier
            .liquidGlass(CapsuleShape, GlassDefaults.snackbar())
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(
            imageVector = Icons.Rounded.Info,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(16.dp),
        )
        Text(text = reason, style = Ts.type.footnote.copy(fontFeatureSettings = "tnum"), color = colors.textPrimary)
    }
}
