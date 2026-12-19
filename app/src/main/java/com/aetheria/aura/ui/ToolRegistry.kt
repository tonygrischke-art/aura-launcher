package com.aetheria.aura.ui

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.aetheria.aura.accessibility.AuraAccessibilityService

/**
 * The real, code-owned registry of what Aura can do (Chat23 FIX 2).
 *
 * "What tools/skills do you have?" is answered from HERE, never from the
 * model — the model would hallucinate capabilities. Only tools that are
 * actually wired up appear, and permission-gated ones report their reason
 * when unavailable.
 */
object ToolRegistry {

    data class Tool(
        val id: String,
        val title: String,
        /** null = no special permission needed. */        val permission: String? = null
    )

    val tools: List<Tool> = listOf(
        Tool("chat", "Chat — on-device Qwen3-1.7B on the NPU"),
        Tool("open_app", "Open apps by name"),
        Tool("open_url", "Open websites / search"),
        Tool("call", "Dial contacts or numbers", "android.permission.CALL_PHONE"),
        Tool("sms", "Compose texts (you tap send)", "android.permission.SEND_SMS"),
        Tool("flashlight", "Flashlight on/off", "android.permission.CAMERA"),
        Tool("dnd", "Do Not Disturb on/off", "policy"),
        Tool("volume", "Volume up/down/mute"),
        Tool("wifi", "Wi-Fi settings panel"),
        Tool("bluetooth", "Bluetooth settings panel"),
        Tool("share", "Share text to other apps"),
        Tool("screenshot", "Screenshot (accessibility)", "accessibility"),
        Tool("screen_read", "Read the current screen (accessibility)", "accessibility")
    )

    fun available(ctx: Context): List<Tool> =
        tools.filter { isAvailable(ctx, it) }

    fun unavailable(ctx: Context): List<Pair<Tool, String>> =
        tools.filterNot { isAvailable(ctx, it) }.map { it to reason(ctx, it) }

    /** Generate a live tool section string from current state, for inclusion in the system prompt. */
    fun promptSection(ctx: Context): String {
        val avail = available(ctx)
        val unavail = unavailable(ctx)
        val sb = StringBuilder()
        sb.append("\nAvailable tools:\n")
        avail.forEach { sb.append("• ${it.title}\\n") }
        if (unavail.isNotEmpty()) {
            sb.append("\nUnavailable:\n")
            unavail.forEach { (tool, why) -> sb.append("• ${tool.title} — $why\\n") }
        }
        return sb.toString().trimEnd()
    }

    private fun isAvailable(ctx: Context, tool: Tool): Boolean = when (tool.permission) {
        null -> true
        "accessibility" -> AuraAccessibilityService.instance != null
        "policy" -> {
            val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
            nm?.isNotificationPolicyAccessGranted == true
        }
        else -> ContextCompat.checkSelfPermission(ctx, tool.permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun reason(ctx: Context, tool: Tool): String = when (tool.permission) {
        "accessibility" -> "enable Aura's accessibility service in Settings"
        "policy" -> "grant Do Not Disturb access in Settings"
        "android.permission.CAMERA" -> "grant the camera permission (the torch)"
        "android.permission.CALL_PHONE" -> "grant the phone permission"
        "android.permission.SEND_SMS" -> "grant the SMS permission"
        else -> "permission not granted"
    }

    /** The chat-bubble answer, built in code from live permission state. */    fun answerText(ctx: Context): String {
        val avail = available(ctx)
        val unavail = unavailable(ctx)
        val sb = StringBuilder()
        sb.append("Here's what I can do right now:\n")
        avail.forEach { sb.append("• ${it.title}\n") }
        if (unavail.isNotEmpty()) {
            sb.append("\nNot available yet:\n")
            unavail.forEach { (tool, why) -> sb.append("• ${tool.title} — $why\n") }
        }
        return sb.toString().trimEnd()
    }
}
