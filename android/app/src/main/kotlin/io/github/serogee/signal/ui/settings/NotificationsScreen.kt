package io.github.serogee.signal.ui.settings

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.alerts.AlertChannel
import io.github.serogee.signal.alerts.toneUri
import io.github.serogee.signal.data.AlertType
import io.github.serogee.signal.data.BotNotificationSettings
import io.github.serogee.signal.data.BrktAlertType
import io.github.serogee.signal.data.BrktBotSettings
import io.github.serogee.signal.data.BrktSettings
import io.github.serogee.signal.data.Settings
import io.github.serogee.signal.ui.BackBar
import io.github.serogee.signal.ui.color
import io.github.serogee.signal.ui.icon
import io.github.serogee.signal.ui.lineBelow
import io.github.serogee.signal.ui.press
import io.github.serogee.signal.ui.shortName
import io.github.serogee.signal.ui.symbolText
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt
import java.io.IOException

private val AlertChannel.v5Type
    get() = when (this) {
        AlertChannel.Place -> AlertType.PLACE
        AlertChannel.Move -> AlertType.MOVE
        AlertChannel.Remove -> AlertType.REMOVE
        AlertChannel.Triggered -> AlertType.TRIGGERED
        AlertChannel.V5TakeProfit -> AlertType.TAKE_PROFIT
        AlertChannel.V5StopLoss -> AlertType.STOP_LOSS
        AlertChannel.Almost -> AlertType.ALMOST
        else -> null
    }

private val AlertChannel.brktType
    get() = when (this) {
        AlertChannel.BrktEntry -> BrktAlertType.ENTRY
        AlertChannel.BrktTakeProfit -> BrktAlertType.TAKE_PROFIT
        AlertChannel.BrktStopLoss -> BrktAlertType.STOP_LOSS
        AlertChannel.BrktForming -> BrktAlertType.FORMING
        else -> null
    }

private fun AlertChannel.iconLook(): Pair<Icon, Color> = when (this) {
    AlertChannel.BotCritical -> Icon.Warning to Colors.Red
    AlertChannel.BotErrors -> Icon.Warning to Colors.Yellow
    AlertChannel.BotFilled, AlertChannel.BrktEntry -> Icon.Plus to Colors.Blue
    AlertChannel.BotTakeProfit, AlertChannel.BrktTakeProfit, AlertChannel.V5TakeProfit -> Icon.ArrowUpRight to Colors.Green
    AlertChannel.BotStopLoss, AlertChannel.BrktStopLoss, AlertChannel.V5StopLoss -> Icon.ArrowDownRight to Colors.Red
    AlertChannel.BotSkipped -> Icon.Clock to Colors.Yellow
    AlertChannel.BrktForming, AlertChannel.Almost -> Icon.Clock to Colors.Muted
    AlertChannel.Offline -> Icon.ServerOff to Colors.Red
    else -> (v5Type?.icon ?: Icon.Bell) to (v5Type?.color ?: Colors.Text)
}

private fun BotNotificationSettings.isOn(channel: AlertChannel): Boolean = when (channel) {
    AlertChannel.BotCritical -> true
    AlertChannel.BotErrors -> enabled && errors
    AlertChannel.BotFilled -> enabled && filled
    AlertChannel.BotTakeProfit -> enabled && takeProfit
    AlertChannel.BotStopLoss -> enabled && stopLoss
    AlertChannel.BotSkipped -> enabled && skipped
    else -> false
}

private fun BotNotificationSettings.withChannel(channel: AlertChannel, on: Boolean): BotNotificationSettings {
    val nextEnabled = if (on) true else enabled
    return when (channel) {
        AlertChannel.BotCritical -> this
        AlertChannel.BotErrors -> copy(enabled = nextEnabled, errors = on)
        AlertChannel.BotFilled -> copy(enabled = nextEnabled, filled = on)
        AlertChannel.BotTakeProfit -> copy(enabled = nextEnabled, takeProfit = on)
        AlertChannel.BotStopLoss -> copy(enabled = nextEnabled, stopLoss = on)
        AlertChannel.BotSkipped -> copy(enabled = nextEnabled, skipped = on)
        else -> this
    }
}

