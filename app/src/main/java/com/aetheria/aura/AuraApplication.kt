package com.aetheria.aura

import android.app.Application
import com.aetheria.aura.BuildConfig
import com.aetheria.aura.inference.InferenceManager
import timber.log.Timber

class AuraApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // Initialize Timber for logging
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }

        // Initialize inference manager (starts loading Qwen VL in background)
        InferenceManager.initialize(this)
    }
}