package com.ljku.tripsplit.ui.feature.dashboard

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoveToInbox
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.common.shareText
import com.ljku.tripsplit.ui.design.AmountText
import com.ljku.tripsplit.ui.design.CapsuleShape
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.GlassButton
import com.ljku.tripsplit.ui.design.GlassDialog
import com.ljku.tripsplit.ui.design.GlassFab
import com.ljku.tripsplit.ui.design.GlassDefaults
import com.ljku.tripsplit.ui.design.GlassIconButton
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.GlassSheet
import com.ljku.tripsplit.ui.design.GlassTopBar
import com.ljku.tripsplit.ui.design.ListGroup
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.SectionHeader
import com.ljku.tripsplit.ui.design.SkeletonBlock
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.SurfaceCard
import com.ljku.tripsplit.ui.design.TripAccents
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.design.TsTextField
import com.ljku.tripsplit.ui.design.rememberHaptics
import com.ljku.tripsplit.ui.feature.expense.CategoryTile
import com.ljku.tripsplit.ui.feature.expense.PersonAvatar
import com.ljku.tripsplit.ui.feature.expense.PickerDateDialog
import com.ljku.tripsplit.ui.feature.expense.PillChip
import com.ljku.tripsplit.ui.feature.expense.PillKind
import com.ljku.tripsplit.ui.feature.expense.SheetActionRow
import com.ljku.tripsplit.ui.feature.expense.plural
import kotlinx.coroutines.launch

private enum class DatePickTarget { FROM, TO }

