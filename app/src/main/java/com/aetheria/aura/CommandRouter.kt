package com.aetheria.aura

import android.app.Activity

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
        enum class Kind { OPEN_APP, OPEN_URL, CALL, SMS }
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

        val c = cmd.replace(Regex("^(hey )?aura[, ]+", RegexOption.IGNORE_CASE), "")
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

    /** Run a locally parsed command. Returns the text to show in the chat bubble. */
    fun run(activity: Activity, local: RoutedCommand.Local): String = when (local.kind) {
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
    }
}
