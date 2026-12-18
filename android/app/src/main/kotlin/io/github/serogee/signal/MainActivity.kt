package io.github.serogee.signal

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.serogee.signal.data.Strategy
import io.github.serogee.signal.ui.AppRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        // After a turn of the screen or a restart, the old press does not count again.
        if (savedInstanceState == null) openCoin(intent)
        setContent { AppRoot(app) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openCoin(intent)
    }

    private fun openCoin(intent: Intent) {
        intent.getStringExtra(STRATEGY)?.let { key ->
            val target = Strategy.of(key)
            app.setStrategy(target)
            app.pressedStrategy.value = target
        }
        intent.getStringExtra(SYMBOL)?.let { app.pressedSymbol.value = it }
    }

    companion object {
        const val SYMBOL = "symbol"
        const val STRATEGY = "strategy"
    }
}
