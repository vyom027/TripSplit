package com.ljku.tripsplit.ui.feature.trips

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.design.AmountInput
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.GlassButton
import com.ljku.tripsplit.ui.design.GlassDialog
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassTopBar
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.TsTextField
import com.ljku.tripsplit.ui.design.rememberHaptics
import kotlinx.coroutines.launch

private enum class SetupDateField { START, END }

@Composable
fun TripSetupRoute(
    onBack: () -> Unit,
    onCreated: (tripId: String) -> Unit,
) {
    val viewModel = appViewModel { container, handle -> TripSetupViewModel(container, handle) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Text fields read the draft directly so typing never waits for the derived state.
    val draft by viewModel.draft.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = rememberHaptics()
    val currentOnCreated by rememberUpdatedState(onCreated)
    var showDiscard by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf<SetupDateField?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SetupEvent.Created -> {
                    haptics.success()
                    currentOnCreated(event.tripId)
                }
                is SetupEvent.Message -> launch { snackbarHostState.showSnackbar(event.text) }
            }
        }
    }

    val requestBack: () -> Unit = {
        when {
            state.saving -> Unit
            state.hasUnsavedInput -> showDiscard = true
            else -> onBack()
        }
    }
    BackHandler(enabled = state.saving || state.hasUnsavedInput) { requestBack() }

    GlassScaffold(
        topBar = { GlassTopBar(title = "New trip", onBack = requestBack) },
        bottomBar = {
            BottomActionBar(hint = state.blockedReason.takeIf { !state.saving }) {
                GlassButton(
                    text = "Create trip",
                    onClick = viewModel::create,
                    prominent = true,
                    enabled = state.blockedReason == null,
                    loading = state.saving,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        snackbarHostState = snackbarHostState,
        overlay = {
            GlassDialog(
                visible = showDiscard,
                title = "Discard this trip?",
                message = "The details you've entered won't be saved.",
                confirmText = "Discard",
                dismissText = "Keep editing",
                destructive = true,
                onConfirm = {
                    showDiscard = false
                    onBack()
                },
                onDismiss = { showDiscard = false },
            )
        },
    ) { padding ->
        SetupForm(
            draft = draft,
            state = state,
            padding = padding,
            onNameChange = viewModel::setName,
            onPickStart = { picking = SetupDateField.START },
            onPickEnd = { picking = SetupDateField.END },
            onClearStart = { viewModel.setStartDate(null) },
            onClearEnd = { viewModel.setEndDate(null) },
            onMyNameChange = viewModel::setMyName,
            onMyUpiChange = viewModel::setMyUpi,
            onFriendInputChange = viewModel::setFriendInput,
            onAddFriend = { viewModel.addFriend() },
            onRemoveFriend = viewModel::removeFriend,
            onBudgetChange = viewModel::setBudget,
            onAccentChange = viewModel::setAccent,
            onKittyEnabledChange = viewModel::setKittyEnabled,
            onKittyHolderChange = viewModel::setKittyHolder,
        )
    }

    when (picking) {
        SetupDateField.START -> TripDatePickerDialog(
            initial = draft.startDate,
            notBefore = null,
            onDismiss = { picking = null },
            onConfirm = {
                viewModel.setStartDate(it)
                picking = null
            },
        )
        SetupDateField.END -> TripDatePickerDialog(
            initial = draft.endDate ?: draft.startDate,
            notBefore = draft.startDate,
            onDismiss = { picking = null },
            onConfirm = {
                viewModel.setEndDate(it)
                picking = null
            },
        )
        null -> Unit
    }
}

@Composable
private fun SetupForm(
    draft: SetupDraft,
    state: TripSetupUiState,
    padding: PaddingValues,
    onNameChange: (String) -> Unit,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onClearStart: () -> Unit,
    onClearEnd: () -> Unit,
    onMyNameChange: (String) -> Unit,
    onMyUpiChange: (String) -> Unit,
    onFriendInputChange: (String) -> Unit,
    onAddFriend: () -> Unit,
    onRemoveFriend: (String) -> Unit,
    onBudgetChange: (String) -> Unit,
    onAccentChange: (Int) -> Unit,
    onKittyEnabledChange: (Boolean) -> Unit,
    onKittyHolderChange: (String) -> Unit,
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
        FormCard(header = "Trip") {
            TsTextField(
                value = draft.name,
                onValueChange = onNameChange,
                label = "Trip name",
                placeholder = "Goa with college friends",
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next,
                ),
            )
        }

        TripDatesGroup(
            start = draft.startDate,
            end = draft.endDate,
            error = state.dateError,
            onPickStart = onPickStart,
            onPickEnd = onPickEnd,
            onClearStart = onClearStart,
            onClearEnd = onClearEnd,
        )

        FormCard(
            header = "You",
            footer = "Friends use your UPI ID to pay you back. You can add it later.",
        ) {
            TsTextField(
                value = draft.myName,
                onValueChange = onMyNameChange,
                label = "Your name",
                placeholder = "The name your friends know you by",
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next,
                ),
            )
            TsTextField(
                value = draft.myUpi,
                onValueChange = onMyUpiChange,
                label = "UPI ID (optional)",
                placeholder = "name@bank",
                isError = state.upiError != null,
                supportingText = state.upiError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
            )
        }

        FriendsSection(
            friends = draft.friends,
            input = draft.friendInput,
            error = state.friendError,
            onInputChange = onFriendInputChange,
            onAdd = onAddFriend,
            onRemove = onRemoveFriend,
        )

        FormCard(
            header = "Budget",
            footer = "Optional. The trip shows how much of it is left as you spend.",
        ) {
            AmountInput(
                rupeesText = draft.budgetText,
                onRupeesTextChange = onBudgetChange,
                label = "Total budget",
                imeAction = ImeAction.Done,
            )
        }

        FormCard(header = "Colour") {
            AccentPicker(selected = Color(draft.accent), onSelect = onAccentChange)
        }

        val people = remember(draft.meId, draft.myName, draft.friends) {
            val me = cleanName(draft.myName)
            listOf(draft.meId to if (me.isEmpty()) "You" else "$me (you)") +
                draft.friends.map { it.id to it.name }
        }
        KittySection(
            enabled = draft.kittyEnabled,
            holderId = state.kittyHolderId,
            people = people,
            onEnabledChange = onKittyEnabledChange,
            onHolderChange = onKittyHolderChange,
        )
    }
}

