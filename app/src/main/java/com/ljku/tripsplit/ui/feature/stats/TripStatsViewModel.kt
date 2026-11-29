package com.ljku.tripsplit.ui.feature.stats

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.data.RepositoryException
import com.ljku.tripsplit.data.TripBundle
import com.ljku.tripsplit.domain.Expense
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.domain.SpendTotals
import com.ljku.tripsplit.domain.TripSummaryBuilder
import com.ljku.tripsplit.domain.nameOf
import com.ljku.tripsplit.export.TripExporter
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.avatarKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ExportFormat { PDF, CSV, IMAGE, TEXT }

@Immutable
data class TripStatsUiState(
    val loading: Boolean = true,
    /** The trip is no longer on this phone (deleted or left). */
    val missing: Boolean = false,
    val stats: TripStats? = null,
    /** The export being prepared right now, if any. */
    val exporting: ExportFormat? = null,
)

@Immutable
data class TripStats(
    val tripName: String,
    val dateRange: String?,
    val expenseCount: Int,
    val groupTotal: Long,
    val personalTotal: Long,
    val dayCount: Int,
    val perDay: Long,
    val days: List<ChartBar>,
    val highestDayIndex: Int,
    val highestDayLabel: String?,
    val highestDayAmount: Long,
    /** Set when the chart only shows the most recent days with spending. */
    val dayChartNote: String?,
    val overallBudget: BudgetStatus?,
    val categories: List<CategoryStat>,
    val people: List<PersonStat>,
    /** Largest paid or share value, so every person's bars use the same scale. */
    val peopleScale: Long,
    val kittyPaid: Long,
    val topExpenses: List<TopExpense>,
)

@Immutable
data class BudgetStatus(val budget: Long, val spent: Long) {
    val remaining: Long get() = budget - spent
    val fraction: Float get() = if (budget <= 0) 0f else (spent.toFloat() / budget.toFloat())
    val isOver: Boolean get() = Money.toRupees(spent) > Money.toRupees(budget)
    val isNear: Boolean get() = !isOver && fraction >= 0.8f
}

@Immutable
data class CategoryStat(
    val key: String,
    val label: String,
    val spent: Long,
    val percent: Int,
    val budget: BudgetStatus?,
)

@Immutable
data class PersonStat(
    val memberId: String,
    /** "Asha (you)" for the current user. */
    val name: String,
    /** Plain name for the avatar initials. */
    val avatarName: String,
    val avatarKey: String,
    val paid: Long,
    val share: Long,
)

@Immutable
data class TopExpense(
    val id: String,
    val description: String,
    val categoryKey: String,
    val amount: Long,
    val subtitle: String,
)

sealed interface StatsEvent {
    data class Message(val text: String) : StatsEvent
    data class ShareFile(val uri: Uri, val mimeType: String, val title: String) : StatsEvent
    data class ShareText(val text: String, val title: String) : StatsEvent
}

