package io.github.serogee.signal.ui.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.MAX_WATCHED
import io.github.serogee.signal.data.Scan
import io.github.serogee.signal.data.Ticker
import io.github.serogee.signal.ui.BackBar
import io.github.serogee.signal.ui.Message
import io.github.serogee.signal.ui.millions
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.settings.lineBelow
import io.github.serogee.signal.ui.shortName
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import kotlinx.coroutines.delay
import kotlin.math.abs

/** The first two use yesterday's numbers from the server, and the others the last 24 hours from Binance. */
enum class Sort(val title: String, val isNext: Boolean) {
    Volatility("Volatility", true),
    Spike("Spike", true),
    Change("Change", false),
    Volume("Volume", false),
}

/** A coin of the list. The numbers are null for a coin that the scan left out. */
data class Choice(
    val symbol: String,
    val isToday: Boolean,
    val volume: Double? = null,
    val change: Double? = null,
    val swing: Double? = null,
    val volumeRatio: Double? = null,
)

/**
 * The coins in the order of [sort]. "Next in line" leaves out today's coins, and for Spike also the coins that moved too
 * much. A search looks through every coin of Binance instead.
 */
fun choices(scan: Scan, tickers: List<Ticker>, sort: Sort, rising: Boolean, search: String): List<Choice> {
    val today = scan.picked.map { it.symbol }.toSet()
    val words = search.uppercase().filter { it.isLetterOrDigit() || it == '.' }
    val known = if (sort.isNext) {
        scan.coins.map { Choice(it.symbol, it.symbol in today, it.volume, it.change, it.swing, it.volumeRatio) }
    } else {
        val symbols = scan.symbols.toSet()
        tickers.filter { it.symbol in symbols }.map { Choice(it.symbol, it.symbol in today, it.volume, it.change) }
    }
    val value: (Choice) -> Double = {
        when (sort) {
            Sort.Volatility -> it.swing
            Sort.Spike -> it.volumeRatio
            Sort.Change -> it.change
            Sort.Volume -> it.volume
        } ?: 0.0
    }
    val sorted = if (rising) known.sortedBy(value) else known.sortedByDescending(value)
    if (words.isEmpty() || words.startsWith(AFTER_NAME.take(4))) {
        return if (!sort.isNext) sorted
        else sorted.filter { !it.isToday && (sort != Sort.Spike || abs(it.change ?: 0.0) < CALM) }
    }
    val names = known.map { it.symbol }.toSet()
    val others = scan.symbols.filter { it !in names }.sorted().map { Choice(it, it in today) }
    return (sorted + others).filter { isFound(it.symbol, words) }
}

/** What follows the name of every coin. */
private const val AFTER_NAME = "USDT.P"

/** The text can go on after the name, so that a coin stays in the list while its whole symbol is typed. */
private fun isFound(symbol: String, words: String): Boolean {
    val name = shortName(symbol)
    return (name + AFTER_NAME).indexOf(words) in name.indices
}

/** [load] reads the last 24 hours, and gives null when Binance did not answer. */
@Composable
fun AddCoinScreen(
    scan: Scan?,
    watched: List<String>,
    load: suspend () -> List<Ticker>?,
    onToggle: (String) -> Unit,
    onBack: () -> Unit,
) = Column(Modifier.fillMaxSize().imePadding()) {
    BackBar("Add coin", onBack) { Txt("${watched.size} of $MAX_WATCHED", size = 12, color = Colors.Muted) }
    var search by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(Sort.Volatility) }
    var rising by rememberSaveable { mutableStateOf(false) }
    var tickers by remember { mutableStateOf<List<Ticker>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (tickers == null) {
            tickers = load()
            failed = tickers == null
            if (failed) delay(10_000)
        }
    }
    Column(Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp)) {
        SearchBox(search) { search = it }
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(16.dp)) {
            fun pick(next: Sort) {
                rising = next == Sort.Change && sort == next && !rising
                sort = next
            }
            SortGroup("Next in line", Sort.entries.filter { it.isNext }, sort, rising, ::pick)
            SortGroup("Last 24h", Sort.entries.filterNot { it.isNext }, sort, rising, ::pick)
        }
    }
    if (scan == null) return@Column Message("No scan yet", "Start the server")
    if (!sort.isNext && tickers == null) {
        if (failed) Message("Binance did not answer", "Check the internet")
        return@Column
    }
    val list = remember(scan, tickers, sort, rising, search) {
        choices(scan, tickers.orEmpty(), sort, rising, search)
    }
    if (list.isEmpty()) return@Column Message("No coin found")
    val place = rememberLazyListState()
    LaunchedEffect(sort, rising, search) { place.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), place, PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 16.dp)) {
        itemsIndexed(list, { _, it -> it.symbol }) { index, coin ->
            ChoiceRow(index + 1, coin, sort, coin.symbol in watched) { onToggle(coin.symbol) }
        }
    }
}

