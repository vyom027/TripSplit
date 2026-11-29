package com.ljku.tripsplit.ui.feature.stats

import android.content.ActivityNotFoundException
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.export.TripExporter
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.common.shareText
import com.ljku.tripsplit.ui.design.AmountText
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.EmptyState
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
import com.ljku.tripsplit.ui.design.Ts
import kotlinx.coroutines.launch

@Composable
fun TripStatsRoute(tripId: String, onBack: () -> Unit) {
    val vm = appViewModel { container, _ -> TripStatsViewModel(tripId, container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var shareSheetOpen by rememberSaveable { mutableStateOf(false) }
    val darkTheme = Ts.colors.isDark

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            shareSheetOpen = false
            when (event) {
                is StatsEvent.Message -> scope.launch { snackbar.showSnackbar(event.text) }
                is StatsEvent.ShareFile -> try {
                    TripExporter.share(context, event.uri, event.mimeType, event.title)
                } catch (e: ActivityNotFoundException) {
                    vm.onShareFailed()
                }
                is StatsEvent.ShareText -> try {
                    shareText(context, event.text, event.title)
                } catch (e: ActivityNotFoundException) {
                    vm.onShareFailed()
                }
            }
        }
    }

    TripStatsScreen(
        state = state,
        snackbar = snackbar,
        shareSheetOpen = shareSheetOpen,
        onOpenShare = { shareSheetOpen = true },
        onDismissShare = { shareSheetOpen = false },
        onExport = { format -> vm.export(format, darkTheme) },
        onBack = onBack,
    )
}

@Composable
private fun TripStatsScreen(
    state: TripStatsUiState,
    snackbar: SnackbarHostState,
    shareSheetOpen: Boolean,
    onOpenShare: () -> Unit,
    onDismissShare: () -> Unit,
    onExport: (ExportFormat) -> Unit,
    onBack: () -> Unit,
) {
    val stats = state.stats
    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = "Trip stats",
                subtitle = stats?.tripName,
                onBack = onBack,
                actions = {
                    GlassIconButton(
                        icon = Icons.Rounded.IosShare,
                        contentDescription = "Share trip",
                        onClick = onOpenShare,
                        enabled = stats != null,
                    )
                },
            )
        },
        snackbarHostState = snackbar,
        overlay = {
            GlassSheet(
                visible = shareSheetOpen && stats != null,
                onDismissRequest = onDismissShare,
                title = "Share trip",
            ) {
                ShareOptions(exporting = state.exporting, onExport = onExport)
            }
        },
    ) { padding ->
        val listPadding = PaddingValues(
            start = Spacing.lg,
            end = Spacing.lg,
            top = padding.calculateTopPadding() + Spacing.sm,
            bottom = padding.calculateBottomPadding() + Spacing.xl,
        )
        when {
            state.loading -> StatsLoading(listPadding)
            stats != null && !state.missing -> StatsContent(
                stats = stats,
                exporting = state.exporting,
                onExport = onExport,
                contentPadding = listPadding,
            )
            else -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(listPadding),
            ) {
                EmptyState(
                    icon = Icons.Rounded.SearchOff,
                    title = "Trip not found",
                    message = "It may have been deleted, or you left it.",
                    actionText = "Go back",
                    onAction = onBack,
                )
            }
        }
    }
}

@Composable
private fun StatsLoading(contentPadding: PaddingValues) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        SkeletonBlock(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp),
            shape = RoundedCornerShape(Radius.xl),
        )
        SkeletonBlock(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp),
            shape = RoundedCornerShape(Radius.xl),
        )
        SkeletonList(rows = 4)
    }
}

