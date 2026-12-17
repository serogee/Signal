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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.signal.SignalApp
import io.github.serogee.signal.alerts.notifications
import io.github.serogee.signal.data.AccountState
import io.github.serogee.signal.ui.alerts.AlertsScreen
import io.github.serogee.signal.ui.coins.CoinPanelHost
import io.github.serogee.signal.ui.coins.CoinsTab
import io.github.serogee.signal.ui.coins.rememberCoins
import io.github.serogee.signal.ui.results.ResultsScreen
import io.github.serogee.signal.ui.scan.AddCoinPage
import io.github.serogee.signal.ui.scan.ScanTab
import io.github.serogee.signal.ui.settings.NotificationsPage
import io.github.serogee.signal.ui.settings.PhoneSetupPage
import io.github.serogee.signal.ui.settings.SettingsScreen
import io.github.serogee.signal.ui.settings.TimeFrameSheet
import io.github.serogee.signal.ui.settings.nextUpdateStep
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
private enum class Page { AddCoin, Notifications, PhoneSetup, TimeFrames }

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
    val density = LocalDensity.current
    val limited = Density(density.density, density.fontScale.coerceAtMost(MAX_FONT_SCALE))
    CompositionLocalProvider(LocalDensity provides limited) {
        Box(Modifier.fillMaxSize().background(Colors.Black).safeDrawingPadding()) { content() }
    }
}

@Composable
private fun MainScreens(app: SignalApp) {
    var tab by rememberSaveable { mutableStateOf(Tab.Coins) }
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    val now by rememberNow()
    val settings = rememberSettings(app)
    val coins = rememberCoins(app, settings)
    AlertsEffect(app)
    LaunchedEffect(coins) {
        app.pressedSymbol.filterNotNull().collect {
            app.pressedSymbol.value = null
            tab = Tab.Coins
            page = null
            coins.openOnceListed(it)
        }
    }
    val checkedAt = coins.live?.value?.checkedAt
    val serverIsOn = coins.live?.let { checkedAt != null && !isOffline(checkedAt, now) }
    LaunchedEffect(serverIsOn) { if (serverIsOn == true) app.notifier.hideOffline() }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                Tab.Coins -> CoinsTab(coins, now, onAdd = { page = Page.AddCoin })
                Tab.Scan -> ScanTab(app, onAdd = { page = Page.AddCoin })
                Tab.Results -> ResultsScreen(app.database.results.collectAsStateWithLifecycle(null).value, now)
                Tab.Alerts -> AlertsScreen(app.database.alerts.collectAsStateWithLifecycle(null).value, now)
                Tab.Settings -> {
                    val context = LocalContext.current
                    DisposableEffect(Unit) { onDispose(app.updates::forgetUpToDate) }
                    SettingsScreen(
                        settings.value,
                        serverIsOn,
                        coins.live?.value?.blockedBy.takeIf { serverIsOn == true }.orEmpty(),
                        app.updates.version,
                        app.updates.state,
                        settings::change,
                        onBigger = { page = Page.TimeFrames },
                        onNotifications = { page = Page.Notifications },
                        onPhoneSetup = { page = Page.PhoneSetup },
                        onUpdate = { context.nextUpdateStep(app.updates) },
                    )
                }
            }
        }
        BottomBar(tab) { tab = it }
    }
    CoinPanelHost(coins, now)
    val close = { page = null }
    if (page != null) BackHandler(onBack = close)
    when (page) {
        Page.AddCoin -> FullPage { AddCoinPage(app, coins, close) }
        Page.Notifications -> FullPage { NotificationsPage(app, settings, close) }
        Page.PhoneSetup -> FullPage { PhoneSetupPage(app, close) }
        Page.TimeFrames -> settings.value?.let { value ->
            TimeFrameSheet(value.bigger, { bigger -> settings.change { it.copy(bigger = bigger) } }, close)
        }

        null -> Unit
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
