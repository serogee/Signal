package io.github.serogee.signal.ui.scan

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.Kind
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.RescanState
import io.github.serogee.signal.data.Scan
import io.github.serogee.signal.data.ScannedCoin
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.BackBar
import io.github.serogee.signal.ui.IconButton
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.StrategyTitleBar
import io.github.serogee.signal.ui.millions
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import kotlin.math.abs

// What the server looks for in a volume spike.
const val SPIKE = 3.0
const val CALM = 0.08

fun ratio(value: Double) = signed(value, 1, plus = false) + "×"

/** 3.1%, but 21% from 10% up. */
fun move(change: Double) = abs(change).let { percent(it, if (it < 0.0995) 1 else 0, plus = false) }

@Composable
fun ScanScreen(
    scan: Read<Scan>?,
    rescan: RescanState,
    onAdd: () -> Unit,
    onScan: () -> Unit,
    onOpen: (Yesterday) -> Unit,
    strategy: Strategy? = null,
    strategyActive: Boolean = true,
    onSwitchStrategy: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) =
    Column(Modifier.fillMaxSize()) {
        if (onBack != null) {
            BackBar("Daily scan", onBack) {
                Row(Modifier.offset(x = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ScanButton(rescan, onScan)
                    IconButton(Icon.Plus, "Add coin", onAdd, stroke = 1.9)
                }
            }
        } else {
            StrategyTitleBar("Scan", strategy, active = strategyActive, onSwitch = onSwitchStrategy) {
                Row(Modifier.offset(x = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ScanButton(rescan, onScan)
                    IconButton(Icon.Plus, "Add coin", onAdd, stroke = 1.9)
                }
            }
        }
        val value = scan?.value
        if (value != null) ScanList(value, onOpen) else if (scan != null) Message("No scan yet", "Start the server")
    }

/** The button shows how far the scan is, with a few words to its left. */
@Composable
private fun ScanButton(state: RescanState, onScan: () -> Unit) {
    when (state) {
        is RescanState.Scanning -> Txt(percent(state.share.toDouble(), 0, plus = false), size = 12, color = Colors.Muted)
        is RescanState.Failed -> Txt(
            state.reason,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            12,
            Colors.Red,
        )
        else -> {}
    }
    when (state) {
        RescanState.Asking -> {
            val turn = turning()
            Ring("Asking the server", Colors.Muted, { turn.value }, { 0.25f })
        }
        is RescanState.Scanning -> {
            val share = animateFloatAsState(state.share, tween(500, easing = LinearEasing), label = "share")
            Ring("Scanning", Colors.Green, { 0f }, { share.value })
        }
        RescanState.Done -> Box(Modifier.size(44.dp), Alignment.Center) {
            IconView(Icon.Check, 22, Colors.Green, 2.2, label = "List updated")
        }
        else -> {
            val color = if (state is RescanState.Failed) Colors.Red else Colors.Text
            IconButton(Icon.Refresh, "Scan again", onScan, color = color, stroke = 1.9)
        }
    }
}

/** A circle with [share] of it in [color], from the top. */
@Composable
private fun Ring(label: String, color: Color, turn: () -> Float, share: () -> Float) = Box(
    Modifier
        .size(44.dp)
        .semantics { contentDescription = label }
        .drawBehind {
            val stroke = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round)
            val ring = Size(17.4.dp.toPx(), 17.4.dp.toPx())
            val corner = center - Offset(ring.width / 2, ring.height / 2)
            drawArc(Colors.Tag, 0f, 360f, false, corner, ring, style = stroke)
            if (share() > 0) drawArc(color, turn() - 90, share() * 360, false, corner, ring, style = stroke)
        },
)

@Composable
private fun turning() = rememberInfiniteTransition("asking")
    .animateFloat(0f, 360f, infiniteRepeatable(tween(1_000, easing = LinearEasing)), "turn")

@Composable
private fun ScanList(scan: Scan, onOpen: (Yesterday) -> Unit) {
    val bySymbol = remember(scan) { scan.coins.associateBy { it.symbol } }
    fun picked(kind: Kind) = scan.picked.filter { it.kind == kind }.mapNotNull { bySymbol[it.symbol] }
    val rest = remember(scan) {
        val names = scan.picked.map { it.symbol }.toSet()
        scan.coins.filter { it.symbol !in names }.sortedByDescending { it.swing }
    }
    val open = { coin: ScannedCoin -> onOpen(scan.yesterday(coin)) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp)) {
        item { Funnel(scan) }
        section("Top volatility", picked(Kind.VOLATILE), head = true) { Row(it, open, swingOn = true) }
        section("Top volume spike", picked(Kind.SPIKE)) { Row(it, open) }
        section("Not picked", rest) { Row(it, open, picked = false) }
    }
}

