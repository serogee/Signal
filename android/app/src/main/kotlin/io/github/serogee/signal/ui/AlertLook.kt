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
        AlertType.ALMOST -> Icon.Clock
        AlertType.NEW_LIST -> Icon.List
        AlertType.TEST -> Icon.Bell
    }

val AlertType.color: Color
    get() = when (this) {
        AlertType.REMOVE -> Colors.Red
        AlertType.TRIGGERED -> Colors.Green
        AlertType.NEW_LIST -> Colors.Muted
        else -> Colors.Text
    }
