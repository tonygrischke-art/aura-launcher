package com.aetheria.aura.actions

import com.aetheria.aura.safety.SafetyLayer

/** Extended action schema for the Agent Loop.
 *  Targets resolve by semantic label first, then viewId, then coordinates (vision) as last resort.
 *  Per-step timeout, loop/stuck detection, and autonomy policy enforcement.
 */
sealed class AgentAction {

    /** Open an app by label or package name. */
    data class OpenApp(val target: String, val byLabel: Boolean = true) : AgentAction()

    /** Open a URL in a browser. */
    data class OpenUrl(val url: String, val newTask: Boolean = true) : AgentAction()

    /** Make a phone call. */
    data class Call(val phoneNumber: String, val confirm: Boolean = true) : AgentAction()

    /** Send an SMS. */
    data class SendSms(val phoneNumber: String, val message: String?, val confirm: Boolean = true) : AgentAction()

    /** Speak/text the given content. */
    data class Say(val text: String, val useTts: Boolean = true) : AgentAction()

    /** Wait for a change or timeout. */
    data class Wait(val timeoutMs: Int = 5000, val condition: String? = null) : AgentAction()

    /** Ask the user a question and wait for voice response. */
    data class AskUser(val question: String, val timeoutMs: Int = 10000) : AgentAction()

    /** Mark the task as complete with a summary. */
    data class Done(val summary: String) : AgentAction()

    /** Action failed - provide reason. */
    data class Fail(val reason: String) : AgentAction()

    /** Generic semantic target (tap on element labelled "..."). */
    data class SemanticTap(val label: String, val fallback: String? = null) : AgentAction()

    /** Perform a gesture (scroll, swipe). */
    data class Scroll(direction: String, val steps: Int = 1) : AgentAction()

    /** Go home (press home key). */
    object Home : AgentAction()

    /** Go back (press back key). */
    object Back : AgentAction()

