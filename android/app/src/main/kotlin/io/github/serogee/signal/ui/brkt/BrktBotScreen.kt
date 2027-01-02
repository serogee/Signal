package io.github.serogee.signal.ui.brkt

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.serogee.signal.data.BotAccountSummary
import io.github.serogee.signal.data.BotClosedTrade
import io.github.serogee.signal.data.BotExitReason
import io.github.serogee.signal.data.BotHealthStatus
import io.github.serogee.signal.data.BotLeverageSeverity
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BotOpenPosition
import io.github.serogee.signal.data.BotResults
import io.github.serogee.signal.data.BotResultsPeriod
import io.github.serogee.signal.data.BotRiskMode
import io.github.serogee.signal.data.BotStatus
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktTradeModifier
import io.github.serogee.signal.data.Candle
import io.github.serogee.signal.data.OpenDirection
import io.github.serogee.signal.data.Read
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.TimeDisplay
import io.github.serogee.signal.data.brkt3GatesForTrade
import io.github.serogee.signal.data.computeBotRiskPreview
import io.github.serogee.signal.data.healthStatusFor
import io.github.serogee.signal.data.isLiveBotRecovering
import io.github.serogee.signal.data.isLockedFor
import io.github.serogee.signal.data.lockReasonFor
import io.github.serogee.signal.data.toExecutionInfo
import io.github.serogee.signal.ui.AnimatedDropdownPopup
import io.github.serogee.signal.ui.DragDismissSheet
import io.github.serogee.signal.ui.SideTag
import io.github.serogee.signal.ui.StrategyTitleBar
import io.github.serogee.signal.ui.WideButton
import io.github.serogee.signal.ui.animatedChevronRotation
import io.github.serogee.signal.ui.coins.profitColor
import io.github.serogee.signal.ui.duration
import io.github.serogee.signal.ui.lineBelow
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.settings.short
import io.github.serogee.signal.ui.signed
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import io.github.serogee.signal.ui.theme.textStyle
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt

private val MenuBg = Color(0xFF141820)
private val MenuBorder = Color(0xFF2A3140)
private val PillBorder = Color(0xFF262B35)

enum class BotHistorySpan(val label: String, val of: (BotResults) -> BotResultsPeriod) {
    Day("Day", { it.day }),
    Week("Week", { it.week }),
    Month("Month", { it.month }),
    All("All", { it.all }),
}

private data class PendingBotConfirm(
    val targetMode: BotMode,
    val enableAfter: Boolean,
    val title: String,
    val ctaLabel: String,
)

private fun fmtUsdt(value: Double, signedPrefix: Boolean = false): String {
    val rounded = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
    val plain = rounded.abs().toPlainString()
    return when {
        value < 0 -> "-$plain"
        signedPrefix && value > 0 -> "+$plain"
        else -> plain
    }
}

fun BotClosedTrade.toSnapshot(maxSl: Double = 12.0, useUtcTime: Boolean = false): BrktTradeSnapshot = BrktTradeSnapshot(
    symbol = symbol,
    side = side,
    won = won,
    exitWon = exitWon,
    openedAt = openedAt,
    closedAt = time,
    entry = fillPrice,
    exitPrice = exitPrice,
    stopLoss = stopLoss,
    takeProfit = takeProfit,
    slPct = slPct,
    tpPct = tpPct,
    netR = r,
    priceR = priceR,
    fundingR = fundingR,
    decimals = decimals,
    confidenceScore = confidenceScore,
    confidenceTier = confidenceTier,
    checks = checks,
    brkt3 = brkt3GatesForTrade(side, oiChange12h, takerBuyRatio),
    maxSl = maxSl,
    useUtcTime = useUtcTime,
    sourceLabel = if (mode == BotMode.LIVE) "Live Bot" else "Demo Bot",
    botExecution = toExecutionInfo(),
)

/**
 * Dedicated Bot tab (Brkt3 only; V5 displays clean empty state + Switch to Brkt3).
 * Shows Demo/Live mode dropdown, master switch with confirmation sheet, USDT portfolio + runway,
 * Strategy Info strip, Open trades with TP/SL bar & Close button, and Results-style Closed trades.
 */
