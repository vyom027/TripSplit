package com.ljku.tripsplit.ui.feature.trips

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.design.AmountInput
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.CategoryStyle
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.GlassButton
import com.ljku.tripsplit.ui.design.GlassDialog
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassSheet
import com.ljku.tripsplit.ui.design.GlassTopBar
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.TripAccents
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.TsTextField
import com.ljku.tripsplit.ui.design.rememberHaptics
import kotlinx.coroutines.launch

private enum class EditDateField { START, END }

@Composable
fun EditTripRoute(
    tripId: String,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val viewModel = appViewModel { container, handle -> EditTripViewModel(tripId, container, handle) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Text fields read the draft directly so typing never waits for the derived state.
    val draft by viewModel.draft.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val currentOnDeleted by rememberUpdatedState(onDeleted)

    var showDiscard by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var confirmRemoveId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    var renameError by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<EditDateField?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is EditTripEvent.Message -> launch { snackbarHostState.showSnackbar(event.text) }
                is EditTripEvent.Undoable -> launch {
                    // A newer change replaces the previous Undo offer instead of queueing behind it.
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val result = snackbarHostState.showSnackbar(
                        message = event.text,
                        actionLabel = "Undo",
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) event.undo()
                }
                EditTripEvent.Left -> currentOnDeleted()
            }
        }
    }

    val requestBack: () -> Unit = {
        when {
            state.saving || state.leaving -> Unit
            state.isManager && state.hasChanges -> showDiscard = true
            else -> onBack()
        }
    }
    BackHandler(enabled = state.saving || state.leaving || (state.isManager && state.hasChanges)) { requestBack() }

    val applyRename: () -> Unit = {
        val id = renameId
        if (id != null) {
            val error = viewModel.renameMember(id, renameText)
            if (error == null) renameId = null else renameError = error
        }
    }

    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = if (viewModel.isManager) "Edit trip" else "Trip details",
                subtitle = state.tripName.takeIf { it.isNotBlank() },
                onBack = requestBack,
            )
        },
        bottomBar = {
            if (viewModel.isManager && !state.loading && !state.missing) {
                BottomActionBar(
                    hint = if (state.hasChanges && state.hasErrors && !state.saving) "Fix the highlighted fields to save." else null,
                ) {
                    GlassButton(
                        text = "Save changes",
                        onClick = viewModel::save,
                        prominent = true,
                        enabled = state.hasChanges && !state.hasErrors && !state.leaving && !state.busy,
                        loading = state.saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        snackbarHostState = snackbarHostState,
        overlay = {
            GlassDialog(
                visible = showDiscard,
                title = "Discard changes?",
                message = "Your changes to this trip won't be saved.",
                confirmText = "Discard",
                dismissText = "Keep editing",
                destructive = true,
                onConfirm = {
                    showDiscard = false
                    onBack()
                },
                onDismiss = { showDiscard = false },
            )
            RemoveMemberDialog(
                row = state.members.firstOrNull { it.id == confirmRemoveId },
                onConfirm = { row ->
                    confirmRemoveId = null
                    viewModel.removeMember(row.id)
                },
                onDismiss = { confirmRemoveId = null },
            )
            DeleteOrLeaveDialog(
                visible = showDelete,
                tripName = state.tripName,
                isManager = viewModel.isManager,
                linked = state.readOnly?.linked ?: true,
                onConfirm = {
                    showDelete = false
                    haptics.warning()
                    viewModel.deleteOrLeave()
                },
                onDismiss = { showDelete = false },
            )
            RenameSheet(
                visible = renameId != null,
                text = renameText,
                error = renameError,
                onTextChange = {
                    renameText = it.take(MAX_NAME_LENGTH)
                    renameError = null
                },
                onDone = applyRename,
                onDismiss = { renameId = null },
            )
        },
    ) { padding ->
        val currentDraft = draft
        val readOnly = state.readOnly
        when {
            state.loading -> LoadingContent(padding)
            state.missing -> MissingContent(padding, onBack)
            state.isManager && currentDraft != null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = padding.calculateTopPadding() + Spacing.sm,
                        bottom = padding.calculateBottomPadding() + Spacing.xl,
                    ),
                verticalArrangement = Arrangement.spacedBy(Spacing.xl),
            ) {
                FormCard(header = "Trip") {
                    TsTextField(
                        value = currentDraft.name,
                        onValueChange = viewModel::setName,
                        label = "Trip name",
                        isError = state.nameError != null,
                        supportingText = state.nameError,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Done,
                        ),
                    )
                }

                TripDatesGroup(
                    start = currentDraft.startDate,
                    end = currentDraft.endDate,
                    error = state.dateError,
                    onPickStart = { picking = EditDateField.START },
                    onPickEnd = { picking = EditDateField.END },
                    onClearStart = { viewModel.setStartDate(null) },
                    onClearEnd = { viewModel.setEndDate(null) },
                )

                PeopleSection(
                    rows = state.members,
                    input = currentDraft.newMemberInput,
                    inputError = state.newMemberError,
                    membersError = state.membersError,
                    onRename = { row ->
                        renameText = row.name
                        renameError = null
                        renameId = row.id
                    },
                    onRemove = { row ->
                        when (val check = row.removal) {
                            is RemovalCheck.Blocked -> {
                                haptics.warning()
                                scope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        message = check.reason,
                                        withDismissAction = true,
                                        duration = SnackbarDuration.Long,
                                    )
                                }
                            }
                            is RemovalCheck.Allowed ->
                                if (row.isNew) viewModel.removeMember(row.id) else confirmRemoveId = row.id
                        }
                    },
                    onInputChange = viewModel::setNewMemberInput,
                    onAdd = { viewModel.addMember() },
                )

                FormCard(header = "Budget", footer = "Optional. Leave it empty for no budget.") {
                    AmountInput(
                        rupeesText = currentDraft.budgetText,
                        onRupeesTextChange = viewModel::setBudget,
                        label = "Total budget",
                        imeAction = ImeAction.Next,
                    )
                }

                CategoryBudgetsSection(
                    texts = currentDraft.categoryBudgetTexts,
                    onChange = viewModel::setCategoryBudget,
                )

                FormCard(header = "Colour") {
                    AccentPicker(
                        selected = TripAccents.colorFor(currentDraft.accent, tripId),
                        onSelect = viewModel::setAccent,
                    )
                }

                state.kitty?.let { kitty ->
                    KittySettings(
                        kitty = kitty,
                        busy = state.busy || state.saving,
                        onEnabledChange = viewModel::setKittyEnabled,
                        onHolderChange = viewModel::setKittyHolder,
                    )
                }

                state.status?.let { status ->
                    StatusSection(
                        status = status,
                        busy = state.busy || state.saving,
                        onLockedChange = viewModel::setLocked,
                        onReopenedChange = viewModel::setReopened,
                        onArchivedChange = viewModel::setArchived,
                    )
                }

                DestructiveGroup(
                    title = "Delete trip",
                    footer = "Deletes the trip, its expenses and payments for everyone in it.",
                    isLeave = false,
                    enabled = !state.leaving,
                    onClick = { showDelete = true },
                )
            }
            readOnly != null -> MemberView(
                info = readOnly,
                padding = padding,
                leaving = state.leaving,
                onLeave = { showDelete = true },
            )
            else -> LoadingContent(padding)
        }
    }

    when (picking) {
        EditDateField.START -> TripDatePickerDialog(
            initial = draft?.startDate,
            notBefore = null,
            onDismiss = { picking = null },
            onConfirm = {
                viewModel.setStartDate(it)
                picking = null
            },
        )
        EditDateField.END -> TripDatePickerDialog(
            initial = draft?.endDate ?: draft?.startDate,
            notBefore = draft?.startDate,
            onDismiss = { picking = null },
            onConfirm = {
                viewModel.setEndDate(it)
                picking = null
            },
        )
        null -> Unit
    }
}

