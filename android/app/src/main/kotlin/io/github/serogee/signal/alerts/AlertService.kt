package io.github.serogee.signal.alerts

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.github.serogee.signal.app
import io.github.serogee.signal.data.fieldsOfJson
import io.github.serogee.signal.data.toAlert
import io.github.serogee.signal.data.toBotAlert
import io.github.serogee.signal.data.toBrktAlert
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException

/** Receives the alerts of the server, also while the app is closed. */
class AlertService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        message.data["brktBotAlert"]?.let { botJson ->
            val botAlert = try {
                fieldsOfJson(botJson).toBotAlert()
            } catch (error: JSONException) {
                return unreadable(error)
            } catch (error: IllegalArgumentException) {
                return unreadable(error)
            } catch (error: ClassCastException) {
                return unreadable(error)
            }
            app.notifier.showBot(botAlert)
            return
        }
        message.data["brktAlert"]?.let { brktJson ->
            val brkt = try {
                fieldsOfJson(brktJson).toBrktAlert()
            } catch (error: JSONException) {
                return unreadable(error)
            } catch (error: IllegalArgumentException) {
                return unreadable(error)
            } catch (error: ClassCastException) {
                return unreadable(error)
            }
            app.notifier.showBrkt(brkt)
            return
        }
        val json = message.data["alert"] ?: return
        val alert = try {
            fieldsOfJson(json).toAlert()
        } catch (error: JSONException) {
            return unreadable(error)
        } catch (error: IllegalArgumentException) {
            return unreadable(error)
        } catch (error: ClassCastException) {
            return unreadable(error)
        }
        if (!app.notifier.isLateOrder(alert)) {
            app.notifier.show(alert)
            return
        }
        // This runs outside the main thread, and Android gives it about 20 seconds.
        val live = runBlocking { withTimeoutOrNull(10_000) { app.database.lastCheck() } }
        if (live != null) app.notifier.showWaitingOrder(alert, live)
    }

    private fun unreadable(error: Exception) {
        Log.e("AlertService", "Could not read an alert", error)
    }

    override fun onNewToken(token: String) = app.saveDevice(token)
}