@Composable
fun BrktBotScreen(
    strategy: Strategy,
    botSettings: BrktBotSettings,
    appBrkt: BrktSettings,
    status: Read<BotStatus>?,
    results: BotResults?,
    now: Long,
    onSwitchStrategy: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenResults: () -> Unit,
    onEnableOrSwitchMode: (mode: BotMode, enabled: Boolean) -> Unit,
    onTurnOffNow: () -> Unit,
    onClosePosition: (BotOpenPosition) -> Unit,
    onUnlock: () -> Unit,
    onUnlockAndDisableHealthLock: () -> Unit = onUnlock,
    settingsLoaded: Boolean = true,
    timeDisplay: TimeDisplay = TimeDisplay.LOCAL,
    openDirection: OpenDirection = OpenDirection.ENTRY,
    onOpenBinance: (String) -> Unit = {},
    onCopy: (String) -> Unit = {},
    loadSnapshotCandles: suspend (symbol: String, startTime: Long, endTime: Long) -> List<Candle> = { _, _, _ -> emptyList() },
) {
    if (strategy == Strategy.V5) {
        Column(Modifier.fillMaxSize()) {
            BotHeaderBar(
                mode = botSettings.mode,
                enabled = false,
                locked = false,
                strategy = Strategy.V5,
                strategyActive = true,
                onPickMode = null,
                onSwitchStrategy = onSwitchStrategy,
                onOpenSettings = onOpenSettings,
            )
            Column(
                Modifier.fillMaxSize().padding(horizontal = 32.dp),
                Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                Txt("No bot available for V5", size = 16, weight = FontWeight.SemiBold)
                Txt(
                    "Brkt3 Binance Bot only trades Brkt3 signals. V5 signals, alerts, and manual tracking continue normally.",
                    size = 12.5,
                    color = Colors.Muted,
                    align = TextAlign.Center,
                    maxLines = 4,
                )
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Colors.Raised)
                        .border(1.dp, Colors.Line, RoundedCornerShape(10.dp))
                        .press("Switch to Brkt3", onClick = onSwitchStrategy)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    Alignment.Center,
                ) {
                    Txt("Switch to Brkt3", size = 13, weight = FontWeight.SemiBold)
                }
            }
        }
        return
    }

    val liveStatus = status?.value
    val activeMode = botSettings.mode
    val isEnabled = botSettings.enabled
    val isLocked = liveStatus.isLockedFor(activeMode)
    val isRecovering = isLiveBotRecovering(activeMode, isEnabled, isLocked, liveStatus)
    val account = when (activeMode) {
        BotMode.DEMO -> liveStatus?.demo ?: BotAccountSummary(
            walletUsdt = botSettings.demoStartingUsdt,
            freeMarginUsdt = botSettings.demoStartingUsdt,
            startingUsdt = botSettings.demoStartingUsdt,
        )
        BotMode.LIVE -> liveStatus?.live ?: BotAccountSummary(
            walletUsdt = 0.0,
            freeMarginUsdt = 0.0,
            startingUsdt = 0.0,
            runwayR = 0,
        )
    }
    val serverCap = liveStatus?.serverMaxRiskUsd ?: 10.0
    val capMode = botSettings.effectiveCapMode(appBrkt)
    val preview = computeBotRiskPreview(botSettings, account.walletUsdt, capMode, serverCap)
    val openPositions = liveStatus?.openPositions.orEmpty().filter { it.mode == activeMode }
    val maxSlots = capMode.maxOpen

    var historySpan by rememberSaveable { mutableStateOf(BotHistorySpan.Month) }
    var pendingConfirm by remember { mutableStateOf<PendingBotConfirm?>(null) }
    var pendingClose by remember { mutableStateOf<BotOpenPosition?>(null) }
    var unlockConfirmOpen by remember(activeMode) { mutableStateOf(false) }
    var activeSnapshot by remember { mutableStateOf<BrktTradeSnapshot?>(null) }
    var activePositionId by remember(activeMode) { mutableStateOf<String?>(null) }
    var swipedTradeId by remember(activeMode) { mutableStateOf<String?>(null) }

    LaunchedEffect(isLocked) {
        if (!isLocked) unlockConfirmOpen = false
    }

    val activePosition = openPositions.find { it.tradeId == activePositionId }
    LaunchedEffect(activePositionId, activePosition) {
        if (activePositionId != null && activePosition == null) activePositionId = null
    }
    LaunchedEffect(pendingClose?.tradeId, openPositions) {
        val target = pendingClose ?: return@LaunchedEffect
        if (openPositions.none { it.tradeId == target.tradeId }) pendingClose = null
    }

    val useUtc = timeDisplay == TimeDisplay.UTC
    val period = results?.let { historySpan.of(it) }
    val recentTrades = period?.recent.orEmpty()
    val groupedTrades = remember(recentTrades, useUtc) {
        groupByBrktMonth(
            items = recentTrades,
            yearMonthOf = { brktYearMonthOf(it.time, useUtc = useUtc) },
            keyOf = { idx, tr -> "bot-${tr.tradeId}-$idx" },
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BotHeaderBar(
                mode = activeMode,
                enabled = isEnabled,
                locked = isLocked,
                recovering = isRecovering,
                strategy = Strategy.BRKT,
                strategyActive = appBrkt.enabled,
                onPickMode = { picked ->
                    if (picked != activeMode) {
                        pendingConfirm = PendingBotConfirm(
                            targetMode = picked,
                            enableAfter = isEnabled,
                            title = "Switch to ${picked.title}",
                            ctaLabel = "Switch to ${picked.title}",
                        )
                    }
                },
                onSwitchStrategy = onSwitchStrategy,
                onOpenSettings = onOpenSettings,
            )

            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 18.dp)) {
                // Waiting for server bot status banner (e.g. server running pre-bot version)
                if (status != null && liveStatus == null) {
                    item("no-bot-status") {
                        Box(
                            Modifier
                                .padding(start = 16.dp, top = 12.dp, end = 16.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Colors.YellowBack)
                                .padding(12.dp),
                        ) {
                            Txt(
                                "Waiting for server bot status. Update or restart the server to run Demo or Live Bot.",
                                size = 12,
                                color = Colors.Yellow,
                                weight = FontWeight.Medium,
                                maxLines = 2,
                            )
                        }
                    }
                }

                // Locked banner with smooth expand/collapse animation
                item("locked-banner") {
                    AnimatedVisibility(
                        visible = isLocked,
                        enter = expandVertically(tween(220, easing = BrktEase)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(180, easing = BrktEase)) + fadeOut(tween(140)),
                    ) {
                        Column(
                            Modifier
                                .padding(start = 16.dp, top = 12.dp, end = 16.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Colors.RedBack)
                                .padding(12.dp),
                            Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                Arrangement.SpaceBetween,
                                Alignment.CenterVertically,
                            ) {
                                Txt("Bot locked", size = 13, color = Colors.Red, weight = FontWeight.SemiBold)
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Colors.Red)
                                        .press("Unlock bot") { unlockConfirmOpen = true }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Txt("Unlock", size = 11.5, color = Colors.OnRed, weight = FontWeight.SemiBold)
                                }
                            }
                            Txt(
                                liveStatus.lockReasonFor(activeMode)
                                    ?: "Safety lock engaged. New entries halted; existing SL/TP stays armed.",
                                size = 12,
                                color = Colors.Red,
                                maxLines = 3,
                            )
                        }
                    }
                }

                // Missing Mainnet keys banner in Live Bot mode
                if (activeMode == BotMode.LIVE && liveStatus != null && !liveStatus.hasLiveKeys) {
                    item("no-keys") {
                        Box(
                            Modifier
                                .padding(start = 16.dp, top = 12.dp, end = 16.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Colors.YellowBack)
                                .padding(12.dp),
                        ) {
                            Txt(
                                "Add Binance API keys to .env to enable Live Bot",
                                size = 12,
                                color = Colors.Yellow,
                                weight = FontWeight.Medium,
                                maxLines = 2,
                            )
                        }
                    }
                }

                // Portfolio & Master Switch Header
                item("portfolio") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .lineBelow()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            Arrangement.SpaceBetween,
                            Alignment.Top,
                        ) {
                            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                                val liveUnavailable = activeMode == BotMode.LIVE && (liveStatus == null || !liveStatus.hasLiveKeys)
                                Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                                    Txt(
                                        if (activeMode == BotMode.LIVE) "Futures wallet" else "Demo portfolio",
                                        size = 12,
                                        color = Colors.Muted,
                                    )
                                    if (!liveUnavailable) {
                                        val lowRunway = preview.runwayR < 33
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(if (lowRunway) Colors.RedBack else Colors.GreenBack)
                                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                        ) {
                                            Txt(
                                                "${preview.runwayR}R runway",
                                                size = 10.5,
                                                color = if (lowRunway) Colors.Red else Colors.Green,
                                                weight = FontWeight.Medium,
                                            )
                                        }
                                    }
                                }
                                Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.Bottom) {
                                    if (liveUnavailable) {
                                        Txt("-", size = 24, color = Colors.Muted, weight = FontWeight.SemiBold, lineHeight = 1.15)
                                    } else {
                                        Txt(fmtUsdt(account.walletUsdt), size = 24, weight = FontWeight.SemiBold, lineHeight = 1.15)
                                        Txt("USDT", size = 12, color = Colors.Muted, weight = FontWeight.SemiBold)
                                        if (openPositions.isNotEmpty() || account.unrealizedPnlUsdt != 0.0) {
                                            val pnlCol = profitColor(account.unrealizedPnlUsdt)
                                            Txt(
                                                "${fmtUsdt(account.unrealizedPnlUsdt, signedPrefix = true)} open",
                                                size = 12,
                                                color = pnlCol,
                                                weight = FontWeight.Medium,
                                            )
                                        }
                                    }
                                }
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val statusText = when {
                                    isLocked -> "Locked"
                                    isRecovering -> "Recovering..."
                                    isEnabled && activeMode == BotMode.DEMO -> "Demo On"
                                    isEnabled && activeMode == BotMode.LIVE -> "Live On"
                                    else -> "Paused"
                                }
                                val targetStatusColor = when {
                                    isLocked -> Colors.Red
                                    isRecovering -> Colors.Yellow
                                    isEnabled && activeMode == BotMode.DEMO -> Colors.Orange
                                    isEnabled && activeMode == BotMode.LIVE -> Colors.Green
                                    else -> Colors.Muted
                                }
                                val statusColor by animateColorAsState(
                                    targetValue = targetStatusColor,
                                    animationSpec = tween(220),
                                    label = "botStatusColor",
                                )
                                Txt(statusText, size = 11.5, color = statusColor, weight = FontWeight.Medium)
                                BotModeSwitch(
                                    on = isEnabled,
                                    mode = activeMode,
                                    locked = isLocked,
                                    recovering = isRecovering,
                                    onToggle = { wantOn ->
                                        if (!wantOn) {
                                            onTurnOffNow()
                                        } else if (isLocked) {
                                            unlockConfirmOpen = true
                                        } else {
                                            pendingConfirm = PendingBotConfirm(
                                                targetMode = activeMode,
                                                enableAfter = true,
                                                title = "Enable ${activeMode.title}",
                                                ctaLabel = "Turn ${activeMode.title} On",
                                            )
                                        }
                                    },
                                )
                            }
                        }

                        // 4-column telemetry grid
                        val liveUnavailable = activeMode == BotMode.LIVE && (liveStatus == null || !liveStatus.hasLiveKeys)
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                            PortfolioStat(
                                "Free",
                                if (liveUnavailable) "-" else "${fmtUsdt(account.freeMarginUsdt)} USDT",
                                Modifier.weight(1f),
                                valueColor = if (liveUnavailable) Colors.Muted else Colors.Text,
                            )
                            PortfolioStat(
                                "1R risk",
                                if (liveUnavailable) "-" else "${fmtUsdt(preview.effectiveRiskUsdt)} USDT",
                                Modifier.weight(1f),
                                valueColor = if (liveUnavailable) Colors.Muted else Colors.Text,
                            )
                            PortfolioStat("Margin", "Iso ${botSettings.leverage}x", Modifier.weight(1f))
                            val health = liveStatus.healthStatusFor(activeMode)
                            val healthColor = when (health) {
                                BotHealthStatus.FAILING -> Colors.Red
                                BotHealthStatus.WATCH -> Colors.Yellow
                                BotHealthStatus.NORMAL -> Colors.Green
                                BotHealthStatus.TOO_EARLY, null -> Colors.Muted
                            }
                            PortfolioStat(
                                "Health",
                                health?.label ?: "-",
                                Modifier.weight(1f),
                                valueColor = healthColor,
                                alignEnd = true,
                            )
                        }

                        if (!liveUnavailable && account.walletUsdt > 0.0 && preview.floored) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Colors.YellowBack)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Txt(
                                    "Minimum 0.65 USDT floor active (${BigDecimal.valueOf(preview.effectiveRiskShare * 100.0).setScale(1, RoundingMode.HALF_UP)}% of wallet)",
                                    size = 11.5,
                                    color = Colors.Yellow,
                                    maxLines = 2,
                                )
                            }
                        }

                        if (!liveUnavailable && account.walletUsdt > 0.0 && (preview.severity == BotLeverageSeverity.INCOMPATIBLE || preview.severity == BotLeverageSeverity.TIGHT)) {
                            val isRed = preview.severity == BotLeverageSeverity.INCOMPATIBLE
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isRed) Colors.RedBack else Colors.YellowBack)
                                    .press("Edit leverage", onClick = onOpenSettings)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Txt(
                                    "Peak margin ~${preview.peakMarginPct.roundToInt()}%: raise leverage or lower risk",
                                    size = 11.5,
                                    color = if (isRed) Colors.Red else Colors.Yellow,
                                )
                            }
                        }
                    }
                }

                // Strategy Info strip
                item("strategy-strip") {
                    val preset = botSettings.effectivePreset(appBrkt)
                    val conf = botSettings.effectiveMinConfidence(appBrkt)
                    val riskPart = if (botSettings.riskMode == BotRiskMode.FIXED) {
                        "${fmtUsdt(botSettings.fixedRiskUsdt)} USDT"
                    } else {
                        "${short(botSettings.riskPct)}%"
                    }
                    val summary = "${preset.label}, ${conf.filterLabel}, ${capMode.pillLabel}, $riskPart, ${botSettings.tpOrderType.label} TP"
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Colors.Tile)
                            .lineBelow()
                            .press("Edit bot strategy", onClick = onOpenSettings)
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        Arrangement.spacedBy(8.dp),
                        Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (botSettings.syncStrategy) Colors.GreenBack else Colors.YellowBack)
                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                        ) {
                            Txt(
                                if (botSettings.syncStrategy) "Synced" else "Custom",
                                size = 10.5,
                                color = if (botSettings.syncStrategy) Colors.Green else Colors.Yellow,
                                weight = FontWeight.Medium,
                            )
                        }
                        Txt(summary, Modifier.weight(1f), size = 11.5, color = Colors.Muted)
                        Txt("Edit >", size = 11.5, color = Colors.Faint)
                    }
                }

                // Open Trades header + rows
                item("open-header") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 6.dp),
                        Arrangement.spacedBy(8.dp),
                        Alignment.CenterVertically,
                    ) {
                        Txt("Open trades", size = 13.5, color = Colors.Muted, weight = FontWeight.SemiBold)
                        val capText = if (maxSlots > 0) "${openPositions.size} / $maxSlots" else "${openPositions.size}"
                        Txt(capText, size = 12, color = Colors.Faint)
                        Box(Modifier.weight(1f).height(1.dp).background(Colors.Line))
                        Txt("TP/SL", size = 11.5, color = Colors.Faint)
                    }
                }

                if (openPositions.isEmpty()) {
                    item("open-empty") {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Txt(
                                if (isEnabled) "No open ${activeMode.title} positions. Waiting for :00 UTC signals."
                                else "Bot is paused. Turn On to automate :00 UTC Brkt3 breakouts.",
                                size = 12,
                                color = Colors.Muted,
                                maxLines = 2,
                            )
                        }
                    }
                } else {
                    items(openPositions, key = { it.tradeId }) { pos ->
                        BotOpenPositionRow(
                            pos = pos,
                            openDirection = openDirection,
                            isSwiped = swipedTradeId == pos.tradeId,
                            modifier = Modifier.animateItem(),
                            onSwipedChange = { open ->
                                swipedTradeId = if (open) pos.tradeId else if (swipedTradeId == pos.tradeId) null else swipedTradeId
                            },
                            onOpenDetails = {
                                swipedTradeId = null
                                activeSnapshot = null
                                activePositionId = pos.tradeId
                            },
                            onClose = {
                                swipedTradeId = null
                                activePositionId = null
                                pendingClose = pos
                            },
                        )
                    }
                }

                // Closed Trades section (exact Results style)
                item("closed-header") {
                    Column(
                        Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 4.dp),
                        Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically,
                        ) {
                            Txt("Closed trades", size = 13, weight = FontWeight.SemiBold)
                            Row(Modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                                Txt("${recentTrades.size} shown", size = 12, color = Colors.Muted)
                                Txt(
                                    "Results >",
                                    Modifier.press("Open Results", onClick = onOpenResults),
                                    size = 12,
                                    color = Colors.Blue,
                                    weight = FontWeight.Medium,
                                )
                            }
                        }
                        BrktSegmentSwitch(
                            labels = BotHistorySpan.entries.map { it.label },
                            selectedIndex = BotHistorySpan.entries.indexOf(historySpan),
                            trackColor = Colors.Surface,
                            thumbColor = Colors.Selected,
                            modifier = Modifier.fillMaxWidth(),
                            trackHeight = 34.dp,
                            trackPad = 3.dp,
                            textSize = 12.0,
                            contentDescOf = { "Bot history $it" },
                        ) { idx ->
                            historySpan = BotHistorySpan.entries[idx]
                        }
                    }
                }

                if (groupedTrades.isEmpty()) {
                    item("closed-empty") {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp), Alignment.Center) {
                            Txt("No closed ${activeMode.title} trades in ${historySpan.label}", size = 12, color = Colors.Muted)
                        }
                    }
                } else {
                    items(groupedTrades, key = { it.key }) { entry ->
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            when (entry) {
                                is BrktGroupedItem.Header -> BrktMonthSeparator(entry.label)
                                is BrktGroupedItem.Entry -> {
                                    val tr = entry.item
                                    val isManual = tr.exitReason == BotExitReason.MANUAL_CLOSE
                                    BrktUnifiedTradeRow(
                                        won = tr.won,
                                        primaryLabel = symbolText(tr.symbol),
                                        side = tr.side,
                                        confidenceTier = tr.confidenceTier,
                                        confidenceScore = tr.confidenceScore,
                                        slPct = tr.slPct,
                                        timestampText = brktRowTimestamp(tr.time, now, useUtc = useUtc),
                                        r = tr.r,
                                        durationText = duration((tr.time - tr.openedAt).coerceAtLeast(0L)),
                                        showDivider = entry.showDivider,
                                        modifierTag = if (isManual) BrktTradeModifier.MANUAL_ACTIVE else null,
                                        onClick = {
                                            activePositionId = null
                                            swipedTradeId = null
                                            activeSnapshot = tr.toSnapshot(maxSl = appBrkt.maxSl, useUtcTime = useUtc)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Confirmation / Warning sheet on enable or mode switch
        var renderedConfirm by remember { mutableStateOf(pendingConfirm) }
        if (pendingConfirm != null) renderedConfirm = pendingConfirm
        val shownConfirm = renderedConfirm
        DragDismissSheet(
            visible = pendingConfirm != null && shownConfirm != null,
            onDismiss = { pendingConfirm = null },
            scrimLabel = "Cancel",
            paneTitleText = shownConfirm?.title,
            sheetBackground = Colors.Sheet,
        ) {
            shownConfirm?.let { confirm ->
                val isLiveTarget = confirm.targetMode == BotMode.LIVE
                val statusLoading = isLiveTarget && liveStatus == null
                val targetAcc = when (confirm.targetMode) {
                    BotMode.DEMO -> liveStatus?.demo ?: BotAccountSummary(
                        walletUsdt = botSettings.demoStartingUsdt,
                        freeMarginUsdt = botSettings.demoStartingUsdt,
                        startingUsdt = botSettings.demoStartingUsdt,
                    )
                    BotMode.LIVE -> liveStatus?.live ?: BotAccountSummary(
                        walletUsdt = 0.0,
                        freeMarginUsdt = 0.0,
                        startingUsdt = 0.0,
                        runwayR = 0,
                    )
                }
                val targetPreview = computeBotRiskPreview(
                    botSettings.copy(mode = confirm.targetMode),
                    targetAcc.walletUsdt,
                    capMode,
                    serverCap,
                )
                val warningText = when {
                    isLiveTarget && confirm.enableAfter ->
                        "Real Binance USDT-M Futures orders will execute automatically at :00 UTC using Isolated ${botSettings.leverage}x margin."
                    isLiveTarget ->
                        "Switches to Live Bot (stays paused). Turning it On will execute real Binance USDT-M Futures orders at :00 UTC using Isolated ${botSettings.leverage}x margin."
                    confirm.enableAfter ->
                        "Virtual Demo Bot runs on live Mainnet prices with 0.10% slippage, real funding, and zero real money at risk."
                    else ->
                        "Switches to Virtual Demo Bot (stays paused). Runs on live Mainnet prices with zero real money at risk once turned On."
                }
                Column(
                    Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
                    Arrangement.spacedBy(12.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Txt(confirm.title, size = 16, weight = FontWeight.SemiBold)
                        Txt(
                            "Cancel",
                            Modifier.press("Cancel") { pendingConfirm = null },
                            size = 13,
                            color = Colors.Muted,
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isLiveTarget) Colors.RedBack else Colors.OrangeBack)
                            .padding(11.dp),
                    ) {
                        Txt(
                            warningText,
                            size = 12,
                            color = if (isLiveTarget) Colors.Red else Colors.Orange,
                            maxLines = 3,
                        )
                    }
                    val missingLiveKeys = isLiveTarget && liveStatus != null && !liveStatus.hasLiveKeys
                    val hideLiveNumbers = statusLoading || missingLiveKeys
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Colors.Surface)
                            .padding(horizontal = 12.dp),
                    ) {
                        ConfirmRow(
                            if (isLiveTarget) "Futures wallet" else "Demo portfolio",
                            when {
                                statusLoading -> "Waiting for server"
                                missingLiveKeys -> "-"
                                else -> "${fmtUsdt(targetAcc.walletUsdt)} USDT"
                            },
                            valueColor = if (missingLiveKeys) Colors.Muted else Colors.Text,
                        )
                        ConfirmRow(
                            "Effective 1R / Runway",
                            if (hideLiveNumbers) "-" else "${fmtUsdt(targetPreview.effectiveRiskUsdt)} USDT (${targetPreview.runwayR}R)",
                            valueColor = if (hideLiveNumbers) Colors.Muted else Colors.Text,
                        )
                        ConfirmRow(
                            "Peak margin (${capMode.pillLabel})",
                            if (hideLiveNumbers || targetAcc.walletUsdt <= 0.0) "-" else "${targetPreview.peakMarginPct.roundToInt()}% of wallet",
                            valueColor = if (hideLiveNumbers || targetAcc.walletUsdt <= 0.0) Colors.Muted else Colors.Text,
                        )
                        ConfirmRow(
                            "Safety lock / Margin",
                            "${if (botSettings.lockOnFailingHealth) "Failing health" else "Loss lock only"}, Iso ${botSettings.leverage}x",
                            last = true,
                        )
                    }
                    WideButton(
                        text = when {
                            statusLoading -> "Waiting for server status"
                            missingLiveKeys -> "API keys required in .env"
                            else -> confirm.ctaLabel
                        },
                        onClick = {
                            val active = pendingConfirm ?: return@WideButton
                            pendingConfirm = null
                            onEnableOrSwitchMode(active.targetMode, active.enableAfter)
                        },
                        enabled = !statusLoading && !missingLiveKeys,
                    )
                }
            }
        }

        // Unlock confirmation sheet (prevents accidental 1-tap unlock after safety lock)
        DragDismissSheet(
            visible = unlockConfirmOpen,
            onDismiss = { unlockConfirmOpen = false },
            scrimLabel = "Cancel unlock",
            paneTitleText = "Unlock ${activeMode.title}",
            sheetBackground = Colors.Sheet,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                Txt("Unlock ${activeMode.title}?", size = 16, weight = FontWeight.SemiBold)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Colors.RedBack)
                        .padding(11.dp),
                ) {
                    Txt(
                        liveStatus.lockReasonFor(activeMode)
                            ?: "Safety lock engaged. New entries are halted until unlocked.",
                        size = 12,
                        color = Colors.Red,
                        maxLines = 3,
                    )
                }
                Txt(
                    "Unlocking resumes :00 UTC entries after confirming the issue is resolved. Existing SL and TP orders stay armed.",
                    size = 12.5,
                    color = Colors.Muted,
                    maxLines = 3,
                )
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        WideButton("Cancel", { unlockConfirmOpen = false }, main = false)
                    }
                    Box(Modifier.weight(1f)) {
                        WideButton("Unlock", {
                            if (!unlockConfirmOpen) return@WideButton
                            unlockConfirmOpen = false
                            onUnlock()
                        })
                    }
                }
                if (botSettings.lockOnFailingHealth) {
                    WideButton(
                        text = "Unlock & turn off Lock on Failing",
                        onClick = {
                            if (!unlockConfirmOpen || !settingsLoaded) return@WideButton
                            unlockConfirmOpen = false
                            onUnlockAndDisableHealthLock()
                        },
                        main = false,
                        enabled = settingsLoaded,
                    )
                }
            }
        }

        // Manual Close confirmation sheet (triggered from swipe-left Close)
        var renderedClose by remember { mutableStateOf(pendingClose) }
        if (pendingClose != null) renderedClose = pendingClose
        val shownClose = renderedClose
        DragDismissSheet(
            visible = pendingClose != null && shownClose != null,
            onDismiss = { pendingClose = null },
            scrimLabel = "Cancel close",
            paneTitleText = shownClose?.let { "Close ${it.symbol}" },
            sheetBackground = Colors.Sheet,
        ) {
            shownClose?.let { pos ->
                BotCloseConfirmContent(
                    pos = pos,
                    onCancel = { pendingClose = null },
                    onConfirm = {
                        val target = pendingClose ?: return@BotCloseConfirmContent
                        pendingClose = null
                        onClosePosition(target)
                    },
                )
            }
        }

        BrktBotPositionSheet(
            position = activePosition,
            now = now,
            loadCandles = loadSnapshotCandles,
            onOpenBinance = onOpenBinance,
            onClosePosition = onClosePosition,
            onCopy = onCopy,
            onDismiss = { activePositionId = null },
        )

        BrktTradeSnapshotSheet(
            snapshot = activeSnapshot,
            loadCandles = loadSnapshotCandles,
            onDismiss = { activeSnapshot = null },
        )
    }
}