// ---------------------------------------------------------------------------------------------
// States
// ---------------------------------------------------------------------------------------------

@Composable
private fun LoadingContent(padding: PaddingValues) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = Spacing.lg,
                end = Spacing.lg,
                top = padding.calculateTopPadding() + Spacing.sm,
            ),
    ) {
        SkeletonList(rows = 4)
    }
}

@Composable
private fun MissingContent(padding: PaddingValues, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = padding.calculateTopPadding()),
    ) {
        EmptyState(
            icon = Icons.Rounded.Luggage,
            title = "Trip not found",
            message = "This trip is no longer on this phone.",
            actionText = "Go back",
            onAction = onBack,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Manager sections
// ---------------------------------------------------------------------------------------------

@Composable
private fun PeopleSection(
    rows: List<MemberRowUi>,
    input: String,
    inputError: String?,
    membersError: String?,
    onRename: (MemberRowUi) -> Unit,
    onRemove: (MemberRowUi) -> Unit,
    onInputChange: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val colors = Ts.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Column {
            ListGroup(
                header = "People (${rows.size})",
                footer = "Tap a name to change it. Removals and new people are saved when you tap Save changes.",
            ) {
                rows.forEachIndexed { index, row ->
                    key(row.id) {
                        val name = row.name.ifBlank { "No name" }
                        ListRow(
                            title = name,
                            subtitle = memberSubtitle(row),
                            leading = { Avatar(name = name, key = row.avatarKey) },
                            trailing = if (row.isManager || row.isYou) {
                                null
                            } else {
                                {
                                    RowIconButton(
                                        icon = Icons.Rounded.RemoveCircleOutline,
                                        contentDescription = "Remove $name",
                                        onClick = { onRemove(row) },
                                        tint = colors.negative,
                                    )
                                }
                            },
                            onClick = { onRename(row) },
                            showDivider = index < rows.lastIndex,
                        )
                    }
                }
            }
            if (membersError != null) InlineError(membersError)
        }
        FormCard {
            TsTextField(
                value = input,
                onValueChange = onInputChange,
                label = "Add a person",
                placeholder = "Name",
                isError = inputError != null,
                supportingText = inputError,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                // Keeps the keyboard open so the next name can be typed straight away.
                keyboardActions = KeyboardActions(onDone = { onAdd() }),
                trailing = if (input.isNotBlank()) {
                    { InlineTextButton(text = "Add", onClick = onAdd) }
                } else {
                    null
                },
            )
        }
    }
}

private fun memberSubtitle(row: MemberRowUi): String? {
    val parts = buildList {
        if (row.isYou) add("You")
        if (row.isManager) add("Trip manager")
        if (row.isKittyHolder) add("Holds the kitty")
        if (row.isNew) add("New, not saved yet")
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

@Composable
private fun CategoryBudgetsSection(
    texts: Map<String, String>,
    onChange: (key: String, rupeesText: String) -> Unit,
) {
    FormCard(
        header = "Category budgets",
        footer = "Optional. Leave a category empty for no limit.",
    ) {
        val categories = Categories.all
        categories.forEachIndexed { index, category ->
            key(category.key) {
                CategoryBudgetField(
                    category = category,
                    rupeesText = texts[category.key].orEmpty(),
                    onChange = { onChange(category.key, it) },
                    imeAction = if (index == categories.lastIndex) ImeAction.Done else ImeAction.Next,
                )
            }
        }
    }
}

/** Compact whole-rupee field: category icon and name, amount on the right ("₹25,000"). */
@Composable
private fun CategoryBudgetField(
    category: CategoryStyle,
    rupeesText: String,
    onChange: (String) -> Unit,
    imeAction: ImeAction,
) {
    val colors = Ts.colors
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(Radius.lg)
    val iconColor = category.color()
    BasicTextField(
        value = rupeesText,
        onValueChange = { onChange(Money.sanitizeInput(it)) },
        modifier = Modifier.fillMaxWidth(),
        textStyle = Ts.type.amount.copy(color = colors.textPrimary, textAlign = TextAlign.End),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
        singleLine = true,
        visualTransformation = RupeeGroupingTransformation,
        interactionSource = interactionSource,
        cursorBrush = SolidColor(colors.accent),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clip(shape)
                    .background(colors.surfaceSecondary)
                    .border(
                        width = if (focused) 2.dp else 1.dp,
                        color = if (focused) colors.accent else colors.separator,
                        shape = shape,
                    )
                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Icon(
                    imageVector = category.icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(Spacing.xl),
                )
                Text(
                    text = "${category.label} budget",
                    style = Ts.type.body,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier.widthIn(min = 88.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    if (rupeesText.isEmpty()) {
                        Text(
                            text = "No limit",
                            style = Ts.type.body,
                            color = colors.textTertiary,
                            maxLines = 1,
                        )
                    }
                    innerTextField()
                }
            }
        },
    )
}

/** Shows plain digits as "₹1,23,456" and maps the cursor across the symbol and commas. */
private object RupeeGroupingTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val value = if (raw.isNotEmpty() && raw.first() != '0' && raw.all { it.isDigit() }) raw.toLongOrNull() else null
        if (value == null) return TransformedText(text, OffsetMapping.Identity)
        val shown = "₹" + Money.group(value)
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                if (offset <= 0) return 1
                var digits = 0
                for (i in shown.indices) {
                    if (shown[i].isDigit()) {
                        digits++
                        if (digits == offset) return i + 1
                    }
                }
                return shown.length
            }

            override fun transformedToOriginal(offset: Int): Int {
                val end = offset.coerceIn(0, shown.length)
                var digits = 0
                for (i in 0 until end) {
                    if (shown[i].isDigit()) digits++
                }
                return digits.coerceAtMost(raw.length)
            }
        }
        return TransformedText(AnnotatedString(shown), mapping)
    }
}