@Composable
private fun StatsContent(
    stats: TripStats,
    exporting: ExportFormat?,
    onExport: (ExportFormat) -> Unit,
    contentPadding: PaddingValues,
) {
    val colors = Ts.colors
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        item(key = "hero", contentType = "hero") { HeroCard(stats) }

        if (stats.expenseCount == 0) {
            item(key = "empty", contentType = "empty") {
                EmptyState(
                    icon = Icons.Rounded.BarChart,
                    title = "No group expenses yet",
                    message = "Charts, categories and budgets appear here once the trip has group expenses.",
                )
            }
        } else {
            stats.overallBudget?.let { budget ->
                item(key = "budget", contentType = "budget") {
                    SurfaceCard(modifier = Modifier.fillMaxWidth().padding(top = Spacing.lg)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Trip budget",
                                style = Ts.type.headline,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            AmountText(paise = budget.budget)
                        }
                        Spacer(Modifier.height(Spacing.md))
                        BudgetBar(budget)
                    }
                }
            }

            item(key = "days-header", contentType = "header") {
                SectionHeader(title = "Spending by day", modifier = Modifier.padding(top = Spacing.xl))
            }
            item(key = "days", contentType = "days") { DaysCard(stats) }

            item(key = "categories-header", contentType = "header") {
                SectionHeader(title = "Categories", modifier = Modifier.padding(top = Spacing.xl))
            }
            item(key = "categories", contentType = "categories") { CategoriesCard(stats.categories) }

            item(key = "people-header", contentType = "header") {
                SectionHeader(title = "Paid vs share", modifier = Modifier.padding(top = Spacing.xl))
            }
            itemsIndexed(
                items = stats.people,
                key = { _, person -> "person-${person.memberId}" },
                contentType = { _, _ -> "person" },
            ) { index, person ->
                PersonRow(
                    person = person,
                    scale = stats.peopleScale,
                    showDivider = index < stats.people.lastIndex,
                    modifier = Modifier.groupedItem(index, stats.people.size, colors.surface),
                )
            }
            item(key = "people-footer", contentType = "footnote") {
                val note = buildString {
                    append("Share is each person's part of the group expenses.")
                    if (stats.kittyPaid > 0) append(" The kitty paid ${Money.format(stats.kittyPaid)}.")
                }
                Text(
                    text = note,
                    style = Ts.type.footnote,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm),
                )
            }

            item(key = "top-header", contentType = "header") {
                SectionHeader(title = "Top expenses", modifier = Modifier.padding(top = Spacing.xl))
            }
            itemsIndexed(
                items = stats.topExpenses,
                key = { _, expense -> "top-${expense.id}" },
                contentType = { _, _ -> "top" },
            ) { index, expense ->
                ListRow(
                    title = expense.description,
                    subtitle = expense.subtitle,
                    leading = { CategoryTile(expense.categoryKey) },
                    trailing = { AmountText(paise = expense.amount) },
                    showDivider = index < stats.topExpenses.lastIndex,
                    modifier = Modifier.groupedItem(index, stats.topExpenses.size, colors.surface),
                )
            }
        }

        item(key = "share-header", contentType = "header") {
            SectionHeader(title = "Share", modifier = Modifier.padding(top = Spacing.xl))
        }
        item(key = "share", contentType = "share") {
            ShareOptions(exporting = exporting, onExport = onExport)
        }
    }
}

@Composable
private fun HeroCard(stats: TripStats) {
    val colors = Ts.colors
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = "Group total", style = Ts.type.footnote, color = colors.textSecondary)
        AmountText(paise = stats.groupTotal, style = Ts.type.amountHero)
        Spacer(Modifier.height(Spacing.xs))
        val summary = buildString {
            append(plural(stats.expenseCount, "expense", "expenses"))
            if (stats.dayCount > 0 && stats.groupTotal > 0) {
                append(" · ${Money.format(stats.perDay)} a day over ${plural(stats.dayCount, "day", "days")}")
            }
        }
        Text(text = summary, style = Ts.type.subheadline, color = colors.textSecondary)
        if (stats.personalTotal > 0) {
            Text(
                text = "Plus ${Money.format(stats.personalTotal)} in personal expenses",
                style = Ts.type.subheadline,
                color = colors.textSecondary,
            )
        }
        stats.dateRange?.let {
            Text(
                text = it,
                style = Ts.type.footnote,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
    }
}

@Composable
private fun DaysCard(stats: TripStats) {
    val colors = Ts.colors
    val description = remember(stats.days, stats.highestDayIndex, stats.perDay) {
        buildString {
            append("Bar chart of group spending by day, ${plural(stats.days.size, "day", "days")} shown.")
            if (stats.highestDayLabel != null) {
                append(" Highest was ${Money.format(stats.highestDayAmount)} on ${stats.highestDayLabel}.")
            }
            append(" Average ${Money.format(stats.perDay)} a day.")
        }
    }
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        if (stats.highestDayLabel != null) {
            Text(
                text = "Highest: ${Money.format(stats.highestDayAmount)} on ${stats.highestDayLabel}",
                style = Ts.type.callout.copy(fontFeatureSettings = "tnum"),
                color = colors.textPrimary,
            )
        }
        Text(
            text = "Average ${Money.format(stats.perDay)} a day",
            style = Ts.type.subheadline.copy(fontFeatureSettings = "tnum"),
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(Spacing.lg))
        BarChart(
            bars = stats.days,
            contentDescription = description,
            highlightIndex = stats.highestDayIndex,
        )
        stats.dayChartNote?.let {
            Text(
                text = it,
                style = Ts.type.caption,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }
    }
}

