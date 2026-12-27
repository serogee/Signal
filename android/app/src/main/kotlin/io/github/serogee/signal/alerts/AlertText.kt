package io.github.serogee.signal.alerts

import io.github.serogee.signal.data.Alert
import io.github.serogee.signal.data.AlertType
import io.github.serogee.signal.data.BotAlert
import io.github.serogee.signal.data.BrktAlert
import io.github.serogee.signal.data.BrktAlertType
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.brktAlertHintTag
import io.github.serogee.signal.ui.percent
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import java.math.BigDecimal
import java.math.RoundingMode

/** A price that a notification offers to copy. */
data class CopyButton(val label: String, val price: String)

/** The words of a notification, as in the approved pictures. */
data class AlertText(val title: String, val lines: List<String>, val buttons: List<CopyButton> = emptyList())

val AlertType.label
    get() = when (this) {
        AlertType.PLACE -> "Place order"
        AlertType.MOVE -> "Move order"
        AlertType.REMOVE -> "Remove order"
        AlertType.TRIGGERED -> "Triggered"
        AlertType.TAKE_PROFIT -> "Take profit hit"
        AlertType.STOP_LOSS -> "Stop loss hit"
        AlertType.ALMOST -> "Almost ready"
        AlertType.NEW_LIST -> "New list"
        AlertType.TEST -> "Test alert"
    }

val BrktAlertType.label
    get() = when (this) {
        BrktAlertType.ENTRY -> "Breakout entry"
        BrktAlertType.CLOSED -> "Trade closed"
        BrktAlertType.TAKE_PROFIT -> "Take profit hit"
        BrktAlertType.STOP_LOSS -> "Stop loss hit"
        BrktAlertType.FORMING -> "Almost ready"
        BrktAlertType.NEW_LIST -> "New list"
        BrktAlertType.TEST -> "Test alert"
    }

fun textOf(alert: Alert): AlertText {
    if (alert.type == AlertType.TEST) return AlertText("V5: Test alert", listOf("V5 alerts reach this phone"))
    val side = if (alert.side == Side.LONG) "long" else "short"
    val title = "V5: ${symbolText(alert.symbol.orEmpty())} $side, ${alert.type.label.lowercase()}"
    fun text(price: Double?) = price?.let { price(it, alert.decimals) }.orEmpty()
    val entry = text(alert.entry)
    val stop = text(alert.stopLoss)
    val target = text(alert.takeProfit)
    val copyOrder = listOf(CopyButton("Copy SL", stop), CopyButton("Copy TP", target))
    val copyAll = listOf(CopyButton("Copy entry", entry)) + copyOrder
    return when (alert.type) {
        AlertType.PLACE -> AlertText(title, listOf("Entry $entry, SL $stop", "TP $target"), copyAll)
        AlertType.MOVE -> AlertText(title, listOf("Entry ${text(alert.from)} -> $entry", "SL $stop, TP $target"), copyAll)
        // The order is filled, so its entry is of no more use.
        AlertType.TRIGGERED -> AlertText(title, listOf("Entry $entry, SL $stop", "TP $target"), copyOrder)
        AlertType.TAKE_PROFIT, AlertType.STOP_LOSS -> {
            val outcome = alert.text ?: if (alert.type == AlertType.TAKE_PROFIT) "Target hit" else "Stop hit"
            val line = if (alert.r != null) {
                val rText = "${signed(alert.r, 2)}R"
                val usdPart = alert.dollars?.let { ", ${usdText(it, plus = true)}" }.orEmpty()
                "$outcome ($rText$usdPart)"
            } else {
                outcome
            }
            AlertText(title, listOf(line))
        }
        AlertType.ALMOST -> AlertText(title, listOf("Entry $entry, ${alert.text.orEmpty()}"))
        else -> AlertText(title, listOf(alert.text.orEmpty()))
    }
}

private fun cleanPct(share: Double?): String {
    val value = (share ?: 0.0) * 100.0
    val rounded = BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    return "$rounded%"
}