private fun AlertChannel.toggleLabel(): String = when (this) {
    AlertChannel.BrktTakeProfit -> "Brkt3 take profit hit"
    AlertChannel.BrktStopLoss -> "Brkt3 stop loss hit"
    AlertChannel.BrktForming -> "Brkt3 almost ready"
    AlertChannel.V5TakeProfit -> "V5 take profit hit"
    AlertChannel.V5StopLoss -> "V5 stop loss hit"
    AlertChannel.Almost -> "V5 almost ready"
    else -> title
}

/**
 * Clean single-list Notifications screen grouped by Brkt, V5, and Shared, with per-strategy master switches
 * and per-group circle-arrow reset-to-default buttons.
 */
@Composable
fun NotificationsScreen(
    settings: Settings,
    brktSettings: BrktSettings = BrktSettings(),
    botSettings: BrktBotSettings? = null,
    botLocked: Boolean = false,
    offlineOn: Boolean,
    sounds: Map<AlertChannel, String>,
    playing: AlertChannel?,
    onChange: ((Settings) -> Settings) -> Unit,
    onBrktChange: ((BrktSettings) -> BrktSettings) -> Unit = {},
    onBotChange: ((BrktBotSettings) -> BrktBotSettings) -> Unit = {},
    onOffline: (Boolean) -> Unit,
    onPlay: (AlertChannel) -> Unit,
    onSound: (AlertChannel) -> Unit,
    onBack: () -> Unit,
) = Column(Modifier.fillMaxSize()) {
    BackBar("Notifications", onBack)
    val defaultV5 = Settings()
    val defaultBrkt = BrktSettings()
    val defaultBotNotif = BotNotificationSettings()
    val botNotif = botSettings?.notifications
    val paperMutedByBot = botSettings != null && botSettings.enabled && !botLocked && botSettings.notifications.mutePaperWhileOn
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 16.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        if (botNotif != null) {
            val botDirty = botNotif != defaultBotNotif
            Group(
                "Brkt3 Binance Bot",
                onReset = { onBotChange { it.copy(notifications = defaultBotNotif) } },
                resetActive = botDirty,
                headerEnd = {
                    Toggle(botNotif.enabled, "Brkt3 Binance Bot notifications") { on ->
                        onBotChange { it.copy(notifications = it.notifications.copy(enabled = on)) }
                    }
                },
            ) {
                for (channel in AlertChannel.BOT) {
                    val isCritical = channel == AlertChannel.BotCritical
                    ChannelRow(
                        channel = channel,
                        sound = sounds[channel] ?: channel.sound,
                        isOn = botNotif.isOn(channel),
                        dimmed = !isCritical && !botNotif.enabled,
                        isPlaying = playing == channel,
                        last = false,
                        lockedOn = isCritical,
                        onPlay = { onPlay(channel) },
                        onSound = { onSound(channel) },
                        onToggle = { on ->
                            if (!isCritical) {
                                onBotChange { it.copy(notifications = it.notifications.withChannel(channel, on)) }
                            }
                        },
                    )
                }
                Row(
                    Modifier.fillMaxWidth().height(54.dp).lineBelow(),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt("Mute paper alerts while Bot is On", size = 14)
                        Txt("Resumes automatically if Off or Locked", size = 11.5, color = Colors.Muted)
                    }
                    Toggle(botNotif.mutePaperWhileOn, "Mute paper alerts while Bot is On") { on ->
                        onBotChange { it.copy(notifications = it.notifications.copy(mutePaperWhileOn = on)) }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().height(52.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt("Silent Demo notifications", size = 14)
                        Txt("Deliver Demo Bot alerts silently", size = 11.5, color = Colors.Muted)
                    }
                    Toggle(botNotif.silentDemo, "Silent Demo notifications") { on ->
                        onBotChange { it.copy(notifications = it.notifications.copy(silentDemo = on)) }
                    }
                }
            }
        }

        val brktDirty = brktSettings.alertsEnabled != defaultBrkt.alertsEnabled ||
            brktSettings.alertsOff != defaultBrkt.alertsOff
        Group(
            "Brkt3 (1h breakout)",
            onReset = {
                onBrktChange { it.copy(alertsEnabled = defaultBrkt.alertsEnabled, alertsOff = defaultBrkt.alertsOff) }
            },
            resetActive = brktDirty,
            headerEnd = {
                if (paperMutedByBot) {
                    Txt("Muted while Bot is On", size = 11, color = Colors.Yellow, weight = FontWeight.Medium)
                } else {
                    Toggle(brktSettings.alertsEnabled, "Brkt3 notifications") { on ->
                        onBrktChange { it.copy(alertsEnabled = on) }
                    }
                }
            },
        ) {
            AlertChannel.BRKT.forEachIndexed { index, channel ->
                val type = channel.brktType!!
                ChannelRow(
                    channel = channel,
                    sound = sounds[channel] ?: channel.sound,
                    isOn = brktSettings.alertsEnabled && type !in brktSettings.alertsOff,
                    dimmed = !brktSettings.alertsEnabled || paperMutedByBot,
                    isPlaying = playing == channel,
                    last = index == AlertChannel.BRKT.lastIndex,
                    onPlay = { onPlay(channel) },
                    onSound = { onSound(channel) },
                    onToggle = { on ->
                        onBrktChange {
                            it.copy(
                                alertsEnabled = if (on) true else it.alertsEnabled,
                                alertsOff = if (on) it.alertsOff - type else it.alertsOff + type,
                            )
                        }
                    },
                )
            }
        }

        val v5Dirty = settings.alertsEnabled != defaultV5.alertsEnabled || settings.alertsOff != defaultV5.alertsOff
        Group(
            "V5 (1m / 15m)",
            onReset = {
                onChange { it.copy(alertsEnabled = defaultV5.alertsEnabled, alertsOff = defaultV5.alertsOff) }
            },
            resetActive = v5Dirty,
            headerEnd = {
                Toggle(settings.alertsEnabled, "V5 notifications") { on ->
                    onChange { it.copy(alertsEnabled = on) }
                }
            },
        ) {
            AlertChannel.V5.forEachIndexed { index, channel ->
                val type = channel.v5Type!!
                ChannelRow(
                    channel = channel,
                    sound = sounds[channel] ?: channel.sound,
                    isOn = settings.alertsEnabled && type !in settings.alertsOff,
                    dimmed = !settings.alertsEnabled,
                    isPlaying = playing == channel,
                    last = index == AlertChannel.V5.lastIndex,
                    onPlay = { onPlay(channel) },
                    onSound = { onSound(channel) },
                    onToggle = { on ->
                        onChange {
                            it.copy(
                                alertsEnabled = if (on) true else it.alertsEnabled,
                                alertsOff = if (on) it.alertsOff - type else it.alertsOff + type,
                            )
                        }
                    },
                )
            }
        }

        Group(
            "Shared",
            onReset = { onOffline(true) },
            resetActive = !offlineOn,
        ) {
            ChannelRow(
                channel = AlertChannel.Offline,
                sound = sounds[AlertChannel.Offline] ?: AlertChannel.Offline.sound,
                isOn = offlineOn,
                dimmed = false,
                isPlaying = playing == AlertChannel.Offline,
                last = true,
                onPlay = { onPlay(AlertChannel.Offline) },
                onSound = { onSound(AlertChannel.Offline) },
                onToggle = onOffline,
            )
        }

        if (brktSettings.muted.isNotEmpty()) {
            Group("Brkt3 muted coins") {
                for (symbol in brktSettings.muted.sorted()) {
                    MutedCoin(symbol) { onBrktChange { it.copy(muted = it.muted - symbol) } }
                }
            }
        }

        if (settings.muted.isNotEmpty()) {
            Group("Muted coins") {
                for (symbol in settings.muted.sorted()) {
                    MutedCoin(symbol) { onChange { it.copy(muted = it.muted - symbol) } }
                }
            }
        }

        Group(
            "V5 expiry",
            onReset = { onChange { it.copy(expiryMinutes = defaultV5.expiryMinutes) } },
            resetActive = settings.expiryMinutes != defaultV5.expiryMinutes,
        ) {
            Line("Alerts expire after", last = true) {
                val choices = Settings.EXPIRY
                fun move(by: Int) {
                    val next = (choices.indexOf(settings.expiryMinutes) + by).coerceIn(choices.indices)
                    onChange { it.copy(expiryMinutes = choices[next]) }
                }
                Stepper("Shorter", "Longer", { move(-1) }, { move(1) }) {
                    ValueBox { Txt("${settings.expiryMinutes} min", weight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

@Composable
private fun MutedCoin(symbol: String, onUnmute: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        IconView(Icon.BellOff, 18, Colors.Muted)
        Txt(symbolText(symbol), Modifier.weight(1f), 15, weight = FontWeight.SemiBold)
        SmallButton("Unmute", 30, 14, "Unmute ${shortName(symbol)}", onUnmute)
    }
}

@Composable
private fun ChannelRow(
    channel: AlertChannel,
    sound: String,
    isOn: Boolean,
    dimmed: Boolean,
    isPlaying: Boolean,
    last: Boolean,
    lockedOn: Boolean = false,
    onPlay: () -> Unit,
    onSound: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val (icon, color) = channel.iconLook()
    val a11yName = channel.toggleLabel()
    val detail = if (channel.subtitle != null) "${channel.subtitle}, $sound" else sound
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (last) 56.dp else 57.dp)
            .alpha(if (dimmed) 0.4f else 1f)
            .then(if (last) Modifier else Modifier.lineBelow()),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp), Alignment.Center) { IconView(icon, 19, color, 2) }
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .press("Change the ${a11yName.lowercase()} sound, $sound", onClick = onSound),
            Arrangement.Center,
        ) {
            Txt(channel.title, size = 15, weight = FontWeight.Medium)
            Row(Modifier, Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
                Txt(detail, Modifier.weight(1f, fill = false), 12, Colors.Muted)
                IconView(Icon.Next, 12, Colors.Muted, 2)
            }
        }
        if (channel.tone == null) {
            Box(Modifier.width(44.dp), Alignment.Center) { IconView(Icon.Silent, 18, Color(0xFF6D7482)) }
        } else {
            Box(Modifier.size(44.dp).press("Play ${a11yName.lowercase()} $sound", onClick = onPlay), Alignment.Center) {
                Box(
                    Modifier.size(32.dp).background(if (isPlaying) Colors.Green else Color(0xFF23272F), CircleShape),
                    Alignment.Center,
                ) { IconView(Icon.Play, 16, if (isPlaying) Colors.OnGreen else Colors.Text, 2) }
            }
        }
        if (lockedOn) {
            LockedOnSwitch(a11yName)
        } else {
            Toggle(isOn, a11yName, onToggle)
        }
    }
}

