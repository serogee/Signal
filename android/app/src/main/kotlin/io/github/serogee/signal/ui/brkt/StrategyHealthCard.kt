package io.github.serogee.signal.ui.brkt

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.HEALTH_MIN_TRADES
import io.github.serogee.signal.data.HealthStatus
import io.github.serogee.signal.data.HealthWindow
import io.github.serogee.signal.data.StrategyHealthReport
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Txt
import java.util.Locale
import kotlin.math.roundToInt

private val HealthCardBorder = Color(0xFF242B37)
private const val DD_MAX_AXIS = 1.75f

private fun fmtPct1(share: Double): String = String.format(Locale.US, "%.1f%%", share * 100.0)
private fun fmtPct0(share: Double): String = "${(share * 100.0).roundToInt()}%"
private fun fmtSignedR2(value: Double): String = String.format(Locale.US, "%+.2fR", value)
private fun fmt1(value: Double): String = String.format(Locale.US, "%.1f", value)
private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)

private fun fmtHealthPVal(p: Double?): String = when {
    p == null -> "N/A"
    p < 0.001 -> String.format(Locale.US, "%.4f", p)
    p < 0.10 -> String.format(Locale.US, "%.3f", p)
    else -> String.format(Locale.US, "%.2f", p)
}

/**
 * Always-visible Forward Health compliance card rendered on Backtest Results (both Brkt2 and V5),
 * directly below the 2x3 KPI grid and above the Performance card. Never shown on Live Results.
 */
