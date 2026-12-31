package io.github.serogee.signal.alerts

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.Icon as SystemIcon
import android.os.Build
import android.text.SpannableString
import android.text.style.StyleSpan
import android.widget.Toast
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.edit
import io.github.serogee.signal.MainActivity
import io.github.serogee.signal.R
import io.github.serogee.signal.data.Alert
import io.github.serogee.signal.data.AlertType
import io.github.serogee.signal.data.BotAlert
import io.github.serogee.signal.data.BotAlertType
import io.github.serogee.signal.data.BrktAlert
import io.github.serogee.signal.data.BrktAlertType
import io.github.serogee.signal.data.BrktLevelHints
import io.github.serogee.signal.data.CoinStatus
import io.github.serogee.signal.data.Live
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.isOffline
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.pathOf

/** Shows alerts as notifications. Each coin has one, which its newer alerts replace. */
class Notifier(
    private val context: Context,
    private val saved: SharedPreferences,
    private val brktLevelHints: () -> BrktLevelHints = { BrktLevelHints() },
) {
    /** Returns false for an alert that is of no more use. */
    fun show(alert: Alert, now: Long = System.currentTimeMillis()): Boolean {
        val channel = AlertChannel.of(alert.type) ?: return false
        if (now > alert.expiresAt || !isNewest(alert)) return false
        val text = textOf(alert)
        val tag = alert.symbol ?: alert.type.name
        val first = boldEnd(text.lines[0], alert.type == AlertType.MOVE)
        val all = boldEnd(text.lines.joinToString("\n"), alert.type == AlertType.MOVE, text.lines[0].length)
        val builder = builder(channel, text.title, alert.time, look(alert.type))
            .setContentText(first)
            .setStyle(Notification.BigTextStyle().bigText(all))
            .setContentIntent(openApp(alert.symbol, Strategy.V5))
        for (button in text.buttons) builder.addAction(copyAction(tag, button))
        context.notifications.notify(tag, ID, builder.build())
        if (alert.type == AlertType.PLACE && alert.number != 0L) saved.edit { putLong("$PLACED $tag", alert.time) }
        return true
    }

    /** Shows an isolated Brkt notification under its own brkt: tag and dedup key so it never overwrites V5. */
    fun showBrkt(alert: BrktAlert, now: Long = System.currentTimeMillis()): Boolean {
        val channel = AlertChannel.of(alert.type, brktClosedHitTarget(alert)) ?: return false
        if (now > alert.expiresAt || !isNewestBrkt(alert)) return false
        val text = textOf(alert, brktLevelHints())
        val tag = "brkt:${alert.symbol ?: alert.type.name}"
        val builder = builder(channel, text.title, alert.time, lookBrkt(alert))
            .setContentText(text.lines[0])
            .setStyle(Notification.BigTextStyle().bigText(text.lines.joinToString("\n")))
            .setContentIntent(openApp(alert.symbol, Strategy.BRKT))
        for (button in text.buttons) builder.addAction(copyAction(tag, button))
        context.notifications.notify(tag, ID, builder.build())
        return true
    }

    /**
     * Shows an isolated Brkt3 Binance Bot push notification with dedupe across server restarts.
     * Critical alerts use unique per-id tags so consecutive safety locks never overwrite each other.
     * Silent Demo alerts route to the dedicated IMPORTANCE_LOW BotSilent channel for reliable OEM silence.
     */
    fun showBot(alert: BotAlert, now: Long = System.currentTimeMillis()): Boolean {
        if (now > alert.keepUntil || !isNewestBot(alert)) return false
        val isCritical = alert.type == BotAlertType.CRITICAL
        val channel = if (alert.silent && !isCritical) AlertChannel.BotSilent else AlertChannel.of(alert.type)
        val text = textOf(alert)
        val tag = if (isCritical) {
            "bot:crit:${alert.id}"
        } else {
            "bot:${alert.mode.name}:${alert.symbol ?: alert.type.name}"
        }
        val builder = builder(channel, text.title, alert.time, lookBot(alert.type))
            .setContentText(text.lines[0])
            .setStyle(Notification.BigTextStyle().bigText(text.lines.joinToString("\n")))
            .setContentIntent(openApp(alert.symbol, Strategy.BRKT))
        val built = builder.build()
        context.notifications.notify(tag, ID, built)
        return true
    }

    private fun isNewestBot(alert: BotAlert): Boolean {
        if (alert.number == 0L) return true
        val key = if (alert.type == BotAlertType.CRITICAL) {
            "bot:crit:${alert.id}"
        } else {
            "bot:${alert.mode.name}:${alert.symbol ?: alert.type.name}"
        }
        val last = saved.getString(key, null)?.split(' ')?.map { it.toLong() }
        val isNewer = last == null || alert.time > last[0] || (alert.time == last[0] && alert.number > last[1])
        if (isNewer) saved.edit { putString(key, "${alert.time} ${alert.number}") }
        return isNewer
    }

    private fun isNewestBrkt(alert: BrktAlert): Boolean {
        if (alert.number == 0L || alert.symbol == null) return true
        val key = "brkt:${alert.symbol}"
        val last = saved.getString(key, null)?.split(' ')?.map { it.toLong() }
        val isNewer = last == null || alert.time > last[0] || (alert.time == last[0] && alert.number > last[1])
        if (isNewer) saved.edit { putString(key, "${alert.time} ${alert.number}") }
        return isNewer
    }

    /** The phone was offline, so the prices in the alert are old. */
    fun isLateOrder(alert: Alert, now: Long = System.currentTimeMillis()) =
        alert.type == AlertType.PLACE && now > alert.expiresAt && now <= alert.keepUntil

    /** Shows a late order with the prices of now. Returns false when the order no longer waits, or when that is not known. */
    fun showWaitingOrder(alert: Alert, live: Live, now: Long = System.currentTimeMillis()): Boolean {
        val coin = live.coins.find { it.symbol == alert.symbol } ?: return false
        if (coin.status != CoinStatus.READY || coin.side != alert.side || isOffline(live.checkedAt, now)) return false
        // An earlier late alert already showed the order of now.
        if (alert.time <= saved.getLong("$PLACED ${alert.symbol}", 0)) return false
        val current = alert.copy(
            time = live.checkedAt,
            expiresAt = now,
            entry = coin.entry,
            stopLoss = coin.stopLoss,
            takeProfit = coin.takeProfit,
            decimals = coin.decimals,
        )
        return show(current, now)
    }

    /** A late alert must not cover a newer one of the same coin. Samples have the number 0 and always show. */
    private fun isNewest(alert: Alert): Boolean {
        if (alert.number == 0L || alert.symbol == null) return true
        // The time comes first, because the numbers start again when the server's data was deleted.
        val last = saved.getString(alert.symbol, null)?.split(' ')?.map { it.toLong() }
        val isNewer = last == null || alert.time > last[0] || (alert.time == last[0] && alert.number > last[1])
        if (isNewer) saved.edit { putString(alert.symbol, "${alert.time} ${alert.number}") }
        return isNewer
    }

    fun showOffline(since: Long) {
        val notification = builder(AlertChannel.Offline, "Server offline", since, Look(Icon.Cross, Colors.Red, Colors.RedBack))
            .setContentText("No alerts until it is back")
            .setContentIntent(openApp(null))
            .build()
        context.notifications.notify(OFFLINE, ID, notification)
    }

    fun hideOffline() = context.notifications.cancel(OFFLINE, ID)

    private fun builder(channel: AlertChannel, title: String, time: Long, look: Look) =
        Notification.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_alert)
            .setColor(Colors.Green.toArgb())
            .setLargeIcon(draw(look))
            .setContentTitle(title)
            .setWhen(time)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_STATUS)

    private fun openApp(symbol: String?, strategy: Strategy? = null): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.SYMBOL, symbol)
            .apply { if (strategy != null) putExtra(MainActivity.STRATEGY, strategy.key) }
        val key = "${strategy?.key.orEmpty()}:${symbol.orEmpty()}"
        return PendingIntent.getActivity(context, key.hashCode(), intent, FLAGS)
    }

    private fun copyAction(tag: String, button: CopyButton): Notification.Action {
        val intent = Intent(context, CopyActivity::class.java)
            .putExtra(CopyActivity.PRICE, button.price)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val press = PendingIntent.getActivity(context, "$tag ${button.label}".hashCode(), intent, FLAGS)
        val icon = SystemIcon.createWithResource(context, R.drawable.ic_alert)
        return Notification.Action.Builder(icon, button.label, press).build()
    }

    /** The new price of a moved order is bold. */
    private fun boldEnd(text: String, bold: Boolean, end: Int = text.length): CharSequence {
        if (!bold) return text
        val arrow = text.indexOf("->")
        if (arrow < 0) return text
        val from = arrow + 3
        return SpannableString(text).apply { setSpan(StyleSpan(Typeface.BOLD), from, end, 0) }
    }

    private class Look(val icon: Icon, val color: Color, val back: Color)

    private fun look(type: AlertType) = when (type) {
        AlertType.PLACE -> Look(Icon.Plus, Colors.Blue, Colors.BlueBack)
        AlertType.MOVE -> Look(Icon.Move, Colors.Text, Colors.Tag)
        AlertType.REMOVE -> Look(Icon.Cross, Colors.Orange, Colors.OrangeBack)
        AlertType.TRIGGERED -> Look(Icon.Check, Colors.Blue, Colors.BlueBack)
        AlertType.TAKE_PROFIT -> Look(Icon.ArrowUpRight, Colors.Green, Colors.GreenBack)
        AlertType.STOP_LOSS -> Look(Icon.ArrowDownRight, Colors.Red, Colors.RedBack)
        AlertType.TEST -> Look(Icon.Check, Colors.Green, Colors.GreenBack)
        AlertType.ALMOST -> Look(Icon.Clock, Colors.Text, Colors.Tag)
        AlertType.NEW_LIST -> Look(Icon.List, Colors.Text, Colors.Tag)
    }

    /** Entries and fills use blue; Take profit hit uses green diagonal up-right; Stop loss hit uses red down-right. */
    private fun lookBrkt(alert: BrktAlert) = when (alert.type) {
        BrktAlertType.ENTRY -> Look(Icon.Plus, Colors.Blue, Colors.BlueBack)
        BrktAlertType.CLOSED, BrktAlertType.TAKE_PROFIT, BrktAlertType.STOP_LOSS -> {
            val won = alert.won ?: (alert.type == BrktAlertType.TAKE_PROFIT)
            if (won) Look(Icon.ArrowUpRight, Colors.Green, Colors.GreenBack)
            else Look(Icon.ArrowDownRight, Colors.Red, Colors.RedBack)
        }
        BrktAlertType.FORMING -> Look(Icon.Clock, Colors.Text, Colors.Tag)
        BrktAlertType.TEST -> Look(Icon.Check, Colors.Green, Colors.GreenBack)
        BrktAlertType.NEW_LIST -> Look(Icon.List, Colors.Text, Colors.Tag)
    }

    private fun lookBot(type: BotAlertType) = when (type) {
        BotAlertType.CRITICAL -> Look(Icon.Warning, Colors.Red, Colors.RedBack)
        BotAlertType.ERROR -> Look(Icon.Warning, Colors.Yellow, Colors.YellowBack)
        BotAlertType.FILLED -> Look(Icon.Plus, Colors.Blue, Colors.BlueBack)
        BotAlertType.TAKE_PROFIT -> Look(Icon.ArrowUpRight, Colors.Green, Colors.GreenBack)
        BotAlertType.STOP_LOSS -> Look(Icon.ArrowDownRight, Colors.Red, Colors.RedBack)
        BotAlertType.SKIPPED, BotAlertType.WATCH -> Look(Icon.Clock, Colors.Yellow, Colors.YellowBack)
        BotAlertType.RECOVERED, BotAlertType.TEST -> Look(Icon.Check, Colors.Green, Colors.GreenBack)
    }

    /** The round symbol at the right of the card. */
    private fun draw(look: Look): Bitmap {
        val size = 128f
        val image = ImageBitmap(size.toInt(), size.toInt())
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(size, size)) {
            drawCircle(look.back)
            val part = size * 17 / 30
            translate((size - part) / 2, (size - part) / 2) {
                scale(part / 24, Offset.Zero) {
                    drawPath(pathOf(look.icon), look.color, style = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        return image.asAndroidBitmap()
    }

    private companion object {
        const val ID = 1
        const val OFFLINE = "offline"

        /** Before a symbol: the time of its last Place order. */
        const val PLACED = "placed"
        const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}

/**
 * Copies a price for a button of a notification. It is a screen that nobody sees, because HyperOS lets an app copy only
 * while it is in front.
 */
class CopyActivity : Activity() {
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || isFinishing) return
        intent.getStringExtra(PRICE)?.let(::copy)
        finish()
    }

    private fun copy(price: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Price", price))
        // Newer versions of Android show what was copied themselves.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, "Copied $price", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val PRICE = "price"
    }
}
