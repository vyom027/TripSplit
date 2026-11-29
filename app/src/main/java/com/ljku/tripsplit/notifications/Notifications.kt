package com.ljku.tripsplit.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.MainActivity
import com.ljku.tripsplit.R
import com.ljku.tripsplit.data.UserPreferences
import com.ljku.tripsplit.data.toDomain
import com.ljku.tripsplit.domain.ActivityEntry
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.SpendTotals
import com.ljku.tripsplit.domain.Trip
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.widget.TripWidget
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Trip-update notifications, budget alerts and home-screen widget refreshes.
 * Every entry point swallows its own failures: none of this may ever crash the app.
 */
object Notifications {
    const val CHANNEL_ACTIVITY = "trip_activity"
    const val CHANNEL_BUDGET = "budget_alerts"

    private const val TAG_ACTIVITY = "trip_activity"
    private const val TAG_BUDGET = "budget_alert"

    /** budgetAlertLevel key for the whole-trip budget (real categories use their own name). */
    private const val TRIP_BUDGET_KEY = "__trip__"
    private const val MAX_LINES = 5

    /** How far back each check re-reads activity, to catch entries that were written offline and synced late. */
    private const val LOOKBACK_MS = 3L * 24 * 60 * 60 * 1000
    private const val STATE_PREFS = "notification_state"
    private const val KEY_HANDLED_IDS = "handled_activity_ids"

    /** What the repository writes when a member can't be found. */
    private const val UNKNOWN_PERSON = "Someone"

    private val activityMutex = Mutex()
    private val budgetMutex = Mutex()

    fun createChannels(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).createNotificationChannelsCompat(
                listOf(
                    NotificationChannelCompat.Builder(CHANNEL_ACTIVITY, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                        .setName("Trip updates")
                        .setDescription("New expenses, payments, requests and comments in your trips")
                        .build(),
                    NotificationChannelCompat.Builder(CHANNEL_BUDGET, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                        .setName("Budget alerts")
                        .setDescription("When a trip or one of its categories reaches 80% or 100% of its budget")
                        .build()
                )
            )
        }
    }

    /** Called by the background worker after it uploaded and downloaded every trip. */
    suspend fun afterBackgroundSync(context: Context, container: AppContainer) {
        refreshWidget(context)
        if (!canPost(context, container)) {
            // Don't save up a backlog to announce all at once when notifications come back on.
            runCatching { activityMutex.withLock { takeUnseenActivity(context, container) } }
            return
        }
        runCatching { notifyNewActivity(context, container) }
        runCatching { checkBudgets(context, container) }
    }

    /** While the process is alive: refresh the widget and check budgets whenever trip data changes. */
    @OptIn(FlowPreview::class)
    fun observeForWidget(container: AppContainer) {
        val context = container.appContext
        val repository = container.repository
        container.appScope.launch {
            runCatching {
                combine(
                    repository.observeTrips(),
                    repository.observeAllExpenses(),
                    repository.observeAllSettlements(),
                    repository.observeAllMembers(),
                    container.userPreferences.identities
                ) { _, _, _, _, _ -> System.nanoTime() }
                    .debounce(1_000)
                    .collect {
                        refreshWidget(context)
                        // Updates that arrive while the app is on screen were seen live.
                        if (isAppInForeground()) {
                            runCatching { activityMutex.withLock { takeUnseenActivity(context, container) } }
                        }
                        runCatching { checkBudgets(context, container) }
                    }
            }
        }
    }

    // ------------------------------------------------------------------ widget

    private suspend fun refreshWidget(context: Context) {
        runCatching { TripWidget().updateAll(context) }
    }

    // ---------------------------------------------------------------- activity

