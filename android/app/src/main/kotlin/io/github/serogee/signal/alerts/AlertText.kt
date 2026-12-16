package io.github.serogee.signal.alerts

import io.github.serogee.signal.data.Alert
import io.github.serogee.signal.data.AlertType
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.ui.price
import io.github.serogee.signal.ui.symbolText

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
        AlertType.ALMOST -> "Almost ready"
        AlertType.NEW_LIST -> "New list"
        AlertType.TEST -> "Test alert"
    }

fun textOf(alert: Alert): AlertText {
    if (alert.type == AlertType.TEST) return AlertText("Test alert", listOf("Alerts reach this phone"))
    val side = if (alert.side == Side.LONG) "long" else "short"
    val title = "${symbolText(alert.symbol.orEmpty())} $side: ${alert.type.label.lowercase()}"
    fun text(price: Double?) = price?.let { price(it, alert.decimals) }.orEmpty()
    val entry = text(alert.entry)
    val stop = text(alert.stopLoss)
    val target = text(alert.takeProfit)
    val copyOrder = listOf(CopyButton("Copy SL", stop), CopyButton("Copy TP", target))
    val copyAll = listOf(CopyButton("Copy entry", entry)) + copyOrder
    return when (alert.type) {
        AlertType.PLACE -> AlertText(title, listOf("Entry $entry · SL $stop", "TP $target"), copyAll)
        AlertType.MOVE -> AlertText(title, listOf("Entry ${text(alert.from)} → $entry", "SL $stop · TP $target"), copyAll)
        // The order is filled, so its entry is of no more use.
        AlertType.TRIGGERED -> AlertText(title, listOf("Entry $entry · SL $stop", "TP $target"), copyOrder)
        AlertType.ALMOST -> AlertText(title, listOf("Entry $entry · ${alert.text.orEmpty()}"))
        else -> AlertText(title, listOf(alert.text.orEmpty()))
    }
}
