package com.aetheria.aura

import android.app.Application

class AuraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AuraPrefs.init(this)
        if (BuildConfig.DEBUG) {
            timber.log.Timber.plant(timber.log.Timber.DebugTree())
        }
        // Starts the GenieX SDK in the background. If a Qwen3-VL QAIRT bundle zip was
        // staged in filesDir/incoming it is imported and loaded on the NPU
        // (autoLoadIfBundlePresent). With no bundle staged this only initialises the
        // SDK and the LiteRT-LM path stays the default.
        com.aetheria.aura.geniex.InferenceManager.initialize(this)
    }
}