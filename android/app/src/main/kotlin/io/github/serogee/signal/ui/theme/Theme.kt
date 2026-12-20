package io.github.serogee.signal.ui.theme

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.serogee.signal.R

/** The colors of the approved screens in docs/design. */
object Colors {
    val Black = Color(0xFF000000)
    val Text = Color(0xFFE7E9EE)
    val Muted = Color(0xFF8B92A0)
    val Green = Color(0xFF3FBF8F)
    val GreenBack = Color(0xFF0E2A21)
    val Red = Color(0xFFE8677A)
    val RedBack = Color(0xFF32151B)
    val Yellow = Color(0xFFE0C85A)
    val YellowBack = Color(0xFF2D2612)
    val Blue = Color(0xFF5B9CF6)
    val BlueBack = Color(0xFF132238)
    val Orange = Color(0xFFEB9352)
    val OrangeBack = Color(0xFF331F11)
    val Surface = Color(0xFF0F1115)
    val Raised = Color(0xFF1A1D23)
    val Selected = Color(0xFF2A2F39)
    val Tile = Color(0xFF0A0C0F)
    val Line = Color(0xFF1B1E25)
    val Tag = Color(0xFF343A45)
    val Sheet = Color(0xFF12151A)
    val SheetRaised = Color(0xFF1F232B)
    val Trend = Color(0xFFAAB2C2)
    val Signal = Color(0xFF9AA2B1)
    val Faint = Color(0xFF5B6270)
    val OnRed = Color(0xFF1D070B)
    val OnGreen = Color(0xFF04130D)
}

private val Plex = FontFamily(
    Font(R.font.ibm_plex_sans_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_semibold, FontWeight.SemiBold),
)

fun textStyle(
    size: Number = 14,
    color: Color = Colors.Text,
    weight: FontWeight = FontWeight.Normal,
    align: TextAlign = TextAlign.Unspecified,
    lineHeight: Number = 1.35,
) = TextStyle(
    color = color,
    fontSize = size.toDouble().sp,
    fontWeight = weight,
    fontFamily = Plex,
    // Digits of the same width, so that prices do not jump.
    fontFeatureSettings = "tnum",
    textAlign = align,
    lineHeight = lineHeight.toDouble().em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)

@Composable
fun Txt(
    text: String,
    modifier: Modifier = Modifier,
    size: Number = 14,
    color: Color = Colors.Text,
    weight: FontWeight = FontWeight.Normal,
    align: TextAlign = TextAlign.Unspecified,
    lineHeight: Number = 1.35,
    maxLines: Int = 1,
) = BasicText(
    text,
    modifier,
    textStyle(size, color, weight, align, lineHeight),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
)

@Composable
fun Txt(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    size: Number = 14,
    color: Color = Colors.Text,
    weight: FontWeight = FontWeight.Normal,
    align: TextAlign = TextAlign.Unspecified,
    maxLines: Int = 1,
) = BasicText(text, modifier, textStyle(size, color, weight, align), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
