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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BrktBacktestDelta
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktCapMode
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.BrktPreset
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.MarketChange
import io.github.serogee.signal.data.Stopped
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
import java.math.BigDecimal
import java.math.RoundingMode

private val BRKT_RISK = 0.01..100_000.0
private const val BRKT_SMALLEST = 5.0
private const val MULT_STEP = 0.25

private fun brktCents(value: Double): String =
    BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()

private fun stepMultiplier(current: Double, delta: Double): Double =
    (Math.round((current + delta) * 100) / 100.0).coerceIn(
        BrktSettings.TIER_MULT_RANGE.start,
        BrktSettings.TIER_MULT_RANGE.endInclusive,
    )

/**
 * Isolated Brkt3 strategy settings sub-page inside the Settings Hub.
 * Parity-breaking filters (Alt14, BTC7, BTC30) and Max SL (12%) are hard-locked to the audited Brkt3 rules
 * and summarized in the read-only Brkt3 rules group at the bottom.
 */
@Composable
fun BrktSettingsPage(
    settings: BrktSettings,
    @Suppress("UNUSED_PARAMETER") stopped: Map<MarketChange, Stopped>,
    onChange: ((BrktSettings) -> BrktSettings) -> Unit,
    onBack: () -> Unit,
    levelHints: BrktLevelHints = BrktLevelHints(),
    onLevelHints: (BrktLevelHints) -> Unit = {},
    rememberEnterNow: Boolean = false,
    onRememberEnterNow: (Boolean) -> Unit = {},
    botSettings: BrktBotSettings? = null,
    backtestDelta: BrktBacktestDelta? = null,
) {
    val wrByPreset = rememberSyncedWrMap(settings.capMode, settings.minConfidence, backtestDelta)
    val liveSyncedOn = botSettings != null && botSettings.syncStrategy && botSettings.enabled && botSettings.mode == BotMode.LIVE
    val showSyncBanner = botSettings != null && botSettings.syncStrategy && botSettings.enabled
    var pendingLiveEdit by remember { mutableStateOf<Pair<String, (BrktSettings) -> BrktSettings>?>(null) }
    fun guardRiskyEdit(description: String, transform: (BrktSettings) -> BrktSettings) {
        if (liveSyncedOn) pendingLiveEdit = description to transform else onChange(transform)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BackBar("Brkt3", onBack)
            val defaults = BrktSettings()
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 14.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                if (showSyncBanner) {
                    val isLive = botSettings.mode == BotMode.LIVE
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isLive) Colors.RedBack else Colors.YellowBack)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Txt(
                            if (isLive) "Synced with Live Bot: edits affect live orders" else "Synced with Demo Bot (On)",
                            size = 12,
                            color = if (isLive) Colors.Red else Colors.Yellow,
                            weight = FontWeight.Medium,
                        )
                    }
                }
                val strategyDirty = settings.enabled != defaults.enabled ||
                    settings.atrMult != defaults.atrMult ||
                    settings.rr != defaults.rr
                Group(
                    "Strategy",
                    onReset = {
                        guardRiskyEdit("Reset Strategy to default (3x ATR / 2R)") {
                            it.copy(enabled = defaults.enabled, atrMult = defaults.atrMult, rr = defaults.rr)
                        }
                    },
                    resetActive = strategyDirty,
                ) {
                    Line("Active") {
                        Toggle(settings.enabled, "Brkt3 active") { on ->
                            guardRiskyEdit(if (on) "Enable Brkt3 strategy" else "Pause Brkt3 strategy") {
                                it.copy(enabled = on)
                            }
                        }
                    }
                    Line("Time frame") { Txt("1h (on close)", weight = FontWeight.SemiBold) }
                    StopTargetDropdownRow(
                        preset = settings.preset,
                        capMode = settings.capMode,
                        minConfidence = settings.minConfidence,
                        wrByPreset = wrByPreset,
                    ) { picked ->
                        guardRiskyEdit("Change Stop / Target to ${picked.label}") {
                            it.copy(atrMult = picked.atrMult, rr = picked.rr)
                        }
                    }
                }

        val confDirty = settings.minConfidence != defaults.minConfidence ||
            settings.confidenceSizing != defaults.confidenceSizing ||
            settings.tierMult != defaults.tierMult
        Group(
            "Confidence",
            onReset = {
                guardRiskyEdit("Reset Confidence to default (Med+ flat)") {
                    it.copy(
                        minConfidence = defaults.minConfidence,
                        confidenceSizing = defaults.confidenceSizing,
                        tierMult = defaults.tierMult,
                    )
                }
            },
            resetActive = confDirty,
        ) {
            Line("Min confidence") {
                Row {
                    for (tier in BrktConfidenceTier.entries) {
                        val width = if (tier == BrktConfidenceTier.MED) 50 else 46
                        ChoicePill(
                            tier.filterLabel,
                            settings.minConfidence == tier,
                            "Min confidence ${tier.filterLabel}",
                            width = width,
                        ) {
                            if (settings.minConfidence != tier) {
                                guardRiskyEdit("Change Min confidence to ${tier.filterLabel}") {
                                    it.copy(minConfidence = tier)
                                }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .then(if (settings.confidenceSizing) Modifier.lineBelow() else Modifier),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Txt("Variable risk")
                    Txt(
                        if (settings.confidenceSizing) "Scale 1R by tier" else "Flat 1x on all tiers",
                        size = 11,
                        color = Colors.Muted,
                    )
                }
                Toggle(settings.confidenceSizing, "Variable risk") { on ->
                    guardRiskyEdit(if (on) "Enable Variable risk on Live Bot" else "Disable Variable risk on Live Bot") {
                        it.copy(confidenceSizing = on)
                    }
                }
            }
            if (settings.confidenceSizing) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    Arrangement.spacedBy(8.dp),
                ) {
                    TierMultTile(
                        tier = BrktConfidenceTier.LOW,
                        value = settings.tierMult.low,
                        baseRisk = settings.risk,
                        skipped = !BrktConfidenceTier.LOW.meets(settings.minConfidence),
                        modifier = Modifier.weight(1f),
                        onStep = { d ->
                            guardRiskyEdit("Change Low tier risk multiplier") {
                                it.copy(tierMult = it.tierMult.copy(low = stepMultiplier(it.tierMult.low, d)))
                            }
                        },
                    )
                    TierMultTile(
                        tier = BrktConfidenceTier.MED,
                        value = settings.tierMult.med,
                        baseRisk = settings.risk,
                        skipped = !BrktConfidenceTier.MED.meets(settings.minConfidence),
                        modifier = Modifier.weight(1f),
                        onStep = { d ->
                            guardRiskyEdit("Change Med tier risk multiplier") {
                                it.copy(tierMult = it.tierMult.copy(med = stepMultiplier(it.tierMult.med, d)))
                            }
                        },
                    )
                    TierMultTile(
                        tier = BrktConfidenceTier.HIGH,
                        value = settings.tierMult.high,
                        baseRisk = settings.risk,
                        skipped = false,
                        modifier = Modifier.weight(1f),
                        onStep = { d ->
                            guardRiskyEdit("Change High tier risk multiplier") {
                                it.copy(tierMult = it.tierMult.copy(high = stepMultiplier(it.tierMult.high, d)))
                            }
                        },
                    )
                }
            }
        }

        Group(
            "Level hints",
            onReset = { onLevelHints(BrktLevelHints()) },
            resetActive = !levelHints.isDefault,
        ) {
            Row(
                Modifier.fillMaxWidth().height(50.dp).lineBelow(),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Txt("30d / 90d Low sweep")
                    Txt("Green stripe and header chip", size = 11, color = Colors.Muted)
                }
                Toggle(levelHints.showSweep, "30d / 90d Low sweep") { on ->
                    onLevelHints(levelHints.copy(showSweep = on))
                }
            }
            Row(
                Modifier.fillMaxWidth().height(50.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Txt("Lower 30d long")
                    Txt("Amber caution below 50%", size = 11, color = Colors.Muted)
                }
                Toggle(levelHints.showLower30d, "Lower 30d long") { on ->
                    onLevelHints(levelHints.copy(showLower30d = on))
                }
            }
        }

        Group(
            "Enter now",
            onReset = { onRememberEnterNow(false) },
            resetActive = rememberEnterNow,
        ) {
            Row(
                Modifier.fillMaxWidth().height(50.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Txt("Remember Enter now")
                    Txt(
                        if (rememberEnterNow) "Keep Signal or Chase TP/SL" else "Reset to Signal TP/SL each time",
                        size = 11,
                        color = Colors.Muted,
                    )
                }
                Toggle(rememberEnterNow, "Remember Enter now", onRememberEnterNow)
            }
        }

        val orderDirty = settings.risk != defaults.risk || settings.capMode != defaults.capMode
        Group(
            "Order",
            onReset = {
                val resetOrder: (BrktSettings) -> BrktSettings = {
                    it.copy(
                        risk = defaults.risk,
                        maxSl = defaults.maxSl,
                        maxOpen = defaults.maxOpen,
                        maxPerSide = defaults.maxPerSide,
                    )
                }
                if (settings.capMode != defaults.capMode) {
                    guardRiskyEdit("Reset Order to default (${defaults.capMode.pillLabel})", resetOrder)
                } else {
                    onChange(resetOrder)
                }
            },
            resetActive = orderDirty,
        ) {
            NumberLine("Risk per trade (1R)", settings.risk, BRKT_RISK, 0.1, ::brktCents, before = "$", width = 36) { risk ->
                onChange { it.copy(risk = risk) }
            }
            MaxOpenCapBlock(settings.capMode) { picked ->
                guardRiskyEdit("Change Max open cap to ${picked.pillLabel}") {
                    it.copy(maxOpen = picked.maxOpen, maxPerSide = picked.maxPerSide)
                }
            }
            Line("Smallest size", last = true) {
                val small = settings.smallestSize < BRKT_SMALLEST
                val text = dollars(settings.smallestSize) + if (small) ", min is $5" else ""
                Txt(text, color = if (small) Colors.Red else Colors.Text, weight = FontWeight.SemiBold)
            }
        }

        val coinsDirty = settings.volCoins != defaults.volCoins || settings.spikeCoins != defaults.spikeCoins
        Group(
            "Coins a day",
            onReset = {
                guardRiskyEdit("Reset Coins a day to default (${defaults.volCoins}+${defaults.spikeCoins})") {
                    it.copy(volCoins = defaults.volCoins, spikeCoins = defaults.spikeCoins)
                }
            },
            resetActive = coinsDirty,
        ) {
            Line("Top volatility") {
                Row {
                    for (count in BrktSettings.VOL_CHOICES) {
                        CountChoice(count, count == settings.volCoins, "$count volatility coins") {
                            if (count != settings.volCoins) {
                                guardRiskyEdit("Change Top volatility to $count coins") {
                                    it.copy(volCoins = count)
                                }
                            }
                        }
                    }
                }
            }
            Line("Top volume spike", last = true) {
                Row {
                    for (count in BrktSettings.SPIKE_CHOICES) {
                        val label = if (count == 1) "1 volume spike coin" else "$count volume spike coins"
                        CountChoice(count, count == settings.spikeCoins, label) {
                            if (count != settings.spikeCoins) {
                                guardRiskyEdit("Change Top volume spike to $count coins") {
                                    it.copy(spikeCoins = count)
                                }
                            }
                        }
                    }
                }
            }
        }

        Group("Brkt3 rules") {
            Line("Volume / Breakout") {
                Txt("$50M min, 24h range", size = 12, color = Colors.Muted, weight = FontWeight.SemiBold)
            }
            Line("Entry gates") {
                Txt("OI 12h >= -5%, Taker >= 52%", size = 12, color = Colors.Muted, weight = FontWeight.SemiBold)
            }
            Line("Confidence") {
                Txt("Rule C (4/5 or 3/5 + L/S)", size = 12, color = Colors.Muted, weight = FontWeight.SemiBold)
            }
            Line("Risk & filters", last = true) {
                Txt("Max SL 12%, Alt14 + BTC7", size = 12, color = Colors.Muted, weight = FontWeight.SemiBold)
            }
        }
            }
        }

        var renderedLiveEdit by remember { mutableStateOf(pendingLiveEdit) }
        if (pendingLiveEdit != null) renderedLiveEdit = pendingLiveEdit
        val shownLiveEdit = renderedLiveEdit
        DragDismissSheet(
            visible = pendingLiveEdit != null && shownLiveEdit != null,
            onDismiss = { pendingLiveEdit = null },
            scrimLabel = "Cancel change",
            paneTitleText = "Update live strategy",
            sheetBackground = Colors.Sheet,
        ) {
            shownLiveEdit?.let { (desc, _) ->
                Column(
                    Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
                    Arrangement.spacedBy(12.dp),
                ) {
                    Txt("Live Bot is synced and On", size = 16, weight = FontWeight.SemiBold)
                    Txt(
                        "$desc? This takes effect on the next :00 UTC live order.",
                        size = 13,
                        color = Colors.Muted,
                        maxLines = 3,
                    )
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) {
                            WideButton("Cancel", { pendingLiveEdit = null }, main = false)
                        }
                        Box(Modifier.weight(1f)) {
                            WideButton("Apply", {
                                val active = pendingLiveEdit ?: return@WideButton
                                pendingLiveEdit = null
                                onChange(active.second)
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TierMultTile(
    tier: BrktConfidenceTier,
    value: Double,
    baseRisk: Double,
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
                if (skipped) "Skip" else "$${brktCents(baseRisk * value)}",
                size = 11,
                color = Colors.Muted,
            )
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            MultButton("−", "Lower ${tier.label.lowercase()} multiplier") { onStep(-MULT_STEP) }
            Txt("${short(value)}x", size = 12.5, weight = FontWeight.SemiBold)
            MultButton("+", "Raise ${tier.label.lowercase()} multiplier") { onStep(MULT_STEP) }
        }
    }
}

private val TriggerBg = Color(0xFF1B1F28)
private val TriggerBorder = Color(0xFF2A303D)
private val MenuBg = Color(0xFF1A1E26)
private val MenuBorder = Color(0xFF2E3442)
private val MenuActiveBg = Color(0xFF232935)
private val MenuInactiveText = Color(0xFFC5CBD6)

@Composable
private fun StopTargetDropdownRow(
    preset: BrktPreset,
    capMode: BrktCapMode,
    minConfidence: BrktConfidenceTier,
    wrByPreset: Map<BrktPreset, Int>,
    onSelect: (BrktPreset) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val chevronRot = animatedChevronRotation(open)
    val activeWrPct = wrByPreset[preset] ?: preset.staticWrPct(minConfidence)
    Row(
        Modifier.fillMaxWidth().height(50.dp),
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
                    .press("Stop / Target, ${preset.label}") { open = !open }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                Arrangement.spacedBy(6.dp),
                Alignment.CenterVertically,
            ) {
                Txt(preset.label, size = 12, weight = FontWeight.SemiBold)
                IconView(
                    Icon.Down,
                    12,
                    Colors.Muted,
                    2.2,
                    Modifier.graphicsLayer { rotationZ = chevronRot },
                )
            }
            AnimatedDropdownPopup(
                expanded = open,
                onDismissRequest = { open = false },
                alignment = Alignment.TopEnd,
                yOffset = 36.dp,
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
                        Txt("Synced 5y WR", size = 10, color = Colors.Muted, weight = FontWeight.Medium)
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
                                .press("Select ${option.label}") {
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

@Composable
private fun MaxOpenCapBlock(
    selected: BrktCapMode,
    onSelect: (BrktCapMode) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .lineBelow()
            .padding(vertical = 11.dp),
        Arrangement.spacedBy(9.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            Txt("Max open cap")
            Txt(
                selected.caption,
                Modifier.weight(1f),
                size = 11.5,
                color = Colors.Muted,
                align = TextAlign.End,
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
            for (mode in BrktCapMode.entries) {
                val active = mode == selected
                Box(
                    Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) Colors.Selected else Color.Transparent)
                        .press("Max open cap ${mode.pillLabel}") { onSelect(mode) },
                    Alignment.Center,
                ) {
                    Txt(
                        mode.pillLabel,
                        size = 12,
                        color = if (active) Colors.Text else Colors.Muted,
                        weight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun MultButton(symbol: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(22.dp).background(Colors.Selected, RoundedCornerShape(5.dp)).press(label, onClick = onClick),
        Alignment.Center,
    ) { Txt(symbol, size = 14, color = Colors.Muted) }
}
