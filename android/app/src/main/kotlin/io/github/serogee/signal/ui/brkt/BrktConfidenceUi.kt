package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import io.github.serogee.signal.data.BrktConfidence
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.ui.LimitText
import io.github.serogee.signal.ui.settings.short
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle

internal fun tierColors(tier: BrktConfidenceTier): Pair<Color, Color> = when (tier) {
    BrktConfidenceTier.HIGH -> Colors.Green to Colors.GreenBack
    BrktConfidenceTier.MED -> Colors.Yellow to Colors.YellowBack
    BrktConfidenceTier.LOW -> Colors.Muted to Colors.Raised
}

/** Compact n/4 confidence tier badge (High 3/4, Med 2/4, Low 1/4). */
@Composable
fun BrktTierBadge(tier: BrktConfidenceTier, score: Int, compact: Boolean = false) {
    val (fg, bg) = tierColors(tier)
    Box(
        Modifier
            .height(if (compact) 16.dp else 18.dp)
            .background(bg, RoundedCornerShape(4.dp))
            .padding(horizontal = if (compact) 5.dp else 6.dp),
        Alignment.Center,
    ) {
        Txt(
            "${tier.label} $score/4",
            size = if (compact) 10.5 else 11,
            color = fg,
            weight = FontWeight.SemiBold,
        )
    }
}

/** Option B compact 4-pill check strip shown directly below Entry / Stop / Target in Preview and Expanded. */
@Composable
fun BrktCheckStrip(confidence: BrktConfidence?, maxSl: Double) {
    val checks = confidence?.checks ?: return
    val items = listOf(
        "Short" to checks.isShort,
        "> 0.5 ATR" to checks.decisiveBreak,
        "SL < ${short(maxSl)}%" to checks.slUncapped,
        "Vol >= $100M" to checks.highLiquidity,
    )
    LimitText(1f) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            Arrangement.spacedBy(6.dp),
        ) {
            for ((label, passed) in items) {
                val bg = when (passed) {
                    true -> Colors.GreenBack
                    false -> Colors.RedBack
                    null -> Colors.Raised
                }
                val borderColor = when (passed) {
                    true -> Colors.Green.copy(alpha = 0.32f)
                    false -> Colors.Red.copy(alpha = 0.45f)
                    null -> Colors.Line
                }
                val textColor = when (passed) {
                    true -> Colors.Text
                    false -> Colors.Red
                    null -> Colors.Muted
                }
                Row(
                    Modifier
                        .weight(1f)
                        .height(26.dp)
                        .background(bg, RoundedCornerShape(7.dp))
                        .border(1.dp, borderColor, RoundedCornerShape(7.dp))
                        .padding(horizontal = 3.dp),
                    Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                    Alignment.CenterVertically,
                ) {
                    when (passed) {
                        true -> IconView(Icon.Check, 11, Colors.Green, 2.7)
                        false -> IconView(Icon.Cross, 11, Colors.Red, 2.6)
                        null -> Txt("-", size = 10, color = Colors.Muted, weight = FontWeight.Medium)
                    }
                    BasicText(
                        label,
                        style = textStyle(
                            size = 10,
                            color = textColor,
                            weight = if (passed == true) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(7.5.sp, 10.sp, 0.5.sp),
                    )
                }
            }
        }
    }
}