@Composable
fun StrategyHealthCard(
    report: StrategyHealthReport,
    onSelectWindow: (HealthWindow) -> Unit,
    modifier: Modifier = Modifier,
) {
    val yearsTag = "${report.baseline.totalYears}y"
    val (pillBg, pillFg, dotColor) = when (report.status) {
        HealthStatus.NORMAL -> Triple(Colors.GreenBack, Colors.Green, Colors.Green)
        HealthStatus.WATCH -> Triple(Colors.YellowBack, Colors.Yellow, Colors.Yellow)
        HealthStatus.FAILING -> Triple(Colors.RedBack, Colors.Red, Colors.Red)
        HealthStatus.TOO_EARLY -> Triple(Colors.Raised, Colors.Muted, Colors.Faint)
    }
    val (verdictBg, verdictBorder, verdictFg) = when (report.status) {
        HealthStatus.NORMAL -> Triple(Colors.GreenBack.copy(alpha = 0.55f), Colors.Green.copy(alpha = 0.25f), Colors.Text)
        HealthStatus.WATCH -> Triple(Colors.YellowBack.copy(alpha = 0.70f), Colors.Yellow.copy(alpha = 0.32f), Colors.Text)
        HealthStatus.FAILING -> Triple(Colors.RedBack.copy(alpha = 0.72f), Colors.Red.copy(alpha = 0.36f), Colors.Text)
        HealthStatus.TOO_EARLY -> Triple(Colors.Raised, HealthCardBorder, Colors.Muted)
    }
    val ddColor = when {
        report.ddRatio >= 1.5 -> Colors.Red
        report.ddRatio >= 1.0 -> Colors.Yellow
        else -> Colors.Green
    }

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Colors.Surface)
            .border(1.dp, HealthCardBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. Header: Title + window subtitle + status pill.
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Txt("Forward health", size = 12.5, weight = FontWeight.SemiBold)
                Txt(report.subtitle, size = 10.5, color = Colors.Muted)
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(pillBg)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                Arrangement.spacedBy(5.dp),
                Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                Txt(report.status.label, size = 10.5, color = pillFg, weight = FontWeight.SemiBold)
            }
        }

        // 2. Controls row: Since cutoff | Last 100 segmented toggle + trade count.
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            BrktSegmentSwitch(
                labels = listOf(HealthWindow.SINCE_CUTOFF.label, HealthWindow.LAST_100.label),
                selectedIndex = report.window.ordinal,
                trackColor = Colors.Raised,
                thumbColor = Colors.Selected,
                compact = true,
                modifier = Modifier.width(176.dp),
                onSelect = { idx -> onSelectWindow(HealthWindow.entries[idx]) },
            )
            Txt(
                if (report.trades == 1) "1 trade" else "${report.trades} trades",
                size = 11,
                color = Colors.Muted,
            )
        }

        // 3. Top bar: WR vs 95% normal band + BE and Ny BT ticks + micro-legend.
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt("WR vs 95% normal band", size = 11, color = Colors.Muted)
                if (report.trades > 0) {
                    Txt(
                        buildAnnotatedString {
                            withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) {
                                append(fmtPct1(report.winRate))
                            }
                            append(" (${fmtPct0(report.bandLow)} to ${fmtPct0(report.bandHigh)})")
                        },
                        size = 11,
                        color = Colors.Muted,
                    )
                } else {
                    Txt("-", size = 11, color = Colors.Muted, weight = FontWeight.SemiBold)
                }
            }
            WrBandTrack(
                actualWr = report.winRate.takeIf { report.trades > 0 },
                bandLow = report.bandLow,
                bandHigh = report.bandHigh,
                breakEven = report.baseline.breakEven,
                btWr = report.baseline.p0,
                pinColor = pillFg,
            )
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt("0%", size = 9.5, color = Colors.Faint)
                Txt(
                    "BE ${fmtPct1(report.baseline.breakEven)} / $yearsTag BT ${fmtPct1(report.baseline.p0)}",
                    size = 9.5,
                    color = Colors.Faint,
                )
                Txt("100%", size = 9.5, color = Colors.Faint)
            }
            Txt("Dot: actual, Band: 95% expected", size = 9.5, color = Colors.Faint)
        }

        // 4. Three compact metric tiles: Avg Net R, Funding / tr, Signal p-val.
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            val avgColor = when {
                report.trades == 0 -> Colors.Muted
                report.avgNetR > 0.0 -> Colors.Green
                report.avgNetR < 0.0 -> Colors.Red
                else -> Colors.Text
            }
            HealthMetricTile(
                title = "Avg Net R",
                value = if (report.trades == 0) "-" else fmtSignedR2(report.avgNetR),
                valueColor = avgColor,
                sub = "BT ${fmtSignedR2(report.baseline.avgNetR)}",
                modifier = Modifier.weight(1f),
            )
            HealthMetricTile(
                title = "Funding / tr",
                value = if (report.trades == 0) "-" else fmtSignedR2(report.avgFundingR),
                valueColor = when {
                    report.trades == 0 -> Colors.Muted
                    report.fundingDragWarn -> Colors.Yellow
                    else -> Colors.Text
                },
                sub = if (report.trades == 0) "Price -" else "Price ${fmtPct1(report.priceWr)}",
                modifier = Modifier.weight(1f),
            )
            val zSub = report.zScore?.let { String.format(Locale.US, "z %+.2f", it) }
                ?: "${report.trades} / $HEALTH_MIN_TRADES min"
            HealthMetricTile(
                title = "Signal p-val",
                value = fmtHealthPVal(report.pValue),
                valueColor = when {
                    report.pValue == null -> Colors.Muted
                    report.pValue < 0.01 -> Colors.Red
                    report.pValue < 0.05 -> Colors.Yellow
                    else -> Colors.Text
                },
                sub = zSub,
                modifier = Modifier.weight(1f),
            )
        }

        // 5. Bottom bar: Drawdown vs Ny max (0x to 1.75x with 1.0x Watch and 1.5x Fail marks).
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt("Drawdown vs $yearsTag max", size = 10.5, color = Colors.Muted)
                Txt(
                    buildAnnotatedString {
                        withStyle(SpanStyle(Colors.Text, fontWeight = FontWeight.SemiBold)) {
                            append("${fmt1(report.windowDd)}R")
                        }
                        append(" / ${fmt1(report.baseline.maxDd)}R (${fmt2(report.ddRatio)}x)")
                    },
                    size = 10.5,
                    color = Colors.Muted,
                )
            }
            DrawdownRatioTrack(
                ratio = report.ddRatio.toFloat(),
                fillColor = ddColor,
            )
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt("0x", size = 9.5, color = Colors.Faint)
                Txt("1.0x Watch", size = 9.5, color = Colors.Faint)
                Txt("1.5x Fail", size = 9.5, color = Colors.Faint)
            }
        }

        // 6. Plain-English verdict callout box.
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(verdictBg)
                .border(1.dp, verdictBorder, RoundedCornerShape(8.dp))
                .padding(horizontal = 9.dp, vertical = 7.dp),
        ) {
            Txt(report.verdict, size = 11, color = verdictFg, lineHeight = 1.38, maxLines = 4)
        }
    }
}

