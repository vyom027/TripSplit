package com.ljku.tripsplit.ui.common

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ljku.tripsplit.AppContainer
import com.ljku.tripsplit.appContainer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Creates (or returns the existing) ViewModel for the current navigation entry, with access to the
 * app's singletons and a SavedStateHandle that survives process death.
 *
 * val vm = appViewModel { container, handle -> TripDashboardViewModel(tripId, container, handle) }
 */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String? = null,
    crossinline create: (AppContainer, SavedStateHandle) -> VM
): VM {
    val container = LocalContext.current.appContainer
    return viewModel(
        key = key,
        factory = viewModelFactory { initializer { create(container, createSavedStateHandle()) } }
    )
}

fun shareText(context: Context, text: String, title: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_SUBJECT, title)
    }
    context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Date helpers. Date-picker values are UTC midnight; everything else is a local timestamp. */
object Dates {
    private fun fmt(pattern: String) = SimpleDateFormat(pattern, Locale.getDefault())
    private fun utcFmt(pattern: String) = SimpleDateFormat(pattern, Locale.getDefault()).apply { timeZone = TimeZone.getTimeZone("UTC") }

    /** "12 Mar 2025" for a local timestamp. */
    fun date(millis: Long): String = fmt("d MMM yyyy").format(Date(millis))

    /** "12 Mar" for a local timestamp (adds the year when it isn't this year). */
    fun shortDate(millis: Long): String =
        if (isThisYear(millis)) fmt("d MMM").format(Date(millis)) else fmt("d MMM yyyy").format(Date(millis))

    fun time(millis: Long): String = fmt("h:mm a").format(Date(millis))

    fun dateTime(millis: Long): String = fmt("d MMM yyyy, h:mm a").format(Date(millis))

    /** "Today", "Yesterday", "Mon, 12 Mar" (with year if needed) — for grouping lists. */
    fun dayHeader(millis: Long): String {
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = millis }
        val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
        val dayDiff = (startOfDay(now.timeInMillis) - startOfDay(millis)) / DAY_MS
        return when {
            dayDiff == 0L -> "Today"
            dayDiff == 1L -> "Yesterday"
            sameYear -> fmt("EEE, d MMM").format(Date(millis))
            else -> fmt("EEE, d MMM yyyy").format(Date(millis))
        }
    }

    /** Formats a date-picker value (UTC midnight) without shifting it a day. */
    fun pickerDate(utcMidnight: Long): String = utcFmt("d MMM yyyy").format(Date(utcMidnight))

    fun pickerShortDate(utcMidnight: Long): String = utcFmt("d MMM").format(Date(utcMidnight))

    /** "12 – 18 Mar 2025" style range for trip dates (picker values). */
    fun pickerRange(start: Long?, end: Long?): String? = when {
        start != null && end != null -> "${pickerShortDate(start)} – ${pickerDate(end)}"
        start != null -> "From ${pickerDate(start)}"
        end != null -> "Until ${pickerDate(end)}"
        else -> null
    }

    /** Converts a date-picker value (UTC midnight) to local noon of that calendar day, keeping the day stable. */
    fun pickerToLocal(utcMidnight: Long, keepTimeFrom: Long = System.currentTimeMillis()): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMidnight }
        val time = Calendar.getInstance().apply { timeInMillis = keepTimeFrom }
        return Calendar.getInstance().apply {
            set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH),
                time.get(Calendar.HOUR_OF_DAY), time.get(Calendar.MINUTE), 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    /** Converts a local timestamp to the date picker's UTC-midnight representation of the same day. */
    fun localToPicker(localMillis: Long): Long {
        val local = Calendar.getInstance().apply { timeInMillis = localMillis }
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }

    private fun isThisYear(millis: Long): Boolean =
        Calendar.getInstance().get(Calendar.YEAR) == Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.YEAR)

    private fun startOfDay(millis: Long): Long = Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private const val DAY_MS = 24L * 60 * 60 * 1000
}
