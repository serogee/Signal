package io.github.serogee.signal

import android.app.Application
import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import io.github.serogee.signal.data.Account
import io.github.serogee.signal.data.Candles
import io.github.serogee.signal.data.Database
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SignalApp : Application() {
    /** For work that a closing screen must not stop. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val account by lazy { Account(FirebaseAuth.getInstance(), getSharedPreferences("account", MODE_PRIVATE)) }
    val candles = Candles()
    val database by lazy {
        Database(FirebaseFirestore.getInstance(), onRefused = { scope.launch { account.checkAccess() } })
    }
}

val Context.app get() = applicationContext as SignalApp
