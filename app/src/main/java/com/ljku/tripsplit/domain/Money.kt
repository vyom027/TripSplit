package com.ljku.tripsplit.domain

import kotlin.math.abs

/**
 * Money is stored as paise (Long) so existing data stays compatible, but the app only ever
 * creates whole-rupee amounts. Everything shown to the user is a whole number of rupees.
 */
object Money {
    const val PAISE_PER_RUPEE = 100L

    /** Balances under one rupee are treated as settled (older data may still hold stray paise). */
    const val SETTLED_THRESHOLD = PAISE_PER_RUPEE

    /** Largest amount a user can type, in rupees (₹99,99,99,999). */
    const val MAX_RUPEES = 999_999_999L

    fun fromRupees(rupees: Long): Long = rupees * PAISE_PER_RUPEE

    /** Rounds half away from zero to whole rupees. */
    fun toRupees(paise: Long): Long =
        if (paise >= 0) (paise + 50) / PAISE_PER_RUPEE else -((-paise + 50) / PAISE_PER_RUPEE)

    fun roundToRupee(paise: Long): Long = fromRupees(toRupees(paise))

    fun isSettled(balancePaise: Long): Boolean = abs(balancePaise) < SETTLED_THRESHOLD

    /** Keeps only digits so amount fields can never contain a decimal point. */
    fun sanitizeInput(raw: String): String = raw.filter { it.isDigit() }.trimStart('0').take(9)

    /** Parses whole rupees. Accepts grouping commas, spaces and a leading ₹; rejects decimals. */
    fun parseRupees(input: String): Long? {
        val cleaned = input.trim().removePrefix("₹").replace(",", "").replace(" ", "")
        if (cleaned.isEmpty() || !cleaned.all { it.isDigit() }) return null
        val value = cleaned.toLongOrNull() ?: return null
        return value.takeIf { it <= MAX_RUPEES }
    }

    fun parseToPaise(input: String): Long? = parseRupees(input)?.let(::fromRupees)

    /** "₹1,23,456" (Indian digit grouping, whole rupees). Negative values get a leading minus sign. */
    fun format(paise: Long): String {
        val rupees = toRupees(paise)
        val sign = if (rupees < 0) "−" else ""
        return "$sign₹${group(abs(rupees))}"
    }

    /** "+₹500" / "−₹500" / "₹0". */
    fun formatSigned(paise: Long): String {
        val rupees = toRupees(paise)
        return when {
            rupees > 0 -> "+₹${group(rupees)}"
            rupees < 0 -> "−₹${group(-rupees)}"
            else -> "₹0"
        }
    }

    /** Whole rupees without the currency symbol, e.g. "1,23,456". */
    fun formatPlain(paise: Long): String = group(abs(toRupees(paise)))

    /** Indian grouping: last three digits, then groups of two. */
    fun group(rupees: Long): String {
        val digits = rupees.toString()
        if (digits.length <= 3) return digits
        val last3 = digits.takeLast(3)
        val rest = digits.dropLast(3)
        val sb = StringBuilder()
        val firstLen = rest.length % 2
        if (firstLen > 0) sb.append(rest.substring(0, firstLen))
        var i = firstLen
        while (i < rest.length) {
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(rest.substring(i, i + 2))
            i += 2
        }
        return "$sb,$last3"
    }
}