@Composable
private fun KittySettings(
    kitty: KittyUi,
    busy: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onHolderChange: (String) -> Unit,
) {
    val balance = kitty.balance
    val subtitle = when {
        !kitty.enabled -> "A shared pool of money one person holds"
        Money.isSettled(balance) -> "${kitty.holderName ?: "Someone"} holds it. It's empty right now."
        balance > 0 -> "Holds ${Money.format(balance)}. Turn it off once it's spent or paid back."
        else -> "Short by ${Money.format(-balance)}. Settle it before turning the kitty off."
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        ListGroup(
            header = "Kitty",
            footer = if (kitty.enabled) "Kitty changes save straight away." else null,
        ) {
            ToggleRow(
                title = "Use a kitty",
                subtitle = subtitle,
                checked = kitty.enabled,
                onCheckedChange = onEnabledChange,
                enabled = !busy && (!kitty.enabled || kitty.canTurnOff),
                showDivider = false,
            )
        }
        if (kitty.enabled && kitty.choices.isNotEmpty()) {
            ListGroup(
                header = "Who holds the kitty",
                modifier = Modifier.selectableGroup(),
            ) {
                kitty.choices.forEachIndexed { index, choice ->
                    key(choice.id) {
                        ChoiceRow(
                            title = choice.label,
                            selected = choice.id == kitty.holderId,
                            onSelect = { onHolderChange(choice.id) },
                            enabled = !busy,
                            showDivider = index < kitty.choices.lastIndex,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusSection(
    status: TripStatusUi,
    busy: Boolean,
    onLockedChange: (Boolean) -> Unit,
    onReopenedChange: (Boolean) -> Unit,
    onArchivedChange: (Boolean) -> Unit,
) {
    val endedOn = status.endDate?.let { " on ${Dates.pickerDate(it)}" }.orEmpty()
    ListGroup(header = "Trip status", footer = "These save straight away.") {
        ToggleRow(
            title = "Lock trip",
            subtitle = if (status.locked) "Locked. No new expenses can be added." else "Open for new expenses.",
            checked = status.locked,
            onCheckedChange = onLockedChange,
            enabled = !busy,
        )
        if (status.ended) {
            ToggleRow(
                title = "Reopen trip",
                subtitle = if (status.reopened) {
                    "Reopened after it ended$endedOn. Late expenses can be added."
                } else {
                    "Ended$endedOn. Reopen it to add late expenses."
                },
                checked = status.reopened,
                onCheckedChange = onReopenedChange,
                enabled = !busy,
            )
        }
        ToggleRow(
            title = "Archive",
            subtitle = if (status.archived) {
                "Archived. It's read-only and listed under Archived."
            } else {
                "Moves it to Archived on the trips screen and makes it read-only."
            },
            checked = status.archived,
            onCheckedChange = onArchivedChange,
            enabled = !busy,
            showDivider = false,
        )
    }
}

@Composable
private fun DestructiveGroup(
    title: String,
    footer: String?,
    isLeave: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = Ts.colors
    ListGroup(footer = footer) {
        ListRow(
            title = title,
            titleColor = colors.negative,
            leading = {
                Icon(
                    imageVector = if (isLeave) Icons.AutoMirrored.Rounded.Logout else Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = colors.negative,
                    modifier = Modifier.size(Spacing.xl),
                )
            },
            onClick = if (enabled) onClick else null,
            showDivider = false,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Member (read-only) view
// ---------------------------------------------------------------------------------------------

@Composable
private fun MemberView(
    info: ReadOnlyTripUi,
    padding: PaddingValues,
    leaving: Boolean,
    onLeave: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = Spacing.lg,
                end = Spacing.lg,
                top = padding.calculateTopPadding() + Spacing.sm,
                bottom = padding.calculateBottomPadding() + Spacing.xl,
            ),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
    ) {
        ListGroup(header = "Trip", footer = "Only the trip manager can change these details.") {
            InfoRow(label = "Name", value = info.name)
            InfoRow(label = "Dates", value = info.dateRange ?: "Not set")
            InfoRow(label = "Budget", value = info.budget?.let(Money::format) ?: "No budget")
            InfoRow(label = "Trip manager", value = info.managerName ?: "Not known", showDivider = false)
        }
        ListGroup(header = "People (${info.people.size})") {
            info.people.forEachIndexed { index, person ->
                key(person.id) {
                    ListRow(
                        title = person.name,
                        leading = { Avatar(name = person.name, key = person.avatarKey) },
                        showDivider = index < info.people.lastIndex,
                    )
                }
            }
        }
        DestructiveGroup(
            title = if (info.linked) "Leave trip" else "Remove from this phone",
            footer = if (info.linked) {
                "Removes the trip from this phone. You can rejoin later with your invite link."
            } else {
                "This phone isn't linked to anyone in this trip. Removing it changes nothing for the group."
            },
            isLeave = true,
            enabled = !leaving,
            onClick = onLeave,
        )
    }
}

/** Label above value, so long values wrap instead of squeezing the label. */
@Composable
private fun InfoRow(label: String, value: String, showDivider: Boolean = true) {
    val colors = Ts.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = Spacing.lg, vertical = Spacing.md)
                .semantics(mergeDescendants = true) {},
        ) {
            Text(text = label, style = Ts.type.footnote, color = colors.textSecondary)
            Text(text = value, style = Ts.type.body, color = colors.textPrimary)
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .padding(start = Spacing.lg)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.separator),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Overlays
// ---------------------------------------------------------------------------------------------

@Composable
private fun RemoveMemberDialog(
    row: MemberRowUi?,
    onConfirm: (MemberRowUi) -> Unit,
    onDismiss: () -> Unit,
) {
    // Keep the last row so the text doesn't go blank while the dialog fades out.
    val last = remember { mutableStateOf<MemberRowUi?>(null) }
    if (row != null) last.value = row
    val shown = last.value
    val name = shown?.name?.ifBlank { null } ?: "this person"
    val count = (shown?.removal as? RemovalCheck.Allowed)?.expenseCount ?: 0
    val message = when {
        count == 1 -> "$name is in 1 expense. Their share will be split again among everyone else in it. " +
            "This happens when you save."
        count > 1 -> "$name is in $count expenses. Their shares will be split again among everyone else in those " +
            "expenses. This happens when you save."
        else -> "$name isn't part of any expenses. They'll be taken off the trip when you save."
    }
    GlassDialog(
        visible = row != null,
        title = "Remove $name?",
        message = message,
        confirmText = "Remove",
        onConfirm = { shown?.let(onConfirm) },
        onDismiss = onDismiss,
        destructive = true,
    )
}

@Composable
private fun DeleteOrLeaveDialog(
    visible: Boolean,
    tripName: String,
    isManager: Boolean,
    linked: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val name = tripName.ifBlank { "this trip" }
    val title: String
    val message: String
    val confirm: String
    when {
        isManager -> {
            title = "Delete $name?"
            message = "This deletes the trip, its expenses and payments for everyone in it. This can't be undone."
            confirm = "Delete"
        }
        linked -> {
            title = "Leave $name?"
            message = "The trip will be removed from this phone. You can rejoin later with your invite link."
            confirm = "Leave"
        }
        else -> {
            title = "Remove $name?"
            message = "The trip will be removed from this phone. Nothing changes for the rest of the group."
            confirm = "Remove"
        }
    }
    GlassDialog(
        visible = visible,
        title = title,
        message = message,
        confirmText = confirm,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        destructive = true,
    )
}

@Composable
private fun RenameSheet(
    visible: Boolean,
    text: String,
    error: String?,
    onTextChange: (String) -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassSheet(visible = visible, onDismissRequest = onDismiss, title = "Change name") {
        TsTextField(
            value = text,
            onValueChange = onTextChange,
            label = "Name",
            isError = error != null,
            supportingText = error,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
        )
        Spacer(Modifier.height(Spacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            GlassButton(text = "Cancel", onClick = onDismiss, modifier = Modifier.weight(1f))
            GlassButton(
                text = "Done",
                onClick = onDone,
                prominent = true,
                enabled = text.isNotBlank(),
                modifier = Modifier.weight(1f),
            )
        }
    }
}
