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
     * Chat92: release the NPU model on serious memory pressure. Since API 34
     * the RUNNING_* levels (RUNNING_LOW / RUNNING_CRITICAL) and MODERATE /
     * COMPLETE are NOT delivered — only UI_HIDDEN (20) and BACKGROUND (40)
     * are. UI_HIDDEN is not honored: it fires on every screen-off and is not
     * a memory signal — the engine's 3-minute idle timer covers it. On
     * BACKGROUND we unload ONLY if no reply is in flight AND the model has
     * been idle at least 60 s (unloadIfIdle enforces both). The engine's
     * unload takes the same mutex as loading and refuses mid-reply.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        timber.log.Timber.tag("AURA_GENIE").i("onTrimMemory level=$level")
        if (level != TRIM_MEMORY_BACKGROUND) return
        appScope.launch {
            try {
                GenieXInferenceEngine.getInstance(applicationContext)
                    .unloadIfIdle(60_000L, "trimMemory(BACKGROUND)")
            } catch (e: Throwable) {
                timber.log.Timber.tag("AURA_GENIE").e(e, "trim-memory unload failed: ${e.message}")
            }
        }
    }
}