@Composable
private fun FriendsSection(
    friends: List<DraftPerson>,
    input: String,
    error: String?,
    onInputChange: (String) -> Unit,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        FormCard(header = if (friends.isEmpty()) "Friends" else "Friends (${friends.size})") {
            TsTextField(
                value = input,
                onValueChange = onInputChange,
                label = "Friend's name",
                placeholder = "Type a name, then tap Done",
                isError = error != null,
                supportingText = error ?: "Add everyone who's sharing costs. You can add more later.",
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
        if (friends.isNotEmpty()) {
            ListGroup {
                friends.forEachIndexed { index, friend ->
                    key(friend.id) {
                        ListRow(
                            title = friend.name,
                            leading = { Avatar(name = friend.name) },
                            trailing = {
                                RowIconButton(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = "Remove ${friend.name}",
                                    onClick = { onRemove(friend.id) },
                                )
                            },
                            showDivider = index < friends.lastIndex,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KittySection(
    enabled: Boolean,
    holderId: String,
    people: List<Pair<String, String>>,
    onEnabledChange: (Boolean) -> Unit,
    onHolderChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        ListGroup(
            header = "Kitty",
            footer = if (enabled) null else "Handy when everyone chips in up front and one person pays from the pool.",
        ) {
            ToggleRow(
                title = "Use a kitty",
                subtitle = "A shared pool of money one person holds",
                checked = enabled,
                onCheckedChange = onEnabledChange,
                showDivider = false,
            )
        }
        if (enabled) {
            ListGroup(
                header = "Who holds the kitty",
                modifier = Modifier.selectableGroup(),
            ) {
                people.forEachIndexed { index, (id, label) ->
                    key(id) {
                        ChoiceRow(
                            title = label,
                            selected = id == holderId,
                            onSelect = { onHolderChange(id) },
                            showDivider = index < people.lastIndex,
                        )
                    }
                }
            }
        }
    }
}
