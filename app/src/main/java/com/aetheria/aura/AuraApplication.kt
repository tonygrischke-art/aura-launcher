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
        // Chat91: NO model preload at app start. The GenieX Qwen3-1.7B NPU
        // bundle (~4 GB of DMA-BUF) loads lazily on first use; see
        // GenieXInferenceEngine.ensureLoaded() and ChatViewModel.submitChat()
        // which shows "Loading…" until the first turn is ready.
    }

    /**
     * Chat91: release the NPU model when the system reports serious memory
     * pressure. On Android 14+ (targetSdk 36) the only delivered levels are
     * UI_HIDDEN / BACKGROUND / MODERATE / COMPLETE — the RUNNING_* levels are
     * deprecated and never delivered, so the serious ones to honor are
     * MODERATE (60) and COMPLETE (80); RUNNING_CRITICAL (15) is handled too
     * should an OEM still dispatch it. UI_HIDDEN is NOT honored here: it is
     * not a memory signal, and the idle timer in the engine covers it.
     * Never unloads mid-reply — the engine guards on activeGenerations.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val serious = level >= TRIM_MEMORY_MODERATE || level == TRIM_MEMORY_RUNNING_CRITICAL
        timber.log.Timber.tag("AURA_GENIE").i("onTrimMemory level=$level serious=$serious")
        if (!serious) return
        appScope.launch {
            try {
                GenieXInferenceEngine.getInstance(applicationContext).unload(reason = "trimMemory($level)")
            } catch (e: Throwable) {
                timber.log.Timber.tag("AURA_GENIE").e(e, "trim-memory unload failed: ${e.message}")
            }
        }
    }
}
