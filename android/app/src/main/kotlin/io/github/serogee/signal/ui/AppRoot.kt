package io.github.serogee.signal.ui

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.signal.SignalApp
import io.github.serogee.signal.alerts.notifications
import io.github.serogee.signal.data.AccountState
import io.github.serogee.signal.data.BotActionKind
import io.github.serogee.signal.data.BotMode
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.isLiveBotRecovering
import io.github.serogee.signal.data.isLockedFor
import io.github.serogee.signal.data.lockAtFor
import io.github.serogee.signal.ui.alerts.AlertsScreen
import io.github.serogee.signal.ui.brkt.BrktAlertsScreen
import io.github.serogee.signal.ui.brkt.BrktBotScreen
import io.github.serogee.signal.ui.brkt.BrktCoinPanelHost
import io.github.serogee.signal.ui.brkt.BrktCoinsTab
import io.github.serogee.signal.ui.brkt.BrktEase
import io.github.serogee.signal.ui.brkt.BrktResultsScreen
import io.github.serogee.signal.ui.brkt.rememberBrktCoins
import io.github.serogee.signal.ui.coins.CoinPanelHost
import io.github.serogee.signal.ui.coins.CoinsTab
import io.github.serogee.signal.ui.coins.copy
import io.github.serogee.signal.ui.coins.openBinance
import io.github.serogee.signal.ui.coins.rememberCoins
import io.github.serogee.signal.ui.results.ResultsScreen
import io.github.serogee.signal.ui.scan.AddCoinPage
import io.github.serogee.signal.ui.scan.ScanTab
import io.github.serogee.signal.ui.settings.BrktBotSettingsPage
import io.github.serogee.signal.ui.settings.BrktSettingsPage
import io.github.serogee.signal.ui.settings.NotificationsPage
import io.github.serogee.signal.ui.settings.PhoneSetupPage
import io.github.serogee.signal.ui.settings.SettingsScreen
import io.github.serogee.signal.ui.settings.TimeFrameSheet
import io.github.serogee.signal.ui.settings.V5SettingsPage
import io.github.serogee.signal.ui.settings.nextUpdateStep
import io.github.serogee.signal.ui.settings.rememberBrktBotSettings
import io.github.serogee.signal.ui.settings.rememberBrktSettings
import io.github.serogee.signal.ui.settings.rememberSettings
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

enum class Tab(val icon: Icon) {
    Coins(Icon.Coins),
    Bot(Icon.Bot),
    Results(Icon.Results),
    Alerts(Icon.Bell),
    Settings(Icon.Settings),
}

/** A screen that opens over the tabs. */
private enum class Page { AddCoin, Scan, V5Settings, BrktSettings, BrktBotSettings, Notifications, PhoneSetup }

@Composable
fun AppRoot(app: SignalApp) = AppFrame {
    val account by app.account.state.collectAsStateWithLifecycle()
    if (account == AccountState.Owner) {
        MainScreens(app)
        return@AppFrame
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    fun work(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            block()
            busy = false
        }
    }
    SignInScreen(
        account,
        busy,
        onSignIn = { work { app.account.signIn(context) } },
        onTryAgain = { work { app.account.checkAccess() } },
        onOtherAccount = { app.account.signOut() },
    )
}

private const val MAX_FONT_SCALE = 1.15f

/** Black behind everything, and a limit on the text size, because the rows have fixed heights. */
@Composable
fun AppFrame(content: @Composable () -> Unit) {
    LimitText(MAX_FONT_SCALE) {
        Box(Modifier.fillMaxSize().background(Colors.Black).safeDrawingPadding()) { content() }
    }
}

