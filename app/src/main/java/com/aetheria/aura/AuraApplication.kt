package com.aetheria.aura

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.aetheria.aura.geniex.GenieXInferenceEngine

class AuraApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        AuraPrefs.init(this)
        if (BuildConfig.DEBUG) {
            timber.log.Timber.plant(timber.log.Timber.DebugTree())
        }
        // Chat72: preload the GenieX Qwen3-1.7B model at app start on a background
        // coroutine so the first chat turn doesn't pay the ~4s load cost.
        appScope.launch {
            val engine = GenieXInferenceEngine.getInstance(applicationContext)
            try {
                val loadMs = engine.ensureLoaded()
                timber.log.Timber.tag("AURA_GENIE").i(
                    "model preloaded at app start in ${loadMs} ms"
                )
            } catch (e: Throwable) {
                timber.log.Timber.tag("AURA_GENIE").e(e, "model preload failed: ${e.message}")
            }
        }
    }
}
