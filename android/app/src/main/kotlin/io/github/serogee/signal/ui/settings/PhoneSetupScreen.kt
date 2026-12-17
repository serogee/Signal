package io.github.serogee.signal.ui.settings

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as Phone
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.ui.BackBar
import io.github.serogee.signal.ui.WideButton
import io.github.serogee.signal.ui.lineBelow
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt

/** The pages of the phone that decide whether an alert arrives. */
enum class PhonePage { Notifications, LockScreen, Autostart, Battery }

/** Android tells only whether notifications and the battery are set. Xiaomi keeps the other two to itself. */
@Composable
fun PhoneSetupScreen(
    notificationsOn: Boolean,
    batteryOn: Boolean,
    testSent: Boolean,
    onOpen: (PhonePage) -> Unit,
    onTest: () -> Unit,
    onBack: () -> Unit,
) = Column(Modifier.fillMaxSize()) {
    BackBar("Phone setup", onBack)
    Column(Modifier.fillMaxSize().padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 16.dp)) {
        val allowed = if (notificationsOn) "Allowed" else "Not allowed"
        Step("Notifications", allowed, notificationsOn) { onOpen(PhonePage.Notifications) }
        Step("Lock screen", "Show alerts when locked", false) { onOpen(PhonePage.LockScreen) }
        Step("Autostart", "Turn on for this app", false) { onOpen(PhonePage.Autostart) }
        Step("Battery", "Set to No restrictions", batteryOn) { onOpen(PhonePage.Battery) }
        Spacer(Modifier.weight(1f))
        WideButton(if (testSent) "Test alert sent" else "Send test alert", onTest, height = 48)
    }
}

@Composable
private fun Step(name: String, hint: String, done: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(65.dp).lineBelow(),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Txt(name, size = 15, weight = FontWeight.SemiBold)
            Txt(hint, size = 12, color = Colors.Muted)
        }
        if (done) {
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                IconView(Icon.Check, 16, Colors.Green, 2.6)
                Txt("On", size = 13, color = Colors.Green, weight = FontWeight.SemiBold)
            }
        } else {
            SmallButton("Open", 32, 16, "Open ${name.lowercase()}", onOpen)
        }
    }
}

fun Context.isBatteryFree(): Boolean =
    getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

/** Opens the page of the phone, or the closest one when this phone does not have it. */
fun Context.open(page: PhonePage) {
    val notifications = Intent(Phone.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Phone.EXTRA_APP_PACKAGE, packageName)
    val details = Intent(Phone.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
    val choices = when (page) {
        PhonePage.Notifications, PhonePage.LockScreen -> listOf(notifications, details)
        PhonePage.Autostart -> listOf(
            xiaomi("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            details,
        )

        PhonePage.Battery -> listOf(
            xiaomi("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                .putExtra("package_name", packageName)
                .putExtra("package_label", applicationInfo.loadLabel(packageManager).toString()),
            Intent(Phone.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            details,
        )
    }
    for (intent in choices) if (tryToOpen(intent)) return
}

private fun xiaomi(app: String, page: String) = Intent().setComponent(ComponentName(app, page))

private fun Context.tryToOpen(intent: Intent): Boolean = try {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    // Some versions of HyperOS keep the page for their own apps.
    false
}
