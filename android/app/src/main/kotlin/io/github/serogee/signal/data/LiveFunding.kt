package io.github.serogee.signal.data

import java.util.Locale
import kotlin.math.abs

/** Latest Binance USD-M Futures live funding snapshot attached to Coin and BrktCoin views. */
data class LiveFunding(
    val rate: Double,
    val intervalHours: Int,
    val nextTime: Long,
)

/** Empirical carry tone for Coin Panel Funding strips. High adverse funding is NEVER red. */
enum class FundingTone {
    /** Paying >= 1%/d against active trade (or |daily| >= 1%/d while waiting): Yellow carry heads-up. */
    HEAVY_PAYING,
    /** Earning >= 0.25%/d on active trade: Green. */
    EARNING,
    /** Paying 0.25% to < 1%/d (or |daily| 0.25% to < 1%/d while waiting): crisp Text rate, Muted carry. */
    MILD_PAYING,
    /** |daily| < 0.25%/d: Muted. */
    NORMAL,
}

/** Pre-formatted carry and signal summary shared by Brkt3 and V5 Coin Panel Funding cards. */
data class FundingDisplay(
    val dailyPct: Double,
    val signedDailyPct: Double?,
    val adverseDailyPct: Double,
    val rPerDay: Double?,
    val rateText: String,
    val dailyText: String,
    val countdownText: String,
    val carryText: String,
    val brktSignalText: String,
    val brktSignalPositive: Boolean,
    val tone: FundingTone,
)

private const val MINUTE_MS = 60_000L

private fun formatDailyShare(share: Double): String {
    val pct = share * 100.0
    val decimals = if (abs(pct) >= 10.0) 1 else 2
    return String.format(Locale.US, "%+.${decimals}f%%", pct)
}

fun formatFundingCountdown(nextTime: Long, now: Long): String {
    val diffMs = (nextTime - now).coerceAtLeast(0L)
    val totalMin = (diffMs / MINUTE_MS).toInt()
    if (totalMin < 1) return "<1m"
    val hours = totalMin / 60
    val mins = totalMin % 60
    return when {
        hours == 0 -> "${mins}m"
        mins == 0 -> "${hours}h"
        else -> "${hours}h ${mins}m"
    }
}

/**
 * Computes empirical funding carry and Brkt3 signal hints from [LiveFunding].
 * Positive Binance funding pays shorts and charges longs; negative funding charges shorts and pays longs.
 */
fun LiveFunding.toDisplay(
    side: Side?,
    slPct: Double?,
    now: Long,
): FundingDisplay {
    val safeHours = intervalHours.coerceAtLeast(1)
    val dailyPct = rate * (24.0 / safeHours)
    val signedDailyPct = when (side) {
        Side.SHORT -> dailyPct
        Side.LONG -> -dailyPct
        null -> null
    }
    val adverseDailyPct = signedDailyPct?.let { -it } ?: 0.0
    val rPerDay = if (signedDailyPct != null && slPct != null && slPct > 0.0) {
        signedDailyPct / slPct
    } else {
        null
    }

    val rateText = String.format(Locale.US, "%+.2f%%/%dh", rate * 100.0, safeHours)
    val dailyText = "~${formatDailyShare(dailyPct)}/d"
    val countdownText = formatFundingCountdown(nextTime, now)
    val carryText = if (side != null && rPerDay != null) {
        val sideWord = if (side == Side.SHORT) "Short" else "Long"
        "~$sideWord ${String.format(Locale.US, "%+.2f", rPerDay)}R/d"
    } else {
        "${formatDailyShare(dailyPct)}/d"
    }

    // Verified Brkt3 (3_2 Cap 5) empirical win rates under high adverse funding (never colored red).
    val (brktSignalText, brktSignalPositive) = when {
        side != null && adverseDailyPct >= 0.01 -> "High funding (55% hist WR)" to true
        side != null && adverseDailyPct >= 0.0025 -> "High funding (44% hist WR)" to true
        else -> "Normal" to false
    }

    val tone = if (side != null && signedDailyPct != null) {
        when {
            adverseDailyPct >= 0.01 -> FundingTone.HEAVY_PAYING
            signedDailyPct >= 0.0025 -> FundingTone.EARNING
            adverseDailyPct >= 0.0025 -> FundingTone.MILD_PAYING
            else -> FundingTone.NORMAL
        }
    } else {
        when {
            abs(dailyPct) >= 0.01 -> FundingTone.HEAVY_PAYING
            abs(dailyPct) >= 0.0025 -> FundingTone.MILD_PAYING
            else -> FundingTone.NORMAL
        }
    }

    return FundingDisplay(
        dailyPct = dailyPct,
        signedDailyPct = signedDailyPct,
        adverseDailyPct = adverseDailyPct,
        rPerDay = rPerDay,
        rateText = rateText,
        dailyText = dailyText,
        countdownText = countdownText,
        carryText = carryText,
        brktSignalText = brktSignalText,
        brktSignalPositive = brktSignalPositive,
        tone = tone,
    )
}