class TripStatsViewModel(
    private val tripId: String,
    private val container: AppContainer,
) : ViewModel() {

    private val repository = container.repository
    private val exporting = MutableStateFlow<ExportFormat?>(null)
    private val _events = Channel<StatsEvent>(Channel.BUFFERED)
    val events: Flow<StatsEvent> = _events.receiveAsFlow()

    val state: StateFlow<TripStatsUiState> = combine(
        repository.observeTripBundle(tripId)
            .map { bundle -> bundle?.let { TripStatsCalculator.build(it, repository.myMemberId(tripId)) } }
            .flowOn(Dispatchers.Default),
        exporting,
    ) { stats, format ->
        TripStatsUiState(loading = false, missing = stats == null, stats = stats, exporting = format)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripStatsUiState())

    /** Builds the file (or text) and hands it to the screen to share. Ignored while another export runs. */
    fun export(format: ExportFormat, darkTheme: Boolean) {
        if (exporting.value != null) return
        exporting.value = format
        viewModelScope.launch {
            try {
                val bundle = repository.getBundle(tripId)
                    ?: throw RepositoryException("This trip is no longer on this phone.")
                val title = "${bundle.trip.name} · TripSplit"
                val context = container.appContext
                val event = when (format) {
                    ExportFormat.PDF -> StatsEvent.ShareFile(TripExporter.exportPdf(context, bundle), TripExporter.MIME_PDF, title)
                    ExportFormat.CSV -> StatsEvent.ShareFile(TripExporter.exportCsv(context, bundle), TripExporter.MIME_CSV, title)
                    ExportFormat.IMAGE -> StatsEvent.ShareFile(
                        TripExporter.exportImage(context, bundle, darkTheme),
                        TripExporter.MIME_PNG,
                        title,
                    )
                    ExportFormat.TEXT -> StatsEvent.ShareText(
                        TripSummaryBuilder.buildShareText(bundle.trip, bundle.members, bundle.expenses, bundle.settlements),
                        title,
                    )
                }
                _events.send(event)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RepositoryException) {
                _events.send(StatsEvent.Message(e.message ?: GENERIC_ERROR))
            } catch (e: Exception) {
                _events.send(StatsEvent.Message(GENERIC_ERROR))
            } finally {
                exporting.value = null
            }
        }
    }

    /** The share sheet couldn't be opened (no app can take the file). */
    fun onShareFailed() {
        viewModelScope.launch { _events.send(StatsEvent.Message("No app on this phone can open that file.")) }
    }

    private companion object {
        const val GENERIC_ERROR = "Couldn't create the file. Try again."
    }
}

/** Pure calculations for the stats screen; runs off the main thread. */
internal object TripStatsCalculator {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val MAX_BARS = 31

