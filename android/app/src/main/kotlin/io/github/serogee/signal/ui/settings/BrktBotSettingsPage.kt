package io.github.serogee.signal.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BotLeverageSeverity
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BotRiskMode
import io.github.serogee.signal.data.BotStatus
import io.github.serogee.signal.data.BotTpOrderType
import io.github.serogee.signal.data.BrktBacktestDelta
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktCapMode
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktPreset
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.computeBotRiskPreview
import io.github.serogee.signal.ui.AnimatedDropdownPopup
import io.github.serogee.signal.ui.BackBar
import io.github.serogee.signal.ui.DragDismissSheet
import io.github.serogee.signal.ui.WideButton
import io.github.serogee.signal.ui.animatedChevronRotation
import io.github.serogee.signal.ui.lineBelow
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.rememberSyncedWrMap
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt

private val FIXED_RISK_RANGE = BrktBotSettings.MIN_RISK_FLOOR_USDT..100_000.0
private val DEMO_BAL_RANGE = BrktBotSettings.DEMO_MIN_USDT..BrktBotSettings.DEMO_MAX_USDT
private const val BOT_MULT_STEP = 0.25
private val TriggerBg = Color(0xFF1B1F28)
private val TriggerBorder = Color(0xFF2A303D)
private val MenuBg = Color(0xFF1A1E26)
private val MenuBorder = Color(0xFF2E3442)
private val MenuActiveBg = Color(0xFF232935)
private val MenuInactiveText = Color(0xFFC5CBD6)

private fun fmt2(value: Double): String =
    BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()

private fun fmtPct1(value: Double): String =
    BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).toPlainString()

private fun stepBotMultiplier(current: Double, delta: Double): Double =
    (Math.round((current + delta) * 100) / 100.0).coerceIn(
        BrktSettings.TIER_MULT_RANGE.start,
        BrktSettings.TIER_MULT_RANGE.endInclusive,
    )

/**
 * Clean, decluttered Brkt3 Binance Bot settings sub-page matching settings-brkt.png and frozen previews:
 * Demo, Risk, Execution, Strategy, and compact Limits footer.
 */
