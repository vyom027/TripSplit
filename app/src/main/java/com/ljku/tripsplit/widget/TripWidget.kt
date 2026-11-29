package com.ljku.tripsplit.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.annotation.ColorRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider
import com.ljku.tripsplit.MainActivity
import com.ljku.tripsplit.R
import com.ljku.tripsplit.appContainer
import com.ljku.tripsplit.domain.Money
import kotlinx.coroutines.flow.first
import kotlin.math.abs

/**
 * Home-screen widget: what I owe or get back on my current trip, the group's spend, and a
 * shortcut to add an expense (manager) or open the trip (member).
 *
 * The app pushes updates (see Notifications.observeForWidget); while a widget session is alive the
 * content also follows the repository flows directly, so it never shows stale numbers.
 */
class TripWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val states = TripWidgetData.observe(context.appContainer)
        // Load before composing so the widget never flashes the empty state.
        val initial = runCatching { states.first() }.getOrDefault(TripWidgetState.NoTrips)
        provideContent {
            val state by states.collectAsState(initial)
            TripWidgetContent(context, state)
        }
    }
}

class TripWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TripWidget()
}

private object WidgetColors {
    val text: ColorProvider @Composable get() = dayNightColor(R.color.widget_text)
    val secondary: ColorProvider @Composable get() = dayNightColor(R.color.widget_text_secondary)

    /** Text on the accent button: the widget surface colour contrasts with the accent in both themes. */
    val onAccent: ColorProvider @Composable get() = dayNightColor(R.color.widget_background)
}

/**
 * Glance 1.1 keeps ColorProvider(@ColorRes) library-internal, so read the colour's values/ and
 * values-night/ entries and hand both to the public day/night provider.
 */
@Composable
private fun dayNightColor(@ColorRes id: Int): ColorProvider {
    val context = LocalContext.current
    return remember(id) {
        ColorProvider(day = resolveColor(context, id, night = false), night = resolveColor(context, id, night = true))
    }
}

private fun resolveColor(context: Context, @ColorRes id: Int, night: Boolean): Color {
    val config = Configuration(context.resources.configuration)
    val nightBits = if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightBits
    return Color(context.createConfigurationContext(config).getColor(id))
}

/** Below this height (at 100% font size) the balance collapses to one line. */
private val COMPACT_HEIGHT = 130.dp

/** From this height (at 100% font size) there is room for a full-width button at the bottom. */
private val ROOMY_HEIGHT = 180.dp

@Composable
private fun TripWidgetContent(context: Context, state: TripWidgetState) {
    // The drawable keeps the corners rounded below Android 12, where cornerRadius() is ignored.
    val surface = GlanceModifier
        .fillMaxSize()
        .background(ImageProvider(R.drawable.widget_background))
        .cornerRadius(24.dp)
        .padding(16.dp)
    when (state) {
        TripWidgetState.NoTrips -> NoTripsContent(surface.clickable(actionStartActivity(openAppIntent(context))))
        is TripWidgetState.CurrentTrip -> CurrentTripContent(context, state, surface)
    }
}

@Composable
private fun CurrentTripContent(context: Context, trip: TripWidgetState.CurrentTrip, modifier: GlanceModifier) {
    val height = LocalSize.current.height
    // Most of the height is text, so larger font sizes need proportionally more room.
    val fontScale = context.resources.configuration.fontScale.coerceAtLeast(1f)
    val roomy = height >= ROOMY_HEIGHT * fontScale
    val compact = height < COMPACT_HEIGHT * fontScale
    val openTrip = actionStartActivity(MainActivity.openTripIntent(context, trip.tripId))
    val addExpense = if (trip.canAddExpense) {
        actionStartActivity(MainActivity.openTripIntent(context, trip.tripId, addExpense = true))
    } else {
        null
    }

    Column(modifier = modifier.clickable(openTrip)) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = trip.tripName,
                    style = TextStyle(color = WidgetColors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Text(
                    text = "Group spent ${Money.format(trip.groupSpent)}",
                    style = TextStyle(color = WidgetColors.secondary, fontSize = 12.sp),
                    maxLines = 1
                )
            }
            if (addExpense != null && !roomy) {
                Spacer(GlanceModifier.width(8.dp))
                AddExpenseIconButton(addExpense)
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        Balance(balance = trip.myBalance, compact = compact)
        if (roomy) {
            Spacer(GlanceModifier.height(12.dp))
            PillButton(
                label = if (addExpense != null) "Add expense" else "Open trip",
                action = addExpense ?: openTrip
            )
        }
    }
}

@Composable
private fun Balance(balance: Long, compact: Boolean) {
    val label = if (balance > 0) "You get back" else "You owe"
    val amount = Money.format(abs(balance))
    when {
        Money.isSettled(balance) -> Text(
            text = "You're settled up",
            style = TextStyle(color = WidgetColors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold),
            maxLines = 2
        )
        compact -> Text(
            text = "$label $amount",
            style = TextStyle(color = WidgetColors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold),
            maxLines = 2
        )
        else -> Column {
            Text(
                text = label,
                style = TextStyle(color = WidgetColors.secondary, fontSize = 12.sp),
                maxLines = 1
            )
            Text(
                text = amount,
                style = TextStyle(color = WidgetColors.text, fontSize = 26.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AddExpenseIconButton(action: Action) {
    Box(
        modifier = GlanceModifier
            .size(48.dp)
            .background(ImageProvider(R.drawable.widget_button_background))
            .cornerRadius(24.dp)
            .clickable(action),
        contentAlignment = Alignment.Center
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_add),
            contentDescription = "Add expense",
            modifier = GlanceModifier.size(24.dp)
        )
    }
}

@Composable
private fun PillButton(label: String, action: Action) {
    Box(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(ImageProvider(R.drawable.widget_button_background))
            .cornerRadius(24.dp)
            // 16dp above and below one line of text keeps the target at least 48dp tall.
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .clickable(action),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = WidgetColors.onAccent,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun NoTripsContent(modifier: GlanceModifier) {
    Column(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "No trips yet",
            style = TextStyle(color = WidgetColors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
        Spacer(GlanceModifier.height(4.dp))
        Text(
            text = "Create or join a trip in TripSplit",
            style = TextStyle(color = WidgetColors.secondary, fontSize = 12.sp),
            maxLines = 3
        )
    }
}

private fun openAppIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
