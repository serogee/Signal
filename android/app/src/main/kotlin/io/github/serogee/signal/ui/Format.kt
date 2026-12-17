package io.github.serogee.signal.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import io.github.serogee.signal.ui.theme.Colors
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val DAY_AND_YEAR = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
private val DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US)

private fun fixed(value: Double, digits: Int) = BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP)

/** A price with the digits that Binance accepts for this coin. */
fun price(value: Double, decimals: Int): String = fixed(value, decimals).toPlainString()

/** A number with a real minus sign, such as −12.4. */
fun signed(value: Double, digits: Int, plus: Boolean = true): String {
    val size = fixed(abs(value), digits)
    val sign = if (size.signum() == 0) "" else if (value < 0) "−" else if (plus) "+" else ""
    return sign + size.toPlainString()
}

/** 0.0125 is +1.3%. */
fun percent(share: Double, digits: Int = 1, plus: Boolean = true) = signed(share * 100, digits, plus) + "%"

/** 164,000,000 is $164M. */
fun millions(dollars: Double): String =
    if (dollars >= 999.5e6) "$" + fixed(dollars / 1e9, 1) + "B" else "$" + fixed(dollars / 1e6, 0) + "M"

fun timeOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String = TIME.format(Instant.ofEpochMilli(ms).atZone(zone))

/** Today, Yesterday, or a date such as Dec 13. */
fun dayOf(ms: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> DAY.format(day)
    }
}

/** 8 AM, or 5:30 AM where the hour is not whole. */
fun shortTime(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    TIME.format(Instant.ofEpochMilli(ms).atZone(zone)).replace(":00", "")

/**
 * When something happened: 5 min ago, 10 h ago, or Yesterday, 6:47 PM. Older ones get the date and time, with the year
 * only when it is not this one.
 */
fun pastTime(ms: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val then = Instant.ofEpochMilli(ms).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone)
    val minutes = ((now - ms) / 60_000).coerceAtLeast(0)
    return when (then.toLocalDate()) {
        today.toLocalDate() -> if (minutes == 0L) "Just now" else if (minutes < 60) "$minutes min ago" else "${minutes / 60} h ago"
        today.toLocalDate().minusDays(1) -> "Yesterday, ${TIME.format(then)}"
        else -> (if (then.year == today.year) DAY else DAY_AND_YEAR).format(then) + ", ${TIME.format(then)}"
    }
}

/** How long something took: 48m, 3h 10m, or 2d 6h. */
fun duration(ms: Long): String {
    val minutes = ms / 60_000
    val (big, small) = if (minutes < 1440) "${minutes / 60}h" to "${minutes % 60}m" else "${minutes / 1440}d" to "${minutes / 60 % 24}h"
    return if (minutes < 1) "<1m" else if (minutes < 60) small else if (small[0] == '0') big else "$big $small"
}

/** KAIA of KAIAUSDT. */
fun shortName(symbol: String) = symbol.removeSuffix("USDT")

/** KAIAUSDT.P with the second part small, as in every list. */
fun symbolText(symbol: String, small: Int = 11): AnnotatedString = buildAnnotatedString {
    append(shortName(symbol))
    withStyle(SpanStyle(Colors.Muted, small.sp, FontWeight.Medium)) { append("USDT.P") }
}