@Composable
private fun BotHeaderBar(
    mode: BotMode,
    enabled: Boolean,
    locked: Boolean,
    recovering: Boolean = false,
    strategy: Strategy,
    strategyActive: Boolean = true,
    onPickMode: ((BotMode) -> Unit)?,
    onSwitchStrategy: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val targetDotColor = when {
        locked -> Colors.Red
        recovering -> Colors.Yellow
        mode == BotMode.LIVE -> Colors.Green
        else -> Colors.Orange
    }
    val dotColor by animateColorAsState(
        targetValue = targetDotColor,
        animationSpec = tween(220),
        label = "botHeaderDot",
    )
    val modeColor = if (mode == BotMode.LIVE) Colors.Green else Colors.Orange
    val modeBg = if (mode == BotMode.LIVE) Colors.GreenBack else Colors.OrangeBack
    val modeShort = if (mode == BotMode.LIVE) "Live" else "Demo"
    val chevronRot = animatedChevronRotation(menuOpen)

    StrategyTitleBar(
        title = "Bot",
        strategy = strategy,
        active = strategyActive,
        onSwitch = onSwitchStrategy,
        leadingDot = if (strategy == Strategy.BRKT) dotColor else null,
    ) {
        if (strategy == Strategy.BRKT) {
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Box {
                    Row(
                        Modifier
                            .height(28.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(modeBg)
                            .border(1.dp, modeColor.copy(alpha = 0.42f), RoundedCornerShape(7.dp))
                            .then(
                                if (onPickMode != null) {
                                    Modifier.press("Bot mode, ${mode.title}") { menuOpen = !menuOpen }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(start = 8.dp, end = 6.dp),
                        Arrangement.spacedBy(5.dp),
                        Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(6.dp).background(modeColor, CircleShape))
                        Txt(modeShort, size = 12, color = modeColor, weight = FontWeight.SemiBold)
                        IconView(
                            Icon.Down,
                            11,
                            modeColor,
                            2.2,
                            Modifier.graphicsLayer { rotationZ = chevronRot },
                        )
                    }
                    if (onPickMode != null) {
                        AnimatedDropdownPopup(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            alignment = Alignment.TopEnd,
                            yOffset = 34.dp,
                        ) {
                            Column(
                                Modifier
                                    .width(228.dp)
                                    .shadow(16.dp, RoundedCornerShape(12.dp))
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MenuBg)
                                    .border(1.dp, MenuBorder, RoundedCornerShape(12.dp))
                                    .padding(6.dp),
                                Arrangement.spacedBy(2.dp),
                            ) {
                                BotModeMenuRow(
                                    title = "Demo Bot",
                                    subtitle = "Virtual USDT, real Mainnet prices",
                                    dotColor = Colors.Orange,
                                    selected = mode == BotMode.DEMO,
                                ) {
                                    menuOpen = false
                                    onPickMode(BotMode.DEMO)
                                }
                                Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
                                BotModeMenuRow(
                                    title = "Live Bot",
                                    subtitle = "Real Binance Futures USDT",
                                    dotColor = Colors.Green,
                                    selected = mode == BotMode.LIVE,
                                ) {
                                    menuOpen = false
                                    onPickMode(BotMode.LIVE)
                                }
                            }
                        }
                    }
                }
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Colors.Surface)
                        .border(1.dp, PillBorder, RoundedCornerShape(7.dp))
                        .press("Bot settings", onClick = onOpenSettings),
                    Alignment.Center,
                ) {
                    IconView(Icon.Settings, 15, if (enabled) Colors.Text else Colors.Muted, 2.0)
                }
            }
        }
    }
}

