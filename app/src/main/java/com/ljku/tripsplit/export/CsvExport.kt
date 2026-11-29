package com.ljku.tripsplit.export

import com.ljku.tripsplit.domain.Money
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * RFC 4180 CSV (CRLF line endings, fields quoted when needed, quotes doubled). Amount columns hold
 * whole rupees as plain numbers so spreadsheets can add them up; text columns use Money.format.
 */
internal object CsvExport {
    private const val CRLF = "\r\n"

    fun build(model: ExportModel): String {
        val isoDate = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val sb = StringBuilder()
        fun row(vararg cells: String) {
            cells.joinTo(sb, separator = ",") { escape(it) }
            sb.append(CRLF)
        }

        row("Date", "Description", "Category", "Amount (₹)", "Paid by", "Split", "Personal", "Notes")
        for (expense in model.expenses) {
            row(
                isoDate.format(Date(expense.date)),
                text(expense.description),
                text(expense.category),
                rupees(expense.totalAmount),
                text(model.paidByText(expense)),
                text(model.splitText(expense)),
                if (expense.isPersonal) "Yes" else "No",
                text(expense.notes.orEmpty())
            )
        }

        sb.append(CRLF)
        row("Balances")
        row("Person", "Paid (₹)", "Share (₹)", "Balance (₹)", "Status")
        for (balance in model.balanceRows) {
            row(
                text(balance.name),
                rupees(balance.paid),
                rupees(balance.share),
                rupees(if (Money.isSettled(balance.balance)) 0L else balance.balance),
                balanceStatus(balance.balance)
            )
        }

        sb.append(CRLF)
        row("Settle-up plan")
        if (model.debts.isEmpty()) {
            row("Everyone is settled up")
        } else {
            row("From", "To", "Amount (₹)")
            for (tx in model.debts) {
                row(text(model.name(tx.fromMemberId)), text(model.name(tx.toMemberId)), rupees(tx.amount))
            }
        }
        return sb.toString()
    }

    private fun rupees(paise: Long): String = Money.toRupees(paise).toString()

    /** Stops spreadsheet apps from treating user text as a formula. */
    private fun text(value: String): String =
        if (value.isNotEmpty() && value[0] in FORMULA_STARTS) "'$value" else value

    private fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }

    private val FORMULA_STARTS = charArrayOf('=', '+', '-', '@', '\t', '\r')
}
