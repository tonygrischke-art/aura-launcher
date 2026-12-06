package com.aetheria.aura.agent

import com.aetheria.aura.actions.AuraAction
import com.aetheria.aura.models.ModelTier
import com.aetheria.aura.InferenceManager
import android.util.Log

/** Maximum number of steps in the agent loop before automatic abort. */
private const val MAX_LOOP_STEPS = 40

/** Timeout per step in milliseconds (30s per step). */
private const val STEP_TIMEOUT_MS = 30000

/** Number of consecutive same-screen detections before replan. */
private const val STUCK_DETECTION_COUNT = 5

/** Result of a single agent loop iteration. */
sealed class LoopStepResult {
    /** The action was executed successfully and the screen changed. */
    data class Success(description: String) : LoopStepResult()
    /** The action failed - the loop should error out. */
    data class Error(val reason: String) : LoopStepResult()
    /** The loop should continue to the next step. */
    object Continue : LoopStepResult()
    /** The loop is aborting due to stuck detection. */
    data class StuckDetected(val stepsWithoutChange: Int) : LoopStepResult()
    /** The loop is aborting per user request. */
    data class Aborted(val reason: String) : LoopStepResult()
}

/** The main agent loop that observes, plans, acts, and verifies.
 *  Runs for a maximum of MAX_LOOP_STEPS steps with per-step timeout.
 *  Handles stuck detection and user abort requests.
 */
object AgentLoop {

    private val TAG = "AgentLoop"

    /** Execute the full agent loop.
     *  @param initialCommand the user's original command string
     *  @param ctx Android application context
     *  @param pm PackageManager for app launching
     *  @param modelManager for model tier management
     *  @return LoopStepResult indicating the final outcome
     */
    fun runLoop(
        initialCommand: String,
        ctx: android.content.Context,
        pm: android.content.PackageManager,
        modelManager: ModelManager
    ): LoopStepResult {
        return runLoopInternal(initialCommand, ctx, pm, modelManager, 1, emptyMap<String, Any?>())
    }

    private fun runLoopInternal(
        command: String,
        ctx: android.content.Context,
        pm: android.content.PackageManager,
        modelManager: ModelManager,
        step: Int,
        seenScreens: Map<String, Long>
    ): LoopStepResult {

        Log.i(TAG, "Agent loop step $step/$MAX_LOOP_STEPS | command: ${command.take(50)}...")

        // Check max steps
        if (step > MAX_LOOP_STEPS) {
            return LoopStepResult.Aborted("Maximum step count ($MAX_LOOP_STEPS) reached")
        }

        // Observe: dump the current screen
        val screenJson = dumpScreen(ctx)
        val screenHash = screenJson?.hashCode()?.toString() ?: "unknown"

        // stuck detection: check if we've seen this screen before
        val prevTime = seenScreens[screenHash] ?: 0L
        val screenAge = System.currentTimeMillis() - prevTime
        val isSameScreen = screenAge < 5000 // within 5 seconds

        if (isSameScreen) {
            val count = (seenScreens.values?.count { it > prevTime - 5000 }?.orElse(0) + 1)
            if (count >= STUCK_DETECTION_COUNT) {
                Log.w(TAG, "Stuck detection: same screen $count times, replanning")
                // Replan by recursing with fresh state but incrementing a replan counter
                // For simplicity, just continue but with model escalation
                modelManager.setPreferredTier(
                    ModelTier.SMART // escalate to SMART on stuck
                )
            }
        }

        // Update seen screens tracking
        val updatedSeen = if (isSameScreen) {
            seen + screenHash to System.currentTimeMillis()
        } else seenScreens + (screenHash to System.currentTimeMillis())

        // Plan: select model tier and generate response
        val tier = modelManager.getPreferredTier()
        val tierForThisCommand = TierRouter.selectTierForCommand(command)

        // Use the higher of the two tiers
        val effectiveTier = when {
            tierForThisCommand == ModelTier.VISION -> ModelTier.VISION
            tierForThisCommand == ModelTier.SMART && 
            (modelManager.isTierActive(ModelTier.VISION) || 
             shouldUseVisionForCommand(command)) -> ModelTier.VISION
            tierForThisCommand == ModelTier.SMART -> ModelTier.SMART
            else -> tier  // keep current/FAST
        }

        // Escalate if needed
        val finalTier = if (!modelManager.isTierActive(effectiveTier)) {
            modelManager.setPreferredTier(effectiveTier)
            effectiveTier
        } else modelManager.getPreferredTier()

        // Generate response using the model
        val rawResponse = try {
            InferenceManager.generateResponse(command)
        } catch (e: Exception) {
            return LoopStepResult.Error("Inference unreachable: ${e.message}")
        }

        // Parse the model's response into an AuraAction
        val action = AuraAction.parseFromModelText(rawResponse)

        // Check if parse succeeded
        val parseSuccess = action != AuraAction.Unknown

        // Execute the action
        val execResult = when (action) {
            is AuraAction.OpenApp -> {
                ActionExecutor.execute(ctx, action, pm)
            }
            is AuraAction.OpenUrl -> {
                ActionExecutor.execute(ctx, action, pm)
            }
            is AuraAction.Call -> {
                ActionExecutor.execute(ctx, action, pm)
            }
            is AuraAction.SendSms -> {
                ActionExecutor.execute(ctx, action, pm)
            }
            is AuraAction.Say -> {
                ActionExecutor.execute(ctx, action, pm)
            }
            AuraAction.Unknown -> {
                // Try to extract useful info from messy output
                val extractResult = extractActionFromMessyOutput(rawResponse)
                when (extractResult) {
                    is ActionExecutor.ActionExtract.Success -> {
                        val extractedAction = extractResult.action
                        // Recursively execute the extracted action
                        @Suppress("UNCHECKED_CAST")
                        ActionExecutor.execute(ctx, extractedAction, pm)
                    }
                    is ActionExecutor.ActionExtract.Error -> LoopStepResult.Error(extractResult.reason)
                }
            }
        }

        // Verify the screen changed
        val newScreenJson = dumpScreen(ctx)
        val screenChanged = !sameScreen(screenJson, newScreenJson, 5000)

        when (execResult) {
            is LoopStepResult.Success -> {
                if (screenChanged) {
                    // Success - continue to next step
                    return runLoopInternal(command, ctx, pm, modelManager, step + 1, updatedSeen)
                } else {
                    // Action executed but screen didn't change significantly
                    Log.w(TAG, "Action executed but screen did not change at step $step")
                    // Try once more, then consider it stuck
                    if (step >= MAX_LOOP_STEPS - 1) {
                        return LoopStepResult.Aborted("Max steps reached; last action did not change screen")
                    }
                    // Retry once
                    return runLoopInternal(command, ctx, pm, modelManager, step + 1, updatedSeen)
                }
            }
            is LoopStepResult.Error -> LoopStepResult.Error(execResult.reason)
            LoopStepResult.StuckDetected -> LoopStepResult.StuckDetected(
                STUCK_DETECTION_COUNT
            )
            LoopStepResult.Aborted -> LoopStepResult.Aborted(execResult.reason)
        }
    }

