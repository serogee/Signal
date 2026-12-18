package io.github.serogee.signal.alerts

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Context
import androidx.core.graphics.drawable.toBitmap
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.serogee.signal.MainActivity
import io.github.serogee.signal.data.Alert
import io.github.serogee.signal.data.AlertType
import io.github.serogee.signal.data.BrktAlert
import io.github.serogee.signal.data.BrktAlertType
import io.github.serogee.signal.data.BrktConfidenceTier
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Contract
import io.github.serogee.signal.data.Side
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.data.toAlert
import io.github.serogee.signal.data.toBrktAlert
import io.github.serogee.signal.ui.OFFLINE_AFTER
import io.github.serogee.signal.ui.Samples
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class NotifierTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val saved = context.getSharedPreferences("test", Context.MODE_PRIVATE)
    private val notifier = Notifier(context, saved)
    private val now = 1_797_403_000_000L

    private val place = Alert(
        "1", 10, AlertType.PLACE, now, now + 120_000, "KAIAUSDT", Side.SHORT, 0.02517, 0.02617, 0.02316, null, null, 5,
    )

    @Before
    fun channels() = AlertChannel.createAll(context)

    private fun shown(tag: String): Notification? =
        context.notifications.activeNotifications.find { it.tag == tag }?.notification

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()

    @Test
    fun `an order has the approved words and three copy buttons`() {
        assertTrue(notifier.show(place, now))
        val notification = assertNotNull(shown("KAIAUSDT"))
        assertEquals(AlertChannel.Place.id, notification.channelId)
        assertEquals("KAIAUSDT.P short: place order", notification.title())
        assertEquals("Entry 0.02517, SL 0.02617\nTP 0.02316", notification.text())
        assertEquals(listOf("Copy entry", "Copy SL", "Copy TP"), notification.actions.map { it.title.toString() })
    }

    @Test
    fun `a button copies its own price`() {
        notifier.show(place, now)
        notifier.show(place.copy(symbol = "MYXUSDT", takeProfit = 0.5, decimals = 1), now)
        val intents = shown("KAIAUSDT")!!.actions.map { shadowOf(it.actionIntent).savedIntent }
        assertEquals(listOf("0.02517", "0.02617", "0.02316"), intents.map { it.getStringExtra(CopyActivity.PRICE) })
        val screen = Robolectric.buildActivity(CopyActivity::class.java, intents[2]).setup().windowFocusChanged(true).get()
        assertTrue(screen.isFinishing)
        val copied = context.getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals("0.02316", copied?.getItemAt(0)?.text.toString())
    }

    @Test
    fun `a newer alert takes the place of the older one, and a late one is dropped`() {
        notifier.show(place, now)
        val moved = place.copy(number = 12, type = AlertType.MOVE, time = now + 60_000, from = 0.02517, entry = 0.02521)
        assertTrue(notifier.show(moved, now))
        assertFalse(notifier.show(place.copy(number = 11, time = now + 50_000), now))
        assertEquals(1, context.notifications.activeNotifications.size)
        shown("KAIAUSDT")!!.getLargeIcon().loadDrawable(context)!!.toBitmap()
            .captureRoboImage("src/test/screenshots/alert-symbol-move.png")
        assertEquals("Entry 0.02517 -> 0.02521\nSL 0.02617, TP 0.02316", shown("KAIAUSDT")?.text())
        // The numbers of the server start again when its data was deleted.
        assertTrue(notifier.show(place.copy(number = 1, time = now + 120_000), now))
    }

    @Test
    fun `an old alert is not shown`() {
        assertFalse(notifier.show(place, place.expiresAt + 1))
        assertNull(shown("KAIAUSDT"))
    }

    @Test
    fun `a late order shows with the prices of now, only while it waits`() {
        val later = now + 20 * 60_000
        val late = place.copy(keepUntil = now + 24 * 60 * 60_000)
        assertFalse(notifier.isLateOrder(late, now))
        assertTrue(notifier.isLateOrder(late, later))
        assertFalse(notifier.isLateOrder(late.copy(type = AlertType.MOVE), later))
        assertFalse(notifier.isLateOrder(late, late.keepUntil + 1))

        val coin = Samples.live.coins.first { it.symbol == "KAIAUSDT" }.copy(entry = 0.02531)
        val live = Samples.live.copy(checkedAt = later - 30_000, coins = listOf(coin))
        fun with(status: CoinStatus, side: Side) = live.copy(coins = listOf(coin.copy(status = status, side = side)))
        assertFalse(notifier.showWaitingOrder(late, with(CoinStatus.IN_TRADE, Side.SHORT), later))
        assertFalse(notifier.showWaitingOrder(late, with(CoinStatus.NOT_READY, Side.SHORT), later))
        assertFalse(notifier.showWaitingOrder(late, with(CoinStatus.READY, Side.LONG), later))
        assertFalse(notifier.showWaitingOrder(late, live.copy(coins = emptyList()), later))
        assertFalse(notifier.showWaitingOrder(late, live, later + OFFLINE_AFTER))
        assertNull(shown("KAIAUSDT"))

        // A silent Move order may come first.
        val moved = place.copy(number = 15, type = AlertType.MOVE, time = later - 60_000, expiresAt = later, from = 0.02517)
        assertTrue(notifier.show(moved, later))
        assertTrue(notifier.showWaitingOrder(late, live, later))
        val notification = assertNotNull(shown("KAIAUSDT"))
        assertEquals(AlertChannel.Place.id, notification.channelId)
        assertTrue(notification.text().startsWith("Entry 0.02531,"))
        // The order was made twice while the phone was offline, and one alert is enough.
        assertFalse(notifier.showWaitingOrder(late.copy(number = 14, time = now + 10 * 60_000), live, later))
    }

    @Test
    fun `samples always show`() {
        repeat(2) { assertTrue(notifier.show(place.copy(number = 0), now)) }
        val test = Alert("t", 0, AlertType.TEST, now, now + 1000, null, null, null, null, null, null, null, 5)
        assertTrue(notifier.show(test, now))
        assertEquals("Test alert", shown("TEST")?.title())
    }

    @Test
    fun `every alert of the server has words`() {
        val texts = Contract.list("alerts").map { it.toAlert() }.filter { it.type != AlertType.NEW_LIST }.map(::textOf)
        assertTrue(texts.isNotEmpty())
        for (text in texts) assertTrue(text.lines.all { it.isNotBlank() } && text.buttons.all { it.price.isNotEmpty() }, "$text")
        assertEquals("Entry 0.2483, 1m MACD is above 0", texts.last().lines.single())
        for (text in texts) {
            val joined = text.title + text.lines.joinToString("\n")
            assertFalse(joined.contains('\u00b7'), "No middle dot allowed: $joined")
            assertFalse(joined.contains('\u2014'), "No em dash allowed: $joined")
        }
    }

    @Test
    fun `Brkt alerts use Copy entry, stay isolated from V5 on the same coin, and avoid forbidden punctuation`() {
        val brktEntry = BrktAlert(
            id = "b1",
            number = 10,
            type = BrktAlertType.ENTRY,
            time = now,
            expiresAt = now + 3_600_000,
            keepUntil = now + 86_400_000,
            symbol = "KAIAUSDT",
            side = Side.SHORT,
            entry = 0.04940,
            stopLoss = 0.05355,
            takeProfit = 0.04110,
            slPct = 0.084,
            tpPct = 0.168,
            sizeUsd = 10.71,
            r = null,
            dollars = null,
            won = null,
            text = null,
            decimals = 5,
            riskUsd = 0.90,
            confidenceScore = 3,
            confidenceTier = BrktConfidenceTier.HIGH,
        )
        assertTrue(notifier.show(place, now))
        assertTrue(notifier.showBrkt(brktEntry, now))
        assertEquals(2, context.notifications.activeNotifications.size)
        val brktNotif = assertNotNull(shown("brkt:KAIAUSDT"))
        assertEquals(AlertChannel.BrktEntry.id, brktNotif.channelId)
        assertEquals("Brkt: KAIAUSDT.P short (High 3/4)", brktNotif.title())
        assertEquals("Entry 0.04940, SL 0.05355 (8.4%)\nTP 0.04110 (16.8%), Risk $0.90, Size $10.71", brktNotif.text())
        assertEquals(listOf("Copy entry", "Copy SL", "Copy TP"), brktNotif.actions.map { it.title.toString() })
        assertEquals(Strategy.BRKT.key, shadowOf(brktNotif.contentIntent).savedIntent.getStringExtra(MainActivity.STRATEGY))

        val brktTexts = Contract.list("brkt-alerts").map { it.toBrktAlert() }
            .filter { it.type != BrktAlertType.NEW_LIST }
            .map(::textOf)
        assertTrue(brktTexts.isNotEmpty())
        for (text in brktTexts) {
            val joined = text.title + text.lines.joinToString("\n")
            assertFalse(joined.contains('\u00b7'), "No middle dot allowed: $joined")
            assertFalse(joined.contains('\u2014'), "No em dash allowed: $joined")
        }
    }

    @Test
    fun `each channel has its configured tone, including Move Pulse and Brkt channels`() {
        val sounds = AlertChannel.entries.map { context.notifications.getNotificationChannel(it.id).sound }
        assertEquals("android.resource://${context.packageName}/raw/tone_pulse", sounds[AlertChannel.Move.ordinal].toString())
        assertEquals("android.resource://${context.packageName}/raw/tone_rise", sounds[AlertChannel.BrktEntry.ordinal].toString())
        assertEquals(6, sounds.filterNotNull().toSet().size)
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            context.notifications.getNotificationChannel("move-pulse").importance,
        )
        assertEquals(
            NotificationManager.IMPORTANCE_HIGH,
            context.notifications.getNotificationChannel("brkt-entry").importance,
        )
        assertNull(context.notifications.getNotificationChannel("move"))
        assertEquals(AlertChannel.entries.map { it.sound }, AlertChannel.entries.map { it.soundName(context) })
    }

    @Test
    fun `the offline alert comes once and leaves when the server is back`() {
        val offline = OfflineAlert(notifier, saved)
        offline.check(now, now + OFFLINE_AFTER)
        assertNull(shown("offline"))
        offline.check(now, now + OFFLINE_AFTER + 1)
        assertEquals("Server offline", shown("offline")?.title())
        // The owner swiped it away.
        notifier.hideOffline()
        offline.check(now, now + 60 * 60_000)
        assertNull(shown("offline"))
        offline.check(now + 2 * 60 * 60_000, now + 3 * 60 * 60_000)
        assertNotNull(shown("offline"))
        offline.check(now + 3 * 60 * 60_000, now + 3 * 60 * 60_000)
        assertNull(shown("offline"))
        offline.isOn = false
        offline.check(now + 4 * 60 * 60_000, now + 5 * 60 * 60_000)
        assertNull(shown("offline"))
    }
}