@Composable
fun TripDashboardRoute(
    tripId: String,
    onBack: () -> Unit,
    onAddExpense: () -> Unit,
    onRequestExpense: () -> Unit,
    onOpenExpense: (String) -> Unit,
    onEditExpense: (String) -> Unit,
    onOpenMembers: () -> Unit,
    onOpenSettleUp: (String?) -> Unit,
    onOpenStats: () -> Unit,
    onOpenRequests: () -> Unit,
    onOpenActivity: () -> Unit,
    onEditTrip: () -> Unit,
    onTripGone: () -> Unit,
) {
    val vm = appViewModel { container, handle -> TripDashboardViewModel(tripId, container, handle) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val focusManager = LocalFocusManager.current
    val currentOnTripGone by rememberUpdatedState(onTripGone)

    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    var actionExpenseId by rememberSaveable { mutableStateOf<String?>(null) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    // One-shot: focus the search field when the person opens it, not every time the header
    // item scrolls back into the list.
    var focusSearch by remember { mutableStateOf(false) }
    var datePick by rememberSaveable { mutableStateOf<DatePickTarget?>(null) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }

    val isGone = state is DashboardUiState.Gone
    LaunchedEffect(isGone) {
        if (isGone) currentOnTripGone()
    }

    LaunchedEffect(vm, snackbar) {
        vm.events.collect { event ->
            // Each message gets its own coroutine so an Undo snackbar never blocks later events.
            launch {
                snackbar.currentSnackbarData?.dismiss()
                when (event) {
                    is DashboardEvent.Message -> snackbar.showSnackbar(event.text)
                    is DashboardEvent.ExpenseDeleted -> {
                        val result = snackbar.showSnackbar(
                            message = "Deleted ${event.expense.description}",
                            actionLabel = "Undo",
                            duration = SnackbarDuration.Long,
                        )
                        if (result == SnackbarResult.ActionPerformed) vm.restoreExpense(event.expense)
                    }
                }
            }
        }
    }

    val ready = state as? DashboardUiState.Ready

    val clearAllFilters = {
        searchText = ""
        searchOpen = false
        vm.clearFilters()
    }

    // Keep the last expense shown in the action sheet while it animates out.
    val lastActionRow = remember { mutableStateOf<ExpenseRowUi?>(null) }
    val actionRow = remember(actionExpenseId, ready?.entries) {
        actionExpenseId?.let { id ->
            ready?.entries?.firstNotNullOfOrNull { (it as? ExpenseListEntry.Row)?.row?.takeIf { row -> row.id == id } }
        }
    }
    SideEffect { if (actionRow != null) lastActionRow.value = actionRow }
    // The expense vanished (deleted elsewhere or filtered out) while its sheet was open.
    val actionRowMissing = ready != null && actionExpenseId != null && actionRow == null
    LaunchedEffect(actionRowMissing) {
        if (actionRowMissing) actionExpenseId = null
    }

    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = ready?.tripName ?: "",
                subtitle = ready?.dateRange,
                onBack = onBack,
                actions = {
                    if (ready != null) {
                        GlassIconButton(
                            icon = Icons.Rounded.People,
                            contentDescription = "Members",
                            onClick = onOpenMembers,
                        )
                        GlassIconButton(
                            icon = Icons.Rounded.MoreHoriz,
                            contentDescription = "More options",
                            onClick = { menuOpen = true },
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            when {
                ready == null -> Unit
                ready.canAddExpenses -> GlassFab(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Add expense",
                    text = "Add expense",
                    onClick = onAddExpense,
                )
                ready.canRequestExpenses -> GlassFab(
                    icon = Icons.Rounded.MoveToInbox,
                    contentDescription = "Request expense",
                    text = "Request expense",
                    onClick = onRequestExpense,
                )
            }
        },
        snackbarHostState = snackbar,
        overlay = {
            if (ready != null) {
                MenuSheet(
                    visible = menuOpen,
                    state = ready,
                    onDismiss = { menuOpen = false },
                    onStats = { menuOpen = false; onOpenStats() },
                    onActivity = { menuOpen = false; onOpenActivity() },
                    onShare = {
                        menuOpen = false
                        val text = vm.summaryText()
                        if (text != null) shareText(context, text, "Share trip summary")
                    },
                    onEditTrip = { menuOpen = false; onEditTrip() },
                )
                FilterSheet(
                    visible = filterOpen,
                    state = ready,
                    onDismiss = { filterOpen = false },
                    onTogglePayer = { haptics.tap(); vm.togglePayer(it) },
                    onPickFrom = { datePick = DatePickTarget.FROM },
                    onPickTo = { datePick = DatePickTarget.TO },
                    onClearFrom = { vm.setFromDate(null) },
                    onClearTo = { vm.setToDate(null) },
                    onSort = { haptics.tap(); vm.setSort(it) },
                    onClear = {
                        clearAllFilters()
                        filterOpen = false
                    },
                )
                ExpenseActionSheet(
                    visible = actionRow != null,
                    row = actionRow ?: lastActionRow.value,
                    onDismiss = { actionExpenseId = null },
                    onEdit = { id ->
                        actionExpenseId = null
                        onEditExpense(id)
                    },
                    onDelete = { id ->
                        actionExpenseId = null
                        haptics.warning()
                        vm.deleteExpense(id)
                    },
                )
                GlassDialog(
                    visible = confirmRemove,
                    title = "Remove this trip from this phone?",
                    message = "Its expenses and payments are deleted from this phone. Nothing changes for anyone else.",
                    confirmText = "Remove",
                    destructive = true,
                    onConfirm = {
                        confirmRemove = false
                        vm.removeFromThisPhone()
                    },
                    onDismiss = { confirmRemove = false },
                )
            }
        },
    ) { padding ->
        val listPadding = PaddingValues(
            start = Spacing.lg,
            end = Spacing.lg,
            top = padding.calculateTopPadding() + Spacing.sm,
            bottom = padding.calculateBottomPadding() + Spacing.xl,
        )
        when (val s = state) {
            DashboardUiState.Loading, DashboardUiState.Gone -> LoadingContent(listPadding)
            DashboardUiState.NotFound -> NotFoundContent(listPadding, onBack)
            is DashboardUiState.Ready -> DashboardContent(
                state = s,
                contentPadding = listPadding,
                searchOpen = searchOpen,
                searchText = searchText,
                focusSearch = focusSearch,
                onSearchFocused = { focusSearch = false },
                onSearchOpenChange = { open ->
                    searchOpen = open
                    focusSearch = open
                    if (!open) {
                        searchText = ""
                        vm.setQuery("")
                        focusManager.clearFocus()
                    }
                },
                onSearchTextChange = {
                    searchText = it
                    vm.setQuery(it)
                },
                onChip = { haptics.tap(); vm.setChip(it) },
                onOpenFilters = { filterOpen = true },
                onClearFilters = clearAllFilters,
                onOpenExpense = onOpenExpense,
                onLongPressExpense = { id ->
                    haptics.tap()
                    actionExpenseId = id
                },
                onOpenSettleUp = onOpenSettleUp,
                onOpenRequests = onOpenRequests,
                onReopen = vm::reopenTrip,
                onAddExpense = onAddExpense,
                onRequestExpense = onRequestExpense,
                onRemoveFromPhone = { confirmRemove = true },
            )
        }
    }

    val pick = datePick
    if (pick != null && ready != null) {
        val initial = if (pick == DatePickTarget.FROM) ready.filters.fromDate else ready.filters.toDate
        PickerDateDialog(
            initialPickerMillis = initial,
            onDismiss = { datePick = null },
            onConfirm = { millis ->
                if (pick == DatePickTarget.FROM) vm.setFromDate(millis) else vm.setToDate(millis)
            },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Loading / not found
// ---------------------------------------------------------------------------------------------

@Composable
private fun LoadingContent(contentPadding: PaddingValues) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        userScrollEnabled = false,
    ) {
        item(key = "hero-skeleton", contentType = "skeleton") {
            SkeletonBlock(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
                shape = RoundedCornerShape(Radius.xl),
            )
        }
        item(key = "list-skeleton", contentType = "skeleton") {
            SkeletonList(rows = 5, modifier = Modifier.padding(top = Spacing.xl))
        }
    }
}

@Composable
private fun NotFoundContent(contentPadding: PaddingValues, onBack: () -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "not-found", contentType = "empty") {
            EmptyState(
                icon = Icons.Rounded.SearchOff,
                title = "Trip not found",
                message = "This trip isn't on this phone any more. It may have been deleted, or you left it.",
                actionText = "Go back",
                onAction = onBack,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Main content
// ---------------------------------------------------------------------------------------------

@Composable
private fun DashboardContent(
    state: DashboardUiState.Ready,
    contentPadding: PaddingValues,
    searchOpen: Boolean,
    searchText: String,
    focusSearch: Boolean,
    onSearchFocused: () -> Unit,
    onSearchOpenChange: (Boolean) -> Unit,
    onSearchTextChange: (String) -> Unit,
    onChip: (String) -> Unit,
    onOpenFilters: () -> Unit,
    onClearFilters: () -> Unit,
    onOpenExpense: (String) -> Unit,
    onLongPressExpense: (String) -> Unit,
    onOpenSettleUp: (String?) -> Unit,
    onOpenRequests: () -> Unit,
    onReopen: () -> Unit,
    onAddExpense: () -> Unit,
    onRequestExpense: () -> Unit,
    onRemoveFromPhone: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        state.accessLost?.let { lost ->
            item(key = "access-lost", contentType = "access-lost") {
                AccessLostCard(lost, onRemove = onRemoveFromPhone, modifier = Modifier.padding(bottom = Spacing.lg))
            }
        }
        state.syncNotice?.let { notice ->
            item(key = "sync", contentType = "sync") {
                SyncNotice(notice, Modifier.padding(bottom = Spacing.lg))
            }
        }
        item(key = "hero", contentType = "hero") {
            HeroCard(state = state, onSettleUp = { onOpenSettleUp(null) })
        }
        if (state.locked) {
            item(key = "locked", contentType = "locked") {
                LockedBanner(
                    title = state.lockedTitle,
                    message = state.lockedMessage,
                    canReopen = state.isManager,
                    onReopen = onReopen,
                    modifier = Modifier.padding(top = Spacing.lg),
                )
            }
        }
        if (state.requestsWaiting > 0) {
            item(key = "requests", contentType = "requests") {
                RequestsCard(
                    count = state.requestsWaiting,
                    isManager = state.isManager,
                    onClick = onOpenRequests,
                    modifier = Modifier.padding(top = Spacing.lg),
                )
            }
        }
        // Also without expenses: a balance brought in from another trip still has someone to pay.
        if (state.hasExpenses || state.debts.isNotEmpty()) {
            item(key = "debts", contentType = "debts") {
                DebtsSection(
                    debts = state.debts,
                    debtCount = state.debtCount,
                    onSeeAll = { onOpenSettleUp(null) },
                    onDebt = { onOpenSettleUp(it) },
                    modifier = Modifier.padding(top = Spacing.xl),
                )
            }
        }
        state.kitty?.let { kitty ->
            item(key = "kitty", contentType = "kitty") {
                KittyCard(
                    kitty = kitty,
                    onClick = { onOpenSettleUp(null) },
                    modifier = Modifier.padding(top = Spacing.lg),
                )
            }
        }

        item(key = "expenses-header", contentType = "expenses-header") {
            ExpensesHeader(
                state = state,
                searchOpen = searchOpen,
                searchText = searchText,
                focusSearch = focusSearch,
                onSearchFocused = onSearchFocused,
                onSearchOpenChange = onSearchOpenChange,
                onSearchTextChange = onSearchTextChange,
                onChip = onChip,
                onOpenFilters = onOpenFilters,
                modifier = Modifier.padding(top = Spacing.xl),
            )
        }

        when {
            !state.hasExpenses -> item(key = "empty", contentType = "empty") {
                NoExpensesState(state, onAddExpense, onRequestExpense)
            }
            state.entries.isEmpty() -> item(key = "no-matches", contentType = "empty") {
                EmptyState(
                    icon = Icons.Rounded.SearchOff,
                    title = "No matching expenses",
                    message = "Nothing matches these filters. Try a different search or clear the filters.",
                    actionText = "Clear filters",
                    onAction = onClearFilters,
                )
            }
            else -> expenseEntries(
                entries = state.entries,
                canManage = state.isManager && !state.locked,
                onOpenExpense = onOpenExpense,
                onLongPressExpense = onLongPressExpense,
            )
        }
    }
}

private fun LazyListScope.expenseEntries(
    entries: List<ExpenseListEntry>,
    canManage: Boolean,
    onOpenExpense: (String) -> Unit,
    onLongPressExpense: (String) -> Unit,
) {
    items(
        items = entries,
        key = { it.key },
        contentType = { if (it is ExpenseListEntry.DayHeader) "day" else "expense" },
    ) { entry ->
        when (entry) {
            is ExpenseListEntry.DayHeader -> DayHeaderRow(entry)
            is ExpenseListEntry.Row -> ExpenseRow(
                row = entry.row,
                first = entry.first,
                last = entry.last,
                onClick = { onOpenExpense(entry.row.id) },
                onLongClick = if (canManage) ({ onLongPressExpense(entry.row.id) }) else null,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sections
// ---------------------------------------------------------------------------------------------

@Composable
private fun SyncNotice(text: String, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.lg))
            .background(colors.surfaceSecondary)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
        Text(text = text, style = Ts.type.subheadline, color = colors.textSecondary, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun AccessLostCard(lost: AccessLostUi, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(Radius.md))
                    .background(colors.warning.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = colors.warning, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = lost.title,
                    style = Ts.type.headline,
                    color = colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(text = lost.message, style = Ts.type.subheadline, color = colors.textSecondary)
            }
        }
        Spacer(Modifier.height(Spacing.md))
        GlassButton(text = "Remove from this phone", onClick = onRemove, icon = Icons.Rounded.Delete, destructive = true)
    }
}

@Composable
private fun HeroCard(state: DashboardUiState.Ready, onSettleUp: () -> Unit) {
    val accent = TripAccents.colorFor(state.accent, state.tripId)
    // Legacy accents are mapped into the palette, and the text colour keeps >= 4.5:1 on it.
    val onColor = TripAccents.contentColorFor(accent)
    val hero = state.hero
    SurfaceCard(
        color = accent,
        contentPadding = PaddingValues(Spacing.xl),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text = "Group spending", style = Ts.type.callout, color = onColor)
        AmountText(
            paise = hero.groupTotal,
            style = Ts.type.amountHero,
            color = onColor,
            modifier = Modifier.padding(top = Spacing.xs),
        )
        val peopleLine = buildString {
            append(plural(hero.peopleCount, "person", "people"))
            if (hero.personalTotal > 0) append(" · ${Money.format(hero.personalTotal)} personal")
        }
        Text(text = peopleLine, style = Ts.type.subheadline, color = onColor)

        val budget = hero.budget
        if (budget != null) {
            Spacer(Modifier.height(Spacing.lg))
            BudgetBar(spent = hero.groupTotal, budget = budget, color = onColor)
        }

        val balance = hero.myBalance
        if (balance != null) {
            Spacer(Modifier.height(Spacing.lg))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(onColor.copy(alpha = 0.3f)),
            )
            Spacer(Modifier.height(Spacing.lg))
            val sentence = when {
                Money.isSettled(balance) -> "You're settled up"
                balance > 0 -> "You get back ${Money.format(balance)}"
                else -> "You owe ${Money.format(-balance)}"
            }
            // Stacked rather than side by side so the sentence never squeezes at large text sizes.
            Column(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                Text(text = "Your balance", style = Ts.type.footnote, color = onColor)
                Text(text = sentence, style = Ts.type.title3, color = onColor)
                hero.balanceNote?.let { note ->
                    Text(
                        text = note,
                        style = Ts.type.subheadline,
                        color = onColor,
                        modifier = Modifier.padding(top = Spacing.xxs),
                    )
                }
            }
            Spacer(Modifier.height(Spacing.md))
            GlassButton(
                text = "Settle up",
                onClick = onSettleUp,
                icon = Icons.Rounded.SwapHoriz,
                style = GlassDefaults.onColor(),
                contentColor = onColor,
            )
        } else {
            Spacer(Modifier.height(Spacing.lg))
            GlassButton(
                text = "Settle up",
                onClick = onSettleUp,
                icon = Icons.Rounded.SwapHoriz,
                style = GlassDefaults.onColor(),
                contentColor = onColor,
            )
        }
    }
}

@Composable
private fun BudgetBar(spent: Long, budget: Long, color: Color) {
    val fraction = (spent.toFloat() / budget.toFloat()).coerceIn(0f, 1f)
    val left = budget - spent
    val over = left < 0 && !Money.isSettled(left)
    val label = if (over) "${Money.format(-left)} over budget" else "${Money.format(left.coerceAtLeast(0))} left"
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(Spacing.sm)
                .clip(CapsuleShape)
                .background(color.copy(alpha = 0.3f))
                .semantics {
                    contentDescription = "Budget used"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(Spacing.sm)
                    .clip(CapsuleShape)
                    .background(color),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            if (over) {
                Icon(Icons.Rounded.Warning, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            }
            Text(text = label, style = Ts.type.callout, color = color, modifier = Modifier.weight(1f))
            Text(text = "Budget ${Money.format(budget)}", style = Ts.type.footnote, color = color)
        }
    }
}

@Composable
private fun LockedBanner(
    title: String,
    message: String,
    canReopen: Boolean,
    onReopen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(Radius.md))
                    .background(colors.warning.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.warning, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = Ts.type.headline,
                    color = colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(text = message, style = Ts.type.subheadline, color = colors.textSecondary)
            }
        }
        if (canReopen) {
            Spacer(Modifier.height(Spacing.md))
            GlassButton(text = "Reopen", onClick = onReopen, icon = Icons.Rounded.LockOpen)
        }
    }
}

@Composable
private fun RequestsCard(count: Int, isManager: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    val title = if (isManager) {
        if (count == 1) "1 request waiting" else "$count requests waiting"
    } else {
        if (count == 1) "You have 1 request waiting" else "You have $count requests waiting"
    }
    val subtitle = if (isManager) "Review what members sent" else "The manager will review it soon"
    SurfaceCard(modifier = modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(Radius.md))
                    .background(colors.accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Inbox, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = Ts.type.headline, color = colors.textPrimary)
                Text(text = subtitle, style = Ts.type.subheadline, color = colors.textSecondary)
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.textTertiary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun DebtsSection(
    debts: List<DebtUi>,
    debtCount: Int,
    onSeeAll: () -> Unit,
    onDebt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(
            title = "Who owes whom",
            actionText = if (debtCount > 0) "See all" else null,
            onAction = if (debtCount > 0) onSeeAll else null,
        )
        Spacer(Modifier.height(Spacing.sm))
        ListGroup {
            if (debts.isEmpty()) {
                ListRow(
                    title = "Everyone is settled up",
                    subtitle = "No payments needed right now",
                    leading = {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = colors.positive,
                            modifier = Modifier.size(24.dp),
                        )
                    },
                    showDivider = false,
                )
            } else {
                debts.forEachIndexed { index, debt ->
                    DebtRow(
                        debt = debt,
                        showDivider = index < debts.lastIndex || debtCount > debts.size,
                        onClick = { onDebt(debt.fromId) },
                    )
                }
                if (debtCount > debts.size) {
                    val more = debtCount - debts.size
                    ListRow(
                        title = if (more == 1) "1 more payment" else "$more more payments",
                        titleColor = colors.accent,
                        onClick = onSeeAll,
                        showDivider = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun DebtRow(debt: DebtUi, showDivider: Boolean, onClick: () -> Unit) {
    val colors = Ts.colors
    val description = debt.spoken
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "Settle up", onClick = onClick)
            .semantics { contentDescription = description }
            .heightIn(min = 64.dp)
            // Text starts after two 32dp avatars, the arrow and the gaps.
            .dividerBelow(showDivider, inset = Spacing.lg + 92.dp)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            PersonAvatar(name = debt.fromAvatar, key = debt.fromAvatarKey, isKitty = debt.fromIsKitty, size = 32.dp)
            Icon(
                Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = colors.textTertiary,
                modifier = Modifier.size(Spacing.md),
            )
            PersonAvatar(name = debt.toAvatar, key = debt.toAvatarKey, isKitty = debt.toIsKitty, size = 32.dp)
        }
        // The row's description already says "A pays B ₹X"; keep the visual text silent.
        Text(
            text = "${debt.fromName} → ${debt.toName}",
            style = Ts.type.body,
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clearAndSetSemantics { },
        )
        AmountText(paise = debt.amount, modifier = Modifier.clearAndSetSemantics { })
    }
}

@Composable
private fun KittyCard(kitty: KittyUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(Radius.md))
                    .background(colors.positive.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Savings, contentDescription = null, tint = colors.positive, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Kitty", style = Ts.type.headline, color = colors.textPrimary)
                Text(
                    text = kitty.holderName?.let { "Held by $it" } ?: "Shared money pool",
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.textTertiary,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.height(Spacing.md))
        KittyLine("Money in", kitty.moneyIn)
        KittyLine("Spent", kitty.spent)
        KittyLine("Remaining", kitty.remaining, emphasised = true)
    }
}

@Composable
private fun KittyLine(label: String, amount: Long, emphasised: Boolean = false) {
    val colors = Ts.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xs)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = if (emphasised) Ts.type.headline else Ts.type.subheadline,
            color = if (emphasised) colors.textPrimary else colors.textSecondary,
            modifier = Modifier.weight(1f),
        )
        AmountText(paise = amount, style = Ts.type.amount)
    }
}

