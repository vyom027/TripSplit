package com.ljku.tripsplit.ui.feature.insights

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.ui.common.appViewModel
import com.ljku.tripsplit.ui.design.AmountText
import com.ljku.tripsplit.ui.design.Avatar
import com.ljku.tripsplit.ui.design.BalanceBadge
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.EmptyState
import com.ljku.tripsplit.ui.design.GlassLargeTitle
import com.ljku.tripsplit.ui.design.GlassScaffold
import com.ljku.tripsplit.ui.design.ListRow
import com.ljku.tripsplit.ui.design.Motion
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.SectionHeader
import com.ljku.tripsplit.ui.design.SkeletonBlock
import com.ljku.tripsplit.ui.design.SkeletonList
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.SurfaceCard
import com.ljku.tripsplit.ui.design.TripAccents
import com.ljku.tripsplit.ui.design.Ts
import com.ljku.tripsplit.ui.feature.stats.BarChart
import com.ljku.tripsplit.ui.feature.stats.bleedHorizontally
import com.ljku.tripsplit.ui.feature.stats.groupedItem

@Composable
fun InsightsRoute(
    bottomBar: @Composable () -> Unit,
    onOpenTrip: (String) -> Unit,
) {
    val vm = appViewModel { container, _ -> InsightsViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    InsightsScreen(state = state, bottomBar = bottomBar, onOpenTrip = onOpenTrip)
}

@Composable
private fun InsightsScreen(
    state: InsightsUiState,
    bottomBar: @Composable () -> Unit,
    onOpenTrip: (String) -> Unit,
) {
    val colors = Ts.colors
    var expandedFriend by rememberSaveable { mutableStateOf<String?>(null) }
    val data = state.data

    GlassScaffold(bottomBar = bottomBar) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Spacing.lg,
                end = Spacing.lg,
                top = padding.calculateTopPadding() + Spacing.sm,
                bottom = padding.calculateBottomPadding() + Spacing.xl,
            ),
        ) {
            item(key = "title", contentType = "title") {
                GlassLargeTitle(
                    title = "Insights",
                    subtitle = data?.takeIf { it.tripCount > 0 }?.let {
                        "Across ${plural(it.tripCount, "trip", "trips")}"
                    },
                    modifier = Modifier.bleedHorizontally(Spacing.lg),
                )
            }

            when {
                state.loading || data == null -> item(key = "loading", contentType = "loading") {
                    Column(
                        modifier = Modifier.padding(top = Spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
                    ) {
                        SkeletonBlock(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(176.dp),
                            shape = RoundedCornerShape(Radius.xl),
                        )
                        SkeletonList(rows = 4)
                    }
                }

                data.tripCount == 0 -> item(key = "empty", contentType = "empty") {
                    EmptyState(
                        icon = Icons.Rounded.Insights,
                        title = "No trips yet",
                        message = "Create or join a trip. What you spend, who owes whom and where the money went will show up here.",
                    )
                }

                else -> {
                    item(key = "summary", contentType = "summary") {
                        SummaryCard(data, modifier = Modifier.padding(top = Spacing.lg))
                    }

                    item(key = "friends-header", contentType = "header") {
                        SectionHeader(title = "Friends", modifier = Modifier.padding(top = Spacing.xl))
                    }
                    if (data.friends.isEmpty()) {
                        item(key = "friends-empty", contentType = "note") {
                            SurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "Friends show up here once your trips have other people in them.",
                                    style = Ts.type.subheadline,
                                    color = colors.textSecondary,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = data.friends,
                            key = { _, friend -> "friend-${friend.key}" },
                            contentType = { _, _ -> "friend" },
                        ) { index, friend ->
                            val expanded = expandedFriend == friend.key
                            FriendRow(
                                friend = friend,
                                expanded = expanded,
                                onToggle = { expandedFriend = if (expanded) null else friend.key },
                                onOpenTrip = onOpenTrip,
                                showDivider = index < data.friends.lastIndex,
                                modifier = Modifier.groupedItem(index, data.friends.size, colors.surface),
                            )
                        }
                        item(key = "friends-footer", contentType = "footnote") {
                            Footnote(
                                "Totals follow each trip's settle-up plan. Tap a friend to see the trips. " +
                                    "People who haven't joined with their link are matched by name.",
                            )
                        }
                    }

                    item(key = "categories-header", contentType = "header") {
                        SectionHeader(title = "Where your money went", modifier = Modifier.padding(top = Spacing.xl))
                    }
                    item(key = "categories", contentType = "categories") {
                        CategoriesCard(data)
                    }

                    item(key = "months-header", contentType = "header") {
                        SectionHeader(title = "Last 6 months", modifier = Modifier.padding(top = Spacing.xl))
                    }
                    item(key = "months", contentType = "months") {
                        MonthsCard(data)
                    }

                    item(key = "trips-header", contentType = "header") {
                        SectionHeader(title = "Trips", modifier = Modifier.padding(top = Spacing.xl))
                    }
                    itemsIndexed(
                        items = data.trips,
                        key = { _, trip -> "trip-${trip.tripId}" },
                        contentType = { _, _ -> "trip" },
                    ) { index, trip ->
                        TripRow(
                            trip = trip,
                            onClick = { onOpenTrip(trip.tripId) },
                            showDivider = index < data.trips.lastIndex,
                            modifier = Modifier.groupedItem(index, data.trips.size, colors.surface),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(data: InsightsData, modifier: Modifier = Modifier) {
    val colors = Ts.colors
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Text(text = "Net across trips", style = Ts.type.footnote, color = colors.textSecondary)
        AmountText(paise = data.net, style = Ts.type.amountLarge, signed = true, colored = true)
        Spacer(Modifier.height(Spacing.sm))
        BalanceBadge(balancePaise = data.net)
        Text(
            text = when {
                Money.isSettled(data.net) -> "You're settled up overall."
                data.net > 0 -> "Overall, friends owe you money."
                else -> "Overall, you owe friends money."
            },
            style = Ts.type.subheadline,
            color = colors.textSecondary,
            modifier = Modifier.padding(top = Spacing.sm),
        )
        Box(
            modifier = Modifier
                .padding(vertical = Spacing.md)
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.separator),
        )
        SummaryLine(label = "You paid", amount = data.youPaid)
        SummaryLine(label = "Your share", amount = data.yourShare)
        Text(
            text = "Includes personal expenses.",
            style = Ts.type.caption,
            color = colors.textSecondary,
            modifier = Modifier.padding(top = Spacing.xs),
        )
    }
}

@Composable
private fun SummaryLine(label: String, amount: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = Ts.type.body,
            color = Ts.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        AmountText(paise = amount)
    }
}

@Composable
private fun FriendRow(
    friend: FriendBalance,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenTrip: (String) -> Unit,
    showDivider: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val reducedMotion = Ts.reducedMotion
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (expanded) "Hide trips" else "Show trips",
                    onClick = onToggle,
                )
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .heightIn(min = 56.dp)
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Avatar(name = friend.name, key = friend.key)
            Column(modifier = Modifier.weight(1f)) {
                Text(text = friend.name, style = Ts.type.body, color = colors.textPrimary, maxLines = 2)
                Text(
                    text = friendStatus(friend.net),
                    style = Ts.type.callout.copy(fontFeatureSettings = "tnum"),
                    color = balanceColor(friend.net),
                )
                Text(
                    text = "Across ${plural(friend.trips.size, "trip", "trips")}",
                    style = Ts.type.footnote,
                    color = colors.textSecondary,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.textSecondary,
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (reducedMotion) {
                fadeIn(Motion.fade())
            } else {
                expandVertically(Motion.move()) + fadeIn(Motion.fade())
            },
            exit = if (reducedMotion) {
                fadeOut(Motion.fade())
            } else {
                shrinkVertically(Motion.move()) + fadeOut(Motion.fade())
            },
        ) {
            Column(
                modifier = Modifier.padding(
                    start = Spacing.lg + 40.dp + Spacing.sm,
                    end = Spacing.sm,
                    bottom = Spacing.sm,
                ),
            ) {
                friend.trips.forEach { trip ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(Radius.md))
                            .clickable(role = Role.Button, onClickLabel = "Open trip") { onOpenTrip(trip.tripId) }
                            .padding(horizontal = Spacing.sm, vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = trip.tripName,
                                style = Ts.type.subheadline,
                                color = colors.textPrimary,
                                maxLines = 2,
                            )
                            Text(
                                text = friendStatus(trip.net),
                                style = Ts.type.footnote.copy(fontFeatureSettings = "tnum"),
                                color = balanceColor(trip.net),
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = colors.textTertiary,
                        )
                    }
                }
            }
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.lg + 40.dp + Spacing.md)
                    .height(1.dp)
                    .background(colors.separator),
            )
        }
    }
}

