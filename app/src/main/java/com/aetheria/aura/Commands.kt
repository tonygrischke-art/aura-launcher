package com.aetheria.aura

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.util.Log
import com.aetheria.aura.actions.ActionExecutor
import com.aetheria.aura.actions.ActionResult
import com.aetheria.aura.actions.AuraAction
import com.aetheria.aura.actions.SmsSentReceiver

/** Commands done on the phone. run() returns null when the text should go to chat. */
object Commands {
    private var pendingText: String? = null
    /** A >20-word message waiting for "send" / "cancel" / "change it". */
    private var pendingLongSend: PendingLongSend? = null
    /** A single contact with ambiguous numbers waiting for a pick. */
    private var pendingNumberPick: PendingNumberPick? = null

    private class PendingLongSend(
        val who: String,
        val name: String,
        val number: String,
        val body: String
    )
    private class PendingNumberPick(
        val name: String,
        val options: List<Pair<String, String>>,
        val body: String
    )

    /** True when the last command asked for a message body ("text Alice" -> waiting). */
    fun hasPendingText(): Boolean = pendingText != null

    /** True when ANY pending interactive gate exists (follow-up answers must not reach the model). */
    fun hasPendingGate(): Boolean =
        pendingText != null || pendingConfirm != null || pendingLongSend != null || pendingNumberPick != null

    /** Ask for the body of a text message to [who]; the next message is the body. */
    fun promptForText(who: String): String {
        pendingText = who
        return "What should I say?"
    }

    /**
     * Execute a model-produced action. Contact names are resolved to phone numbers
     * (with the READ_CONTACTS permission flow) before the action runs.
     */
    fun execute(a: Activity, action: AuraAction): String = when (action) {
        is AuraAction.Call -> withNumber(a, action.phoneNumber) { _, number ->
            describe(ActionExecutor.execute(a, AuraAction.Call(number)))
        }
        is AuraAction.SendSms -> withNumber(a, action.phoneNumber) { name, number ->
            if (action.message.isNullOrBlank()) {
                pendingText = name
                "What should I say?"
            } else {
                sendOrReadback(a, name, number, action.message)
            }
        }
        else -> describe(ActionExecutor.execute(a, action))
    }

    private fun describe(result: ActionResult): String = when (result) {
        is ActionResult.Success -> result.message ?: "Done"
        is ActionResult.Error -> result.reason
    }

    fun run(a: Activity, raw: String): String? = try {
        handle(a, raw.trim().replace(Regex("^((hey )?eve|aura)[, ]+", RegexOption.IGNORE_CASE), "").trimEnd('.', '!', '?'))
    } catch (e: Exception) {
        "That failed: ${e.message}"
    }

    private fun find(p: String, c: String) = Regex(p, RegexOption.IGNORE_CASE).find(c)?.groupValues

