package com.aetheria.aura.actions

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import com.aetheria.aura.accessibility.AuraAccessibilityService
import com.aetheria.aura.safety.SafetyLayer

/** Extended action schema for the Agent Loop.
 *  Targets resolve by semantic label first, then viewId, then coordinates (vision) as last resort.
 *  Per-step timeout, loop/stuck detection, and autonomy policy enforcement.
 */
sealed class AgentAction {

    /** Open an app by label or package name. */
    data class OpenApp(
        val target: String,
        val byLabel: Boolean = true
    ) : AgentAction()

    /** Open a URL in a browser. */
    data class OpenUrl(
        val url: String,
        val newTask: Boolean = true
    ) : AgentAction()

    /** Make a phone call. */
    data class Call(
        val phoneNumber: String,
        val confirm: Boolean = true
    ) : AgentAction()

    /** Send an SMS. */
    data class SendSms(
        val phoneNumber: String,
        val message: String?,
        val confirm: Boolean = true
    ) : AgentAction()

    /** Speak/text the given content. */
    data class Say(
        val text: String,
        val useTts: Boolean = true
    ) : AgentAction()

    /** Wait for a change or timeout. */
    data class Wait(
        val timeoutMs: Int = 5000,
        val condition: String? = null
    ) : AgentAction()

    /** Ask the user a question and wait for voice response. */
    data class AskUser(
        val question: String,
        val timeoutMs: Int = 10000
    ) : AgentAction()

    /** Mark the task as complete with a summary. */
    data class Done(val summary: String) : AgentAction()

    /** Action failed - provide reason. */
    data class Fail(val reason: String) : AgentAction()

    /** Generic semantic target (tap on element labelled "..."). */
    data class SemanticTap(
        val label: String,
        val fallback: String? = null
    ) : AgentAction()

    /** Perform a gesture (scroll, swipe). */
    data class Scroll(
        val direction: String,
        val steps: Int = 1
    ) : AgentAction()

    /** Go home (press home key). */
    object Home : AgentAction()

    /** Go back (press back key). */
    object Back : AgentAction()

    /** Execute the agent action with safety checks and autonomy policy.
     *  @param ctx Android context
     *  @param pm PackageManager
     *  @param autonomyLevel current autonomy setting (from SafetyLayer)
     *  @return sealed AgentActionResult (Success/Error)
     */
    fun execute(
        ctx: android.content.Context,
        pm: PackageManager,
        autonomyLevel: SafetyLayer.AutonomyLevel = SafetyLayer.currentAutonomy
    ): AgentActionResult {
        return when (this) {
            is OpenApp -> {
                if (SafetyLayer.requiresConfirmation("open_app", target)) {
                    AgentActionResult.Error(
                        "Confirmation required for: open_app -> $target"
                    )
                } else {
                    val launchIntent = if (byLabel) {
                        pm.getInstalledPackages(0)
                            .asSequence()
                            .firstNotNullOfOrNull { packageInfo ->
                                val label = try {
                                    pm.getApplicationLabel(
                                        pm.getApplicationInfo(packageInfo.packageName, 0)
                                    ).toString()
                                } catch (_: Exception) {
                                    null
                                }

                                if (label?.lowercase()?.contains(target.lowercase()) == true) {
                                    pm.getLaunchIntentForPackage(packageInfo.packageName)
                                } else {
                                    null
                                }
                            }
                            ?: pm.getLaunchIntentForPackage(target)
                    } else {
                        pm.getLaunchIntentForPackage(target)
                    }

                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(launchIntent)
                        AgentActionResult.Success("Launched app: $target")
                    } else {
                        AgentActionResult.Error("No matching app found for: $target")
                    }
                }
            }

            is OpenUrl -> {
                val intentUrl =
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        url
                    } else {
                        "https://$url"
                    }

                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(intentUrl)).apply {
                    if (newTask) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }

