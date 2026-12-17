package io.github.serogee.signal.alerts

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.serogee.signal.app
import io.github.serogee.signal.ui.isOffline
import java.util.concurrent.TimeUnit

/** Tells once that the server stopped, and takes it back when the server returns. */
class OfflineAlert(private val notifier: Notifier, private val saved: SharedPreferences) {
    var isOn: Boolean
        get() = saved.getBoolean(ON, true)
        set(value) = saved.edit { putBoolean(ON, value) }

    /** [checkedAt] is when the server last wrote. */
    fun check(checkedAt: Long, now: Long = System.currentTimeMillis()) {
        if (!isOffline(checkedAt, now)) {
            notifier.hideOffline()
        } else if (isOn && saved.getLong(TOLD, 0) != checkedAt) {
            saved.edit { putLong(TOLD, checkedAt) }
            notifier.showOffline(checkedAt)
        }
    }

    private companion object {
        const val ON = "offline alert"
        const val TOLD = "offline since"
    }
}

/** Looks about every 15 minutes while the app is closed. Android allows no shorter time, and may wait longer. */
class OfflineCheck(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        if (app.offlineAlert.isOn) app.database.lastCheck()?.let { app.offlineAlert.check(it.checkedAt) }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val work = PeriodicWorkRequestBuilder<OfflineCheck>(15, TimeUnit.MINUTES).setConstraints(online).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("offline", ExistingPeriodicWorkPolicy.KEEP, work)
        }
    }
}