@Composable
private fun BotModeMenuRow(
    title: String,
    subtitle: String,
    dotColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .press("Select $title", onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(dotColor, CircleShape))
                Txt(title, size = 13, color = dotColor, weight = FontWeight.SemiBold)
            }
            Txt(subtitle, size = 11, color = Colors.Muted)
        }
        if (selected) IconView(Icon.Check, 14, dotColor, 2.4)
    }
}

@Composable
private fun BotModeSwitch(
    on: Boolean,
    mode: BotMode,
    locked: Boolean,
    recovering: Boolean = false,
    onToggle: (Boolean) -> Unit,
) {
    val place by animateFloatAsState(if (on) 1f else 0f, label = "botSwitch")
    val targetActiveColor = when {
        locked -> Colors.Red
        recovering -> Colors.Yellow
        mode == BotMode.DEMO -> Colors.Orange
        else -> Colors.Green
    }
    val activeColor by animateColorAsState(
        targetValue = targetActiveColor,
        animationSpec = tween(220),
        label = "botSwitchColor",
    )
    val thumbOnColor = if (locked) Colors.OnRed else Colors.OnGreen
    Box(
        Modifier
            .height(30.dp)
            .press("Toggle ${mode.title}", role = Role.Switch) { onToggle(!on) },
        Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .size(44.dp, 24.dp)
                .background(lerp(Colors.Tag, activeColor, place), RoundedCornerShape(12.dp)),
        )
        Box(
            Modifier
                .offset { IntOffset((3 + 20 * place).dp.roundToPx(), 0) }
                .size(18.dp)
                .background(lerp(Colors.Muted, thumbOnColor, place), CircleShape),
        )
    }
}