@Composable
private fun HealthMetricTile(
    title: String,
    value: String,
    valueColor: Color,
    sub: String,
    modifier: Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Colors.Raised)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Txt(title, size = 10, color = Colors.Muted)
        Txt(value, size = 12, color = valueColor, weight = FontWeight.SemiBold)
        Txt(sub, size = 9.5, color = Colors.Faint)
    }
}

@Composable
private fun WrBandTrack(
    actualWr: Double?,
    bandLow: Double,
    bandHigh: Double,
    breakEven: Double,
    btWr: Double,
    pinColor: Color,
) {
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        val w = size.width
        val cy = size.height / 2f
        val trackH = 6.dp.toPx()
        val bandH = 8.dp.toPx()
        val rTrack = CornerRadius(trackH / 2f)
        val rBand = CornerRadius(bandH / 2f)

        drawRoundRect(
            color = Colors.Raised,
            topLeft = Offset(0f, cy - trackH / 2f),
            size = Size(w, trackH),
            cornerRadius = rTrack,
        )

        val loX = (bandLow.toFloat().coerceIn(0f, 1f)) * w
        val hiX = (bandHigh.toFloat().coerceIn(0f, 1f)) * w
        if (hiX > loX) {
            drawRoundRect(
                color = Colors.Green.copy(alpha = 0.26f),
                topLeft = Offset(loX, cy - bandH / 2f),
                size = Size(hiX - loX, bandH),
                cornerRadius = rBand,
            )
            drawRoundRect(
                color = Colors.Green.copy(alpha = 0.48f),
                topLeft = Offset(loX, cy - bandH / 2f),
                size = Size(hiX - loX, bandH),
                cornerRadius = rBand,
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        val tickW = 2.dp.toPx()
        val beX = (breakEven.toFloat().coerceIn(0f, 1f)) * w
        drawLine(
            color = Colors.Muted,
            start = Offset(beX, 1.dp.toPx()),
            end = Offset(beX, size.height - 1.dp.toPx()),
            strokeWidth = tickW,
        )
        val btX = (btWr.toFloat().coerceIn(0f, 1f)) * w
        drawLine(
            color = Colors.Text.copy(alpha = 0.85f),
            start = Offset(btX, 1.dp.toPx()),
            end = Offset(btX, size.height - 1.dp.toPx()),
            strokeWidth = tickW,
        )

        if (actualWr != null) {
            val pinR = 5.5.dp.toPx()
            val px = (actualWr.toFloat().coerceIn(0.02f, 0.98f)) * w
            drawCircle(color = Colors.Surface, radius = pinR + 1.5.dp.toPx(), center = Offset(px, cy))
            drawCircle(color = pinColor, radius = pinR, center = Offset(px, cy))
        }
    }
}

@Composable
private fun DrawdownRatioTrack(
    ratio: Float,
    fillColor: Color,
) {
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val w = size.width
        val cy = size.height / 2f
        val trackH = 6.dp.toPx()
        val radius = CornerRadius(trackH / 2f)

        drawRoundRect(
            color = Colors.Raised,
            topLeft = Offset(0f, cy - trackH / 2f),
            size = Size(w, trackH),
            cornerRadius = radius,
        )
        val fillFrac = (ratio / DD_MAX_AXIS).coerceIn(0f, 1f)
        if (fillFrac > 0f) {
            drawRoundRect(
                color = fillColor,
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size((w * fillFrac).coerceAtLeast(trackH), trackH),
                cornerRadius = radius,
            )
        }
        val markW = 1.5.dp.toPx()
        val watchX = (1.0f / DD_MAX_AXIS) * w
        val failX = (1.5f / DD_MAX_AXIS) * w
        drawLine(Colors.Yellow, Offset(watchX, 1.dp.toPx()), Offset(watchX, size.height - 1.dp.toPx()), markW)
        drawLine(Colors.Red, Offset(failX, 1.dp.toPx()), Offset(failX, size.height - 1.dp.toPx()), markW)
    }
}