private fun LazyListScope.section(
    title: String,
    coins: List<ScannedCoin>,
    head: Boolean = false,
    row: @Composable (ScannedCoin) -> Unit,
) {
    if (coins.isEmpty()) return
    item {
        Column(Modifier.padding(top = 22.dp, bottom = if (head) 10.dp else 2.dp)) {
            Txt(title, Modifier.semantics { heading() }, 13, weight = FontWeight.SemiBold)
        }
        if (head) Head()
    }
    items(coins, { it.symbol }) { row(it) }
}

/** How many coins are left after each step. */
@Composable
private fun Funnel(scan: Scan) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Colors.Surface, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Stage(scan.total, "Coins", Colors.Text)
        Box(Modifier.weight(1f).height(1.dp).background(Colors.Tag))
        Stage(scan.coins.size, "Over $20M", Colors.Text)
        Box(Modifier.weight(1f).height(1.dp).background(Colors.Tag))
        Stage(scan.picked.size, "Picked", Colors.Green)
    }
}

@Composable
private fun Stage(count: Int, name: String, color: Color) = Column(verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
    Txt("$count", size = 17, color = color, weight = FontWeight.SemiBold)
    Txt(name, size = 12, color = Colors.Muted)
}

/** The right edges of the numbers are 20%, 20%, 18%, and 18% of the row apart. The coin gets all that is left. */
private val COLUMNS = listOf(46.dp, 64.dp, 57.dp, 61.dp)

@Composable
private fun Head() = Row(Modifier.fillMaxWidth().padding(bottom = 5.dp)) {
    Txt("Coin", Modifier.weight(1f), 12, Colors.Muted)
    listOf("Volume", "vs usual", "Move", "Swing").forEachIndexed { i, name ->
        Txt(name, Modifier.width(COLUMNS[i]), 12, Colors.Muted, align = TextAlign.End)
    }
}

/** The numbers that count for the strategy are green. */
@Composable
private fun Row(coin: ScannedCoin, onOpen: (ScannedCoin) -> Unit, picked: Boolean = true, swingOn: Boolean = false) =
    Row(Modifier.fillMaxWidth().height(44.dp).press { onOpen(coin) }, verticalAlignment = Alignment.CenterVertically) {
        Txt(
            symbolText(coin.symbol),
            Modifier.weight(1f),
            color = if (picked) Colors.Text else Colors.Muted,
            weight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
        )
        Number(millions(coin.volume), COLUMNS[0], false)
        Number(ratio(coin.volumeRatio), COLUMNS[1], coin.volumeRatio >= SPIKE)
        Number(move(coin.change), COLUMNS[2], abs(coin.change) < CALM)
        Number(percent(coin.swing, 0, plus = false), COLUMNS[3], swingOn)
    }

@Composable
private fun Number(text: String, width: Dp, on: Boolean) = Txt(
    text,
    Modifier.width(width),
    color = if (on) Colors.Green else Colors.Muted,
    weight = if (on) FontWeight.SemiBold else FontWeight.Normal,
    align = TextAlign.End,
)
