package com.pico.crimescenecleaner.platform

import android.content.Intent
import com.pico.crimescenecleaner.BuildConfig
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

object QaIntentBus {
    @Volatile
    var listener: ((Intent) -> Unit)? = null

    fun dispatch(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        if (intent.hasExtra("mode") || intent.hasExtra("episode")) {
            listener?.invoke(intent)
        }
    }
}

class LaunchActivity : SpatialLaunchActivity() {
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (BuildConfig.DEBUG) {
            QaIntentBus.dispatch(intent)
        }
    }
}