@Composable
private fun CategoriesCard(data: InsightsData) {
    val colors = Ts.colors
    if (data.categories.isEmpty()) {
        SurfaceCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Nothing here yet. Your share of each expense shows up by category.",
                style = Ts.type.subheadline,
                color = colors.textSecondary,
            )
        }
        return
    }
    val sliceColors = data.categories.map { Categories.of(it.key).color() }
    val description = remember(data.categories, data.categoryTotal) {
        "Donut chart of your share by category, ${Money.format(data.categoryTotal)} in total. " +
            data.categories.joinToString("; ") { "${it.label} ${Money.format(it.amount)}, ${percentText(it)}" }
    }
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            DonutChart(
                values = data.categories.map { it.amount },
                colors = sliceColors,
                modifier = Modifier.size(192.dp),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Your share",
                    style = Ts.type.footnote,
                    color = colors.textSecondary,
                    textAlign = TextAlign.Center,
                )
                AmountText(paise = data.categoryTotal, style = Ts.type.amount)
            }
        }
        Spacer(Modifier.height(Spacing.lg))
        data.categories.forEachIndexed { index, slice ->
            LegendRow(slice = slice, color = sliceColors[index])
        }
    }
}

@Composable
private fun LegendRow(slice: CategorySlice, color: Color) {
    val colors = Ts.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = slice.label,
            style = Ts.type.body,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = percentText(slice),
            style = Ts.type.subheadline.copy(fontFeatureSettings = "tnum"),
            color = colors.textSecondary,
        )
        AmountText(paise = slice.amount)
    }
}

