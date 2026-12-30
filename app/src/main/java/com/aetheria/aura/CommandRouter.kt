package com.aetheria.aura

import android.app.Activity
import android.app.NotificationManager
import android.media.AudioManager
import android.util.Log
import com.aetheria.aura.actions.AgentAction
import com.aetheria.aura.actions.AgentActionResult
import com.aetheria.aura.receipts.ActionReceipts
import com.aetheria.aura.safety.SafetyLayer

/**
 * Decides, in code, whether a message is a device command or plain conversation.
 *
 * The NPU action model is only asked when the code cannot parse the command
 * itself. This keeps "hi" and other plain chat away from the JSON action
 * contract, so the model cannot invent an action for ordinary conversation.
 */
sealed class RoutedCommand {
    /** A command the code parsed and will run itself. Never asks the model. */
    data class Local(val kind: Kind, val target: String, val body: String? = null) : RoutedCommand() {
        enum class Kind {
            OPEN_APP, OPEN_URL, CALL, SMS,
            /** target: "on" or "off" — the flashlight/torch. */
            FLASHLIGHT,
            /** target: "on" or "off" — Do Not Disturb. */
            DND,
            /** target: "up", "down", "mute", "unmute" — media volume. */
            VOLUME,
            /** target: "on"/"off", or "settings" when the OS forbids direct toggling. */
            WIFI,
            /** target: "on"/"off", or "settings" when the OS forbids direct toggling. */
            BLUETOOTH,
            /** target: the text to share. */
            SHARE,
            /** Screenshot of the current screen. */
            SCREENSHOT,
            /** Home button press. */
            HOME,
            /** Back button press. */
            BACK,
            /** Scroll direction + steps: "down 1", "up 3", "left 2", "right 1". */
            SCROLL
        }
    }

    /** Not a command: the message is conversation and goes to the chat model. */
    data object Chat : RoutedCommand()
}

object CommandRouter {