// ---------------------------------------------------------------------------------------------
// Expenses header: title, search and filter chips
// ---------------------------------------------------------------------------------------------

@Composable
private fun ExpensesHeader(
    state: DashboardUiState.Ready,
    searchOpen: Boolean,
    searchText: String,
    focusSearch: Boolean,
    onSearchFocused: () -> Unit,
    onSearchOpenChange: (Boolean) -> Unit,
    onSearchTextChange: (String) -> Unit,
    onChip: (String) -> Unit,
    onOpenFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                Text(text = "Expenses", style = Ts.type.title3, color = colors.textPrimary)
                if (state.hasExpenses && state.filters.narrows) {
                    Text(
                        text = "${plural(state.shownCount, "expense")} shown",
                        style = Ts.type.footnote,
                        color = colors.textSecondary,
                    )
                }
            }
            if (state.hasExpenses) {
                GlassIconButton(
                    icon = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = if (searchOpen) "Close search" else "Search expenses",
                    onClick = { onSearchOpenChange(!searchOpen) },
                )
            }
        }

        if (state.hasExpenses && searchOpen) {
            if (focusSearch) {
                LaunchedEffect(Unit) {
                    runCatching { focusRequester.requestFocus() }
                    onSearchFocused()
                }
            }
            TsTextField(
                value = searchText,
                onValueChange = onSearchTextChange,
                label = "Search expenses",
                placeholder = "Description, person or note",
                leadingIcon = Icons.Rounded.Search,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                trailing = if (searchText.isNotEmpty()) {
                    {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CapsuleShape)
                                .clickable(role = Role.Button, onClickLabel = "Clear search") { onSearchTextChange("") }
                                .semantics { contentDescription = "Clear search" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier
                    .padding(top = Spacing.sm)
                    .focusRequester(focusRequester),
            )
        }

        if (state.hasExpenses) {
            val sheetCount = state.filters.sheetCount
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.sm)
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillChip(
                    text = if (sheetCount > 0) "Filter · $sheetCount" else "Filter",
                    selected = sheetCount > 0,
                    onClick = onOpenFilters,
                    kind = PillKind.Button,
                    leadingIcon = Icons.Rounded.Tune,
                )
                PillChip(
                    text = "All",
                    selected = state.filters.chip == ExpenseFilters.CHIP_ALL,
                    onClick = { onChip(ExpenseFilters.CHIP_ALL) },
                )
                if (state.myMemberId != null) {
                    PillChip(
                        text = "Mine",
                        selected = state.filters.chip == ExpenseFilters.CHIP_MINE,
                        onClick = { onChip(ExpenseFilters.CHIP_MINE) },
                    )
                }
                state.categoryChips.forEach { key ->
                    val style = Categories.of(key)
                    PillChip(
                        text = style.label,
                        selected = state.filters.chip == key,
                        onClick = { onChip(key) },
                        leadingIcon = style.icon,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoExpensesState(
    state: DashboardUiState.Ready,
    onAddExpense: () -> Unit,
    onRequestExpense: () -> Unit,
) {
    when {
        state.canAddExpenses -> EmptyState(
            icon = Icons.AutoMirrored.Rounded.ReceiptLong,
            title = "No expenses yet",
            message = "Add what the group spends and TripSplit works out who owes whom.",
            actionText = "Add the first expense",
            onAction = onAddExpense,
        )
        state.canRequestExpenses -> EmptyState(
            icon = Icons.AutoMirrored.Rounded.ReceiptLong,
            title = "No expenses yet",
            message = "The trip manager adds expenses. If you paid for something, send a request and they'll add it.",
            actionText = "Request an expense",
            onAction = onRequestExpense,
        )
        state.locked -> EmptyState(
            icon = Icons.AutoMirrored.Rounded.ReceiptLong,
            title = "No expenses",
            message = "This trip is closed, so no expenses can be added.",
        )
        else -> EmptyState(
            icon = Icons.AutoMirrored.Rounded.ReceiptLong,
            title = "No expenses yet",
            message = "The trip manager adds expenses. They'll show up here.",
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Expense rows
// ---------------------------------------------------------------------------------------------

@Composable
private fun DayHeaderRow(entry: ExpenseListEntry.DayHeader) {
    val colors = Ts.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.lg, bottom = Spacing.sm)
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = entry.title,
            style = Ts.type.footnote,
            color = colors.textSecondary,
            modifier = Modifier.weight(1f),
        )
        AmountText(paise = entry.total, style = Ts.type.footnote, color = colors.textSecondary)
    }
}

private fun groupShape(first: Boolean, last: Boolean): Shape {
    val r = Radius.xl
    return RoundedCornerShape(
        topStart = if (first) r else 0.dp,
        topEnd = if (first) r else 0.dp,
        bottomStart = if (last) r else 0.dp,
        bottomEnd = if (last) r else 0.dp,
    )
}

/** Hairline at the bottom edge, starting [inset] from the leading edge (mirrored in RTL). */
@Composable
private fun Modifier.dividerBelow(show: Boolean, inset: Dp): Modifier {
    if (!show) return this
    val color = Ts.colors.separator
    return this.drawBehind {
        val stroke = maxOf(1f, 0.5.dp.toPx())
        val y = size.height - stroke / 2f
        val insetPx = inset.toPx()
        val (start, end) = if (layoutDirection == LayoutDirection.Ltr) {
            insetPx to size.width
        } else {
            0f to size.width - insetPx
        }
        drawLine(color = color, start = Offset(start, y), end = Offset(end, y), strokeWidth = stroke)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpenseRow(
    row: ExpenseRowUi,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val colors = Ts.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(groupShape(first, last))
            .background(colors.surface)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "Open details",
                onLongClickLabel = if (onLongClick != null) "Edit or delete" else null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .heightIn(min = 64.dp)
            .dividerBelow(!last, inset = Spacing.lg + 40.dp + Spacing.md)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        CategoryTile(category = row.category)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.description,
                style = Ts.type.body,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = row.subtitle,
                style = Ts.type.subheadline,
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            AmountText(paise = row.total)
            val involvement = row.involvementText
            if (involvement != null) {
                Text(
                    text = involvement,
                    style = Ts.type.footnote.copy(fontFeatureSettings = "tnum"),
                    color = when (row.involvementKind) {
                        InvolvementKind.LENT -> colors.positive
                        InvolvementKind.SHARE -> colors.textSecondary
                        else -> colors.textTertiary
                    },
                    maxLines = 1,
                )
            }
            if (row.commentCount > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = plural(row.commentCount, "comment")
                    },
                ) {
                    Icon(
                        Icons.Rounded.ChatBubbleOutline,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(Spacing.md),
                    )
                    Text(text = row.commentCount.toString(), style = Ts.type.footnote, color = colors.textSecondary)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sheets
// ---------------------------------------------------------------------------------------------

@Composable
private fun MenuSheet(
    visible: Boolean,
    state: DashboardUiState.Ready,
    onDismiss: () -> Unit,
    onStats: () -> Unit,
    onActivity: () -> Unit,
    onShare: () -> Unit,
    onEditTrip: () -> Unit,
) {
    GlassSheet(visible = visible, onDismissRequest = onDismiss, title = state.tripName) {
        SheetActionRow(icon = Icons.Rounded.BarChart, label = "Stats", onClick = onStats)
        SheetActionRow(icon = Icons.Rounded.History, label = "Activity", onClick = onActivity)
        SheetActionRow(icon = Icons.Rounded.Share, label = "Share summary", onClick = onShare)
        if (state.isManager) {
            SheetActionRow(icon = Icons.Rounded.Edit, label = "Edit trip", onClick = onEditTrip)
        }
    }
}

@Composable
private fun ExpenseActionSheet(
    visible: Boolean,
    row: ExpenseRowUi?,
    onDismiss: () -> Unit,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    GlassSheet(visible = visible, onDismissRequest = onDismiss, title = row?.description ?: "Expense") {
        if (row != null) {
            Text(
                text = "${Money.format(row.total)} · ${row.subtitle}",
                style = Ts.type.subheadline,
                color = Ts.colors.textSecondary,
                modifier = Modifier.padding(bottom = Spacing.sm),
            )
            SheetActionRow(icon = Icons.Rounded.Edit, label = "Edit expense", onClick = { onEdit(row.id) })
            SheetActionRow(
                icon = Icons.Rounded.Delete,
                label = "Delete expense",
                destructive = true,
                onClick = { onDelete(row.id) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    visible: Boolean,
    state: DashboardUiState.Ready,
    onDismiss: () -> Unit,
    onTogglePayer: (String) -> Unit,
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit,
    onClearFrom: () -> Unit,
    onClearTo: () -> Unit,
    onSort: (ExpenseSort) -> Unit,
    onClear: () -> Unit,
) {
    val colors = Ts.colors
    val filters = state.filters
    GlassSheet(visible = visible, onDismissRequest = onDismiss, title = "Filter expenses") {
        SheetSectionTitle("Paid by")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            modifier = Modifier.fillMaxWidth(),
        ) {
            state.payerOptions.forEach { person ->
                PillChip(
                    text = person.name,
                    selected = person.id in filters.payerIds,
                    onClick = { onTogglePayer(person.id) },
                    kind = PillKind.Checkbox,
                    leading = { PersonAvatar(name = person.name, key = person.avatarKey, isKitty = person.isKitty, size = 28.dp) },
                )
            }
        }

        SheetSectionTitle("Dates", Modifier.padding(top = Spacing.xl))
        ListGroup {
            DateFilterRow(
                label = "From",
                value = filters.fromDate?.let { Dates.pickerDate(it) },
                onClick = onPickFrom,
                onClear = onClearFrom,
                showDivider = true,
            )
            DateFilterRow(
                label = "To",
                value = filters.toDate?.let { Dates.pickerDate(it) },
                onClick = onPickTo,
                onClear = onClearTo,
                showDivider = false,
            )
        }

        SheetSectionTitle("Sort by", Modifier.padding(top = Spacing.xl))
        ListGroup(modifier = Modifier.selectableGroup()) {
            ExpenseSort.entries.forEachIndexed { index, sort ->
                val selected = filters.sortOrder == sort
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onSort(sort) })
                        .heightIn(min = 56.dp)
                        .dividerBelow(index < ExpenseSort.entries.lastIndex, inset = Spacing.lg)
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = sort.label, style = Ts.type.body, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    if (selected) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Spacing.xl),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            GlassButton(text = "Clear filters", onClick = onClear, modifier = Modifier.weight(1f))
            GlassButton(text = "Done", onClick = onDismiss, prominent = true, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun SheetSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = Ts.type.headline,
        color = Ts.colors.textPrimary,
        modifier = modifier
            .padding(bottom = Spacing.sm)
            .semantics { heading() },
    )
}

@Composable
private fun DateFilterRow(
    label: String,
    value: String?,
    onClick: () -> Unit,
    onClear: () -> Unit,
    showDivider: Boolean,
) {
    val colors = Ts.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .dividerBelow(showDivider, inset = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClickLabel = "Choose date", onClick = onClick)
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
            Text(text = label, style = Ts.type.body, color = colors.textPrimary, modifier = Modifier.weight(1f))
            Text(text = value ?: "Any day", style = Ts.type.body, color = if (value != null) colors.accent else colors.textSecondary)
        }
        if (value != null) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CapsuleShape)
                    .clickable(role = Role.Button, onClick = onClear)
                    .semantics { contentDescription = "Clear $label date" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
            }
        }
    }
}
