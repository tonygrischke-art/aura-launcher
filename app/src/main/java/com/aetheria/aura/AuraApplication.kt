package com.aetheria.aura

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.aetheria.aura.geniex.GenieXInferenceEngine

class AuraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AuraPrefs.init(this)
        if (BuildConfig.DEBUG) {
            timber.log.Timber.plant(timber.log.Timber.DebugTree())
        }
        // Chat72: preload the GenieX Qwen3-1.7B model at app start on a background
        // thread so the first chat turn doesn't pay the ~4s load cost.
        Thread {
            val engine = GenieXInferenceEngine.getInstance(applicationContext)
            try {
                val loadMs = kotlinx.coroutines.runBlocking {
                    engine.ensureLoaded()
                }
                timber.log.Timber.tag("AURA_GENIE").i(
                    "model preloaded at app start in ${loadMs} ms"
                )
            } catch (e: Throwable) {
                timber.log.Timber.tag("AURA_GENIE").e(e, "model preload failed: ${e.message}")
            }
        }.start()
    }
}