    private fun dumpScreen(ctx: android.content.Context): String? {
            // Use the AuraAccessibilityService to dump the screen tree
            val service = ctx.getSystemService(
                Context.ACCESSIBILITY_SERVICE
            ) as? AuraAccessibilityService
            return service?.dumpScreen()
        }

        private fun sameScreen(
    }

    private fun sameScreen(
        oldJson: String?,
        newJson: String?,
        maxAgeMs: Long
    ): Boolean {
        if (oldJson == null || newJson == null) return false
        // Simple hash comparison for screen change detection
        return oldJson == newJson
    }

    private fun extractActionFromMessyOutput(raw: String): ActionExecutor.ActionExtract {
        // Try to find a balanced {...} block
        val startIdx = raw.indexOf('{')
        if (startIdx < 0) return ActionExecutor.ActionExtract.Error("No JSON block found")

        var depth = 0
        var endIdx = -1
        for (i in startIdx until raw.length) {
            val c = raw[i]
            if (c == '{') depth++
            else if (c == '}') {
                depth--
                if (depth == 0) {
                    endIdx = i
                    break
                }
            }
        }

        if (endIdx < 0) return ActionExecutor.ActionExtract.Error("Unbalanced JSON")

        val candidate = raw.substring(startIdx, endIdx + 1).trim()
        try {
            val parsed = AuraAction.parse(candidate)
            return ActionExecutor.ActionExtract.Success(parsed)
        } catch (e: Exception) {
            return ActionExecutor.ActionExtract.Error("Failed to parse extracted JSON: ${e.message}")
        }
    }

    private fun shouldUseVisionForCommand(command: String): Boolean {
        val lower = command.lowercase()
        val visualKeywords = listOf(
            "describe", "photo", "picture", "value", "price",
            "camera", "image", "visual", "look at"
        )
        return lower.containsAny(visualKeywords)
    }

    // Track seen screens for stuck detection
    private var seen = mutableMapOf<String, Long>()
}

/** Action extract result from messy model output. */
private object ActionExecutor {

    /** Success case: contains the extracted AuraAction. */
    sealed class Success(val action: AuraAction) : LoopStepResult.Success("Extracted action from messy output")

    /** Error case: contains reason string. */
    sealed class Error(val reason: String) : LoopStepResult.Error(reason)

    /** Extract an AuraAction from messy model output by finding the first balanced {...}. */
    fun extractFromMessyOutput(raw: String): Result<Success, Error> {
        val startIdx = raw.indexOf('{')
        if (startIdx < 0) return Error("No JSON block found").asFailure()

        var depth = 0
        var endIdx = -1
        for (i in startIdx until raw.length) {
            val c = raw[i]
            if (c == '{') depth++
            else if (c == '}') {
                depth--
                if (depth == 0) {
                    endIdx = i
                    break
                }
            }
        }

        if (endIdx < 0) return Error("Unbalanced JSON").asFailure()

        val candidate = raw.substring(startIdx, endIdx + 1).trim()
        try {
            val parsed = AuraAction.parse(candidate)
            return Success(parsed).asSuccess()
        } catch (e: Exception) {
            return Error("Failed to parse extracted JSON: ${e.message}").asFailure()
        }
    }
}

/** Sealed result type for extract function. */
private sealed class Result<out S, out E> {
    data class Success<out S>(value: S) : Result<S, Nothing>()
    data class Error<out E>(value: E) : Result<Nothing, E>()
    
    abstract fun isSuccess(): Boolean
    abstract fun isError(): Boolean
    abstract fun getValueS(): S?
    abstract fun getValueE(): E?
}

/** Extension to convert Result to LoopStepResult types. */
private fun <S, E> Result<S, E>.asSuccess(): LoopStepResult.Success<S> {
    return LoopStepResult.Success(this.value) as LoopStepResult.Success<S>
}

private fun <S, E> Result<S, E>.asFailure(): LoopStepResult.Error<E> {
    return LoopStepResult.Error(this.value) as LoopStepResult.Error<E>
}

/** Data class for test info in AuraLab */
data class TestInfo(
    val name: String,
    val test: () -> Boolean,
    val details: String
)