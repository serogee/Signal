package io.github.serogee.signal.ui.brkt

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BRKT_TIER_BACKTEST
import io.github.serogee.signal.data.BrktClosedTrade
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktPeriod
import io.github.serogee.signal.data.BrktResults
import io.github.serogee.signal.data.BrktTierBreakdown
import io.github.serogee.signal.data.BrktWinRange
import io.github.serogee.signal.data.Count
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.wilson95
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.StrategyTitleBar
import io.github.serogee.signal.ui.dayOf
import io.github.serogee.signal.ui.lineBelow
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.settings.short
import io.github.serogee.signal.ui.shortTime
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import io.github.serogee.signal.ui.timeOf
import kotlin.math.abs

enum class BrktSpan(val of: (BrktResults) -> BrktPeriod) {
    Day({ it.day }),
    Week({ it.week }),
    Month({ it.month }),
    All({ it.all }),
}

private const val FEW_TRADES = 20
private const val MIN_RANGE_TRADES = 5
private const val CURVE_ROOM = 0.375f

private data class WinVerdict(
    val badge: String,
    val detail: String,
    val fg: Color,
    val bg: Color,
)

private fun winVerdictOf(won: Int, trades: Int, breakEven: Double): Pair<BrktWinRange, WinVerdict> {
    val range = wilson95(won, trades)
    val beLabel = wholePct(breakEven)
    val verdict = when {
        trades < FEW_TRADES -> WinVerdict("Too few", "Need more trades", Colors.Muted, Colors.Raised)
        range.low >= breakEven -> WinVerdict("Above $beLabel", "Confirmed above BE", Colors.Green, Colors.GreenBack)
        range.high < breakEven -> WinVerdict("Below $beLabel", "Confirmed below BE", Colors.Red, Colors.RedBack)
        else -> WinVerdict("Settling", "Still crosses $beLabel", Colors.Yellow, Colors.YellowBack)
    }
    return range to verdict
}

private val Count.rate get() = if (trades == 0) 0.0 else won.toDouble() / trades
private val BrktPeriod.total get() = Count(won, trades)

private fun inR(value: Double, digits: Int = 1) = signed(value, digits) + "R"
private fun signColor(value: Double) = if (value < 0) Colors.Red else Colors.Green
private fun wholePct(share: Double) = percent(share, 0, plus = false)

private fun money(value: Double, plus: Boolean = true): String =
    signed(value, 2, plus).let { if (it[0].isDigit()) "$$it" else "${it[0]}$${it.drop(1)}" }

/** Isolated Brkt Results screen matching the approved preview with Avg stop, 34% break-even, and trade SL%. */
@Composable
fun BrktResultsScreen(
    results: Read<BrktResults>?,
    now: Long,
    start: BrktSpan = BrktSpan.Month,
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
) = Column(Modifier.fillMaxSize()) {
    var span by rememberSaveable { mutableStateOf(start) }
    val value = results?.value
    StrategyTitleBar("Results", Strategy.BRKT, active = strategyActive, onSwitch = onSwitchStrategy) {
        if (value != null) {
            Txt(
                "1h, ${short(value.atrMult)}x ATR (${value.minConfidence.filterLabel})",
                size = 12,
                color = Colors.Muted,
            )
        }
    }
    if (value == null) {
        if (results != null) Message("No Brkt results yet", "Start the server")
        return@Column
    }
    val period = span.of(value)
    val hasLiveTiers = value.allByTier.totalTrades > 0
    var showLiveTiers by rememberSaveable(hasLiveTiers) { mutableStateOf(hasLiveTiers) }
    val customRef = value.backtest == null
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp)) {
        item { BrktSpanPicker(span) { span = it } }
        if (period.trades == 0) {
            item {
                Column(Modifier.padding(top = 18.dp, bottom = 14.dp), Arrangement.spacedBy(18.dp)) {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (hasLiveTiers) {
                            Txt("No active trades yet", size = 15, weight = FontWeight.SemiBold)
                            Txt("Shadow logged trades appear in the 365d tier audit below", size = 12, color = Colors.Muted)
                        } else {
                            Txt("No trades yet", size = 15, weight = FontWeight.SemiBold)
                            Txt("Waiting for 1h breakout closes", size = 12, color = Colors.Muted)
                        }
                    }
                    BrktConfidenceAudit(
                        tiers = value.allByTier,
                        minConfidence = value.minConfidence,
                        breakEven = value.breakEven,
                        showLive = showLiveTiers,
                        customRef = customRef,
                        onToggleLive = { showLiveTiers = it },
                    )
                }
            }
            return@LazyColumn
        }
        item {
            Column(Modifier.padding(top = 12.dp, bottom = 14.dp), Arrangement.spacedBy(14.dp)) {
                BrktTotals(period, value.breakEven)
                BrktBreakEven(value, period)
                BrktCurve(period, span, now)
                Row(Modifier, Arrangement.spacedBy(8.dp)) {
                    val avgStop = period.avgStopPct?.let(::formatPctShare) ?: "-"
                    BrktTile("Avg stop", avgStop, Modifier.weight(1f))
                    BrktTile("Losing streak", "${period.losingStreak}", Modifier.weight(1f))
                    BrktTile("Deepest drop", inR(period.deepestDrop), Modifier.weight(1f))
                }
                BrktConfidenceAudit(
                    tiers = value.allByTier,
                    minConfidence = value.minConfidence,
                    breakEven = value.breakEven,
                    showLive = showLiveTiers,
                    customRef = customRef,
                    onToggleLive = { showLiveTiers = it },
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
                Column {
                    BrktSplit("Shorts", period.shorts, value.breakEven)
                    BrktSplit("Longs", period.longs, value.breakEven)
                    BrktSplit("Top volatility", period.volatile, value.breakEven)
                    BrktSplit("Top volume spike", period.spike, value.breakEven)
                    BrktSplit("Watched coins", period.watched, value.breakEven)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).lineBelow())
        }
        items(period.recent) { BrktTradeRow(it, now) }
    }
}

