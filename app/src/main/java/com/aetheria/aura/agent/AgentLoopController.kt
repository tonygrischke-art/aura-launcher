package com.aetheria.aura.agent

import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.aetheria.aura.models.ModelManager
import com.aetheria.aura.safety.SafetyLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * AgentLoopController - owns the lifecycle of one AgentLoop run.
 *
 * Responsibilities:
 *  - start(command) launches the closed-loop Observe -> Decide -> Act engine
 *    on the given scope and reports progress via [onEvent]
 *  - shows/hides the SafetyLayer orb + persistent notification while running
 *  - stop() aborts the loop (STOP button, notification action, receiver)
 *
 * The Android-heavy wiring lives in [create]; the plain constructor takes
 * lambdas so the controller is unit-testable on the JVM.
 */
class AgentLoopController(
    private val scope: CoroutineScope,
    private val onEvent: (LoopEvent) -> Unit,
    private val showSafetyUi: () -> Unit,
    private val hideSafetyUi: () -> Unit,
    private val runner: suspend (String) -> LoopStepResult
) {
    /** Progress events emitted while a loop runs. */
    sealed interface LoopEvent {
        data class Started(val command: String) : LoopEvent
        data class Step(val step: Int, val max: Int, val status: String) : LoopEvent
        data class Finished(val result: LoopStepResult) : LoopEvent
    }

    @Volatile
    var isRunning: Boolean = false
        private set

    private var job: Job? = null

    /** Start a loop for [command]. No-op if the command is blank or a loop is already running. */
    fun start(command: String) {
        val cmd = command.trim()
        if (cmd.isEmpty() || isRunning) return
        AgentLoop.abortRequested = false
        isRunning = true
        runCatching { showSafetyUi() }
        onEvent(LoopEvent.Started(cmd))
        job = scope.launch {
            try {
                val result = runner(cmd)
                onEvent(LoopEvent.Finished(result))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onEvent(LoopEvent.Finished(LoopStepResult.Error("Controller exception: ${e.message}")))
            } finally {
                isRunning = false
                runCatching { hideSafetyUi() }
            }
        }
    }

    /** Abort the loop at the next step boundary and cancel the job. */
    fun stop() {
        AgentLoop.requestAbort()
        job?.cancel()
    }

    companion object {
        private const val TAG = "AgentLoopController"
        private const val MODELS_PREFS = "aura_models"
        private const val SAFETY_NOTIFICATION_ID = 1001

        @Volatile
        private var active: AgentLoopController? = null

        fun bind(controller: AgentLoopController) { active = controller }
        fun unbind(controller: AgentLoopController) { if (active === controller) active = null }

        /** Stop whichever controller is currently active (used by the STOP receiver). */
        fun stopActive() { active?.stop() }

        /** Create a controller wired to the real Android dependencies. */
        fun create(
            appContext: Context,
            scope: CoroutineScope,
            onEvent: (LoopEvent) -> Unit
        ): AgentLoopController {
            val pm: PackageManager = appContext.packageManager
            val modelManager = ModelManager(
                appContext,
                appContext.getSharedPreferences(MODELS_PREFS, Context.MODE_PRIVATE)
            )
            val controller = AgentLoopController(
                scope = scope,
                onEvent = onEvent,
                showSafetyUi = {
                    try {
                        SafetyLayer.showOrb(appContext, onStopCallback = { stopActive() })
                    } catch (e: Exception) {
                        Log.w(TAG, "showOrb failed: ${e.message}")
                    }
                },
                hideSafetyUi = {
                    try { SafetyLayer.hideOrb(appContext) } catch (_: Exception) {}
                    try {
                        appContext.getSystemService(NotificationManager::class.java)
                            ?.cancel(SAFETY_NOTIFICATION_ID)
                    } catch (_: Exception) {}
                },
                runner = { cmd ->
                    AgentLoop.runLoop(
                        initialCommand = cmd,
                        ctx = appContext,
                        pm = pm,
                        modelManager = modelManager
                    ) { step, max, status ->
                        onEvent(LoopEvent.Step(step, max, status))
                    }
                }
            )
            bind(controller)
            return controller
        }
    }
}