    @SuppressLint("MissingPermission") // canPost() checked POST_NOTIFICATIONS before this runs.
    private suspend fun notifyNewActivity(context: Context, container: AppContainer) {
        activityMutex.withLock {
            val prefs = container.userPreferences
            // First run: start from now instead of announcing the whole history.
            val firstRun = prefs.lastNotifiedActivityAt == 0L
            val entries = takeUnseenActivity(context, container)
            if (firstRun || entries.isEmpty()) return

            // The app is on screen, so these already showed up live.
            if (isAppInForeground()) return

            val identities = prefs.identities.value
            val manager = NotificationManagerCompat.from(context)
            entries
                .filter { entry ->
                    val me = identities[entry.tripId]?.memberId ?: return@filter false
                    entry.memberId != me
                }
                .groupBy { it.tripId }
                .forEach { (tripId, tripEntries) ->
                    val trip = container.repository.getTrip(tripId) ?: return@forEach
                    val members = container.repository.getMembers(tripId)
                    val newestFirst = tripEntries.sortedByDescending { it.createdAt }
                    val lines = newestFirst.map { describe(it, members) }
                    val notification = activityNotification(context, trip, lines, newestFirst.first().createdAt)
                    runCatching { manager.notify(TAG_ACTIVITY, tripId.hashCode(), notification) }
                }
        }
    }

    /**
     * Returns the activity entries not handled before and marks every entry in the window as handled.
     * Entries carry the author's clock and can arrive hours late (written offline), so a plain
     * "newer than the last check" watermark would drop them: instead this re-reads the last
     * [LOOKBACK_MS] and remembers which ids it has already handled. Call with [activityMutex] held.
     */
    private suspend fun takeUnseenActivity(context: Context, container: AppContainer): List<ActivityEntry> {
        val prefs = container.userPreferences
        val now = System.currentTimeMillis()
        val lastCheck = prefs.lastNotifiedActivityAt.takeIf { it > 0L } ?: now
        val since = (lastCheck - LOOKBACK_MS).coerceAtLeast(0L)
        val entries = container.database.tripDao().getActivitySince(since).map { it.toDomain() }
        val state = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
        val handled = state.getStringSet(KEY_HANDLED_IDS, null).orEmpty()
        val unseen = entries.filter { it.id !in handled }
        // Every entry in this window is handled now; older ids fall out with the window.
        state.edit { putStringSet(KEY_HANDLED_IDS, entries.mapTo(HashSet()) { it.id }) }
        prefs.lastNotifiedActivityAt = now
        return unseen
    }