    /**
     * Route [raw] without touching the model.
     *
     * Only these shapes are commands:
     *   open|launch <app>        -> OPEN_APP
     *   open|go to|visit <url>  -> OPEN_URL
     *   call <name or number>   -> CALL
     *   text|message <name>     -> SMS
     *
     * Everything else (including "hi") is Chat.
     */
    fun route(raw: String): RoutedCommand {
        val cmd = raw.trim()
        if (cmd.isEmpty()) return RoutedCommand.Chat

        // A pending "text <name>" is waiting for the message body. MainActivity consumes
        // that body before routing, so reaching this point means there is no pending
        // body; the check is kept as a guard so a body can never be read as a command.
        if (Commands.hasPendingText()) return RoutedCommand.Chat

        val c = cmd.replace(Regex("^((hey )?eve|aura)[, ]+", RegexOption.IGNORE_CASE), "")
            .trimEnd('.', '!', '?')
            .trim()
        if (c.isEmpty()) return RoutedCommand.Chat

        fun match(p: String): String? =
            Regex(p, RegexOption.IGNORE_CASE).find(c)?.groupValues?.getOrNull(1)?.trim()

        // "text Alice what to say" -> contact Alice, body "what to say"
        val smsWithBody = Regex(
            "^(?:send (?:a )?(?:text|message) to|text|message)\\s+(.+?)\\s+" +
                "(?:and say|and tell (?:her|him|them)|that says|saying)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(c)
        if (smsWithBody != null) {
            return RoutedCommand.Local(
                RoutedCommand.Local.Kind.SMS,
                smsWithBody.groupValues[1].trim(),
                smsWithBody.groupValues[2].trim()
            )
        }
        // "text Alice" -> contact Alice, body asked for in the next message.
        // "text Alice what to say" -> contact Alice, body "what to say". Which leading
        // words are the contact depends on the contacts list, so that split happens at
        // run time (Commands.smsOrAsk); here we only mark it as an SMS command.
        match("^(?:send (?:a )?(?:text|message) to|text|message)\\s+(.+)$")
            ?.let { rest -> return RoutedCommand.Local(RoutedCommand.Local.Kind.SMS, rest) }

        // --- Device-control verbs (Chat20). All parsed in code; the model
        // never sees them. Checked before the generic open/call patterns. ---

        // Flashlight / torch. People say both orders: "turn on flashlight",
        // "flashlight on", "turn the flashlight on", "turn flashlight on".
        match("^(?:turn|switch|put)\\s+(on|off)\\s+(?:the\\s+)?(?:flashlight|torch|flash)$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.FLASHLIGHT, it.lowercase()) }
        match("^(?:turn|switch|put)?\\s*(?:the\\s+)?(?:flashlight|torch|flash)\\s+(on|off)$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.FLASHLIGHT, it.lowercase()) }

        // Do Not Disturb (both orders)
        match("^(?:turn\\s+)?(on|off)\\s+(?:the\\s+)?(?:dnd|do not disturb)$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.DND, it.lowercase()) }
        match("^(?:turn\\s+)?(?:the\\s+)?(?:dnd|do not disturb)\\s+(on|off)$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.DND, it.lowercase()) }
        if (Regex("^silence(\\s+the)?\\s+phone$", RegexOption.IGNORE_CASE).containsMatchIn(c))
            return RoutedCommand.Local(RoutedCommand.Local.Kind.DND, "on")
        if (Regex("^un-?silence$", RegexOption.IGNORE_CASE).containsMatchIn(c))
            return RoutedCommand.Local(RoutedCommand.Local.Kind.DND, "off")

        // Volume / mute
        match("^(?:turn\\s+)?(?:the\\s+)?volume\\s+(up|down)$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.VOLUME, it.lowercase()) }
        match("^(?:turn\\s+)?(up|down)\\s+(?:the\\s+)?volume$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.VOLUME, it.lowercase()) }
        if (Regex("^(?:louder|quieter)$", RegexOption.IGNORE_CASE).containsMatchIn(c))
            return RoutedCommand.Local(
                RoutedCommand.Local.Kind.VOLUME,
                if (c.startsWith("louder", true)) "up" else "down"
            )
        if (Regex("^mute$", RegexOption.IGNORE_CASE).containsMatchIn(c))
            return RoutedCommand.Local(RoutedCommand.Local.Kind.VOLUME, "mute")
        if (Regex("^un-?mute$", RegexOption.IGNORE_CASE).containsMatchIn(c))
            return RoutedCommand.Local(RoutedCommand.Local.Kind.VOLUME, "unmute")

        // Wi-Fi / Bluetooth: direct toggles are OS-forbidden for normal apps on
        // modern Android, so these open the right settings panel instead.
        // Both "turn on wifi" and "turn wifi on" route the same honest way.
        match("^(?:turn\\s+)?(on|off)\\s+(?:the\\s+)?wifi$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.WIFI, settingsTarget(it)) }
        match("^(?:turn\\s+)?(?:the\\s+)?wifi\\s+(on|off)$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.WIFI, settingsTarget(it)) }
        if (Regex("^wifi\\s+settings$", RegexOption.IGNORE_CASE).containsMatchIn(c))
            return RoutedCommand.Local(RoutedCommand.Local.Kind.WIFI, "settings")
        match("^(?:turn\\s+)?(on|off)\\s+(?:the\\s+)?bluetooth$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.BLUETOOTH, settingsTarget(it)) }
        match("^(?:turn\\s+)?(?:the\\s+)?bluetooth\\s+(on|off)$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.BLUETOOTH, settingsTarget(it)) }
        if (Regex("^bluetooth\\s+settings$", RegexOption.IGNORE_CASE).containsMatchIn(c))
            return RoutedCommand.Local(RoutedCommand.Local.Kind.BLUETOOTH, "settings")

        // Share
        match("^share\\s+(.+)$")
            ?.let { return RoutedCommand.Local(RoutedCommand.Local.Kind.SHARE, it) }

        // Home / back button presses: "go home", "press home", "go back".
        match("^(?:go|press)\\s+(home|back)$")
            ?.let { v -> return RoutedCommand.Local(
                if (v == "home") RoutedCommand.Local.Kind.HOME else RoutedCommand.Local.Kind.BACK,
                v.lowercase()
            ) }
        // Scroll: "scroll down", "scroll up", "scroll left", "scroll right",
        // optionally with steps: "scroll down x3".
        val scrollMatch = Regex("^(scroll)\\s+(down|up|left|right)(?:\\s+x\\s*(\\d+))?$", RegexOption.IGNORE_CASE).find(c)
        if (scrollMatch != null) {
            val dir = scrollMatch.groupValues[2].lowercase()
            val steps = scrollMatch.groupValues[3].takeIf { it.isNotBlank() }?.toIntOrNull() ?: 1
            return RoutedCommand.Local(RoutedCommand.Local.Kind.SCROLL, dir, steps.toString())
        }

        // Screenshot
        if (Regex("^(?:take\\s+a?\\s*|get\\s+a?\\s*|capture(?:\\s+the)?\\s+)?screen\\s?shot$",
                RegexOption.IGNORE_CASE).containsMatchIn(c))
            return RoutedCommand.Local(RoutedCommand.Local.Kind.SCREENSHOT, "")

        // "call me Tony" is a name request, never a request to dial a contact.
        // The engine independently blocks a model tool call for this phrasing too.
        if (Regex("^call\\s+me\\b", RegexOption.IGNORE_CASE).containsMatchIn(c)) {
            return RoutedCommand.Chat
        }

        // "call Alice"
        match("^call\\s+(.+)$")
            ?.let { who -> return RoutedCommand.Local(RoutedCommand.Local.Kind.CALL, who) }

        // "open maps" / "open google.com" / "go to example.com" / "visit ..."
        match("^(?:open|launch|go to|visit|pull up)\\s+(?:the )?(?:website )?(.+)$")
            ?.let { target ->
                val looksLikeUrl = Regex("\\.(com|org|net|gov|edu|io)\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(target)
                return if (looksLikeUrl) {
                    RoutedCommand.Local(RoutedCommand.Local.Kind.OPEN_URL, target)
                } else {
                    RoutedCommand.Local(RoutedCommand.Local.Kind.OPEN_APP, target)
                }
            }

        return RoutedCommand.Chat
    }

    /** Run a locally parsed command. Returns the text to show in the chat bubble.
     * Pure device toggles additionally record an ActionReceipt (no chat bubble is
     * expected for those — the caller checks [ActionReceipts.consumeLastRecorded]). */
    fun run(activity: Activity, local: RoutedCommand.Local): String {
        val start = System.currentTimeMillis()
        // Capture pre-action state for the undoable toggles before dispatch runs.
        val nm = try {
            activity.getSystemService(Activity.NOTIFICATION_SERVICE) as? NotificationManager
        } catch (_: Throwable) { null }
        val am = try {
            activity.getSystemService(Activity.AUDIO_SERVICE) as? AudioManager
        } catch (_: Throwable) { null }
        val prevDnd: Int? = if (local.kind == RoutedCommand.Local.Kind.DND &&
            nm?.isNotificationPolicyAccessGranted == true
        ) {
            try { nm.currentInterruptionFilter } catch (_: Throwable) { null }
        } else null
        val prevVolume: Int? = if (local.kind == RoutedCommand.Local.Kind.VOLUME) {
            try { am?.getStreamVolume(AudioManager.STREAM_MUSIC) } catch (_: Throwable) { null }
        } else null

        val result = dispatch(activity, local)
        val duration = System.currentTimeMillis() - start
        recordReceipt(activity, local, duration, result, prevDnd, prevVolume, nm, am)
        // Stage 2: action history — every executed local command is logged.
        try {
            java.io.File(activity.filesDir, "action_log.txt").appendText(
                "${System.currentTimeMillis()} ${local.kind} ${local.target} -> $result\n"
            )
        } catch (_: Throwable) {}
        return result
    }

    /**
     * Record a receipt for the reversible device toggles. Only successful executions
     * produce a receipt — failure text falls through to the normal chat path so the
     * user still sees what went wrong (permission missing, no camera, …).
     */
    private fun recordReceipt(
        activity: Activity,
        local: RoutedCommand.Local,
        durationMs: Long,
        result: String,
        prevDnd: Int?,
        prevVolume: Int?,
        nm: NotificationManager?,
        am: AudioManager?
    ) {
        when (local.kind) {
            RoutedCommand.Local.Kind.FLASHLIGHT -> {
                val wantOn = local.target == "on"
                if (result == (if (wantOn) "Flashlight on" else "Flashlight off")) {
                    ActionReceipts.record(if (wantOn) "Flashlight ON" else "Flashlight OFF", durationMs) {
                        Commands.flashlight(activity, !wantOn)
                    }
                }
            }
            RoutedCommand.Local.Kind.DND -> {
                val wantOn = local.target == "on"
                if (result == (if (wantOn) "Do Not Disturb on" else "Do Not Disturb off") &&
                    prevDnd != null && nm != null
                ) {
                    ActionReceipts.record(if (wantOn) "DND ON" else "DND OFF", durationMs) {
                        try {
                            nm.setInterruptionFilter(prevDnd)
                            "Do Not Disturb restored"
                        } catch (e: Exception) {
                            "DND restore failed: ${e.message}"
                        }
                    }
                }
            }
            RoutedCommand.Local.Kind.VOLUME -> {
                val label = when (local.target) {
                    "up" -> "Volume up"
                    "down" -> "Volume down"
                    "mute" -> "Muted"
                    "unmute" -> "Unmuted"
                    else -> null
                }
                if (label != null && result == label && prevVolume != null && am != null) {
                    ActionReceipts.record(label, durationMs) {
                        // setStreamVolume also clears the mute flag, so this one call
                        // undoes both index changes and mute/unmute.
                        try {
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, prevVolume, 0)
                            "Volume restored"
                        } catch (e: Exception) {
                            "Volume restore failed: ${e.message}"
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    private fun dispatch(activity: Activity, local: RoutedCommand.Local): String = when (local.kind) {
        RoutedCommand.Local.Kind.OPEN_APP -> Commands.openApp(activity, local.target)
        RoutedCommand.Local.Kind.OPEN_URL -> Commands.openUrl(activity, local.target)
        RoutedCommand.Local.Kind.CALL -> Commands.call(activity, local.target)
        RoutedCommand.Local.Kind.SMS ->
            if (local.body.isNullOrBlank()) {
                // No explicit body: split contact/body against the contacts list, or ask.
                Commands.smsOrAsk(activity, local.target)
            } else {
                Commands.sendSms(activity, local.target, local.body)
            }
        RoutedCommand.Local.Kind.FLASHLIGHT -> Commands.flashlight(activity, local.target == "on")
        RoutedCommand.Local.Kind.DND -> Commands.dnd(activity, local.target == "on")
        RoutedCommand.Local.Kind.VOLUME -> Commands.volume(activity, local.target)
        RoutedCommand.Local.Kind.WIFI -> Commands.wifi(activity, local.target)
        RoutedCommand.Local.Kind.BLUETOOTH -> Commands.bluetooth(activity, local.target)
        RoutedCommand.Local.Kind.SHARE -> Commands.share(activity, local.target)
        RoutedCommand.Local.Kind.SCREENSHOT -> Commands.screenshot(activity)
        RoutedCommand.Local.Kind.HOME ->
            resultText(AgentAction.Home.execute(activity, activity.packageManager, SafetyLayer.currentAutonomy))
        RoutedCommand.Local.Kind.BACK ->
            resultText(AgentAction.Back.execute(activity, activity.packageManager, SafetyLayer.currentAutonomy))
        RoutedCommand.Local.Kind.SCROLL -> {
            val steps = (local.body?.toIntOrNull() ?: 1).coerceIn(1, 100)
            resultText(AgentAction.Scroll(direction = local.target, steps = steps)
                .execute(activity, activity.packageManager, SafetyLayer.currentAutonomy))
        }
    }

    /** Success shows its message; errors report their reason instead of "Done.". */
    private fun resultText(r: AgentActionResult): String = when (r) {
        is AgentActionResult.Success -> r.message ?: "Done."
        is AgentActionResult.Error -> "Action failed: ${r.reason}"
        is AgentActionResult.ConfirmationNeeded -> "Confirmation required: ${r.reason}"
    }

    /** "on"/"off" would be a lie for Wi-Fi/BT: the OS forbids direct toggles. */
    private fun settingsTarget(requested: String): String = "settings"
}
