package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.serogee.signal.data.Brkt3Gates
import io.github.serogee.signal.data.BrktConfidence
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.LimitText
import io.github.serogee.signal.ui.settings.short
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import java.util.Locale

internal fun tierColors(tier: BrktConfidenceTier): Pair<Color, Color> = when (tier) {
    BrktConfidenceTier.HIGH -> Colors.Green to Colors.GreenBack
    BrktConfidenceTier.MED -> Colors.Yellow to Colors.YellowBack
    BrktConfidenceTier.LOW -> Colors.Muted to Colors.Raised
}

/** Compact n/5 confidence tier badge (High 4/5, Med 3/5, Low 2/5; supports legacy /4 alerts via [maxScore]). */
@Composable
fun BrktTierBadge(tier: BrktConfidenceTier, score: Int, compact: Boolean = false, maxScore: Int = 5) {
    val (fg, bg) = tierColors(tier)
    Box(
        Modifier
            .height(if (compact) 16.dp else 18.dp)
            .background(bg, RoundedCornerShape(4.dp))
            .padding(horizontal = if (compact) 5.dp else 6.dp),
        Alignment.Center,
    ) {
        Txt(
            "${tier.label} $score/$maxScore",
            size = if (compact) 10.5 else 11,
            color = fg,
            weight = FontWeight.SemiBold,
        )
    }
}

/** Soft Tinted borderless 5-pill check strip shown directly below Entry / Stop / Target in Preview and Expanded. */
@Composable
fun BrktCheckStrip(
    confidence: BrktConfidence?,
    maxSl: Double,
    side: Side? = null,
    pendingSurface: Color = Colors.Surface,
) {
    val checks = confidence?.checks ?: return
    val resolvedSide = side ?: checks.isShort?.let { if (it) Side.SHORT else Side.LONG }
    val lsLabel = when (resolvedSide) {
        Side.SHORT -> "L/S > 1"
        Side.LONG -> "L/S < 1"
        null -> "L/S"
    }
    val items = listOf(
        "Short" to checks.isShort,
        "> 0.5 ATR" to checks.decisiveBreak,
        "SL < ${short(maxSl)}%" to checks.slUncapped,
        "Vol >= $100M" to checks.highLiquidity,
        lsLabel to checks.retailTrapped,
    )
    LimitText(1f) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            Arrangement.spacedBy(5.dp),
        ) {
            for ((label, passed) in items) {
                val bg = when (passed) {
                    true -> SoftGreenBack
                    false -> SoftRedBack
                    null -> pendingSurface
                }
                val textColor = when (passed) {
                    true -> Colors.Green
                    false -> Colors.Red
                    null -> Colors.Muted
                }
                Column(
                    Modifier
                        .weight(1f)
                        .height(38.dp)
                        .background(bg, RoundedCornerShape(8.dp))
                        .padding(horizontal = 3.dp, vertical = 4.dp),
                    Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    Alignment.CenterHorizontally,
                ) {
                    when (passed) {
                        true -> IconView(Icon.Check, 11, Colors.Green, 2.7)
                        false -> IconView(Icon.Cross, 11, Colors.Red, 2.6)
                        null -> Txt("-", size = 10.5, color = Colors.Muted, weight = FontWeight.Bold)
                    }
                    BasicText(
                        label,
                        style = textStyle(
                            size = 9.0,
                            color = textColor,
                            weight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(7.0.sp, 9.0.sp, 0.5.sp),
                    )
                }
            }
        }
    }
}

/** Dedicated 2-pill Brkt3 hard-gate strip (Contract OI 12h >= -5% and Taker flow >= 52%) shown below BrktCheckStrip. */
@Composable
fun Brkt3GateStrip(
    gates: Brkt3Gates?,
    side: Side? = null,
    pendingSurface: Color = Colors.Surface,
) {
    if (gates == null) return
    val oiValue = gates.oiChange12h?.let { String.format(Locale.US, "%+.1f%%", it * 100.0) } ?: "-"
    val takerValue = gates.takerBuyRatio?.let { buyRatio ->
        when (side) {
            Side.SHORT -> "${formatPctShare(1.0 - buyRatio)} S"
            Side.LONG -> "${formatPctShare(buyRatio)} B"
            null -> formatPctShare(buyRatio)
        }
    } ?: "-"
    val pills = listOf(
        Triple("OI 12h (>= -5%)", oiValue, gates.oiPassed),
        Triple("Taker (>= 52%)", takerValue, gates.takerPassed),
    )
    LimitText(1f) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            Arrangement.spacedBy(6.dp),
        ) {
            for ((label, value, passed) in pills) {
                val bg = when (passed) {
                    true -> SoftGreenBack
                    false -> SoftRedBack
                    null -> pendingSurface
                }
                val fg = when (passed) {
                    true -> Colors.Green
                    false -> Colors.Red
                    null -> Colors.Muted
                }
                Row(
                    Modifier
                        .weight(1f)
                        .height(30.dp)
                        .background(bg, RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically,
                ) {
                    BasicText(
                        label,
                        Modifier.weight(1f, fill = false).padding(end = 6.dp),
                        style = textStyle(size = 10.0, color = fg, weight = FontWeight.Medium),
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(7.5.sp, 10.0.sp, 0.5.sp),
                    )
                    Row(Modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                        Txt(value, size = 10.5, color = fg, weight = FontWeight.SemiBold)
                        when (passed) {
                            true -> IconView(Icon.Check, 11, Colors.Green, 2.7)
                            false -> IconView(Icon.Cross, 11, Colors.Red, 2.6)
                            null -> Unit
                        }
                    }
                }
            }
        }
    }
}