@Composable
private fun MonthsCard(data: InsightsData) {
    val colors = Ts.colors
    val description = remember(data.months) {
        buildString {
            append("Bar chart of your share by month for the last 6 months. ")
            append(data.months.joinToString("; ") { "${it.label} ${Money.format(it.amount)}" })
            append(".")
        }
    }
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        val highest = data.highestMonthLabel
        Text(
            text = if (highest != null) {
                "Highest: ${Money.format(data.months[data.highestMonthIndex].amount)} in $highest"
            } else {
                "No spending in the last 6 months"
            },
            style = Ts.type.callout.copy(fontFeatureSettings = "tnum"),
            color = colors.textPrimary,
        )
        Text(
            text = "Your share of expenses each month",
            style = Ts.type.subheadline,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(Spacing.lg))
        BarChart(
            bars = data.months,
            contentDescription = description,
            highlightIndex = data.highestMonthIndex,
            chartHeight = 140.dp,
        )
    }
}

@Composable
private fun TripRow(
    trip: TripShare,
    onClick: () -> Unit,
    showDivider: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val accent = TripAccents.colorFor(trip.accentColor, trip.tripId)
    ListRow(
        title = trip.name,
        subtitle = trip.subtitle,
        leading = {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(Radius.md))
                    .background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Luggage,
                    contentDescription = null,
                    tint = TripAccents.contentColorFor(accent),
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                Text(text = "Your share", style = Ts.type.caption, color = colors.textSecondary)
                AmountText(paise = trip.share)
            }
        },
        onClick = onClick,
        showDivider = showDivider,
        modifier = modifier,
    )
}

@Composable
private fun Footnote(text: String) {
    Text(
        text = text,
        style = Ts.type.footnote,
        color = Ts.colors.textSecondary,
        modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm),
    )
}

@Composable
private fun balanceColor(net: Long): Color {
    val colors = Ts.colors
    return when {
        Money.isSettled(net) -> colors.textSecondary
        net > 0 -> colors.positive
        else -> colors.negative
    }
}

/** Always in words so meaning never depends on colour. */
private fun friendStatus(net: Long): String = when {
    Money.isSettled(net) -> "Settled up"
    net > 0 -> "Owes you ${Money.format(net)}"
    else -> "You owe ${Money.format(-net)}"
}

private fun percentText(slice: CategorySlice): String =
    if (slice.percent == 0 && slice.amount > 0) "<1%" else "${slice.percent}%"

private fun plural(count: Int, one: String, many: String): String = "$count ${if (count == 1) one else many}"
