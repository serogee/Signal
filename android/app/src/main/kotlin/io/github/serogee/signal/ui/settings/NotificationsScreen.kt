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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.alerts.AlertChannel
import io.github.serogee.signal.alerts.toneUri
import io.github.serogee.signal.data.AlertType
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

/** Null for the alert that the phone makes itself. */
private val AlertChannel.type
    get() = when (this) {
        AlertChannel.Place -> AlertType.PLACE
        AlertChannel.Move -> AlertType.MOVE
        AlertChannel.Remove -> AlertType.REMOVE
        AlertChannel.Triggered -> AlertType.TRIGGERED
        AlertChannel.Almost -> AlertType.ALMOST
        AlertChannel.Offline -> null
    }

/** [sounds] has the name of each channel's sound, and [playing] is the one that sounds now. */
@Composable
fun NotificationsScreen(
    settings: Settings,
    offlineOn: Boolean,
    sounds: Map<AlertChannel, String>,
    playing: AlertChannel?,
    onChange: ((Settings) -> Settings) -> Unit,
    onOffline: (Boolean) -> Unit,
    onPlay: (AlertChannel) -> Unit,
    onSound: (AlertChannel) -> Unit,
    onBack: () -> Unit,
) = Column(Modifier.fillMaxSize()) {
    BackBar("Notifications", onBack)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 16.dp),
        Arrangement.spacedBy(16.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Colors.Surface, RoundedCornerShape(10.dp))
                .padding(start = 10.dp, end = 14.dp),
        ) {
            for (channel in AlertChannel.entries) {
                val type = channel.type
                ChannelRow(
                    channel,
                    sounds[channel] ?: channel.sound,
                    isOn = if (type == null) offlineOn else type !in settings.alertsOff,
                    isPlaying = playing == channel,
                    onPlay = { onPlay(channel) },
                    onSound = { onSound(channel) },
                    onToggle = { on ->
                        if (type == null) onOffline(on)
                        else onChange { it.copy(alertsOff = if (on) it.alertsOff - type else it.alertsOff + type) }
                    },
                )
            }
        }
        if (settings.muted.isNotEmpty()) {
            Group("Muted coins") {
                for (symbol in settings.muted.sorted()) {
                    MutedCoin(symbol) { onChange { it.copy(muted = it.muted - symbol) } }
                }
            }
        }
        Group(null) {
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
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onSound: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val last = channel == AlertChannel.entries.last()
    Row(
        Modifier.fillMaxWidth().height(if (last) 60.dp else 61.dp).then(if (last) Modifier else Modifier.lineBelow()),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp), Alignment.Center) {
            IconView(channel.type?.icon ?: Icon.ServerOff, 19, channel.type?.color ?: Colors.Red, 2)
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .press("Change the ${channel.title.lowercase()} sound, $sound", onClick = onSound),
            Arrangement.Center,
        ) {
            Txt(channel.title, size = 15, weight = FontWeight.Medium)
            Row(Modifier, Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
                Txt(sound, Modifier.weight(1f, fill = false), 12, Colors.Muted)
                IconView(Icon.Next, 12, Colors.Muted, 2)
            }
        }
        if (channel.tone == null) {
            Box(Modifier.width(44.dp), Alignment.Center) { IconView(Icon.Silent, 18, Color(0xFF6D7482)) }
        } else {
            Box(Modifier.size(44.dp).press("Play $sound", onClick = onPlay), Alignment.Center) {
                Box(
                    Modifier.size(32.dp).background(if (isPlaying) Colors.Green else Color(0xFF23272F), CircleShape),
                    Alignment.Center,
                ) { IconView(Icon.Play, 16, if (isPlaying) Colors.OnGreen else Colors.Text, 2) }
            }
        }
        Toggle(isOn, channel.title, onToggle)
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
