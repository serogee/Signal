package io.github.serogee.signal.ui

import android.Manifest
import android.os.Build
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import io.github.serogee.signal.data.BrktLive
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.BrktStatus
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Live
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
    var strategyPickerOpen by rememberSaveable { mutableStateOf(false) }
    val strategy by app.strategy.collectAsStateWithLifecycle()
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
            strategyPickerOpen = false
            if (target == Strategy.BRKT) brktCoins.openOnceListed(symbol) else coins.openOnceListed(symbol)
        }
    }
    val checkedAt = coins.live?.value?.checkedAt ?: brktCoins.live?.value?.checkedAt
    val serverIsOn = (coins.live != null || brktCoins.live != null)
        .takeIf { it }
        ?.let { checkedAt != null && !isOffline(checkedAt, now) }
    LaunchedEffect(serverIsOn) { if (serverIsOn == true) app.notifier.hideOffline() }

    val otherActivity = otherStrategyActivity(strategy, coins.live?.value, brktCoins.live?.value, now)
    val openSwitcher = { strategyPickerOpen = true }
    val v5Value = settings.value ?: Settings()
    val brktValue = brktSettings.value ?: BrktSettings()

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                Tab.Coins -> when (strategy) {
                    Strategy.V5 -> CoinsTab(
                        state = coins,
                        now = now,
                        onAdd = { page = Page.AddCoin },
                        otherActivity = otherActivity,
                        onSwitchStrategy = openSwitcher,
                    )
                    Strategy.BRKT -> BrktCoinsTab(
                        state = brktCoins,
                        now = now,
                        onAdd = { page = Page.AddCoin },
                        otherActivity = otherActivity,
                        onSwitchStrategy = openSwitcher,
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
                    otherActivity = otherActivity,
                    onSwitchStrategy = openSwitcher,
                )
                Tab.Results -> when (strategy) {
                    Strategy.V5 -> ResultsScreen(
                        results = app.database.results.collectAsStateWithLifecycle(null).value,
                        now = now,
                        strategy = Strategy.V5,
                        otherActivity = otherActivity,
                        onSwitchStrategy = openSwitcher,
                    )
                    Strategy.BRKT -> BrktResultsScreen(
                        results = app.database.brktResults.collectAsStateWithLifecycle(null).value,
                        now = now,
                        otherActivity = otherActivity,
                        onSwitchStrategy = openSwitcher,
                    )
                }
                Tab.Alerts -> when (strategy) {
                    Strategy.V5 -> AlertsScreen(
                        alerts = app.database.alerts.collectAsStateWithLifecycle(null).value,
                        now = now,
                        strategy = Strategy.V5,
                        otherActivity = otherActivity,
                        onSwitchStrategy = openSwitcher,
                    )
                    Strategy.BRKT -> BrktAlertsScreen(
                        alerts = app.database.brktAlerts.collectAsStateWithLifecycle(null).value,
                        now = now,
                        minConfidence = brktValue.minConfidence,
                        otherActivity = otherActivity,
                        onSwitchStrategy = openSwitcher,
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
                    )
                }
            }
        }
        BottomBar(tab) { tab = it }
    }
    if (strategy == Strategy.BRKT) BrktCoinPanelHost(brktCoins, now) else CoinPanelHost(coins, now)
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
            )
        }
        Page.Notifications -> FullPage { NotificationsPage(app, settings, brktSettings, closePage) }
        Page.PhoneSetup -> FullPage { PhoneSetupPage(app, strategy, closePage) }
        null -> Unit
    }
    if (strategyPickerOpen) {
        BackHandler { strategyPickerOpen = false }
        StrategyPickerSheet(
            current = strategy,
            v5Summary = v5PickerSummary(coins.live?.value),
            brktSummary = brktPickerSummary(brktCoins.live?.value),
            onPick = { picked ->
                app.setStrategy(picked)
                strategyPickerOpen = false
            },
            onClose = { strategyPickerOpen = false },
        )
    }
}

private fun otherStrategyActivity(current: Strategy, v5: Live?, brkt: BrktLive?, now: Long): Color? = when (current) {
    Strategy.V5 -> brkt?.takeIf { !isOffline(it.checkedAt, now) }
        ?.coins
        ?.firstOrNull { it.status == BrktStatus.TRIGGERED && !it.filtered }
        ?.side
        ?.color
    Strategy.BRKT -> v5?.takeIf { !isOffline(it.checkedAt, now) }
        ?.coins
        ?.firstOrNull { it.status == CoinStatus.READY }
        ?.side
        ?.color
}

private fun v5PickerSummary(live: Live?): String {
    if (live == null) return "Waiting for server"
    val ready = live.coins.count { it.status == CoinStatus.READY }
    val open = live.coins.count { it.status == CoinStatus.IN_TRADE }
    return when {
        ready > 0 && open > 0 -> "$ready ready, $open open"
        ready > 0 -> "$ready ready"
        open > 0 -> "$open open"
        else -> "${live.coins.size} coins, no active setups"
    }
}

private fun brktPickerSummary(live: BrktLive?): String {
    if (live == null) return "Waiting for server"
    val triggered = live.coins.count { it.status == BrktStatus.TRIGGERED && !it.filtered }
    val open = live.openCount
    return when {
        triggered > 0 && open > 0 -> "$triggered triggered, $open open"
        triggered > 0 -> "$triggered triggered"
        open > 0 -> "$open open"
        else -> "${live.coins.size} coins, waiting for 1h close"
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