@Composable
private fun CategoriesCard(categories: List<CategoryStat>) {
    val colors = Ts.colors
    SurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = Spacing.xs),
    ) {
        categories.forEachIndexed { index, stat ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    CategoryTile(stat.key)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = stat.label, style = Ts.type.body, color = colors.textPrimary)
                        Text(
                            text = "${stat.percent}% of group spending",
                            style = Ts.type.subheadline,
                            color = colors.textSecondary,
                        )
                    }
                    AmountText(paise = stat.spent)
                }
                stat.budget?.let { budget ->
                    Spacer(Modifier.height(Spacing.md))
                    BudgetBar(budget)
                }
            }
            if (index < categories.lastIndex) RowDivider(startInset = Spacing.lg + 40.dp + Spacing.md)
        }
    }
}

/** Progress against a budget with the result in words ("₹500 left of ₹2,000") and colour. */
@Composable
private fun BudgetBar(budget: BudgetStatus) {
    val colors = Ts.colors
    val color: Color = when {
        budget.isOver -> colors.negative
        budget.isNear -> colors.warning
        else -> colors.positive
    }
    val words = when {
        budget.isOver -> "${Money.format(budget.spent - budget.budget)} over the ${Money.format(budget.budget)} budget"
        else -> "${Money.format(budget.remaining)} left of ${Money.format(budget.budget)}"
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        ThinBar(fraction = budget.fraction, color = color)
        Text(
            text = words,
            style = Ts.type.footnote.copy(fontFeatureSettings = "tnum"),
            color = color,
            modifier = Modifier.padding(top = Spacing.xs),
        )
    }
}

@Composable
private fun PersonRow(
    person: PersonStat,
    scale: Long,
    showDivider: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    Column(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Avatar(name = person.avatarName, key = person.avatarKey, size = 32.dp)
                Text(
                    text = person.name,
                    style = Ts.type.body,
                    color = colors.textPrimary,
                    maxLines = 2,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(Spacing.sm))
            LabeledBar(label = "Paid", amount = person.paid, scale = scale, color = colors.accent)
            Spacer(Modifier.height(Spacing.sm))
            LabeledBar(label = "Share", amount = person.share, scale = scale, color = colors.textSecondary)
        }
        if (showDivider) RowDivider(startInset = Spacing.lg + 32.dp + Spacing.md)
    }
}

@Composable
private fun LabeledBar(label: String, amount: Long, scale: Long, color: Color) {
    val colors = Ts.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = Ts.type.footnote,
            color = colors.textSecondary,
            modifier = Modifier.weight(1f),
        )
        AmountText(paise = amount, style = Ts.type.footnote)
    }
    ThinBar(
        fraction = amount.toFloat() / scale.coerceAtLeast(1L).toFloat(),
        color = color,
        modifier = Modifier.padding(top = Spacing.xs),
    )
}

@Composable
private fun RowDivider(startInset: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startInset)
            .height(1.dp)
            .background(Ts.colors.separator),
    )
}

private data class ShareOption(
    val format: ExportFormat,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
)

private val ShareOptionList = listOf(
    ShareOption(ExportFormat.PDF, "Share as PDF", "Report with balances and every expense", Icons.Rounded.PictureAsPdf),
    ShareOption(ExportFormat.CSV, "Share as spreadsheet (CSV)", "Opens in Excel or Google Sheets", Icons.Rounded.TableChart),
    ShareOption(ExportFormat.IMAGE, "Share as image", "Summary card for chats and stories", Icons.Rounded.Image),
    ShareOption(ExportFormat.TEXT, "Share as text", "Plain summary for any chat app", Icons.Rounded.Description),
)

@Composable
private fun ShareOptions(exporting: ExportFormat?, onExport: (ExportFormat) -> Unit) {
    val colors = Ts.colors
    ListGroup {
        ShareOptionList.forEachIndexed { index, option ->
            val busy = exporting == option.format
            val blocked = exporting != null && !busy
            ListRow(
                title = option.title,
                subtitle = if (busy) "Preparing…" else option.subtitle,
                leading = {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(Radius.md))
                            .background(colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = option.icon,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                trailing = if (busy) {
                    {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = colors.accent,
                            strokeWidth = 2.dp,
                        )
                    }
                } else {
                    null
                },
                onClick = if (exporting == null) {
                    { onExport(option.format) }
                } else {
                    null
                },
                titleColor = if (blocked) colors.textTertiary else colors.textPrimary,
                showDivider = index < ShareOptionList.lastIndex,
                modifier = Modifier.semantics { if (busy) stateDescription = "Preparing" },
            )
        }
    }
}

private fun plural(count: Int, one: String, many: String): String = "$count ${if (count == 1) one else many}"