    private fun handle(a: Activity, c: String): String? {
        // Confirm gate for a fuzzy contact match: only yes proceeds, and it
        // runs the ORIGINAL action (the body the user already typed, if any).
        pendingConfirm?.let { pc ->
            pendingConfirm = null
            return when {
                Regex("^(yes|y|yeah|yep|sure|ok)$", RegexOption.IGNORE_CASE).matches(c) -> {
                    com.aetheria.aura.chat.UserFacts.rememberAlias(a, pc.said, pc.name)
                    pc.action()
                }
                Regex("^(no|n|nah|nope|cancel)$", RegexOption.IGNORE_CASE).matches(c) ->
                    "OK, nothing sent."
                else -> {
                    pendingConfirm = pc
                    "Did you mean ${pc.name}? Say yes or no."
                }
            }
        }
        // Long-message readback gate: "send" / "cancel" / "change it".
        pendingLongSend?.let { lp ->
            return when (SendLogic.parseLongSendReply(c)) {
                SendLogic.LongSendReply.SEND -> {
                    pendingLongSend = null
                    sendNow(a, name = lp.name, number = lp.number, body = lp.body)
                }
                SendLogic.LongSendReply.CANCEL -> {
                    pendingLongSend = null
                    "Cancelled."
                }
                SendLogic.LongSendReply.CHANGE -> {
                    pendingLongSend = null
                    pendingText = lp.who
                    "What should I say?"
                }
                SendLogic.LongSendReply.UNKNOWN -> {
                    "Say “send”, “cancel” or “change it”."
                }
            }
        }
        // Ambiguous number pick: "mobile" / "home" / "work" / "2", ...
        pendingNumberPick?.let { pp ->
            val number = SendLogic.parseNumberPick(c, pp.options)
            if (number == null) {
                "Say mobile, home or work."
            } else {
                pendingNumberPick = null
                sendOrReadback(a, pp.name, number, pp.body)
            }
        }
        pendingText?.let { who ->
            pendingText = null
            return if (c.equals("cancel", true)) "Cancelled" else sms(a, who, c)
        }
        val start = "^(?:send (?:a )?(?:text|message) to|text|message)\\s+"
        find(start + "(.+?)\\s+(?:and say|and tell (?:her|him|them)|that says|saying|say)\\s+(.+)$", c)
            ?.let { return sms(a, it[1], it[2]) }
        find(start + "(.+)$", c)?.let { return plainText(a, it[1].trim()) }
        find("^call\\s+(.+)$", c)?.let { m ->
            return withNumber(a, m[1]) { name, number ->
                a.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
                "Dialer open for $name. Tap call."
            }
        }
        find("\\b(?:go to|visit|pull up)\\s+(?:the )?(?:website )?(.+)$", c)?.let { m ->
            return web(a, m[1], c.contains("chrome", true))
        }
        find("^(?:open|launch)(?: up)?\\s+(.+)$", c)?.let { m ->
            return if (Regex("(\\.| dot )(com|org|net|gov|edu|io)\\b", RegexOption.IGNORE_CASE).containsMatchIn(m[1]))
                web(a, m[1], false) else app(a, m[1])
        }
        return null
    }