    fun build(bundle: TripBundle, myMemberId: String?, now: Long = System.currentTimeMillis()): TripStats {
        val trip = bundle.trip
        val members = bundle.members
        val group = bundle.expenses.filter { !it.isPersonal }
        val groupTotal = group.sumOf { it.totalAmount }

        // ---- spending by day (local calendar days; trip dates are UTC-midnight picker values)
        val spendByDay = HashMap<Long, Long>()
        for (expense in group) {
            val day = epochDay(expense.date)
            spendByDay[day] = (spendByDay[day] ?: 0L) + expense.totalAmount
        }
        val today = epochDay(now)
        val first = listOfNotNull(trip.startDate?.floorDiv(DAY_MS), spendByDay.keys.minOrNull()).minOrNull()
        val last = listOfNotNull(trip.endDate?.floorDiv(DAY_MS)?.let { min(it, today) }, spendByDay.keys.maxOrNull())
            .maxOrNull()
            ?.let { if (first != null) max(it, first) else it }
        val dayCount = if (first != null && last != null) (last - first + 1).toInt() else 0
        val perDay = if (dayCount > 0) groupTotal / dayCount else 0L

        val dayLabel = utcFormat("d")
        val showAllDays = first != null && last != null && dayCount in 1..MAX_BARS
        val dayKeys: List<Long> = if (showAllDays) (first!!..last!!).toList() else spendByDay.keys.sorted().takeLast(MAX_BARS)
        val days = dayKeys.map { day ->
            ChartBar(key = day, label = dayLabel.format(Date(day * DAY_MS)), amount = spendByDay[day] ?: 0L)
        }
        val highestIndex = days.indices.maxByOrNull { days[it].amount }?.takeIf { days[it].amount > 0 } ?: -1
        val highestLabel = if (highestIndex >= 0) Dates.pickerDate(days[highestIndex].key * DAY_MS) else null
        val note = if (!showAllDays && days.isNotEmpty()) "Showing the ${days.size} most recent days with spending" else null

        // ---- categories and budgets
        val spentByCategory = group.groupBy { Categories.of(it.category).key }
            .mapValues { (_, list) -> list.sumOf { it.totalAmount } }
        val budgetByCategory = trip.categoryBudgets.entries
            .filter { it.value > 0 }
            .groupBy({ Categories.of(it.key).key }, { it.value })
            .mapValues { (_, values) -> values.sum() }
        val order = Categories.all.map { it.key }
        val categories = (spentByCategory.keys + budgetByCategory.keys).map { key ->
            val spent = spentByCategory[key] ?: 0L
            CategoryStat(
                key = key,
                label = Categories.of(key).label,
                spent = spent,
                percent = percentOf(spent, groupTotal),
                budget = budgetByCategory[key]?.let { BudgetStatus(budget = it, spent = spent) },
            )
        }.sortedWith(compareByDescending<CategoryStat> { it.spent }.thenBy { order.indexOf(it.key) })

        // ---- paid vs share (group expenses only; the kitty never owes a share)
        val paid = HashMap<String, Long>()
        val share = HashMap<String, Long>()
        for (expense in group) {
            expense.paidBy.forEach { paid[it.memberId] = (paid[it.memberId] ?: 0L) + it.amountPaid }
            expense.splitAmong.forEach { share[it.memberId] = (share[it.memberId] ?: 0L) + it.amountOwed }
        }
        val people = members.filter { !it.isKitty }.map { member ->
            PersonStat(
                memberId = member.id,
                name = member.displayName(myMemberId),
                avatarName = member.cleanName,
                avatarKey = member.avatarKey(),
                paid = paid[member.id] ?: 0L,
                share = share[member.id] ?: 0L,
            )
        }.sortedWith(compareByDescending<PersonStat> { it.paid }.thenBy { it.name.lowercase() })
        val peopleScale = max(people.maxOfOrNull { max(it.paid, it.share) } ?: 0L, 1L)
        val kittyPaid = members.filter { it.isKitty }.sumOf { paid[it.id] ?: 0L }

        // ---- biggest expenses
        val top = group.sortedByDescending { it.totalAmount }.take(5).map { expense ->
            TopExpense(
                id = expense.id,
                description = expense.description.ifBlank { "Expense" },
                categoryKey = Categories.of(expense.category).key,
                amount = expense.totalAmount,
                subtitle = "${Dates.shortDate(expense.date)} · ${payerText(expense, bundle, myMemberId)}",
            )
        }

        return TripStats(
            tripName = trip.name,
            dateRange = Dates.pickerRange(trip.startDate, trip.endDate),
            expenseCount = group.size,
            groupTotal = groupTotal,
            personalTotal = SpendTotals.personal(bundle.expenses),
            dayCount = dayCount,
            perDay = perDay,
            days = days,
            highestDayIndex = highestIndex,
            highestDayLabel = highestLabel,
            highestDayAmount = if (highestIndex >= 0) days[highestIndex].amount else 0L,
            dayChartNote = note,
            overallBudget = trip.budget?.takeIf { it > 0 }?.let { BudgetStatus(budget = it, spent = groupTotal) },
            categories = categories,
            people = people,
            peopleScale = peopleScale,
            kittyPaid = kittyPaid,
            topExpenses = top,
        )
    }

    private fun payerText(expense: Expense, bundle: TripBundle, myMemberId: String?): String =
        if (expense.paidBy.size == 1) {
            "Paid by ${bundle.members.nameOf(expense.paidBy.first().memberId, myMemberId)}"
        } else {
            "Paid by ${expense.paidBy.size} people"
        }

    private fun percentOf(part: Long, total: Long): Int =
        if (total <= 0) 0 else (part * 100.0 / total).roundToInt()

    /** Local calendar day of a timestamp, as days since the epoch (same scale as picker values / DAY_MS). */
    private fun epochDay(localMillis: Long): Long = Dates.localToPicker(localMillis).floorDiv(DAY_MS)

    private fun utcFormat(pattern: String) =
        SimpleDateFormat(pattern, Locale.getDefault()).apply { timeZone = TimeZone.getTimeZone("UTC") }
}