    private fun activityNotification(context: Context, trip: Trip, lines: List<String>, newestAt: Long): Notification {
        val builder = baseBuilder(context, CHANNEL_ACTIVITY, trip.id)
            .setContentTitle(trip.name)
            .setContentText(lines.first())
            .setWhen(newestAt)
            .setShowWhen(true)
            .setNumber(lines.size)
        if (lines.size == 1) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(lines.first()))
        } else {
            val style = NotificationCompat.InboxStyle().setSummaryText("${lines.size} updates")
            lines.take(MAX_LINES).forEach { style.addLine(it) }
            builder.setStyle(style)
        }
        return builder.build()
    }

    /**
     * Activity messages are written from the actor's point of view ("Added Dinner · ₹1,200").
     * Name the actor unless the message already starts with a person ("Asha paid Ravi ₹500").
     */
    private fun describe(entry: ActivityEntry, members: List<Member>): String {
        val message = entry.message.trim()
        val actor = members.firstOrNull { it.id == entry.memberId && !it.isKitty }?.cleanName
        if (actor.isNullOrBlank() || message.isEmpty()) return message
        val startsWithPerson = message.startsWith("$UNKNOWN_PERSON ") || members.any { member ->
            val name = member.cleanName
            name.isNotBlank() && (message == name || message.startsWith("$name "))
        }
        if (startsWithPerson) return message
        val lowered = if (message.length > 1 && message[0].isUpperCase() && message[1].isLowerCase()) {
            message[0].lowercaseChar() + message.substring(1)
        } else {
            message
        }
        return "$actor $lowered"
    }

    private fun isAppInForeground(): Boolean = runCatching {
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }.getOrDefault(false)

    // ----------------------------------------------------------------- budgets

    /** Announces each trip / category budget once at 80% and once at 100%. */
    private suspend fun checkBudgets(context: Context, container: AppContainer) {
        budgetMutex.withLock {
            if (!canPost(context, container)) return
            val prefs = container.userPreferences
            val repository = container.repository
            for (tripId in prefs.identities.value.keys) {
                val trip = repository.getTrip(tripId) ?: continue
                // Nothing more can be spent on a locked, archived or finished trip.
                if (trip.isEffectivelyLocked()) continue
                val groupExpenses = repository.getExpenses(tripId).filter { !it.isPersonal }
                trip.budget?.let { budget ->
                    checkBudget(context, prefs, trip, TRIP_BUDGET_KEY, null, SpendTotals.group(groupExpenses), budget)
                }
                if (trip.categoryBudgets.isNotEmpty()) {
                    // Same category matching as the stats screen, so alerts agree with what it shows.
                    val spentByCategory = groupExpenses
                        .groupBy { Categories.of(it.category).key }
                        .mapValues { (_, list) -> list.sumOf { it.totalAmount } }
                    val budgetByCategory = trip.categoryBudgets.entries
                        .filter { it.value > 0L }
                        .groupBy({ Categories.of(it.key).key }, { it.value })
                        .mapValues { (_, values) -> values.sum() }
                    budgetByCategory.forEach { (key, budget) ->
                        val label = Categories.of(key).label
                        checkBudget(context, prefs, trip, key, label, spentByCategory[key] ?: 0L, budget)
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission") // canPost() checked POST_NOTIFICATIONS before this runs.
    private fun checkBudget(
        context: Context,
        prefs: UserPreferences,
        trip: Trip,
        key: String,
        category: String?,
        spent: Long,
        budget: Long
    ) {
        if (budget <= 0L) return
        val percent = spent * 100 / budget
        val level = when {
            percent >= 100 -> 100
            percent >= 80 -> 80
            else -> 0
        }
        val announced = prefs.budgetAlertLevel(trip.id, key)
        if (level == announced) return
        prefs.setBudgetAlertLevel(trip.id, key, level)
        // Spend went down (an expense was removed or the budget raised): re-arm quietly.
        if (level < announced) return

        val text = budgetMessage(trip.name, category, spent, budget, percent)
        val notification = baseBuilder(context, CHANNEL_BUDGET, trip.id)
            .setContentTitle("Budget alert")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(TAG_BUDGET, "${trip.id}:$key".hashCode(), notification)
        }
    }

    private fun budgetMessage(tripName: String, category: String?, spent: Long, budget: Long, percent: Long): String {
        val budgetText = if (category == null) {
            "${Money.format(budget)} budget"
        } else {
            "${Money.format(budget)} budget for $category"
        }
        val over = spent - budget
        return when {
            over >= Money.PAISE_PER_RUPEE -> "$tripName is ${Money.format(over)} over its $budgetText"
            percent >= 100 -> "$tripName has used all of its $budgetText"
            else -> "$tripName has used $percent% of its $budgetText"
        }
    }

    // ----------------------------------------------------------------- helpers

    private fun baseBuilder(context: Context, channelId: String, tripId: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_tripsplit)
            .setColor(ContextCompat.getColor(context, R.color.widget_accent))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openTripPendingIntent(context, tripId))

    private fun openTripPendingIntent(context: Context, tripId: String): PendingIntent =
        PendingIntent.getActivity(
            context,
            tripId.hashCode(),
            MainActivity.openTripIntent(context, tripId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    /** Android 13+: true until POST_NOTIFICATIONS is granted (never asked, denied, or turned off in Settings). */
    fun needsPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    private fun canPost(context: Context, container: AppContainer): Boolean {
        if (!container.userPreferences.notificationsEnabled.value) return false
        if (needsPermission(context)) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}