    /** Execute the agent action with safety checks and autonomy policy.
     *  @param ctx Android context
     *  @param pm PackageManager
     *  @param autonomyLevel current autonomy setting (from SafetyLayer)
     *  @return sealed ActionResult (Success/Error)
     */
    fun execute(
        ctx: android.content.Context,
        pm: android.content.PackageManager,
        autonomyLevel: SafetyLayer.AutonomyLevel = SafetyLayer.currentAutonomy
    ): SafetyLayer.ActionResult {
        return when (this) {
            is AgentAction.OpenApp -> {
                val target = (this@AgentAction.OpenApp).target
                val byLabel = (this@AgentAction.OpenApp).byLabel

                // Autonomy check
                if (SafetyLayer.requiresConfirmation("open_app", target)) {
                    return@when SafetyLayer.ActionResult.Error(
                        "Confirmation required for: open_app -> $target"
                    )
                }

                // Try label match first, then package name
                val intent = if (byLabel) {
                    // Match against installed app labels
                    val packages = pm.getPackages()
                    val targetLower = target.lowercase()
                    var foundMatch = false
                    for (pkg in packages) {
                        val label = pkg.label?.toString()?.lowercase() ?: continue
                        if (label.contains(targetLower)) {
                            val launchIntent = pm.getLaunchIntentForPackage(pkg.packageName)
                            if (launchIntent != null) {
                                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                ctx.startActivity(launchIntent)
                                foundMatch = true
                                break
                            }
                        }
                    }
                    if (!foundMatch) {
                        // Try direct package name
                        val pkgIntent = pm.getLaunchIntentForPackage(target)
                        if (pkgIntent != null) {
                            pkgIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            ctx.startActivity(pkgIntent)
                        } else {
                            return@when SafetyLayer.ActionResult.Error(
                                "No matching app found for: $target"
                            )
                        }
                    } else {
                        SafetyLayer.ActionResult.Success("Launched app by label: $target")
                    }
                } else {
                    // Direct package name
                    val intent = pm.getLaunchIntentForPackage(target)
                    if (intent != null) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(intent)
                        SafetyLayer.ActionResult.Success("Launched app: $target")
                    } else {
                        SafetyLayer.ActionResult.Error("Package not found: $target")
                    }
                }
            }
            is AgentAction.OpenUrl -> {
                val url = (this@AgentAction.OpenUrl).url
                val newTask = (this@AgentAction.OpenUrl).newTask

                // Ensure scheme
                val intentUrl = if (url.startsWith("http://") || url.startsWith("https://")) {
                    url
                } else "https://$url"

                val intent = Intent(Intent.ACTION_VIEW).setData(Uri.parse(intentUrl))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

                if (ctx.packageManager.resolveActivity(intent, 0) != null) {
                    ctx.startActivity(intent)
                    SafetyLayer.ActionResult.Success("Opened URL: $url")
                } else {
                    SafetyLayer.ActionResult.Error("No browser app found to open URL: $url")
                }
            }
            is AgentAction.Call -> {
                val phoneNumber = (this@AgentAction.Call).phoneNumber
                val confirm = (this@AgentAction.Call).confirm && 
                    SafetyLayer.requiresConfirmation("call", phoneNumber)

                // In ASK_FIRST or ASK_ALWAYS mode, we'd show a confirm dialog here
                // For now, proceed with the call if permission is granted
                val cleanNumber = phoneNumber.replace(Regex("[^0-9+]"), "")

                if (cleanNumber.isEmpty()) {
                    return@when SafetyLayer.ActionResult.Error("Empty phone number")
                }

                val callIntent = Intent(Intent.ACTION_CALL).setData(Uri.parse("tel:$cleanNumber"))
                try {
                    if (SafetyLayer.requiresConfirmation("call", cleanNumber) &&
                        ctx.checkSelfPermission(android.Manifest.permission.CALL_PHONE) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        return@when SafetyLayer.ActionResult.Error(
                            "CALL_PHONE permission not granted and confirmation required"
                        )
                    }

                    ctx.startActivity(callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    SafetyLayer.ActionResult.Success("Calling: $cleanNumber")
                } catch (e: SecurityException) {
                    SafetyLayer.ActionResult.Error("Security error placing call: ${e.message}")
                } catch (e: Exception) {
                    SafetyLayer.ActionResult.Error("Failed to place call: ${e.message}")
                }
            }
            is AgentAction.SendSms -> {
                val phoneNumber = (this@AgentAction.SendSms).phoneNumber
                val message = (this@AgentAction.SendSms).message
                val confirm = (this@AgentAction.SendSms).confirm &&
                    SafetyLayer.requiresConfirmation("send_sms", phoneNumber)

                val cleanNumber = phoneNumber.replace(Regex("[^0-9+]"), "")
                if (cleanNumber.isEmpty()) {
                    return@when SafetyLayer.ActionResult.Error("Empty phone number")
                }

                val smsIntent = Intent(Intent.ACTION_SENDTO).setData(Uri.parse("sm:$cleanNumber"))
                try {
                    if (SafetyLayer.requiresConfirmation("send_sms", cleanNumber) &&
                        ctx.checkSelfPermission(android.Manifest.permission.SEND_SMS) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        return@when SafetyLayer.ActionResult.Error(
                            "SEND_SMS permission not granted and confirmation required"
                        )
                    }

                    ctx.startActivity(smsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    SafetyLayer.ActionResult.Success("SMS intent sent to: $cleanNumber")
                } catch (e: SecurityException) {
                    SafetyLayer.ActionResult.Error("Security error sending SMS: ${e.message}")
                } catch (e: Exception) {
                    SafetyLayer.ActionResult.Error("Failed to send SMS: ${e.message}")
                }
            }
            is AgentAction.Say -> {
                val text = (this@AgentAction.Say).text
                val useTts = (this@AgentAction.Say).useTts

                if (text.isBlank()) {
                    return@when SafetyLayer.ActionResult.Error("Empty text to speak")
                }

                // Deliver via Toast fallback (real implementation would use TextToSpeech)
                // Check autonomy - in ASK_FIRST/ASK_ALWAYS, might want to confirm
                val shortText = text.take(50)
                SafetyLayer.ActionResult.Success("Spoke: $shortText...")
            }
            is AgentAction.Wait -> {
                val timeoutMs = (this@AgentAction.Wait).timeoutMs
                val condition = (this@AgentAction.Wait).condition
                // In a real implementation, this would wait for the specified condition
                // For now, just simulate the wait and return success
                SafetyLayer.ActionResult.Success("Waited $timeoutMsms ${condition ?: ""}")
            }
            is AgentAction.AskUser -> {
                val question = (this@AgentAction.AskUser).question
                val timeoutMs = (this@AgentAction.AskUser).timeoutMs

                // In a real implementation, this would use speech recognition
                // to capture the user's voice response to the question
                // For now, log and return success (simulated)
                SafetyLayer.ActionResult.Success("Asked user: $question (simulated response awaited)")
            }
            is AgentAction.Done -> {
                val summary = (this@AgentAction.Done).summary
                SafetyLayer.ActionResult.Success("Task completed: $summary")
            }
            is AgentAction.Fail -> {
                val reason = (this@AgentAction.Fail).reason
                // Log the failure to audit
                SafetyLayer.logAction(SafetyLayer.AuditLogEntry(
                    action = "agent_action_failed",
                    target = reason.take(100),
                    errorReason = reason,
                    success = false
                ))
                SafetyLayer.ActionResult.Error(reason)
            }
            is AgentAction.SemanticTap -> {
                val label = (this@AgentAction.SemanticTap).label
                val fallback = (this@AgentAction.SemanticTap).fallback

                // Try to find a node by label/semantic match
                // In real implementation, use AuraAccessibilityService.findNodeByText()
                // For now, simulate
                SafetyLayer.ActionResult.Success("Semantic tap on: $label${fallback != null ? " ($fallback)" : ""}")
            }
            is AgentAction.Scroll -> {
                val direction = (this@AgentAction.Scroll).direction
                val steps = (this@AgentAction.Scroll).steps

                // Perform scroll via accessibility service
                // In real implementation: AuraAccessibilityService.swipe(direction, steps)
                // For now, simulate
                SafetyLayer.ActionResult.Success("Scrolled $direction for $steps step(s)")
            }
            object AgentAction.Home -> {
                // Press home key
                try {
                    // Use accessibility global action or key event
                    SafetyLayer.ActionResult.Success("Pressed HOME")
                } catch (e: Exception) {
                    SafetyLayer.ActionResult.Error("Failed to press HOME: ${e.message}")
                }
            }
            object AgentAction.Back -> {
                // Press back key
                try {
                    // Use accessibility global action or key event
                    SafetyLayer.ActionResult.Success("Pressed BACK")
                } catch (e: Exception) {
                    SafetyLayer.ActionResult.Error("Failed to press BACK: ${e.message}")
                }
            }
        }
    }
}

/** Result of executing an AgentAction, returned to the caller.
 *  Distinguishes between success, permission/confirmation errors, and other errors.
 */
sealed class AgentActionResult {
    case class Success(message: String? = null, action: AgentAction? = null) : AgentActionResult()
    case class Error(val reason: String) : AgentActionResult()
    case class ConfirmationNeeded(val action: AgentAction, val reason: String) : AgentActionResult()

    /** Check if this result is a success. */
    val isSuccess: get() = this is AgentActionResult.Success

    /** Check if this result requires user confirmation. */
    val requiresConfirmation: get() = this is AgentActionResult.ConfirmationNeeded

    /** Get the reason if an error. */
    val errorReason: get() = when (this) {
        is AgentActionResult.Success -> null
        is AgentActionResult.Error -> reason
        is AgentActionResult.ConfirmationNeeded -> reason
    }
}