@Composable
private fun MainScreens(app: SignalApp) {
    var tab by rememberSaveable { mutableStateOf(Tab.Coins) }
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    var timeFramesOpen by rememberSaveable { mutableStateOf(false) }
    var flipAt by remember { mutableLongStateOf(0L) }
    val strategy by app.strategy.collectAsStateWithLifecycle()
    val openDirection by app.openDirection.collectAsStateWithLifecycle()
    val timeDisplay by app.timeDisplay.collectAsStateWithLifecycle()
    val brktLevelHints by app.brktLevelHints.collectAsStateWithLifecycle()
    val brktOrderFormat by app.brktOrderFormat.collectAsStateWithLifecycle()
    val brktRememberEnterNow by app.brktRememberEnterNow.collectAsStateWithLifecycle()
    val brktSavedEnterNowMode by app.brktSavedEnterNowMode.collectAsStateWithLifecycle()
    val resultsChartHeightDp by app.resultsChartHeightDp.collectAsStateWithLifecycle()
    val now by rememberNow()
    val settings = rememberSettings(app)
    val brktSettings = rememberBrktSettings(app)
    val brktBotSettings = rememberBrktBotSettings(app)
    val botStatus = app.database.brktBotStatus.collectAsStateWithLifecycle(null).value
    val isBrkt = strategy == Strategy.BRKT
    val botDemoResults = if (isBrkt) app.database.brktBotDemoResults.collectAsStateWithLifecycle(null).value?.value else null
    val botLiveResults = if (isBrkt) app.database.brktBotLiveResults.collectAsStateWithLifecycle(null).value?.value else null
    val v5Results = if (!isBrkt) app.database.results.collectAsStateWithLifecycle(null).value else null
    val v5BacktestDelta = if (!isBrkt) app.database.v5BacktestDelta.collectAsStateWithLifecycle(null).value?.value else null
    val brktResults = if (isBrkt) app.database.brktResults.collectAsStateWithLifecycle(null).value else null
    val v5Alerts = if (!isBrkt) app.database.alerts.collectAsStateWithLifecycle(null).value else null
    val brktAlerts = if (isBrkt) app.database.brktAlerts.collectAsStateWithLifecycle(null).value else null
    val brktBotAlerts = if (isBrkt) app.database.brktBotAlerts.collectAsStateWithLifecycle(emptyList()).value else emptyList()
    val coins = rememberCoins(app, settings)
    val brktCoins = rememberBrktCoins(app, brktSettings)
    AlertsEffect(app)
    LaunchedEffect(coins, brktCoins) {
        app.pressedSymbol.filterNotNull().collect { symbol ->
            val target = app.pressedStrategy.value ?: app.strategy.value
            app.pressedSymbol.value = null
            app.pressedStrategy.value = null
            if (target != app.strategy.value) app.setStrategy(target)
            tab = Tab.Coins
            page = null
            timeFramesOpen = false
            if (target == Strategy.BRKT) brktCoins.openOnceListed(symbol) else coins.openOnceListed(symbol)
        }
    }
    val checkedAt = coins.live?.value?.checkedAt ?: brktCoins.live?.value?.checkedAt
    val serverIsOn = (coins.live != null || brktCoins.live != null)
        .takeIf { it }
        ?.let { checkedAt != null && !isOffline(checkedAt, now) }
    LaunchedEffect(serverIsOn) { if (serverIsOn == true) app.notifier.hideOffline() }

    val toggleStrategy = {
        flipAt = SystemClock.uptimeMillis()
        app.setStrategy(strategy.other)
    }
    val v5Value = settings.value ?: Settings()
    val brktValue = brktSettings.value ?: BrktSettings()
    val botValue = brktBotSettings.value ?: BrktBotSettings()
    val brktBacktestDelta = if (isBrkt || page == Page.BrktSettings) {
        val brktDeltaFlow = remember(brktValue.capMode) { app.database.brktBacktestDelta(brktValue.capMode) }
        brktDeltaFlow.collectAsStateWithLifecycle(null).value?.value
    } else {
        null
    }
    val currentActive = if (strategy == Strategy.BRKT) brktValue.enabled else v5Value.enabled
    val botLocked = botStatus?.value.isLockedFor(botValue.mode)
    val botRecovering = isLiveBotRecovering(
        mode = botValue.mode,
        enabled = botValue.enabled,
        locked = botLocked,
        status = botStatus?.value,
    )
    val botDotColor = when {
        strategy != Strategy.BRKT -> null
        botLocked -> Colors.Red
        botRecovering -> Colors.Yellow
        botValue.enabled && botValue.mode == BotMode.LIVE -> Colors.Green
        botValue.enabled && botValue.mode == BotMode.DEMO -> Colors.Orange
        else -> null
    }

    CompositionLocalProvider(LocalStrategyFlip provides flipAt) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                Crossfade(
                    targetState = tab,
                    animationSpec = tween(90),
                    label = "mainTab",
                ) { activeTab ->
                    when (activeTab) {
                        Tab.Coins -> when (strategy) {
                            Strategy.V5 -> CoinsTab(
                                state = coins,
                                now = now,
                                onAdd = { page = Page.AddCoin },
                                onScan = { page = Page.Scan },
                                openDirection = openDirection,
                                strategyActive = v5Value.enabled,
                                onSwitchStrategy = toggleStrategy,
                            )
                            Strategy.BRKT -> BrktCoinsTab(
                                state = brktCoins,
                                now = now,
                                onAdd = { page = Page.AddCoin },
                                onScan = { page = Page.Scan },
                                openDirection = openDirection,
                                levelHints = brktLevelHints,
                                timeDisplay = timeDisplay,
                                strategyActive = brktValue.enabled,
                                onSwitchStrategy = toggleStrategy,
                            )
                        }
                        Tab.Bot -> {
                            val botContext = LocalContext.current
                            BrktBotScreen(
                                strategy = strategy,
                                botSettings = botValue,
                                appBrkt = brktValue,
                                status = botStatus,
                                results = if (botValue.mode == BotMode.LIVE) botLiveResults else botDemoResults,
                                now = now,
                                settingsLoaded = brktBotSettings.value != null,
                                timeDisplay = timeDisplay,
                                openDirection = openDirection,
                                onOpenBinance = { sym -> botContext.openBinance(sym) },
                                onCopy = { text -> botContext.copy(text) },
                                onSwitchStrategy = toggleStrategy,
                                onOpenSettings = { page = Page.BrktBotSettings },
                                onOpenResults = { tab = Tab.Results },
                                onEnableOrSwitchMode = { mode, enabled ->
                                    brktBotSettings.saveImmediately { it.copy(mode = mode, enabled = enabled) }
                                },
                                onTurnOffNow = brktBotSettings::turnOffNow,
                                onClosePosition = { pos ->
                                    app.database.sendBrktBotAction(
                                        action = BotActionKind.CLOSE_POSITION,
                                        mode = pos.mode,
                                        statusObservedAt = botStatus?.value?.updatedAt ?: now,
                                        symbol = pos.symbol,
                                        tradeId = pos.tradeId,
                                    )
                                },
                                onUnlock = {
                                    val st = botStatus?.value
                                    if (!st.isLockedFor(botValue.mode)) return@BrktBotScreen
                                    app.database.sendBrktBotAction(
                                        action = BotActionKind.UNLOCK,
                                        mode = botValue.mode,
                                        statusObservedAt = st?.updatedAt ?: now,
                                        expectedLockAt = st.lockAtFor(botValue.mode),
                                    )
                                },
                                onUnlockAndDisableHealthLock = {
                                    val st = botStatus?.value
                                    if (!st.isLockedFor(botValue.mode)) return@BrktBotScreen
                                    val targetMode = botValue.mode
                                    val observedAt = st?.updatedAt ?: now
                                    val expectedLock = st.lockAtFor(targetMode)
                                    if (!brktBotSettings.saveImmediately { it.copy(lockOnFailingHealth = false) }) {
                                        return@BrktBotScreen
                                    }
                                    app.scope.launch {
                                        if (!brktBotSettings.flushAndAwait()) return@launch
                                        app.database.sendBrktBotAction(
                                            action = BotActionKind.UNLOCK,
                                            mode = targetMode,
                                            statusObservedAt = observedAt,
                                            expectedLockAt = expectedLock,
                                        )
                                    }
                                },
                                loadSnapshotCandles = { sym, start, end -> app.candles.loadRange(sym, "1h", start, end) },
                            )
                        }
                        Tab.Results -> when (strategy) {
                            Strategy.V5 -> ResultsScreen(
                                results = v5Results,
                                now = now,
                                strategy = Strategy.V5,
                                strategyActive = v5Value.enabled,
                                onSwitchStrategy = toggleStrategy,
                                settings = v5Value,
                                timeDisplay = timeDisplay,
                                backtestDelta = v5BacktestDelta,
                                chartHeightDp = resultsChartHeightDp,
                                onChartHeightChange = app::setResultsChartHeightDp,
                                loadSnapshotCandles = { sym, interval, start, end ->
                                    app.candles.loadRange(sym, interval, start, end)
                                },
                            )
                            Strategy.BRKT -> BrktResultsScreen(
                                results = brktResults,
                                now = now,
                                settings = brktValue,
                                backtestDelta = brktBacktestDelta,
                                strategyActive = brktValue.enabled,
                                onSwitchStrategy = toggleStrategy,
                                botSettings = botValue,
                                botDemoResults = botDemoResults,
                                botLiveResults = botLiveResults,
                                timeDisplay = timeDisplay,
                                chartHeightDp = resultsChartHeightDp,
                                onChartHeightChange = app::setResultsChartHeightDp,
                                loadSnapshotCandles = { sym, start, end -> app.candles.loadRange(sym, "1h", start, end) },
                            )
                        }
                        Tab.Alerts -> when (strategy) {
                            Strategy.V5 -> AlertsScreen(
                                alerts = v5Alerts,
                                now = now,
                                strategy = Strategy.V5,
                                strategyActive = v5Value.enabled,
                                onSwitchStrategy = toggleStrategy,
                                timeDisplay = timeDisplay,
                            )
                            Strategy.BRKT -> BrktAlertsScreen(
                                alerts = brktAlerts,
                                now = now,
                                minConfidence = brktValue.minConfidence,
                                levelHints = brktLevelHints,
                                strategyActive = brktValue.enabled,
                                onSwitchStrategy = toggleStrategy,
                                botAlerts = brktBotAlerts,
                                timeDisplay = timeDisplay,
                            )
                        }
                        Tab.Settings -> {
                            val context = LocalContext.current
                            DisposableEffect(Unit) { onDispose(app.updates::forgetUpToDate) }
                            SettingsScreen(
                                settings = settings.value,
                                brktSettings = brktSettings.value,
                                serverIsOn = serverIsOn,
                                version = app.updates.version,
                                update = app.updates.state,
                                onV5 = { page = Page.V5Settings },
                                onBrkt = { page = Page.BrktSettings },
                                onNotifications = { page = Page.Notifications },
                                onPhoneSetup = { page = Page.PhoneSetup },
                                onUpdate = { context.nextUpdateStep(app.updates) },
                                openDirection = openDirection,
                                onOpenDirection = app::setOpenDirection,
                                timeDisplay = timeDisplay,
                                onTimeDisplay = app::setTimeDisplay,
                                now = now,
                                botSettings = brktBotSettings.value,
                                botStatus = botStatus?.value,
                                onBrktBot = { page = Page.BrktBotSettings },
                            )
                        }
                    }
                }
            }
            BottomBar(tab, botDotColor = botDotColor) { tab = it }
        }
        val closePage = {
            if (page != null) {
                timeFramesOpen = false
                page = null
            }
        }
        if (page != null) {
            BackHandler {
                if (timeFramesOpen) timeFramesOpen = false else closePage()
            }
        }
        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                if (targetState != null) {
                    (slideInHorizontally(tween(220, easing = BrktEase)) { it / 3 } + fadeIn(tween(190))) togetherWith
                        fadeOut(tween(120))
                } else {
                    fadeIn(tween(120)) togetherWith
                        (slideOutHorizontally(tween(180, easing = BrktEase)) { it / 3 } + fadeOut(tween(150)))
                }
            },
            label = "subPage",
        ) { shownPage ->
            when (shownPage) {
                Page.AddCoin -> FullPage {
                    AddCoinPage(app, strategy, v5Value, brktValue, coins, brktCoins, closePage)
                }
                Page.Scan -> FullPage {
                    ScanTab(
                        app = app,
                        strategy = strategy,
                        v5Settings = v5Value,
                        brktSettings = brktValue,
                        coins = coins,
                        brktCoins = brktCoins,
                        onAdd = { page = Page.AddCoin },
                        strategyActive = currentActive,
                        onSwitchStrategy = toggleStrategy,
                        onBack = closePage,
                    )
                }
                Page.V5Settings -> FullPage {
                    V5SettingsPage(
                        settings = v5Value,
                        stopped = coins.live?.value?.stopped.takeIf { serverIsOn == true }.orEmpty(),
                        onChange = settings::change,
                        onBigger = { timeFramesOpen = true },
                        onBack = closePage,
                    )
                    TimeFrameSheet(
                        bigger = v5Value.bigger,
                        onPick = { bigger -> settings.change { it.copy(bigger = bigger) } },
                        onClose = { timeFramesOpen = false },
                        visible = timeFramesOpen,
                    )
                }
                Page.BrktSettings -> FullPage {
                    BrktSettingsPage(
                        settings = brktValue,
                        stopped = brktCoins.live?.value?.stopped.takeIf { serverIsOn == true }.orEmpty(),
                        onChange = brktSettings::change,
                        onBack = closePage,
                        levelHints = brktLevelHints,
                        onLevelHints = app::setBrktLevelHints,
                        rememberEnterNow = brktRememberEnterNow,
                        onRememberEnterNow = app::setBrktRememberEnterNow,
                        botSettings = brktBotSettings.value,
                        backtestDelta = brktBacktestDelta,
                    )
                }
                Page.BrktBotSettings -> FullPage {
                    val botBacktestDelta = if (!botValue.syncStrategy) {
                        val botCapMode = botValue.effectiveCapMode(brktValue)
                        val botDeltaFlow = remember(botCapMode) {
                            app.database.brktBacktestDelta(botCapMode)
                        }
                        botDeltaFlow.collectAsStateWithLifecycle(null).value?.value
                    } else {
                        null
                    }
                    BrktBotSettingsPage(
                        settings = botValue,
                        appBrkt = brktValue,
                        status = botStatus?.value,
                        onChange = brktBotSettings::change,
                        onResetDemoLedger = {
                            val observedAt = botStatus?.value?.updatedAt ?: now
                            val expectedEpoch = botStatus?.value?.demo?.demoEpoch
                            app.scope.launch {
                                if (!brktBotSettings.flushAndAwait()) return@launch
                                app.database.sendBrktBotAction(
                                    action = BotActionKind.RESET_DEMO,
                                    mode = BotMode.DEMO,
                                    statusObservedAt = observedAt,
                                    expectedDemoEpoch = expectedEpoch,
                                )
                            }
                        },
                        onBack = closePage,
                        backtestDelta = botBacktestDelta,
                    )
                }
                Page.Notifications -> FullPage {
                    NotificationsPage(
                        app = app,
                        state = settings,
                        brktState = brktSettings,
                        botState = brktBotSettings,
                        botLocked = botLocked,
                        onBack = closePage,
                    )
                }
                Page.PhoneSetup -> FullPage { PhoneSetupPage(app, strategy, closePage) }
                null -> Unit
            }
        }
        if (strategy == Strategy.BRKT) {
            BrktCoinPanelHost(
                state = brktCoins,
                now = now,
                openDirection = openDirection,
                levelHints = brktLevelHints,
                orderFormat = brktOrderFormat,
                onOrderFormat = app::setBrktOrderFormat,
                rememberEnterNow = brktRememberEnterNow,
                savedEnterNowMode = brktSavedEnterNowMode,
                onSaveEnterNowMode = app::setBrktSavedEnterNowMode,
                botPositions = botStatus?.value?.openPositions.orEmpty().filter { it.mode == botValue.mode },
                timeDisplay = timeDisplay,
            )
        } else {
            CoinPanelHost(coins, now, timeDisplay = timeDisplay)
        }
    }
}