@Composable
private fun PortfolioStat(
    label: String,
    value: String,
    modifier: Modifier,
    valueColor: Color = Colors.Text,
    alignEnd: Boolean = false,
) {
    Column(modifier, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Txt(label, size = 11, color = Colors.Muted)
        Txt(value, size = 12, color = valueColor, weight = FontWeight.SemiBold)
    }
}

private val SWIPE_CLOSE_WIDTH = 82.dp
private val BOT_PNL_WIDTH = 64.dp

@Composable
private fun BotOpenPositionRow(
    pos: BotOpenPosition,
    openDirection: OpenDirection,
    isSwiped: Boolean,
    modifier: Modifier = Modifier,
    onSwipedChange: (Boolean) -> Unit,
    onOpenDetails: () -> Unit,
    onClose: () -> Unit,
) {
    val pnlColor = profitColor(pos.unrealizedPnlUsdt)
    val density = LocalDensity.current
    val revealPx = with(density) { SWIPE_CLOSE_WIDTH.toPx() }
    val offsetX = remember(pos.tradeId) { Animatable(0f) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(isSwiped, revealPx) {
        val target = if (isSwiped) -revealPx else 0f
        if (offsetX.value != target) {
            offsetX.animateTo(target, tween(200, easing = BrktEase))
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(66.dp)
            .clipToBounds()
            .lineBelow(),
    ) {
        // Revealed right-edge Close action behind the sliding 66dp row (composed only when dragged/swiped)
        if (isSwiped || offsetX.value < -1f) {
            Row(
                Modifier
                    .align(Alignment.CenterEnd)
                    .width(SWIPE_CLOSE_WIDTH)
                    .fillMaxHeight()
                    .background(Colors.RedBack)
                    .press("Close ${pos.symbol}", onClick = onClose),
                Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                Alignment.CenterVertically,
            ) {
                IconView(Icon.Cross, 13, Colors.Red, 2.2)
                Txt("Close", size = 12, color = Colors.Red, weight = FontWeight.SemiBold)
            }
        }

        // Foreground 66dp row matching Coins tab (176dp BrktOrderProgressBar)
        Row(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .background(Colors.Black)
                .draggable(
                    state = rememberDraggableState { delta ->
                        val next = (offsetX.value + delta).coerceIn(-revealPx, 0f)
                        scope.launch { offsetX.snapTo(next) }
                    },
                    orientation = Orientation.Horizontal,
                    onDragStopped = { velocity ->
                        val flingPx = with(density) { 600.dp.toPx() }
                        val shouldOpen = when {
                            velocity > flingPx -> false
                            velocity < -flingPx -> true
                            else -> offsetX.value < -revealPx * 0.42f
                        }
                        onSwipedChange(shouldOpen)
                        scope.launch {
                            offsetX.animateTo(if (shouldOpen) -revealPx else 0f, tween(200, easing = BrktEase))
                        }
                    },
                )
                .press("Inspect ${pos.symbol}") {
                    if (isSwiped || offsetX.value < -4f) {
                        onSwipedChange(false)
                    } else {
                        onOpenDetails()
                    }
                }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Txt(symbolText(pos.symbol, 10), size = 15, weight = FontWeight.SemiBold)
                Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                    SideTag(pos.side)
                    val armedLabel = when {
                        pos.slArmed && pos.tpArmed -> "SL/TP"
                        pos.slArmed -> "SL only"
                        else -> "Unarmed"
                    }
                    val armedColor = if (pos.slArmed && pos.tpArmed) Colors.Green else if (pos.slArmed) Colors.Yellow else Colors.Red
                    val armedBg = if (pos.slArmed && pos.tpArmed) Colors.GreenBack else if (pos.slArmed) Colors.YellowBack else Colors.RedBack
                    Box(
                        Modifier.clip(RoundedCornerShape(4.dp)).background(armedBg).padding(horizontal = 5.dp, vertical = 1.dp),
                    ) { Txt(armedLabel, size = 10, color = armedColor, weight = FontWeight.Medium) }
                }
            }
            Box(
                Modifier
                    .padding(start = 8.dp)
                    .fillMaxHeight()
                    .width(BRKT_ORDER_BAR_WIDTH)
                    .padding(end = 4.dp),
                Alignment.CenterStart,
            ) {
                BrktOrderProgressBar(
                    side = pos.side,
                    entry = pos.fillPrice,
                    stopLoss = pos.stopLoss,
                    takeProfit = pos.takeProfit,
                    currentPrice = pos.markPrice,
                    profit = pos.unrealizedPnlUsdt,
                    decimals = pos.decimals,
                    openDirection = openDirection,
                )
            }
            Column(
                Modifier.padding(start = 4.dp).width(BOT_PNL_WIDTH),
                horizontalAlignment = Alignment.End,
            ) {
                BasicText(
                    formatSignedDollar(pos.unrealizedPnlUsdt),
                    style = textStyle(14, pnlColor, FontWeight.SemiBold, TextAlign.End),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(10.sp, 14.sp, 0.5.sp),
                )
                Txt("${signed(pos.unrealizedR, 2)}R", size = 12, color = pnlColor)
            }
        }
    }
}

@Composable
private fun ConfirmRow(label: String, value: String, last: Boolean = false, valueColor: Color = Colors.Text) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (last) Modifier else Modifier.lineBelow())
            .padding(vertical = 9.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Txt(label, size = 12, color = Colors.Muted)
        Txt(value, size = 12, color = valueColor, weight = FontWeight.SemiBold)
    }
}
