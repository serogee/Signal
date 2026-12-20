package io.github.serogee.signal.ui

import androidx.compose.ui.graphics.Color
import io.github.serogee.signal.data.AlertType
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon

val AlertType.icon: Icon
    get() = when (this) {
        AlertType.PLACE -> Icon.Plus
        AlertType.MOVE -> Icon.Move
        AlertType.REMOVE -> Icon.Cross
        AlertType.TRIGGERED -> Icon.Check
        AlertType.TAKE_PROFIT -> Icon.ArrowUpRight
        AlertType.STOP_LOSS -> Icon.ArrowDownRight
        AlertType.ALMOST -> Icon.Clock
        AlertType.NEW_LIST -> Icon.List
        AlertType.TEST -> Icon.Bell
    }

val AlertType.color: Color
    get() = when (this) {
        AlertType.PLACE, AlertType.TRIGGERED -> Colors.Blue
        AlertType.REMOVE -> Colors.Orange
        AlertType.TAKE_PROFIT -> Colors.Green
        AlertType.STOP_LOSS -> Colors.Red
        AlertType.ALMOST, AlertType.NEW_LIST -> Colors.Muted
        else -> Colors.Text
    }