@Composable
fun BrktBotSettingsPage(
    settings: BrktBotSettings,
    appBrkt: BrktSettings,
    status: BotStatus?,
    onChange: ((BrktBotSettings) -> BrktBotSettings) -> Unit,
    onResetDemoLedger: () -> Unit,
    onBack: () -> Unit,
    backtestDelta: BrktBacktestDelta? = null,
) {
    val defaults = BrktBotSettings()
    val serverCap = status?.serverMaxRiskUsd ?: 10.0
    val liveUnavailable = settings.mode == BotMode.LIVE && (status == null || !status.hasLiveKeys)
    val walletUsdt = when (settings.mode) {
        BotMode.LIVE -> if (liveUnavailable) 0.0 else status?.live?.walletUsdt ?: 0.0
        BotMode.DEMO -> status?.demo?.walletUsdt ?: settings.demoStartingUsdt
    }
    val effectiveCap = settings.effectiveCapMode(appBrkt)
    val preview = computeBotRiskPreview(settings, walletUsdt, effectiveCap, serverCap)
    var resetConfirmOpen by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BackBar("Brkt3 Binance Bot", onBack)
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 18.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                // 1. Demo group
                val demoDirty = settings.demoStartingUsdt != defaults.demoStartingUsdt
                Group(
                    "Demo",
                    onReset = { onChange { it.copy(demoStartingUsdt = defaults.demoStartingUsdt) } },
                    resetActive = demoDirty,
                ) {
                    StartingBalanceLine(
                        value = settings.demoStartingUsdt,
                        onChange = { next -> onChange { it.copy(demoStartingUsdt = next) } },
                    )
                    Line("Demo ledger", last = true) {
                        SmallButton("Reset", 30, 12, "Reset demo ledger") {
                            focus.clearFocus()
                            resetConfirmOpen = true
                        }
                    }
                }

                // 2. Risk group
                val riskDirty = settings.riskMode != defaults.riskMode ||
                    settings.riskPct != defaults.riskPct ||
                    settings.fixedRiskUsdt != defaults.fixedRiskUsdt
                Group(
                    "Risk",
                    onReset = {
                        onChange {
                            it.copy(
                                riskMode = defaults.riskMode,
                                riskPct = defaults.riskPct,
                                fixedRiskUsdt = defaults.fixedRiskUsdt,
                            )
                        }
                    },
                    resetActive = riskDirty,
                ) {
                    Line("Size by") {
                        Row(Modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                            for (rm in BotRiskMode.entries) {
                                InlineSegChip(
                                    text = rm.label,
                                    selected = settings.riskMode == rm,
                                    label = "Size by ${rm.label}",
                                ) { onChange { it.copy(riskMode = rm) } }
                            }
                        }
                    }

                    if (settings.riskMode == BotRiskMode.FIXED) {
                        NumberLine(
                            name = "Risk per trade (1R)",
                            value = settings.fixedRiskUsdt,
                            range = FIXED_RISK_RANGE,
                            step = 0.5,
                            write = ::fmt2,
                            after = " USDT",
                            width = 48,
                        ) { risk -> onChange { it.copy(fixedRiskUsdt = risk) } }
                    } else {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .lineBelow()
                                .padding(vertical = 10.dp),
                            Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                Arrangement.SpaceBetween,
                                Alignment.CenterVertically,
                            ) {
                                Txt("Risk per trade")
                                Txt(
                                    if (liveUnavailable) "-" else "${fmt2(preview.effectiveRiskUsdt)} USDT",
                                    size = 12,
                                    color = if (!liveUnavailable && walletUsdt > 0.0 && preview.floored) Colors.Yellow else Colors.Muted,
                                    weight = FontWeight.Medium,
                                )
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Colors.Tile)
                                    .border(1.dp, Colors.Line, RoundedCornerShape(8.dp))
                                    .padding(3.dp),
                                Arrangement.spacedBy(3.dp),
                            ) {
                                for (pct in BrktBotSettings.RISK_PCT_CHOICES) {
                                    val on = settings.riskPct == pct
                                    val label = "${fmtPct1(pct)}%"
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(30.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (on) Colors.Selected else Color.Transparent)
                                            .press("Risk $label") { onChange { it.copy(riskPct = pct) } },
                                        Alignment.Center,
                                    ) {
                                        Txt(
                                            label,
                                            size = 12,
                                            color = if (on) Colors.Text else Colors.Muted,
                                            weight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt("Minimum risk")
                            if (walletUsdt > 0.0 && preview.floored) {
                                Txt(
                                    "Active (${fmtPct1(preview.effectiveRiskShare * 100.0)}% of wallet)",
                                    size = 11,
                                    color = Colors.Yellow,
                                )
                            }
                        }
                        Txt("0.65 USDT", weight = FontWeight.SemiBold)
                    }
                }

                // 3. Execution group
                val execDirty = settings.leverage != defaults.leverage ||
                    settings.tpOrderType != defaults.tpOrderType ||
                    settings.lockOnFailingHealth != defaults.lockOnFailingHealth
                Group(
                    "Execution",
                    onReset = {
                        onChange {
                            it.copy(
                                leverage = defaults.leverage,
                                tpOrderType = defaults.tpOrderType,
                                lockOnFailingHealth = defaults.lockOnFailingHealth,
                            )
                        }
                    },
                    resetActive = execDirty,
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .lineBelow()
                            .padding(vertical = 10.dp),
                        Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Txt("Leverage")
                                Txt(
                                    if (walletUsdt > 0.0) {
                                        "Isolated, ~${preview.approxLiqPct.roundToInt()}% liq, ${preview.peakMarginPct.roundToInt()}% peak"
                                    } else {
                                        "Isolated, ~${preview.approxLiqPct.roundToInt()}% liq"
                                    },
                                    size = 11.5,
                                    color = Colors.Muted,
                                )
                            }
                            Stepper(
                                lower = "Lower leverage",
                                raise = "Raise leverage",
                                onLower = {
                                    onChange { it.copy(leverage = (it.leverage - 1).coerceIn(1, 5)) }
                                },
                                onRaise = {
                                    onChange { it.copy(leverage = (it.leverage + 1).coerceIn(1, 5)) }
                                },
                            ) {
                                ValueBox { Txt("${settings.leverage}x", weight = FontWeight.SemiBold) }
                            }
                        }
                        val warn = when {
                            walletUsdt > 0.0 && preview.severity == BotLeverageSeverity.INCOMPATIBLE ->
                                ("Peak margin ~${preview.peakMarginPct.roundToInt()}%: raise leverage or lower risk") to Colors.Red
                            walletUsdt > 0.0 && preview.severity == BotLeverageSeverity.TIGHT ->
                                ("Peak margin ~${preview.peakMarginPct.roundToInt()}%: tight at full cap") to Colors.Yellow
                            settings.leverage == 5 ->
                                ("Tight liq (~19%). Prefer 4x.") to Colors.Yellow
                            else -> null
                        }
                        if (warn != null) {
                            Txt(warn.first, size = 11.5, color = warn.second, weight = FontWeight.Medium)
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().height(52.dp).lineBelow(),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt("Take profit")
                            Txt(settings.tpOrderType.caption, size = 11.5, color = Colors.Muted)
                        }
                        Row(Modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                            for (tp in BotTpOrderType.entries) {
                                InlineSegChip(
                                    text = tp.label,
                                    selected = settings.tpOrderType == tp,
                                    label = "Take profit ${tp.label}",
                                ) { onChange { it.copy(tpOrderType = tp) } }
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().height(52.dp).lineBelow(),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt("Lock on Failing")
                            Txt("1.5x DD or edge fail", size = 11.5, color = Colors.Muted)
                        }
                        Toggle(settings.lockOnFailingHealth, "Lock on Failing") { on ->
                            onChange { it.copy(lockOnFailingHealth = on) }
                        }
                    }

                    Line("Entry / SL", last = true) {
                        Txt("Market (:00, 2m), Mark SL", size = 12, color = Colors.Muted, weight = FontWeight.SemiBold)
                    }
                }

                // 4. Strategy group
                val stratDirty = !settings.syncStrategy || settings.custom != defaults.custom
                Group(
                    "Strategy",
                    onReset = {
                        onChange { it.copy(syncStrategy = true, custom = defaults.custom) }
                    },
                    resetActive = stratDirty,
                ) {
                    val syncSummary = "${short(appBrkt.atrMult)}x/${short(appBrkt.rr)}R, ${appBrkt.minConfidence.filterLabel}, ${appBrkt.capMode.pillLabel}"
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .then(if (!settings.syncStrategy) Modifier.lineBelow() else Modifier),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt("Sync with Brkt3")
                            Txt(
                                if (settings.syncStrategy) syncSummary else "Custom bot parameters",
                                size = 11.5,
                                color = Colors.Muted,
                            )
                        }
                        Toggle(settings.syncStrategy, "Sync with Brkt3") { on ->
                            onChange { it.copy(syncStrategy = on) }
                        }
                    }

                    if (!settings.syncStrategy) {
                        val wrByPreset = rememberSyncedWrMap(
                            capMode = settings.custom.capMode,
                            tier = settings.custom.minConfidence,
                            backtestDelta = backtestDelta,
                        )
                        BotCustomPresetRow(
                            preset = settings.custom.preset,
                            capMode = settings.custom.capMode,
                            minConfidence = settings.custom.minConfidence,
                            wrByPreset = wrByPreset,
                        ) { picked ->
                            onChange { it.copy(custom = it.custom.copy(atrMult = picked.atrMult, rr = picked.rr)) }
                        }
                        Line("Min confidence") {
                            Row(Modifier, Arrangement.spacedBy(4.dp)) {
                                for (tier in BrktConfidenceTier.entries) {
                                    InlineSegChip(
                                        text = tier.filterLabel,
                                        selected = settings.custom.minConfidence == tier,
                                        label = "Bot min confidence ${tier.filterLabel}",
                                    ) {
                                        onChange { it.copy(custom = it.custom.copy(minConfidence = tier)) }
                                    }
                                }
                            }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .then(if (settings.custom.confidenceSizing) Modifier else Modifier.lineBelow()),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically,
                        ) {
                            Txt("Variable risk")
                            Toggle(settings.custom.confidenceSizing, "Bot variable risk") { on ->
                                onChange { it.copy(custom = it.custom.copy(confidenceSizing = on)) }
                            }
                        }
                        if (settings.custom.confidenceSizing) {
                            val rawBaseRiskUsdt = if (settings.riskMode == BotRiskMode.FIXED) {
                                settings.fixedRiskUsdt
                            } else {
                                walletUsdt.coerceAtLeast(0.0) * (settings.riskPct / 100.0)
                            }
                            fun tierEffectiveRisk(mult: Double): Double? {
                                if (liveUnavailable && settings.riskMode == BotRiskMode.PCT) return null
                                val afterFloor = maxOf(rawBaseRiskUsdt * mult, BrktBotSettings.MIN_RISK_FLOOR_USDT)
                                return if (serverCap > 0.0) minOf(afterFloor, serverCap) else afterFloor
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .lineBelow()
                                    .padding(bottom = 10.dp),
                                Arrangement.spacedBy(8.dp),
                            ) {
                                BotTierMultTile(
                                    tier = BrktConfidenceTier.LOW,
                                    value = settings.custom.tierMult.low,
                                    effectiveRiskUsdt = tierEffectiveRisk(settings.custom.tierMult.low),
                                    skipped = !BrktConfidenceTier.LOW.meets(settings.custom.minConfidence),
                                    modifier = Modifier.weight(1f),
                                    onStep = { d ->
                                        onChange {
                                            it.copy(
                                                custom = it.custom.copy(
                                                    tierMult = it.custom.tierMult.copy(
                                                        low = stepBotMultiplier(it.custom.tierMult.low, d),
                                                    ),
                                                ),
                                            )
                                        }
                                    },
                                )
                                BotTierMultTile(
                                    tier = BrktConfidenceTier.MED,
                                    value = settings.custom.tierMult.med,
                                    effectiveRiskUsdt = tierEffectiveRisk(settings.custom.tierMult.med),
                                    skipped = !BrktConfidenceTier.MED.meets(settings.custom.minConfidence),
                                    modifier = Modifier.weight(1f),
                                    onStep = { d ->
                                        onChange {
                                            it.copy(
                                                custom = it.custom.copy(
                                                    tierMult = it.custom.tierMult.copy(
                                                        med = stepBotMultiplier(it.custom.tierMult.med, d),
                                                    ),
                                                ),
                                            )
                                        }
                                    },
                                )
                                BotTierMultTile(
                                    tier = BrktConfidenceTier.HIGH,
                                    value = settings.custom.tierMult.high,
                                    effectiveRiskUsdt = tierEffectiveRisk(settings.custom.tierMult.high),
                                    skipped = false,
                                    modifier = Modifier.weight(1f),
                                    onStep = { d ->
                                        onChange {
                                            it.copy(
                                                custom = it.custom.copy(
                                                    tierMult = it.custom.tierMult.copy(
                                                        high = stepBotMultiplier(it.custom.tierMult.high, d),
                                                    ),
                                                ),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth().lineBelow().padding(vertical = 10.dp),
                            Arrangement.spacedBy(8.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Txt("Max open cap")
                                Txt(settings.custom.capMode.caption, size = 11.5, color = Colors.Muted)
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Colors.Tile)
                                    .border(1.dp, Colors.Line, RoundedCornerShape(8.dp))
                                    .padding(3.dp),
                                Arrangement.spacedBy(3.dp),
                            ) {
                                for (cap in BrktCapMode.entries) {
                                    val active = settings.custom.capMode == cap
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(30.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (active) Colors.Selected else Color.Transparent)
                                            .press("Bot cap ${cap.pillLabel}") {
                                                onChange {
                                                    it.copy(
                                                        custom = it.custom.copy(
                                                            maxOpen = cap.maxOpen,
                                                            maxPerSide = cap.maxPerSide,
                                                        ),
                                                    )
                                                }
                                            },
                                        Alignment.Center,
                                    ) {
                                        Txt(
                                            cap.pillLabel,
                                            size = 11.5,
                                            color = if (active) Colors.Text else Colors.Muted,
                                            weight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                        Line("Top volatility") {
                            Row {
                                for (count in BrktSettings.VOL_CHOICES) {
                                    CountChoice(count, count == settings.custom.volCoins, "Bot $count volatility coins") {
                                        onChange { it.copy(custom = it.custom.copy(volCoins = count)) }
                                    }
                                }
                            }
                        }
                        Line("Top volume spike", last = true) {
                            Row {
                                for (count in BrktSettings.SPIKE_CHOICES) {
                                    CountChoice(count, count == settings.custom.spikeCoins, "Bot $count spike coins") {
                                        onChange { it.copy(custom = it.custom.copy(spikeCoins = count)) }
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. Compact Limits footer
                Group("Limits") {
                    Line("Loss lock") {
                        Txt("\u22125R / 24h, \u221212R / 7d", size = 13, weight = FontWeight.SemiBold)
                    }
                    Line("Server cap (.env)", last = true) {
                        val capText = when {
                            status == null -> "-"
                            status.serverMaxRiskUsd > 0.0 -> "${short(status.serverMaxRiskUsd)} USDT"
                            else -> "Off"
                        }
                        Txt(capText, size = 13, weight = FontWeight.SemiBold)
                    }
                }
            }
        }

        DragDismissSheet(
            visible = resetConfirmOpen,
            onDismiss = { resetConfirmOpen = false },
            scrimLabel = "Cancel reset",
            paneTitleText = "Reset Demo ledger",
            sheetBackground = Colors.Sheet,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                Txt("Reset Demo ledger", size = 16, weight = FontWeight.SemiBold)
                Txt(
                    "Clears all open Demo trades, Demo history, and resets balance to ${fmt2(settings.demoStartingUsdt)} USDT.",
                    size = 13,
                    color = Colors.Muted,
                    maxLines = 3,
                )
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        WideButton("Cancel", { resetConfirmOpen = false }, main = false)
                    }
                    Box(Modifier.weight(1f)) {
                        WideButton("Reset Demo", {
                            if (!resetConfirmOpen) return@WideButton
                            resetConfirmOpen = false
                            onResetDemoLedger()
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun StartingBalanceLine(value: Double, onChange: (Double) -> Unit) {
    var typed by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    Line("Starting balance") {
        Row(
            Modifier
                .height(30.dp)
                .background(Colors.Raised, RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = typed ?: short(value),
                onValueChange = { text ->
                    val clean = text.replace(',', '.').filter { it.isDigit() || it == '.' }.take(8)
                    typed = clean
                    clean.toDoubleOrNull()?.takeIf { it in DEMO_BAL_RANGE }?.let(onChange)
                },
                modifier = Modifier
                    .width(56.dp)
                    .onFocusChanged { if (!it.isFocused) typed = null }
                    .semantics { contentDescription = "Starting balance" },
                textStyle = textStyle(14, Colors.Text, FontWeight.SemiBold, TextAlign.Start),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions { focus.clearFocus() },
                singleLine = true,
                cursorBrush = SolidColor(Colors.Text),
            )
            Txt("USDT", size = 12, color = Colors.Muted)
        }
    }
}

@Composable
private fun InlineSegChip(text: String, selected: Boolean, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) Colors.Selected else Color.Transparent)
            .press(label, onClick = onClick)
            .padding(horizontal = 9.dp),
        Alignment.Center,
    ) {
        Txt(
            text,
            size = 12,
            color = if (selected) Colors.Text else Colors.Muted,
            weight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun BotTierMultTile(
    tier: BrktConfidenceTier,
    value: Double,
    effectiveRiskUsdt: Double?,
    skipped: Boolean,
    modifier: Modifier,
    onStep: (Double) -> Unit,
) {
    val labelColor: Color = when (tier) {
        BrktConfidenceTier.HIGH -> Colors.Green
        BrktConfidenceTier.MED -> Colors.Yellow
        BrktConfidenceTier.LOW -> Colors.Muted
    }
    Column(
        modifier
            .graphicsLayer { alpha = if (skipped) 0.45f else 1f }
            .background(Colors.Raised, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        Arrangement.spacedBy(5.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Txt(tier.label, size = 11, color = labelColor, weight = FontWeight.SemiBold)
            Txt(
                when {
                    skipped -> "Skip"
                    effectiveRiskUsdt == null -> "-"
                    else -> "$${fmt2(effectiveRiskUsdt)}"
                },
                size = 11,
                color = Colors.Muted,
            )
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(22.dp)
                    .background(Colors.Selected, RoundedCornerShape(5.dp))
                    .press("Lower bot ${tier.label.lowercase()} multiplier") { onStep(-BOT_MULT_STEP) },
                Alignment.Center,
            ) { Txt("\u2212", size = 14, color = Colors.Muted) }
            Txt("${short(value)}x", size = 12.5, weight = FontWeight.SemiBold)
            Box(
                Modifier
                    .size(22.dp)
                    .background(Colors.Selected, RoundedCornerShape(5.dp))
                    .press("Raise bot ${tier.label.lowercase()} multiplier") { onStep(BOT_MULT_STEP) },
                Alignment.Center,
            ) { Txt("+", size = 14, color = Colors.Muted) }
        }
    }
}

@Composable
private fun BotCustomPresetRow(
    preset: BrktPreset,
    capMode: BrktCapMode,
    minConfidence: BrktConfidenceTier,
    wrByPreset: Map<BrktPreset, Int>,
    onSelect: (BrktPreset) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val rot = animatedChevronRotation(open)
    val activeWrPct = wrByPreset[preset] ?: preset.staticWrPct(minConfidence)
    Row(
        Modifier.fillMaxWidth().height(52.dp).lineBelow(),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Txt("Stop / Target")
            Txt("${preset.tag}, WR ${activeWrPct}% | BE ${preset.breakEvenPct}%", size = 11, color = Colors.Muted)
        }
        Box {
            Row(
                Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(TriggerBg)
                    .border(1.dp, TriggerBorder, RoundedCornerShape(7.dp))
                    .press("Bot Stop / Target, ${preset.label}") { open = !open }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                Arrangement.spacedBy(6.dp),
                Alignment.CenterVertically,
            ) {
                Txt(preset.label, size = 12, weight = FontWeight.SemiBold)
                IconView(Icon.Down, 12, Colors.Muted, 2.2, Modifier.graphicsLayer { rotationZ = rot })
            }
            AnimatedDropdownPopup(
                expanded = open,
                onDismissRequest = { open = false },
                alignment = Alignment.TopEnd,
                yOffset = 34.dp,
            ) {
                Column(
                    Modifier
                        .width(256.dp)
                        .heightIn(max = 360.dp)
                        .shadow(14.dp, RoundedCornerShape(11.dp))
                        .clip(RoundedCornerShape(11.dp))
                        .background(MenuBg)
                        .border(1.dp, MenuBorder, RoundedCornerShape(11.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(4.dp),
                    Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Txt("Bot custom WR", size = 10, color = Colors.Muted, weight = FontWeight.Medium)
                        Txt(
                            "${capMode.shortLabel}, ${minConfidence.filterLabel}",
                            size = 10,
                            color = Colors.Muted,
                            weight = FontWeight.SemiBold,
                        )
                    }
                    Box(Modifier.fillMaxWidth().padding(bottom = 2.dp).height(1.dp).background(Colors.Line))
                    for (option in BrktPreset.entries) {
                        val active = option == preset
                        val wrPct = wrByPreset[option] ?: option.staticWrPct(minConfidence)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (active) MenuActiveBg else Color.Transparent)
                                .press("Bot preset ${option.label}") {
                                    open = false
                                    onSelect(option)
                                }
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    option.label,
                                    size = 12.5,
                                    color = if (active) Colors.Text else MenuInactiveText,
                                    weight = FontWeight.SemiBold,
                                )
                                Txt(
                                    "${option.tag}, WR ${wrPct}% | BE ${option.breakEvenPct}%",
                                    size = 10.5,
                                    color = Colors.Muted,
                                )
                            }
                            if (active) IconView(Icon.Check, 14, Colors.Green, 2.5)
                        }
                    }
                }
            }
        }
    }
}
