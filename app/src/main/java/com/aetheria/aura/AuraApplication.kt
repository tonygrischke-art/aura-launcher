package com.aetheria.aura

import android.app.Application

class AuraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AuraPrefs.init(this)
    }
}