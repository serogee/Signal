package io.github.serogee.signal.alerts

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.github.serogee.signal.app
import io.github.serogee.signal.data.fieldsOfJson
import io.github.serogee.signal.data.toAlert
import org.json.JSONException

/** Receives the alerts of the server, also while the app is closed. */
class AlertService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val json = message.data["alert"] ?: return
        val alert = try {
            fieldsOfJson(json).toAlert()
        } catch (error: JSONException) {
            return unreadable(error)
        } catch (error: IllegalArgumentException) {
            return unreadable(error)
        }
        app.notifier.show(alert)
    }

    private fun unreadable(error: Exception) {
        Log.e("AlertService", "Could not read an alert", error)
    }

    override fun onNewToken(token: String) = app.saveDevice(token)
}
