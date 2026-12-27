package io.github.serogee.signal.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** The line icons of the approved screens, on a grid of 24 by 24. */
enum class Icon(val data: String) {
    Check("M6 12.5l4 4 8-9"),
    Cross("M7 7l10 10M17 7L7 17"),
    ArrowUpRight("M7 17L17 7M9 7h8v8"),
    ArrowDownRight("M7 7L17 17M17 9v8H9"),
    Lock("M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3"),
    Copy("M9 9h10v10H9zM5 15V5h10"),
    Back("M15 5l-7 7 7 7"),
    Plus("M12 5v14M5 12h14"),
    Refresh("M20 11a8 8 0 1 0-2.3 6.2M20 5v6h-6"),
    Reset("M3 12a9 9 0 1 0 3-6.7L3 8M3 3v5h5"),
    Down("M6 9l6 6 6-6"),
    UpDown("M7 15l5 5 5-5M7 9l5-5 5 5"),
    Move("M8 19V5M5 8l3-3 3 3M16 5v14M13 16l3 3 3-3"),
    List("M5 7h14M5 12h14M5 17h9"),
    Next("M9 5l7 7-7 7"),
    Expand("M14 5h5v5M19 5l-6 6M10 19H5v-5M5 19l6-6"),
    Swap("M7 4L3 8l4 4M3 8h18M17 12l4 4-4 4M21 16H3"),
    Warning("M12 4L3 20h18L12 4zM12 10v4.5M12 17.5h.01"),
    Star("M12 4l2.5 5.2 5.7.8-4.1 4 1 5.7L12 17l-5.1 2.7 1-5.7-4.1-4 5.7-.8z"),
    Bell("M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4"),
    BellOff("M8.4 6.2A6 6 0 0 1 18 11v4M6.3 9.2A6 6 0 0 0 6 11v5l-2 2h13M10 21h4M4 4l16 16"),
    Play("M9 6v12l10-6z"),
    Silent("M4 9v6h4l5 4V5L8 9zM17 9.5l4 5M21 9.5l-4 5"),
    Clock("M4 12a8 8 0 1 0 16 0a8 8 0 1 0-16 0M12 8v4.5l3 2"),
    ServerOff("M4 5h16v6H4zM4 13h10M4 13v6h8M8 8h.01M16 15l5 5M21 15l-5 5"),
    Trend("M3 19h5v-5h5V9h5V4h3"),
    Coins("M5 19V11M10 19V5M15 19v-9M20 19v-5"),
    Bot("M12 4v3M7 8h10a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2zM9.5 13h.01M14.5 13h.01M9.5 16h5"),
    Scan("M5 11a6 6 0 1 0 12 0a6 6 0 1 0-12 0M16 16l4 4"),
    Results("M11 5a8 8 0 1 0 8 8h-8zM15 3.5A7 7 0 0 1 20.5 9H15z"),
    Settings(
        "M4 7h9M19 7h1M4 17h1M11 17h9" +
            "M13.4 7a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0-5.2 0M5.4 17a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0-5.2 0",
    ),
}

@Composable
fun IconView(
    icon: Icon,
    size: Number,
    color: Color = Colors.Text,
    stroke: Number = 1.8,
    modifier: Modifier = Modifier,
    label: String? = null,
    filled: Boolean = false,
) {
    val path = remember(icon) { pathOf(icon) }
    val named = if (label == null) Modifier else Modifier.semantics { contentDescription = label; role = Role.Image }
    Canvas(modifier.then(named).size(size.toFloat().dp)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            if (filled) drawPath(path, color, style = Fill)
            drawPath(path, color, style = Stroke(stroke.toFloat(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

fun pathOf(icon: Icon): Path = PathParser().parsePathString(icon.data).toPath()