@Composable
private fun BrktSpanPicker(current: BrktSpan, onPick: (BrktSpan) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Colors.Surface, RoundedCornerShape(8.dp))) {
        for (span in BrktSpan.entries) {
            val on = span == current
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .semantics { selected = on }
                    .press(role = Role.Tab) { onPick(span) }
                    .padding(4.dp)
                    .background(if (on) Colors.Selected else Color.Transparent, RoundedCornerShape(6.dp)),
                Alignment.Center,
            ) { Txt(span.name, size = 13, color = if (on) Colors.Text else Colors.Muted, weight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun BrktTotals(period: BrktPeriod, breakEven: Double) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        val (_, verdict) = winVerdictOf(period.won, period.trades, breakEven)
        Column {
            Txt("Win rate", size = 12, color = Colors.Muted)
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                BigText(wholePct(period.total.rate), Colors.Text)
                Box(
                    Modifier
                        .background(verdict.bg, RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    Alignment.Center,
                ) { Txt(verdict.badge, size = 11, color = verdict.fg, weight = FontWeight.SemiBold) }
            }
            val hint = if (period.trades < FEW_TRADES) ", too few to judge" else ""
            Txt("${period.won} of ${period.trades} won$hint", size = 12, color = Colors.Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Txt("After fees", size = 12, color = Colors.Muted)
            BigText(inR(period.r), signColor(period.r))
            val risk = period.risk?.let { " (1R = ${money(it, plus = false)})" }.orEmpty()
            Txt(money(period.dollars) + risk, size = 12, color = Colors.Muted)
        }
    }

@Composable
private fun BigText(text: String, color: Color) =
    Txt(text, Modifier.height(31.dp).wrapContentHeight(unbounded = true), 26, color, FontWeight.SemiBold)

@Composable
private fun BrktBreakEven(results: BrktResults, period: BrktPeriod) = Column {
    val (range, verdict) = winVerdictOf(period.won, period.trades, results.breakEven)
    val showRange = period.trades >= MIN_RANGE_TRADES
    RateBar(
        count = period.total,
        breakEven = results.breakEven,
        modifier = Modifier.fillMaxWidth().height(8.dp),
        mark = true,
        range = range.takeIf { showRange },
        rangeColor = verdict.fg,
    )
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Txt(
            buildAnnotatedString {
                append("True range (95%) ")
                withStyle(SpanStyle(verdict.fg, fontWeight = FontWeight.SemiBold)) {
                    append(if (showRange) "${wholePct(range.low)} to ${wholePct(range.high)}" else "not enough trades")
                }
            },
            size = 12,
            color = Colors.Muted,
        )
        Txt(verdict.detail, size = 11.5, color = verdict.fg, weight = FontWeight.Medium)
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) {
        Txt(namedValue("Break-even", wholePct(results.breakEven)), size = 12, color = Colors.Muted)
        if (results.backtest != null) {
            Txt(namedValue("Backtest", wholePct(results.backtest)), size = 12, color = Colors.Muted)
        }
    }
}

private fun namedValue(name: String, value: String): AnnotatedString = buildAnnotatedString {
    append("$name ")
    withStyle(SpanStyle(Colors.Text)) { append(value) }
}

@Composable
private fun RateBar(
    count: Count,
    breakEven: Double,
    modifier: Modifier,
    mark: Boolean = false,
    range: BrktWinRange? = null,
    rangeColor: Color = Colors.Muted,
) {
    Box(
        modifier.drawBehind {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(Colors.Raised, cornerRadius = round)
            val color = if (count.rate >= breakEven) Colors.Green else Colors.Red
            val width = size.width * count.rate.toFloat()
            if (width > 0) drawRoundRect(color, size = Size(width, size.height), cornerRadius = round)
            if (range != null) {
                val loX = size.width * range.low.toFloat()
                val hiX = size.width * range.high.toFloat()
                val capW = 2.dp.toPx()
                val bandW = (hiX - loX).coerceAtLeast(capW * 1.5f)
                val bandTop = -3.dp.toPx()
                val bandH = size.height + 6.dp.toPx()
                drawRoundRect(
                    rangeColor.copy(alpha = 0.24f),
                    Offset(loX, bandTop),
                    Size(bandW, bandH),
                    CornerRadius(3.dp.toPx()),
                )
                drawRect(rangeColor, Offset(loX, bandTop), Size(capW, bandH))
                drawRect(rangeColor, Offset((loX + bandW - capW).coerceAtLeast(loX), bandTop), Size(capW, bandH))
            }
            if (mark) {
                val x = size.width * breakEven.toFloat()
                drawRect(Colors.Text, Offset(x, -5.dp.toPx()), Size(2.dp.toPx(), size.height + 10.dp.toPx()))
            }
        },
    )
}

@Composable
private fun BrktCurve(period: BrktPeriod, span: BrktSpan, now: Long) = Column {
    val measurer = rememberTextMeasurer()
    val total = inR(period.r)
    val color = signColor(period.r)
    Box(
        Modifier
            .fillMaxWidth()
            .height(112.dp)
            .semantics { contentDescription = "Running total, ending at $total" }
            .drawBehind {
                val values = listOf(0f) + period.curve
                val high = values.max() + CURVE_ROOM
                val low = values.min() - CURVE_ROOM
                val right = size.width - 46.dp.toPx()
                fun y(value: Float) = (high - value) / (high - low) * size.height
                val line = Path()
                values.forEachIndexed { i, value ->
                    val x = right * i / (values.size - 1)
                    if (i == 0) line.moveTo(x, y(value)) else line.lineTo(x, y(value))
                }
                val area = Path().apply {
                    addPath(line)
                    lineTo(right, y(0f))
                    lineTo(0f, y(0f))
                    close()
                }
                drawPath(area, color, alpha = 0.12f)
                val dashes = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                drawLine(Color(0xFF3A404C), Offset(0f, y(0f)), Offset(right, y(0f)), 1.dp.toPx(), pathEffect = dashes)
                drawPath(line, color, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
                val end = y(values.last())
                drawCircle(color, 3.5.dp.toPx(), Offset(right, end))
                fun label(text: String, y: Float, color: Color, weight: FontWeight) {
                    val layout = measurer.measure(text, textStyle(11, color, weight))
                    drawText(layout, topLeft = Offset(size.width - layout.size.width, y - layout.size.height / 2f))
                }
                label("0R", y(0f), Colors.Muted, FontWeight.Normal)
                if (abs(end - y(0f)) > 14.dp.toPx()) label(total, end, color, FontWeight.SemiBold)
            },
    )
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, end = 46.dp), Arrangement.SpaceBetween) {
        Txt(if (span == BrktSpan.Day) shortTime(period.from) else dayOf(period.from, now), size = 11, color = Colors.Muted)
        Txt(if (span == BrktSpan.Day) "Now" else "Today", size = 11, color = Colors.Muted)
    }
}

@Composable
private fun BrktTile(name: String, value: String, modifier: Modifier) {
    Column(
        modifier.background(Colors.Surface, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Txt(name, size = 12, color = Colors.Muted)
        Txt(value, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun BrktConfidenceAudit(
    tiers: BrktTierBreakdown,
    minConfidence: BrktConfidenceTier,
    breakEven: Double,
    showLive: Boolean,
    customRef: Boolean,
    onToggleLive: (Boolean) -> Unit,
) = Column {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Txt("By confidence", size = 12, color = Colors.Text, weight = FontWeight.SemiBold)
        BrktSlidingSwitch(
            firstLabel = "Live",
            secondLabel = "Backtest",
            selectedSecond = !showLive,
            palette = brktPanelPalette(1f),
            compact = true,
            tapAnywhereFlips = true,
            modifier = Modifier.width(136.dp),
            onSelectSecond = { onToggleLive(!it) },
        )
    }
    AnimatedContent(
        targetState = showLive,
        transitionSpec = {
            val enter = slideInVertically(tween(200, easing = BrktEase)) { it / 4 } + fadeIn(tween(180))
            val exit = fadeOut(tween(120))
            (enter togetherWith exit).using(SizeTransform(clip = false))
        },
        label = "resultsTierSwap",
    ) { liveMode ->
        val rows = if (liveMode) {
            listOf(
                Triple("High (3-4/4)", Count(tiers.high.won, tiers.high.trades), BrktConfidenceTier.HIGH),
                Triple("Med (2/4)", Count(tiers.med.won, tiers.med.trades), BrktConfidenceTier.MED),
                Triple("Low (0-1/4)", Count(tiers.low.won, tiers.low.trades), BrktConfidenceTier.LOW),
            )
        } else {
            BRKT_TIER_BACKTEST.map { Triple(it.title, Count(it.won, it.trades), it.tier) }
        }
        val sourceLabel = when {
            liveMode -> "365d all tiers"
            customRef -> "Default 3+0, 3x ATR, 2R ref"
            else -> "Binance 2021 to 2026 (3+0)"
        }
        Column {
            for ((name, count, tier) in rows) {
                val active = tier.meets(minConfidence)
                val tone = if (active) Colors.Text else Colors.Muted
                BrktSplit(name, count, breakEven, nameColor = tone, rateColor = tone)
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Txt(sourceLabel, size = 11.5, color = Colors.Muted)
                Txt("Break-even ${wholePct(breakEven)}", size = 11.5, color = Colors.Muted)
            }
        }
    }
}

@Composable
private fun BrktSplit(
    name: String,
    count: Count,
    breakEven: Double,
    nameColor: Color = Colors.Text,
    rateColor: Color = Colors.Text,
) {
    Row(Modifier.fillMaxWidth().height(30.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Txt(name, Modifier.width(104.dp), 13, color = nameColor)
        RateBar(count, breakEven, Modifier.weight(1f).height(6.dp))
        Txt("${count.won}/${count.trades}", Modifier.width(62.dp), 13, Colors.Muted, align = TextAlign.End)
        val rate = if (count.trades == 0) "-" else wholePct(count.rate)
        Txt(rate, Modifier.width(38.dp), 13, color = rateColor, weight = FontWeight.SemiBold, align = TextAlign.End)
    }
}

@Composable
private fun BrktTradeRow(trade: BrktClosedTrade, now: Long) {
    Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (trade.won) IconView(Icon.Check, 18, Colors.Green, 2.6, label = "Won")
        else IconView(Icon.Cross, 18, Colors.Red, 3, label = "Lost")
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Txt(symbolText(trade.symbol), weight = FontWeight.SemiBold)
                SideTag(trade.side)
                if (trade.confidenceTier != null && trade.confidenceScore != null) {
                    BrktTierBadge(trade.confidenceTier, trade.confidenceScore, compact = true)
                }
            }
            Txt("${formatPctShare(trade.slPct)} SL", size = 12, color = Colors.Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Txt(inR(trade.r, 2), color = if (trade.won) Colors.Green else Colors.Red, weight = FontWeight.SemiBold)
            Txt("${dayOf(trade.time, now)}, ${timeOf(trade.time)}", size = 12, color = Colors.Muted)
        }
    }
}