/** Greyed-out ON switch for Bot locked / critical so safety alerts stay visually and functionally locked On. */
@Composable
private fun LockedOnSwitch(label: String) {
    Box(
        Modifier
            .height(43.dp)
            .alpha(0.55f)
            .semantics { contentDescription = "$label, always on" },
        Alignment.CenterStart,
    ) {
        Box(Modifier.size(38.dp, 22.dp).background(Colors.Selected, RoundedCornerShape(11.dp)))
        Box(
            Modifier
                .offset { IntOffset(19.dp.roundToPx(), 0) }
                .size(16.dp)
                .background(Colors.Muted, CircleShape),
        )
    }
}

/** Plays one tone at a time, as loud as an alert. */
class TonePlayer(private val context: Context, private val onEnd: () -> Unit) {
    private var player: MediaPlayer? = null

    /** False when the sound that the owner picked cannot be read. */
    fun play(channel: AlertChannel): Boolean {
        stop()
        val sound = channel.pickedSound(context) ?: toneUri(context, channel.tone ?: return false)
        val use = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val next = MediaPlayer()
        try {
            next.setAudioAttributes(use)
            next.setDataSource(context, sound)
            next.prepare()
        } catch (_: IOException) {
            next.release()
            return false
        } catch (_: SecurityException) {
            next.release()
            return false
        }
        next.setOnCompletionListener {
            stop()
            onEnd()
        }
        next.start()
        player = next
        return true
    }

    fun stop() {
        player?.release()
        player = null
    }
}