@Composable
private fun SearchBox(text: String, onChange: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(Colors.Raised, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        IconView(Icon.Scan, 18, Colors.Muted, 1.9)
        BasicTextField(
            text,
            onChange,
            Modifier.weight(1f).semantics { contentDescription = "Search coins" },
            textStyle = textStyle(),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Search,
            ),
            singleLine = true,
            cursorBrush = SolidColor(Colors.Text),
        ) { field ->
            if (text.isEmpty()) Txt("Search", color = Color(0xFF757575))
            field()
        }
    }
}

@Composable
private fun RowScope.SortGroup(
    title: String,
    sorts: List<Sort>,
    current: Sort,
    rising: Boolean,
    onPick: (Sort) -> Unit,
) = Column(Modifier.weight(1f)) {
    Txt(title, Modifier.padding(bottom = 1.dp), 12, Colors.Muted)
    Row(Modifier, Arrangement.spacedBy(6.dp)) {
        for (sort in sorts) {
            val on = sort == current
            Box(
                Modifier.weight(1f).height(44.dp).semantics { selected = on }.press { onPick(sort) },
                Alignment.Center,
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(if (on) Colors.Text else Colors.Raised, RoundedCornerShape(8.dp)),
                    Arrangement.Center,
                    Alignment.CenterVertically,
                ) {
                    val arrow = if (!on || sort != Sort.Change) "" else if (rising) " ↑" else " ↓"
                    val color = if (on) Colors.Black else Colors.Text
                    Txt(sort.title + arrow, size = 13, color = color, weight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun changeColor(change: Double) = if (change < 0) Colors.Red else Colors.Green

@Composable
private fun ChoiceRow(rank: Int, coin: Choice, sort: Sort, added: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(59.dp).lineBelow().padding(bottom = 1.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Txt("$rank", Modifier.widthIn(min = 18.dp), 12, Colors.Muted)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Txt(symbolText(coin.symbol), size = 15, weight = FontWeight.SemiBold)
            // The number that sorts the list is at the right, so it is not here again.
            Row(Modifier, Arrangement.spacedBy(3.dp)) {
                if (sort != Sort.Volume) coin.volume?.let { Txt(millions(it), size = 12, color = Colors.Muted) }
                if (sort != Sort.Change) coin.change?.let { Txt(percent(it), size = 12, color = changeColor(it)) }
            }
        }
        val main = when (sort) {
            Sort.Volatility -> coin.swing?.let { percent(it, 0, plus = false) }
            Sort.Spike -> coin.volumeRatio?.let(::ratio)
            Sort.Change -> coin.change?.let(::percent)
            Sort.Volume -> coin.volume?.let(::millions)
        }
        val color = if (sort == Sort.Change && coin.change != null) changeColor(coin.change) else Colors.Text
        Txt(main ?: "–", size = 15, color = color, weight = FontWeight.SemiBold, align = TextAlign.End)
        AddButton(coin, added, onToggle)
    }
}

/** A coin of today's list is already checked, so there is nothing to add. */
@Composable
private fun AddButton(coin: Choice, added: Boolean, onToggle: () -> Unit) {
    val name = shortName(coin.symbol)
    val label = if (coin.isToday) "$name is in today's list" else if (added) "Remove $name" else "Add $name"
    Box(Modifier.width(74.dp).height(44.dp).press(label, !coin.isToday, onClick = onToggle), Alignment.Center) {
        val back = if (coin.isToday) Color.Transparent else if (added) Colors.GreenBack else Colors.Raised
        Box(Modifier.fillMaxWidth().height(32.dp).background(back, RoundedCornerShape(6.dp)), Alignment.Center) {
            val color = if (coin.isToday) Colors.Muted else if (added) Colors.Green else Colors.Text
            val text = if (coin.isToday) "Today" else if (added) "Added" else "Add"
            Txt(text, size = 13, color = color, weight = FontWeight.SemiBold)
        }
    }
}