private fun usdText(amount: Double?, plus: Boolean = false): String {
    val value = amount ?: 0.0
    val formatted = signed(value, 2, plus)
    return if (formatted[0].isDigit()) "$$formatted" else "${formatted[0]}$${formatted.drop(1)}"
}

internal fun brktClosedHitTarget(alert: BrktAlert): Boolean = when {
    alert.text.equals("Target hit", ignoreCase = true) -> true
    alert.text.equals("Stop hit", ignoreCase = true) -> false
    alert.type == BrktAlertType.TAKE_PROFIT -> true
    alert.type == BrktAlertType.STOP_LOSS -> false
    else -> alert.won ?: false
}

/** Notification copy for isolated Brkt3 alerts. Uses Copy entry, Copy SL, Copy TP and zero middle dots or em dashes. */
fun textOf(alert: BrktAlert, hints: BrktLevelHints = BrktLevelHints()): AlertText {
    if (alert.type == BrktAlertType.TEST) return AlertText("Brkt3: Test alert", listOf("Brkt3 alerts reach this phone"))
    val side = if (alert.side == Side.LONG) "long" else "short"
    val sym = symbolText(alert.symbol.orEmpty()).toString()
    fun text(price: Double?) = price?.let { price(it, alert.decimals) }.orEmpty()
    val entry = text(alert.entry)
    val stop = text(alert.stopLoss)
    val target = text(alert.takeProfit)
    val slPct = cleanPct(alert.slPct)
    val tpPct = cleanPct(alert.tpPct)
    val hintTag = if (alert.filtered) null else brktAlertHintTag(alert.levelSweep, alert.lower30dLong, hints)
    val metaParts = buildList {
        if (alert.confidenceTier != null && alert.confidenceScore != null) {
            add("${alert.confidenceTier.label} ${alert.confidenceScore}/${alert.effectiveScoreMax}")
        }
        if (hintTag != null) add(hintTag)
    }
    val tierSuffix = if (metaParts.isNotEmpty()) " (${metaParts.joinToString(", ")})" else ""
    val riskPart = alert.riskUsd?.let { ", Risk ${usdText(it)}" }.orEmpty()
    val copyAll = listOf(CopyButton("Copy entry", entry), CopyButton("Copy SL", stop), CopyButton("Copy TP", target))
    return when (alert.type) {
        BrktAlertType.ENTRY -> AlertText(
            "Brkt3: $sym $side$tierSuffix",
            listOf("Entry $entry, SL $stop ($slPct)", "TP $target ($tpPct)$riskPart, Size ${usdText(alert.sizeUsd)}"),
            copyAll,
        )
        BrktAlertType.CLOSED, BrktAlertType.TAKE_PROFIT, BrktAlertType.STOP_LOSS -> {
            val hitTarget = brktClosedHitTarget(alert)
            val outcome = alert.text ?: if (hitTarget) "Target hit" else "Stop hit"
            val hitLabel = if (hitTarget) "take profit hit" else "stop loss hit"
            val rText = "${signed(alert.r ?: 0.0, 2)}R"
            AlertText(
                "Brkt3: $sym $side, $hitLabel",
                listOf("$outcome ($rText, ${usdText(alert.dollars, plus = true)})"),
            )
        }
        BrktAlertType.FORMING -> AlertText(
            "Brkt3: $sym $side forming$tierSuffix",
            listOf("Entry $entry, SL $stop ($slPct)", alert.text ?: "10 minutes to 1h close"),
        )
        else -> AlertText("Brkt3: ${alert.type.label}", listOf(alert.text ?: percent(0.0, 0, plus = false)))
    }
}

/** Notification copy for isolated Brkt3 Binance Bot pushes. */
fun textOf(alert: BotAlert): AlertText = AlertText(
    title = alert.title,
    lines = listOf(alert.body.ifBlank { alert.title }),
)
