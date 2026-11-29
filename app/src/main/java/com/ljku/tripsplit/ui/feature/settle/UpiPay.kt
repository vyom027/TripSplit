package com.ljku.tripsplit.ui.feature.settle

import android.content.Intent
import android.net.Uri
import com.ljku.tripsplit.domain.Money

private val UPI_ID_PATTERN = Regex("^[a-zA-Z0-9._-]{2,256}@[a-zA-Z][a-zA-Z0-9]{1,63}$")

/** True for a well-formed UPI ID such as "name@okhdfcbank" (surrounding spaces are ignored). */
fun isValidUpiId(upiId: String?): Boolean = upiId != null && UPI_ID_PATTERN.matches(upiId.trim())

/**
 * upi://pay link for a whole-rupee payment. [upiId] must pass [isValidUpiId] and
 * [amountPaise] must be at least one rupee; callers check both first.
 */
fun buildUpiUri(upiId: String, payeeName: String, amountPaise: Long, note: String): Uri {
    val id = upiId.trim()
    require(isValidUpiId(id)) { "Invalid UPI ID" }
    val rupees = Money.toRupees(amountPaise)
    require(rupees > 0) { "Amount must be at least one rupee" }
    return Uri.parse(
        "upi://pay?pa=$id" +
            "&pn=${Uri.encode(payeeName)}" +
            "&am=$rupees.00" +
            "&cu=INR" +
            "&tn=${Uri.encode(note)}",
    )
}

sealed interface UpiResult {
    /** The UPI app reported success. [ref] is the bank reference (UTR) or transaction id when given. */
    data class Success(val ref: String?) : UpiResult

    data object Failure : UpiResult

    /** Cancelled, pending, or the app returned nothing we can read. */
    data object Unknown : UpiResult
}

/**
 * Reads the result a UPI app sends back. Most apps put "key=value&key=value" in the "response"
 * extra (keys vary in case: Status, txnId, txnRef, ApprovalRefNo, responseCode); some send the
 * same keys as separate extras.
 */
fun parseUpiResponse(data: Intent?): UpiResult {
    if (data == null) return UpiResult.Unknown
    val response = data.getStringExtra("response")
    val fields: Map<String, String> = if (!response.isNullOrBlank()) {
        parseFields(response)
    } else {
        UPI_KEYS.mapNotNull { key ->
            val value = data.getStringExtra(key) ?: data.getStringExtra(key.lowercase())
            value?.let { key.lowercase() to it.trim() }
        }.toMap()
    }
    if (fields.isEmpty()) return UpiResult.Unknown

    val status = fields["status"]?.lowercase()
    return when (status) {
        "success", "successful" -> UpiResult.Success(
            listOf("approvalrefno", "txnref", "txnid")
                .firstNotNullOfOrNull { key -> fields[key]?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) } },
        )
        "failure", "failed", "declined" -> UpiResult.Failure
        else -> UpiResult.Unknown
    }
}

private val UPI_KEYS = listOf("Status", "txnId", "txnRef", "ApprovalRefNo", "responseCode")

private fun parseFields(response: String): Map<String, String> =
    response.split('&').mapNotNull { part ->
        val index = part.indexOf('=')
        if (index <= 0) return@mapNotNull null
        val key = part.substring(0, index).trim().lowercase()
        val value = Uri.decode(part.substring(index + 1)).trim()
        key to value
    }.toMap()