    /** "text Alisha what the hell": work out which leading words are the contact. */
    private fun plainText(a: Activity, rest: String): String {
        val w = rest.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (w.isEmpty()) return "What should I say?"
        if (w[0].count { it.isDigit() } >= 7) return sms(a, w[0], w.drop(1).joinToString(" "))
        if (a.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 7)
            return "Allow contacts, then ask me again. Nothing was sent."
        }
        // Gather candidates: rows matching the first word + rows matching the
        // one alias-aware canonical name — then split contact-vs-body in code.
        val alias = com.aetheria.aura.chat.UserFacts.canonicalName(a, w[0])
        var rows = queryContacts(a, w[0])
        if (!alias.equals(w[0], true)) rows = (rows + queryContacts(a, alias)).distinct()
        when (val split = SendLogic.splitContactAndBody(
            rows.map { it.first }, w, com.aetheria.aura.chat.UserFacts.SEEDED_ALIASES
        )) {
            is SendLogic.BodySplit.Hit ->
                return sms(a, split.name, split.body)
            is SendLogic.BodySplit.Ambiguous ->
                return "Which one — ${split.names.joinToString()}? Say the full name. Nothing was sent."
            is SendLogic.BodySplit.NoSplit -> {
                // No name matched any leading prefix: maybe the whole thing is a name.
                if (isContact(a, rest)) {
                    pendingText = rest
                    return "What should I say?"
                }
                return "No contact called ${w[0]}. Nothing was sent."
            }
        }
    }

    private fun isContact(a: Activity, name: String): Boolean =
        a.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME),
            Phone.DISPLAY_NAME + " LIKE ?", arrayOf("$name%"), null)?.use {
            var found = false
            while (it.moveToNext()) {
                val d = it.getString(0)
                if (d.equals(name, true) || d.startsWith("$name ", true)) found = true
            }
            found
        } ?: false

    /**
     * "text Alice" or "text Alice what to say".
     *
     * Works out which leading words are the contact (against the contacts list) and
     * sends the rest as the body. When the contact is unambiguous but there is no
     * body, asks for the body in the next message.
     */
    fun smsOrAsk(a: Activity, rest: String): String = plainText(a, rest.trim())

    /** Open an app by label (or package name). Used by the code-first command router. */
    fun openApp(a: Activity, name: String): String = app(a, name.trim())

    /** Open a URL (or a web search for a non-URL term). Used by the code-first command router. */
    fun openUrl(a: Activity, target: String): String = web(a, target.trim(), false)

    /** Open the dialer for a contact name or number. Used by the code-first command router. */
    fun call(a: Activity, who: String): String {
        val w = who.trim()
        if (w.isEmpty()) return "Who should I call?"
        return withNumber(a, w) { name, number ->
            a.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
            "Dialer open for $name. Tap call."
        }
    }

    /** Send an SMS for a contact name or number. <=20 words sends via SmsManager;
     *  longer reads back and waits for "send". */
    fun sendSms(a: Activity, who: String, body: String): String = sms(a, who.trim(), body)

    // ---------------------------------------------------------- Chat20 device verbs

    /** Flashlight / torch via the camera service. Requests CAMERA if needed. */
    fun flashlight(a: Activity, on: Boolean): String {
        if (a.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(arrayOf(Manifest.permission.CAMERA), 8)
            return "Allow the camera (the torch lives on the camera) — say 'turn on flashlight' again."
        }
        return try {
            val cm = a.getSystemService(android.content.Context.CAMERA_SERVICE)
                as android.hardware.camera2.CameraManager
            val id = cm.cameraIdList.firstOrNull()
                ?: return "No camera found for the flashlight."
            cm.setTorchMode(id, on)
            if (on) "Flashlight on" else "Flashlight off"
        } catch (e: Exception) {
            "Flashlight failed: ${e.message}"
        }
    }

    /** Do Not Disturb. Needs the notification-policy grant (one-time settings toggle). */
    fun dnd(a: Activity, on: Boolean): String {
        val nm = a.getSystemService(android.content.Context.NOTIFICATION_SERVICE)
            as android.app.NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            a.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            )
            return "Grant Eve Do Not Disturb access in Settings, then ask again."
        }
        return try {
            nm.setInterruptionFilter(
                if (on) android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else android.app.NotificationManager.INTERRUPTION_FILTER_ALL
            )
            if (on) "Do Not Disturb on" else "Do Not Disturb off"
        } catch (e: Exception) {
            "Do Not Disturb failed: ${e.message}"
        }
    }

    /** Media volume: adjust up/down or mute/unmute. */
    fun volume(a: Activity, dir: String): String {
        val am = a.getSystemService(android.content.Context.AUDIO_SERVICE)
            as android.media.AudioManager
        return try {
            val stream = android.media.AudioManager.STREAM_MUSIC
            when (dir) {
                "up" -> { am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_RAISE, 0); "Volume up" }
                "down" -> { am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_LOWER, 0); "Volume down" }
                "mute" -> { am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_MUTE, 0); "Muted" }
                "unmute" -> {
                    am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_UNMUTE, 0)
                    "Unmuted"
                }
                else -> "I can only go up, down, mute or unmute."
            }
        } catch (e: Exception) {
            "Volume failed: ${e.message}"
        }
    }

    /**
     * Wi-Fi: Android forbids apps toggling it directly since API 29, so this opens
     * the Wi-Fi settings panel. The result says so honestly — no fake success.
     */
    fun wifi(a: Activity, target: String): String {
        a.startActivity(
            android.content.Intent("android.settings.panel.action.WIFI")
        )
        return "Opened the Wi-Fi panel — Android only lets apps toggle Wi-Fi from here."
    }

    /** Bluetooth: same story as Wi-Fi — opens the Bluetooth settings panel. */
    fun bluetooth(a: Activity, target: String): String {
        a.startActivity(
            android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return "Opened Bluetooth settings — Android only lets apps toggle Bluetooth from here."
    }

    /** Share text through the system share sheet. */
    fun share(a: Activity, text: String): String {
        a.startActivity(
            android.content.Intent.createChooser(
                android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, text)
                },
                "Share"
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return "Share sheet open"
    }

    /** Screenshot via the accessibility global action (API 30+). */
    fun screenshot(a: Activity): String {
        val svc = com.aetheria.aura.accessibility.AuraAccessibilityService.instance
            ?: return "Enable Aura's accessibility service in Settings first."
        return if (svc.performGlobalAction(
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT
            )
        ) "Screenshot taken — check your gallery." else "Screenshot refused by the system."
    }

    private fun web(a: Activity, target: String, chrome: Boolean): String {
        val t = target.replace(Regex(" dot ", RegexOption.IGNORE_CASE), ".").trim()
        val isSite = Regex("\\.(com|org|net|gov|edu|io)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)
        val url = if (isSite) "https://" + t.replace(Regex("^https?://"), "").replace(" ", "")
            else "https://www.google.com/search?q=" + Uri.encode(t)
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        if (chrome) i.setPackage("com.android.chrome")
        a.startActivity(i)
        return "Opening $url"
    }

    private fun app(a: Activity, name: String): String {
        val pm = a.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
        // Exact label first, then a label that starts with the requested word
        // ("maps" -> "Maps", "camera" -> "Camera"), then a loose contains match.
        val hit = apps.firstOrNull { it.first.equals(name, true) }
            ?: apps.firstOrNull { it.first.equals(name, true) || it.first.startsWith("$name ", true) }
            ?: apps.firstOrNull { it.first.startsWith(name, true) }
            ?: apps.firstOrNull { it.first.contains(name, true) }
            ?: return "I can't find an app called $name"
        val i = pm.getLaunchIntentForPackage(hit.second) ?: return "I can't open ${hit.first}"
        a.startActivity(i)
        return "Opening ${hit.first}"
    }

    private fun sms(a: Activity, who: String, body: String): String =
        sendSmsFlow(a, who, body)

    /** THE one SMS send flow (Chat101). Every path — typed, voice, model action,
     *  agent — ends here: one alias-aware name resolver, <=20 words sends via
     *  SmsManager, >20 reads back and waits for "send". Exactly one send flow
     *  per request. [body] null/blank asks for the message first. */
    fun sendSmsFlow(ctx: Context, who: String, body: String?): String {
        val w = who.trim()
        if (w.isEmpty()) return "Who should I text?"
        if (body.isNullOrBlank()) {
            pendingText = w
            return "What should I say?"
        }
        // Never start the send flow without SEND_SMS — ask once and stop.
        if (ctx.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            (ctx as? Activity)?.requestPermissions(arrayOf(Manifest.permission.SEND_SMS), 9)
            return "Allow SMS, then say it again. Nothing was sent."
        }
        // A raw number needs no contacts permission; a name does.
        if (w.count { it.isDigit() } >= 7) return sendOrReadback(ctx, w, w, body)
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            (ctx as? Activity)?.requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 7)
            return "Allow contacts, then ask me again. Nothing was sent."
        }
        val canonical = com.aetheria.aura.chat.UserFacts.canonicalName(ctx, w)
        val aliasTarget = canonical.takeIf { !it.equals(w, true) }
        Log.i("AURA_GENIE", "raw='$w' canonical='$canonical' aliasTarget=${aliasTarget ?: "none"}")
        var rows = queryContacts(ctx, w)
        if (aliasTarget != null) {
            rows = (rows + queryContacts(ctx, aliasTarget)).distinct()
        }
        return when (val r = SendLogic.resolveSend(rows, w, aliasTarget)) {
            is SendLogic.SendResolution.NoMatch ->
                "No contact called $canonical. Nothing was sent."
            is SendLogic.SendResolution.Ambiguous ->
                "Which one — ${r.names.joinToString()}? Say the full name. Nothing was sent."
            is SendLogic.SendResolution.NeedNumberChoice -> {
                pendingNumberPick = PendingNumberPick(r.name, r.options, body)
                "${r.name} has more than one number — ${r.options.joinToString { it.second }}? Say which one."
            }
            is SendLogic.SendResolution.DidYouMean -> {
                pendingConfirm = PendingConfirm(r.name, r.number, w) {
                    sendOrReadback(ctx, r.name, r.number, body)
                }
                "Did you mean ${r.name}? Say yes or no."
            }
            is SendLogic.SendResolution.Clear ->
                sendOrReadback(ctx, r.name, r.number, body)
        }
    }

    /** Clear resolution for one name+number: send now, or read back when >20 words. */
    private fun sendOrReadback(ctx: Context, name: String, number: String, body: String): String {
        return if (SendLogic.isLongMessage(body)) {
            pendingLongSend = PendingLongSend(who = name, name = name, number = number, body = body)
            speak(ctx, "Message for $name. $body. Say send, cancel, or change it.")
            "Message for $name: “$body”. Say “send” to send, “cancel” to discard, or “change it” to re-record."
        } else {
            sendNow(ctx, name, number, body)
        }
    }

    /** Actually send. Returns only "Sending…" — the receiver is the only one that says "Sent". */
    private fun sendNow(ctx: Context, name: String, number: String, body: String): String {
        return try {
            val sms = ctx.getSystemService(android.telephony.SmsManager::class.java)
            val sentPi = android.app.PendingIntent.getBroadcast(
                ctx, body.hashCode(),
                Intent(SmsSentReceiver.ACTION)
                    .setClass(ctx, SmsSentReceiver::class.java)
                    .putExtra(SmsSentReceiver.EXTRA_LABEL, name)
                    .putExtra(SmsSentReceiver.EXTRA_BODY, body)
                    .putExtra(SmsSentReceiver.EXTRA_NUMBER, number),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_IMMUTABLE
            )
            sms.sendTextMessage(number, null, body, sentPi, null)
            "Sending to $name…"
        } catch (e: Exception) {
            Log.w("AURA_SMS", "send failed to $name ($number): ${e.message}")
            "SMS failed: ${e.message}"
        }
    }

    private fun queryContacts(ctx: Context, canonical: String): List<Triple<String, String, Int>> {
        val rows = mutableListOf<Triple<String, String, Int>>()
        val likeArg = "%$canonical%"
        ctx.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE),
            Phone.DISPLAY_NAME + " LIKE ?",
            arrayOf(likeArg),
            null
        )?.use {
            while (it.moveToNext()) rows.add(Triple(it.getString(0), it.getString(1), it.getInt(2)))
        }
        val ranked = rows.sortedBy { it.first.lowercase() }
        Log.i("AURA_CONTACT", "candidates for '$canonical': ${ranked.take(3).joinToString(" | ") { "${it.first} (${it.second})" }}")
        return rows
    }

    private fun phoneLabel(type: Int): String = SendLogic.phoneLabel(type)

    private var speechSeq = 0

    /** Android TextToSpeech readback for long messages. Never crashes the flow. */
    private fun speak(ctx: Context, text: String) {
        com.aetheria.aura.SpeechLevel.ttsSpeaking = true
        try {
            val holder = arrayOfNulls<android.speech.tts.TextToSpeech>(1)
            holder[0] = android.speech.tts.TextToSpeech(ctx) { status ->
                if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                    holder[0]?.setOnUtteranceProgressListener(
                        object : android.speech.tts.UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                com.aetheria.aura.SpeechLevel.ttsSpeaking = true
                            }
                            override fun onDone(utteranceId: String?) {
                                com.aetheria.aura.SpeechLevel.ttsSpeaking = false
                                holder[0]?.shutdown()
                            }
                            @Deprecated("required override")
                            override fun onError(utteranceId: String?) {
                                com.aetheria.aura.SpeechLevel.ttsSpeaking = false
                                holder[0]?.shutdown()
                            }
                        }
                    )
                    val params = android.os.Bundle()
                    holder[0]?.speak(
                        text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, params,
                        "aura-${speechSeq++}"
                    )
                } else {
                    com.aetheria.aura.SpeechLevel.ttsSpeaking = false
                    Log.i("AURA_SMS", "TTS unavailable (status=$status); showing text only")
                    android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_LONG).show()
                    holder[0]?.shutdown()
                }
            }
        } catch (e: Exception) {
            Log.i("AURA_SMS", "TTS unavailable: ${e.message}")
            com.aetheria.aura.SpeechLevel.ttsSpeaking = false
            android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun withNumber(a: Activity, who: String, use: (String, String) -> String): String {
        if (who.count { it.isDigit() } >= 7) return use(who, who)
        // Chat23: alias resolution ("alicia" -> the girlfriend's real name)
        // + raw transcript logging for the contact-matching evidence.
        val canonical = com.aetheria.aura.chat.UserFacts.canonicalName(a, who)
        android.util.Log.i("AURA_GENIE", "raw='$who' canonical='$canonical'")
        if (a.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 7)
            return "Allow contacts, then ask me again. Nothing was sent."
        }
        val rows = mutableListOf<Triple<String, String, Int>>()
        a.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE),
            Phone.DISPLAY_NAME + " LIKE ?", arrayOf("%$canonical%"), null)?.use {
            while (it.moveToNext()) rows.add(Triple(it.getString(0), it.getString(1), it.getInt(2)))
        }
        // Log top candidate matches for debugging contact resolution
        val ranked = rows.sortedBy {
            levenshtein(canonical.lowercase().replace(Regex("[^a-z0-9]"), ""), it.first.lowercase().replace(Regex("[^a-z0-9]"), ""))
        }
        Log.i("AURA_CONTACT", "candidates for '$canonical': ${ranked.take(3).joinToString(" | ") { "${it.first} (${it.second})" }}")
        // Exact match required — no substring fallback. "Alisha" must not match
        // "Dina Alisha's Mon" just because it contains "Alisha".
        val exact = resolveContact(rows, canonical)
        if (exact == null) {
            // Check if there are multiple exact matches (disambiguation needed)
            val exactMatches = rows.filter { it.first.equals(canonical, true) }.map { it.first }.distinct()
            if (exactMatches.size > 1) {
                return "Which one: ${exactMatches.joinToString()}? Say the full name. Nothing was sent."
            }
            // No exact match — try fuzzy
            val near = fuzzyMatch(rows, canonical)
            if (near != null) {
                pendingConfirm = PendingConfirm(near.first, near.second, who) {
                    use(near.first, near.second)
                }
                return "Did you mean ${near.first}? (yes / no)"
            }
            return "No contact called $canonical. Nothing was sent."
        }
        return use(exact.first, exact.second)
    }

    /** Pending "Did you mean X?" — no message goes out until the user confirms. */
    private class PendingConfirm(
        val name: String,
        val number: String,
        val said: String,
        val action: () -> String
    )
    private var pendingConfirm: PendingConfirm? = null

    /** True when a fuzzy contact match is waiting for a yes/no. */
    fun hasPendingConfirm(): Boolean = pendingConfirm != null

    /** Extract the best contact match from a list of candidates.
     *
     * Exact match wins. If multiple exact matches, returns null (caller must disambiguate).
     * If no exact match, fuzzy match with Levenshtein <= 2 returns the single closest candidate,
     * but only if it's clearly better than the runner-up (score gap >= 2).
     *
     * Pure function — no Android dependency, unit-testable.
     */
    fun resolveContact(candidates: List<Triple<String, String, Int>>, canonical: String): Triple<String, String, Int>? {
        val exact = candidates.filter { it.first.equals(canonical, true) }
        if (exact.isEmpty()) return null
        val names = exact.map { it.first }.distinct()
        if (names.size > 1) return null // caller must disambiguate (multiple names match)
        if (exact.size > 1) return null // same name, multiple contacts → disambiguate
        return exact.firstOrNull { it.third == Phone.TYPE_MOBILE } ?: exact.first()
    }

     /** Fuzzy match over all contacts. Returns the single closest candidate if its
      *  Levenshtein score is <= 2 AND at least 2 better than the runner-up,
      *  otherwise null (caller must ask/disambiguate). */
     fun fuzzyMatch(candidates: List<Triple<String, String, Int>>, who: String): Triple<String, String, Int>? {
         val target = who.lowercase().replace(Regex("[^a-z0-9]"), "")
         if (target.isBlank()) return null
         val scored = candidates.map { c ->
             val norm = c.first.lowercase().replace(Regex("[^a-z0-9]"), "")
             Triple(c.first, c.second, levenshtein(target, norm))
         }.filter { it.third <= 2 }
         if (scored.isEmpty()) return null
         val best = scored.minByOrNull { it.third }!!
         val runnerUp = scored.filter { it.first != best.first }.minByOrNull { it.third }
         if (runnerUp != null && runnerUp.third - best.third < 2) return null // too close to call
         return best
     }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(
                    dp[j] + 1,
                    dp[j - 1] + 1,
                    prev + if (a[i - 1] == b[j - 1]) 0 else 1
                )
                prev = tmp
            }
        }
        return dp[b.length]
    }
}
