package io.github.serogee.signal.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.annotation.RawRes
import io.github.serogee.signal.R
import io.github.serogee.signal.data.AlertType
import io.github.serogee.signal.data.BrktAlertType

/**
 * Each kind of alert has its own Android channel, so that each has its own tone. Android does not let the app change a
 * channel later, so only the owner can, on Android's own page. A new tone of the app needs a channel with a new id.
 */
enum class AlertChannel(
    val id: String,
    val title: String,
    /** The name of the tone. */
    val sound: String,
    @RawRes val tone: Int?,
    private val importance: Int,
    /** Optional short clarifier shown before the tone name in Notifications settings. */
    val subtitle: String? = null,
) {
    BrktEntry("brkt-entry", "Breakout entry", "Rise", R.raw.tone_rise, NotificationManager.IMPORTANCE_HIGH),
    BrktTakeProfit("brkt-tp-sparkle", "Take profit hit", "Sparkle", R.raw.tone_sparkle, NotificationManager.IMPORTANCE_DEFAULT),
    BrktStopLoss("brkt-sl-sink", "Stop loss hit", "Sink", R.raw.tone_sink, NotificationManager.IMPORTANCE_DEFAULT),
    BrktForming(
        "brkt-forming",
        "Almost ready",
        "Tap",
        R.raw.tone_tap,
        NotificationManager.IMPORTANCE_DEFAULT,
        subtitle = "Forming at :50",
    ),
    Place("place-rise", "Place order", "Rise", R.raw.tone_rise, NotificationManager.IMPORTANCE_HIGH),
    Move("move-pulse", "Move order", "Pulse", R.raw.tone_pulse, NotificationManager.IMPORTANCE_DEFAULT),
    Remove("remove", "Remove order", "Drop", R.raw.tone_drop, NotificationManager.IMPORTANCE_DEFAULT),
    Triggered("triggered", "Triggered", "Chime", R.raw.tone_chime, NotificationManager.IMPORTANCE_HIGH),
    V5TakeProfit("v5-tp-sparkle", "Take profit hit", "Sparkle", R.raw.tone_sparkle, NotificationManager.IMPORTANCE_DEFAULT),
    V5StopLoss("v5-sl-sink", "Stop loss hit", "Sink", R.raw.tone_sink, NotificationManager.IMPORTANCE_DEFAULT),
    Almost(
        "almost",
        "Almost ready",
        "Tap",
        R.raw.tone_tap,
        NotificationManager.IMPORTANCE_DEFAULT,
        subtitle = "One more check",
    ),
    Offline("offline", "Server offline", "Low", R.raw.tone_low, NotificationManager.IMPORTANCE_DEFAULT);

    private fun create(context: Context) = NotificationChannel(id, title, importance).apply {
        lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        if (tone == null) {
            setSound(null, null)
            return@apply
        }
        val use = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        setSound(toneUri(context, tone), use)
        enableVibration(true)
    }

    /** The tone that Android plays now, when the owner picked another one. Null is the app's own. */
    fun pickedSound(context: Context): Uri? {
        val sound = context.notifications.getNotificationChannel(id)?.sound
        return sound.takeIf { tone != null && it != toneUri(context, tone) }
    }

    /** What the list shows below the name. */
    fun soundName(context: Context): String {
        val channel = context.notifications.getNotificationChannel(id) ?: return sound
        if (channel.importance < NotificationManager.IMPORTANCE_DEFAULT || channel.sound == null) return "Silent"
        val picked = if (tone == null) channel.sound else pickedSound(context)
        return if (picked == null) sound else RingtoneManager.getRingtone(context, picked)?.getTitle(context) ?: "Other"
    }

    fun settingsIntent(context: Context): Intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, id)

    companion object {
        /** Channels of earlier versions, with a tone or split that the app no longer uses. */
        private val OLD = listOf("place", "move", "brkt-closed")

        val BRKT = listOf(BrktEntry, BrktTakeProfit, BrktStopLoss, BrktForming)
        val V5 = listOf(Place, Move, Remove, Triggered, V5TakeProfit, V5StopLoss, Almost)

        fun createAll(context: Context) {
            OLD.forEach(context.notifications::deleteNotificationChannel)
            context.notifications.createNotificationChannels(entries.map { it.create(context) })
        }

        /** A test uses the alert that matters most. */
        fun of(type: AlertType) = when (type) {
            AlertType.PLACE, AlertType.TEST -> Place
            AlertType.MOVE -> Move
            AlertType.REMOVE -> Remove
            AlertType.TRIGGERED -> Triggered
            AlertType.TAKE_PROFIT -> V5TakeProfit
            AlertType.STOP_LOSS -> V5StopLoss
            AlertType.ALMOST -> Almost
            AlertType.NEW_LIST -> null
        }

        fun of(type: BrktAlertType, won: Boolean? = null) = when (type) {
            BrktAlertType.ENTRY, BrktAlertType.TEST -> BrktEntry
            BrktAlertType.TAKE_PROFIT -> BrktTakeProfit
            BrktAlertType.STOP_LOSS -> BrktStopLoss
            BrktAlertType.CLOSED -> if (won == true) BrktTakeProfit else BrktStopLoss
            BrktAlertType.FORMING -> BrktForming
            BrktAlertType.NEW_LIST -> null
        }
    }
}

val Context.notifications: NotificationManager get() = getSystemService(NotificationManager::class.java)

/** By name and not by number, because the numbers change with each build and a channel keeps its address. */
fun toneUri(context: Context, @RawRes tone: Int): Uri = Uri.Builder()
    .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
    .authority(context.packageName)
    .appendPath("raw")
    .appendPath(context.resources.getResourceEntryName(tone))
    .build()
