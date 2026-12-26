package io.github.serogee.signal.ui

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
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
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.alerts.AlertsScreen
import io.github.serogee.signal.ui.brkt.BrktAlertsScreen
import io.github.serogee.signal.ui.brkt.BrktCoinPanelHost
import io.github.serogee.signal.ui.brkt.BrktCoinsTab
import io.github.serogee.signal.ui.brkt.BrktResultsScreen
import io.github.serogee.signal.ui.brkt.rememberBrktCoins
import io.github.serogee.signal.ui.coins.CoinPanelHost
import io.github.serogee.signal.ui.coins.CoinsTab
import io.github.serogee.signal.ui.coins.rememberCoins
import io.github.serogee.signal.ui.results.ResultsScreen
import io.github.serogee.signal.ui.scan.AddCoinPage
import io.github.serogee.signal.ui.scan.ScanTab
import io.github.serogee.signal.ui.settings.BrktSettingsPage
import io.github.serogee.signal.ui.settings.NotificationsPage
import io.github.serogee.signal.ui.settings.PhoneSetupPage
import io.github.serogee.signal.ui.settings.SettingsScreen
import io.github.serogee.signal.ui.settings.TimeFrameSheet
import io.github.serogee.signal.ui.settings.V5SettingsPage
import io.github.serogee.signal.ui.settings.nextUpdateStep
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
    Scan(Icon.Scan),
    Results(Icon.Results),
    Alerts(Icon.Bell),
    Settings(Icon.Settings),
}

/** A screen that opens over the tabs. */
private enum class Page { AddCoin, V5Settings, BrktSettings, Notifications, PhoneSetup }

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
    val brktLevelHints by app.brktLevelHints.collectAsStateWithLifecycle()
    val brktOrderFormat by app.brktOrderFormat.collectAsStateWithLifecycle()
    val brktRememberEnterNow by app.brktRememberEnterNow.collectAsStateWithLifecycle()
    val brktSavedEnterNowMode by app.brktSavedEnterNowMode.collectAsStateWithLifecycle()
    val now by rememberNow()
    val settings = rememberSettings(app)
    val brktSettings = rememberBrktSettings(app)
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
    val currentActive = if (strategy == Strategy.BRKT) brktValue.enabled else v5Value.enabled

    CompositionLocalProvider(LocalStrategyFlip provides flipAt) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                when (tab) {
                    Tab.Coins -> when (strategy) {
                        Strategy.V5 -> CoinsTab(
                            state = coins,
                            now = now,
                            onAdd = { page = Page.AddCoin },
                            openDirection = openDirection,
                            strategyActive = v5Value.enabled,
                            onSwitchStrategy = toggleStrategy,
                        )
                        Strategy.BRKT -> BrktCoinsTab(
                            state = brktCoins,
                            now = now,
                            onAdd = { page = Page.AddCoin },
                            openDirection = openDirection,
                            levelHints = brktLevelHints,
                            strategyActive = brktValue.enabled,
                            onSwitchStrategy = toggleStrategy,
                        )
                    }
                    Tab.Scan -> ScanTab(
                        app = app,
                        strategy = strategy,
                        v5Settings = v5Value,
                        brktSettings = brktValue,
                        coins = coins,
                        brktCoins = brktCoins,
                        onAdd = { page = Page.AddCoin },
                        strategyActive = currentActive,
                        onSwitchStrategy = toggleStrategy,
                    )
                    Tab.Results -> when (strategy) {
                        Strategy.V5 -> ResultsScreen(
                            results = app.database.results.collectAsStateWithLifecycle(null).value,
                            now = now,
                            strategy = Strategy.V5,
                            strategyActive = v5Value.enabled,
                            onSwitchStrategy = toggleStrategy,
                            settings = v5Value,
                            backtestDelta = app.database.v5BacktestDelta.collectAsStateWithLifecycle(null).value?.value,
                            loadSnapshotCandles = { sym, interval, start, end ->
                                app.candles.loadRange(sym, interval, start, end)
                            },
                        )
                        Strategy.BRKT -> {
                            val brktDeltaFlow = remember(brktValue.capMode) {
                                app.database.brktBacktestDelta(brktValue.capMode)
                            }
                            BrktResultsScreen(
                                results = app.database.brktResults.collectAsStateWithLifecycle(null).value,
                                now = now,
                                settings = brktValue,
                                backtestDelta = brktDeltaFlow.collectAsStateWithLifecycle(null).value?.value,
                                strategyActive = brktValue.enabled,
                                onSwitchStrategy = toggleStrategy,
                                loadSnapshotCandles = { sym, start, end -> app.candles.loadRange(sym, "1h", start, end) },
                            )
                        }
                    }
                    Tab.Alerts -> when (strategy) {
                        Strategy.V5 -> AlertsScreen(
                            alerts = app.database.alerts.collectAsStateWithLifecycle(null).value,
                            now = now,
                            strategy = Strategy.V5,
                            strategyActive = v5Value.enabled,
                            onSwitchStrategy = toggleStrategy,
                        )
                        Strategy.BRKT -> BrktAlertsScreen(
                            alerts = app.database.brktAlerts.collectAsStateWithLifecycle(null).value,
                            now = now,
                            minConfidence = brktValue.minConfidence,
                            levelHints = brktLevelHints,
                            strategyActive = brktValue.enabled,
                            onSwitchStrategy = toggleStrategy,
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
                        )
                    }
                }
            }
            BottomBar(tab) { tab = it }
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
            )
        } else {
            CoinPanelHost(coins, now)
        }
        val closePage = {
            timeFramesOpen = false
            page = null
        }
        if (page != null) {
            BackHandler {
                if (timeFramesOpen) timeFramesOpen = false else closePage()
            }
        }
        when (page) {
            Page.AddCoin -> FullPage {
                AddCoinPage(app, strategy, v5Value, brktValue, coins, brktCoins, closePage)
            }
            Page.V5Settings -> FullPage {
                V5SettingsPage(
                    settings = v5Value,
                    stopped = coins.live?.value?.stopped.takeIf { serverIsOn == true }.orEmpty(),
                    onChange = settings::change,
                    onBigger = { timeFramesOpen = true },
                    onBack = closePage,
                )
                if (timeFramesOpen) {
                    TimeFrameSheet(
                        bigger = v5Value.bigger,
                        onPick = { bigger -> settings.change { it.copy(bigger = bigger) } },
                        onClose = { timeFramesOpen = false },
                    )
                }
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
                )
            }
            Page.Notifications -> FullPage { NotificationsPage(app, settings, brktSettings, closePage) }
            Page.PhoneSetup -> FullPage { PhoneSetupPage(app, strategy, closePage) }
            null -> Unit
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
fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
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
                    IconView(tab.icon, 20, color, if (on) 2.2 else 1.7)
                    Txt(tab.name, size = 11, color = color, weight = FontWeight.Medium)
                }
            }
        }
    }
}