/** Covers the tabs, and keeps presses from reaching them. */
@Composable
private fun FullPage(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize().background(Colors.Black).pointerInput(Unit) {}) { content() }

/** Asks once whether the app may show notifications, and tells the server where to send them. */
@Composable
private fun AlertsEffect(app: SignalApp) {
    val ask = rememberLauncherForActivityResult(RequestPermission()) {}
    LaunchedEffect(Unit) {
        app.startAlerts()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !app.notifications.areNotificationsEnabled()) {
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
fun BottomBar(current: Tab, botDotColor: Color? = null, onSelect: (Tab) -> Unit) {
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.Line))
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp, end = 4.dp, bottom = 10.dp)) {
            for (tab in Tab.entries) {
                val on = tab == current
                val color = if (on) Colors.Text else Colors.Muted
                Column(
                    Modifier.weight(1f).height(46.dp).semantics { selected = on }.press(role = Role.Tab) { onSelect(tab) },
                    Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    Alignment.CenterHorizontally,
                ) {
                    Box {
                        IconView(tab.icon, 20, color, if (on) 2.2 else 1.7)
                        if (tab == Tab.Bot && botDotColor != null) {
                            val animatedDot by animateColorAsState(
                                targetValue = botDotColor,
                                animationSpec = tween(220),
                                label = "bottomBotDot",
                            )
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(6.dp)
                                    .background(animatedDot, CircleShape),
                            )
                        }
                    }
                    Txt(tab.name, size = 11, color = color, weight = FontWeight.Medium)
                }
            }
        }
    }
}
