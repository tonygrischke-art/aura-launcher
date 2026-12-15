package com.aetheria.aura

import android.app.Application

class AuraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AuraPrefs.init(this)
        if (BuildConfig.DEBUG) {
            timber.log.Timber.plant(timber.log.Timber.DebugTree())
        }
        // Chat17 loads only the selected LiteRT-LM model, lazily on the first
        // non-local chat turn. Do not auto-import or load another model here.
    }
}