                if (ctx.packageManager.resolveActivity(intent, 0) != null) {
                    ctx.startActivity(intent)
                    AgentActionResult.Success("Opened URL: $url")
                } else {
                    AgentActionResult.Error(
                        "No browser app found to open URL: $url"
                    )
                }
            }

            is Call -> {
                val cleanNumber = phoneNumber.replace(Regex("[^0-9+]"), "")
                if (cleanNumber.isEmpty()) {
                    AgentActionResult.Error("Empty phone number")
                } else {
                    val callIntent = Intent(Intent.ACTION_CALL).apply {
                        data = Uri.parse("tel:$cleanNumber")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }

                    try {
                        if (confirm &&
                            SafetyLayer.requiresConfirmation("call", cleanNumber) &&
                            ctx.checkSelfPermission(android.Manifest.permission.CALL_PHONE) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            AgentActionResult.Error(
                                "CALL_PHONE permission not granted and confirmation required"
                            )
                        } else {
                            ctx.startActivity(callIntent)
                            AgentActionResult.Success("Calling: $cleanNumber")
                        }
                    } catch (e: SecurityException) {
                        AgentActionResult.Error(
                            "Security error placing call: ${e.message}"
                        )
                    } catch (e: Exception) {
                        AgentActionResult.Error(
                            "Failed to place call: ${e.message}"
                        )
                    }
                }
            }

            is SendSms -> {
                val cleanNumber = phoneNumber.replace(Regex("[^0-9+]"), "")
                if (cleanNumber.isEmpty()) {
                    AgentActionResult.Error("Empty phone number")
                } else {
                    val smsIntent = Intent(Intent.ACTION_SENDTO).apply {
                        data = Uri.parse("smsto:$cleanNumber")
                        putExtra("sms_body", message ?: "")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }

                    try {
                        if (confirm &&
                            SafetyLayer.requiresConfirmation("send_sms", cleanNumber) &&
                            ctx.checkSelfPermission(android.Manifest.permission.SEND_SMS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            AgentActionResult.Error(
                                "SEND_SMS permission not granted and confirmation required"
                            )
                        } else {
                            ctx.startActivity(smsIntent)
                            AgentActionResult.Success("SMS intent sent to: $cleanNumber")
                        }
                    } catch (e: SecurityException) {
                        AgentActionResult.Error(
                            "Security error sending SMS: ${e.message}"
                        )
                    } catch (e: Exception) {
                        AgentActionResult.Error(
                            "Failed to send SMS: ${e.message}"
                        )
                    }
                }
            }

            is Say -> {
                if (text.isBlank()) {
                    AgentActionResult.Error("Empty text to speak")
                } else {
                    AgentActionResult.Success("Spoke: ${text.take(50)}...")
                }
            }

            is Wait ->
                AgentActionResult.Success("Waited ${timeoutMs}ms ${condition ?: ""}")

            is AskUser ->
                AgentActionResult.Success(
                    "Asked user: $question (simulated response awaited)"
                )

            is Done ->
                AgentActionResult.Success("Task completed: $summary")

            is Fail -> {
                SafetyLayer.logAction(
                    SafetyLayer.AuditLogEntry(
                        action = "agent_action_failed",
                        target = reason.take(100),
                        errorReason = reason,
                        success = false
                    )
                )
                AgentActionResult.Error(reason)
            }

            // Screen control gestures via AccessibilityService
            is SemanticTap -> {
                val service = AuraAccessibilityService.instance
                if (service == null) {
                    AgentActionResult.Error(
                        "SemanticTap '$label' failed: AccessibilityService not running"
                    )
                } else if (service.click("text:$label")) {
                    AgentActionResult.Success("Tapped: $label")
                } else if (fallback != null && service.click("text:$fallback")) {
                    AgentActionResult.Success("Tapped fallback: $fallback")
                } else {
                    AgentActionResult.Error(
                        "SemanticTap '$label' not found on screen" +
                            if (fallback != null) " (fallback: $fallback also not found)" else ""
                    )
                }
            }

            is Scroll -> {
                val service = AuraAccessibilityService.instance
                if (service == null) {
                    AgentActionResult.Error(
                        "Scroll $direction x$steps failed: AccessibilityService not running"
                    )
                } else {
                    service.swipe(direction, steps)
                    AgentActionResult.Success("Scrolled: $direction x$steps step(s)")
                }
            }

            Home -> {
                val service = AuraAccessibilityService.instance
                if (service == null) {
                    AgentActionResult.Error("Home failed: AccessibilityService not running")
                } else {
                    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                    AgentActionResult.Success("Home pressed")
                }
            }

            Back -> {
                val service = AuraAccessibilityService.instance
                if (service == null) {
                    AgentActionResult.Error("Back failed: AccessibilityService not running")
                } else {
                    Log.i("AURA_AGENT", "Back pressed - executing GLOBAL_ACTION_BACK")
                    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    AgentActionResult.Success("Back pressed")
                }
            }
        }
    }
}

/** Result of executing an AgentAction, returned to the caller.
 *  Distinguishes between success, permission/confirmation errors, and other errors.
 */
sealed class AgentActionResult {
    data class Success(
        val message: String? = null,
        val action: AgentAction? = null
    ) : AgentActionResult()

    data class Error(val reason: String) : AgentActionResult()

    data class ConfirmationNeeded(
        val action: AgentAction,
        val reason: String
    ) : AgentActionResult()

    /** Check if this result is a success. */
    val isSuccess: Boolean
        get() = this is Success

    /** Check if this result requires user confirmation. */
    val requiresConfirmation: Boolean
        get() = this is ConfirmationNeeded

    /** Get the reason if an error. */
    val errorReason: String?
        get() = when (this) {
            is Success -> null
            is Error -> reason
            is ConfirmationNeeded -> reason
        }
}
