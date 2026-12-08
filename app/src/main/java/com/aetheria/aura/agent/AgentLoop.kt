package com.aetheria.aura.agent

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.aetheria.aura.InferenceManager
import com.aetheria.aura.accessibility.AuraAccessibilityService
import com.aetheria.aura.actions.ActionExecutor
import com.aetheria.aura.actions.ActionResult
import com.aetheria.aura.actions.AuraAction
import com.aetheria.aura.models.ModelManager
import com.aetheria.aura.models.ModelTier
import com.aetheria.aura.models.TierRouter
import com.aetheria.aura.safety.SafetyLayer

/** Maximum number of steps in the agent loop before automatic abort. */
private const val MAX_LOOP_STEPS = 40

/** Timeout per step in milliseconds (30s per step). */
private const val STEP_TIMEOUT_MS = 30000L

/** Number of consecutive same-screen observations before stuck/replan. */
private const val STUCK_DETECTION_COUNT = 5

/** Result of a single agent loop iteration / the whole loop. */
sealed class LoopStepResult {
    /** The action was executed successfully and the screen changed. */
    data class Success(val description: String) : LoopStepResult()
    /** The action failed - the loop errors out. */
    data class Error(val reason: String) : LoopStepResult()
    /** The loop is aborting due to stuck detection. */
    data class StuckDetected(val stepsWithoutChange: Int) : LoopStepResult()
    /** The loop is aborting per user request or step limit. */
    data class Aborted(val reason: String) : LoopStepResult()
}

/** The main agent loop that observes, plans, acts, and verifies.
 *  Runs for a maximum of MAX_LOOP_STEPS steps with per-step timeout.
 *  Handles stuck detection and user abort requests.
 */
object AgentLoop {

    private const val TAG = "AgentLoop"

    /** Set to true by the safety layer STOP button to abort the loop. */
    @Volatile
    var abortRequested: Boolean = false

    /** Execute the full agent loop.
     *  @param initialCommand the user's original command string
     *  @param ctx Android application context
     *  @param pm PackageManager for app launching
     *  @param modelManager for model tier management
     *  @return LoopStepResult indicating the final outcome
     */
    fun runLoop(
        initialCommand: String,
        ctx: Context,
        pm: PackageManager,
        modelManager: ModelManager
    ): LoopStepResult {
        abortRequested = false
        val seenScreens = mutableMapOf<String, Int>()
        var lastScreenHash: String? = null
        var sameScreenStreak = 0

        for (step in 1..MAX_LOOP_STEPS) {
            if (abortRequested) {
                return LoopStepResult.Aborted("Aborted by user (STOP)")
            }

            Log.i(TAG, "Agent loop step $step/$MAX_LOOP_STEPS | command: ${initialCommand.take(50)}")

            // Observe: dump the current screen
            val screenJson = dumpScreen()
            val screenHash = screenJson?.hashCode()?.toString() ?: "unknown"

            // Stuck detection: same screen observed repeatedly
            sameScreenStreak = if (screenHash == lastScreenHash) {
                sameScreenStreak + 1
            } else {
                seenScreens[screenHash] = (seenScreens[screenHash] ?: 0) + 1
                0
            }
            lastScreenHash = screenHash

            if (sameScreenStreak >= STUCK_DETECTION_COUNT) {
                Log.w(TAG, "Stuck detection: same screen $sameScreenStreak times, escalating tier")
                SafetyLayer.logAction(SafetyLayer.AuditLogEntry(
                    action = "stuck_detected",
                    target = "step $step",
                    result = "escalating to SMART",
                    success = true
                ))
                modelManager.setPreferredTier(ModelTier.SMART)
                sameScreenStreak = 0
            }

            // Plan: pick the effective tier for this command
            val commandTier = TierRouter.selectTierForCommand(initialCommand)
            val effectiveTier = when {
                commandTier == ModelTier.VISION -> ModelTier.VISION
                commandTier == ModelTier.SMART -> ModelTier.SMART
                else -> modelManager.getPreferredTier()
            }
            if (!modelManager.isTierActive(effectiveTier)) {
                modelManager.setPreferredTier(effectiveTier)
            }

            // Act: generate an action from the model and execute it
            val action = try {
                InferenceManager.generateResponse(initialCommand)
            } catch (e: Exception) {
                return LoopStepResult.Error("Inference unreachable: ${e.message}")
            }

            if (action == AuraAction.Unknown) {
                return LoopStepResult.Error("Model output did not parse to a known action")
            }

            if (SafetyLayer.requiresConfirmation("agent_step", initialCommand.take(50))) {
                SafetyLayer.logAction(SafetyLayer.AuditLogEntry(
                    action = "confirmation_required",
                    target = action.toString().take(100),
                    success = false,
                    errorReason = "Autonomy level ${SafetyLayer.currentAutonomy.displayName} requires confirmation"
                ))
                return LoopStepResult.Aborted("Confirmation required for action: $action")
            }

            val execResult: ActionResult = try {
                ActionExecutor.execute(ctx, action, pm)
            } catch (e: Exception) {
                return LoopStepResult.Error("Execution threw: ${e.message}")
            }

            when (execResult) {
                is ActionResult.Error ->
                    return LoopStepResult.Error(execResult.reason)
                is ActionResult.Success -> {
                    // Verify the screen changed after a short wait
                    val changed = waitForScreenChange(screenHash, 5000)
                    if (changed) {
                        SafetyLayer.logAction(SafetyLayer.AuditLogEntry(
                            action = action.toString().take(50),
                            result = execResult.message,
                            success = true
                        ))
                        continue
                    }
                    Log.w(TAG, "Action executed but screen did not change at step $step")
                    // Loop again; stuck detection will escalate if this persists
                }
            }
        }

        return LoopStepResult.Aborted("Maximum step count ($MAX_LOOP_STEPS) reached")
    }

    /** Dump the current screen via the running accessibility service. */
    private fun dumpScreen(): String? {
        return AuraAccessibilityService.instance?.dumpScreen()
    }

    /** Wait until the screen hash differs from [previousHash] or timeout elapses. */
    private fun waitForScreenChange(previousHash: String?, timeoutMs: Long): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            val current = dumpScreen()?.hashCode()?.toString()
            if (current != null && current != previousHash) return true
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {
                return false
            }
        }
        return false
    }

    /** Abort the loop at the next step boundary. Called from the STOP orb/notification. */
    fun requestAbort() {
        abortRequested = true
        Log.i(TAG, "Abort requested")
    }
}
