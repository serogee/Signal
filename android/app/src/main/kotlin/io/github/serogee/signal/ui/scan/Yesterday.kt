package io.github.serogee.signal.ui.scan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.Scan
import io.github.serogee.signal.data.ScannedCoin
import io.github.serogee.signal.ui.millions
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Txt
import java.io.Serializable
import kotlin.math.abs

/** What the scan knows of a coin. [place] is 1 for the highest swing. */
data class Yesterday(val coin: ScannedCoin, val place: Int, val picked: Boolean) : Serializable

fun Scan.yesterday(coin: ScannedCoin) =
    Yesterday(coin, coins.count { it.swing > coin.swing } + 1, picked.any { it.symbol == coin.symbol })

/** Highest, 2nd highest, 3rd highest, and so on. */
fun placeText(place: Int): String {
    val ending = when {
        place % 100 in 11..13 -> "th"
        place % 10 == 1 -> "st"
        place % 10 == 2 -> "nd"
        place % 10 == 3 -> "rd"
        else -> "th"
    }
    return if (place == 1) "Highest" else "$place$ending highest"
}

/** The numbers that decided whether the coin was picked, next to what each rule needs. */
@Composable
fun YesterdayNumbers(yesterday: Yesterday, back: () -> Color) {
    val coin = yesterday.coin
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Txt("Yesterday", Modifier.height(25.dp).padding(top = 2.dp).semantics { heading() }, 12, Colors.Muted)
        Cells {
            Cell("Swing", percent(coin.swing, 0, plus = false), placeText(yesterday.place), false, back)
            Cell("Volume", millions(coin.volume), "needs $20M", false, back)
        }
        Cells {
            Cell("vs usual", ratio(coin.volumeRatio), "needs 3×", coin.volumeRatio >= SPIKE, back)
            Cell("Move", move(coin.change), "needs under 8%", abs(coin.change) < CALM, back)
        }
    }
}

@Composable
private fun Cells(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun RowScope.Cell(
    name: String,
    value: String,
    rule: String,
    passed: Boolean,
    back: () -> Color,
) = Row(
    Modifier
        .weight(1f)
        .height(50.dp)
        .clip(RoundedCornerShape(8.dp))
        .drawBehind { drawRect(back()) }
        .semantics(mergeDescendants = true) {}
        .padding(horizontal = 10.dp, vertical = 7.dp),
    verticalAlignment = Alignment.Bottom,
) {
    Column(Modifier.weight(1f)) {
        Txt(name, size = 12, color = Colors.Muted)
        Txt(value, color = if (passed) Colors.Green else Colors.Text, weight = FontWeight.SemiBold)
    }
    Txt(rule, Modifier.padding(bottom = 1.dp), 11, Colors.Muted)
}
