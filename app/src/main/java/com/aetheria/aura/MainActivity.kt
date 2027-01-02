package com.aetheria.aura

import android.os.Bundle
import android.util.Log

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aetheria.aura.avatar.AuraHomeScreen
import com.aetheria.aura.avatar.ChatsScreen
import com.aetheria.aura.avatar.AuraMood
import com.aetheria.aura.avatar.SettingsHubScreen
import com.aetheria.aura.overlay.FloatingOrbService
import com.aetheria.aura.chat.ChatHistoryStore
import com.aetheria.aura.chat.ChatViewModel
import com.aetheria.aura.geniex.GenieXInferenceEngine
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /**
     * Shell-prompt channel. singleTask means a repeat `am start` arrives via
     * onNewIntent, NOT onCreate — reading the extra only in onCreate silently
     * drops every later prompt (the "hi"/"share" prompts did nothing).
     */
    /**
     * Shell-prompt channel. singleTask means a repeat `am start` arrives via
     * onNewIntent, NOT onCreate — reading the extra only in onCreate silently
     * drops every later prompt. A QUEUE (not a single value) so rapid prompts
     * don't overwrite each other before the effect drains them.
     */
    private val promptQueue = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val promptTick = mutableStateOf(0)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("prompt")?.let { promptQueue.add(it) }
        promptTick.value++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AuraPrefs.init(this)

        // The Qwen3-1.7B GenieX bundle is lazy-loaded by the shared engine on
        // the first chat turn (see ChatViewModel); nothing loads at startup.

        // A prompt can be handed to the app from the shell for scripted runs:
        // am start -n com.aetheria.aura/.MainActivity --es prompt "hi"
        intent?.getStringExtra("prompt")?.let { promptQueue.add(it) }
        promptTick.value++

        setContent {
            AuraTheme {
                var input by remember { mutableStateOf("") }
                var focused by remember { mutableStateOf(false) }
                var status by remember { mutableStateOf<String?>(null) }
                var showSettings by remember { mutableStateOf(false) }
                var settingsPage by remember { mutableStateOf<String?>(null) }
                var recognizing by remember { mutableStateOf(false) }
                var pendingFact by remember { mutableStateOf<String?>(null) }

                // Chat33 + design spec: the shell OPENS on the main screen (chat
                // inline, per the Screen 1 spec sheet); the Chats view is one
                // tap away via the header. On a cold start the most recent
                // conversation is opened so you continue where you left off.
                var showChats by remember { mutableStateOf(false) }
                var chatMinimized by remember { mutableStateOf(false) }
                var chatTitle by remember { mutableStateOf("") }

                // Keyboard visibility from the window layout (IME height),
                // used to hide the dock so it can't cover the input field.
                var keyboardOpen by remember { mutableStateOf(false) }
                var chats by remember { mutableStateOf<List<ChatHistoryStore.Conversation>>(emptyList()) }

                val vm: ChatViewModel = viewModel()
                val messages by vm.messages.collectAsStateWithLifecycle()
                val busy by vm.busy.collectAsStateWithLifecycle()

                fun openChat(id: String) {
                    vm.openConversation(id)
                    chatTitle = vm.conversations().firstOrNull { it.id == id }?.title ?: ""
                    chatMinimized = false
                    showChats = false
                }

                fun startNewChat() {
                    vm.newConversation()
                    chatTitle = ""
                    chatMinimized = false
                    showChats = false
                }

                fun backToChats() {
                    chats = vm.conversations()
                    showChats = true
                }

                // On launch/resume restore the last conversation instead of auto-creating one.
                // newConversation() is only triggered by the explicit New Chat action.
                LaunchedEffect(Unit) {
                    if (vm.currentConversationId() == null) {
                        val recent = vm.conversations().firstOrNull()
                        if (recent != null) openChat(recent.id)
                    }
                }
                // Chat96: start the floating orb from the foreground when the user
                // enabled it (default ON) AND "Display over other apps" is granted.
                LaunchedEffect(Unit) {
                    if (AuraPrefs.orbEnabled &&
                        android.provider.Settings.canDrawOverlays(this@MainActivity) &&
                        !FloatingOrbService.isRunning
                    ) {
                        startForegroundService(
                            android.content.Intent(this@MainActivity, FloatingOrbService::class.java)
                        )
                    }
                }
                val screenContext by com.aetheria.aura.ui.ScreenContextState.current
                    .collectAsStateWithLifecycle()

                // Chat32: location for the weather answer. Declared before
                // submit() (which consumes it). On grant, the pending question
                // is re-routed through the same code path.
                val locationPermission = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { granted ->
                    if (granted.any { it.value }) {
                        pendingWeatherCmd?.let {
                            tryAnswerLive(this@MainActivity, vm, it) {}
                        }
                    } else {
                        vm.appendLocal(
                            fromUser = false,
                            text = "I need location permission to check the weather."
                        )
                    }
                    pendingWeatherCmd = null
                }

                // "what's here?" — reads the visible screen text in code (no model),
                // via the accessibility dump. Honest failure when the service is off.
                val onScreenContextClick: () -> Unit = {
                    val svc = com.aetheria.aura.accessibility.AuraAccessibilityService.instance
                    if (svc == null) {
                        vm.appendLocal(
                            false,
                            "Turn on Aura's accessibility service in Settings first."
                        )
                    } else {
                        try {
                            val dump = svc.dumpScreen()
                            val arr = org.json.JSONArray(dump ?: "[]")
                            val texts = mutableListOf<String>()
                            for (i in 0 until arr.length()) {
                                val t = arr.getJSONObject(i).optString("text", "")
                                if (t.isNotBlank() && texts.none { it.equals(t, true) }) texts.add(t)
                                if (texts.size >= 12) break
                            }
                            vm.appendLocal(
                                false,
                                if (texts.isEmpty()) "Nothing readable on screen."
                                else "On screen: " + texts.joinToString(" · ")
                            )
                        } catch (e: Exception) {
                            vm.appendLocal(false, "Screen read failed: ${e.message}")
                        }
                    }
                }

                fun submit() {
                    val cmd = input.trim()
                    if (cmd.isEmpty() || busy) return
                    input = ""
                    status = null
                    // Every typed/spoken input gets a user bubble, in every path below.
                    vm.appendLocal(fromUser = true, text = cmd)

                    // Stage 2: "stop" / "Eve, stop" cancels generation immediately.
                    if (cmd.equals("stop", true) || cmd.equals("eve stop", true) ||
                        cmd.equals("cancel", true)
                    ) {
                        vm.stop()
                        return
                    }

                    // Stage 1: "retry" re-runs the last chat turn on an error.
                    if (cmd.equals("retry", true) && vm.lastChatText != null) {
                        // Show the re-sent text as a user bubble (Chat101).
                        vm.appendLocal(fromUser = true, text = vm.lastChatText!!)
                        vm.submitChat(vm.lastChatText!!)
                        return
                    }

                    // Chat23: name facts in code, before any routing.
                    val facts = com.aetheria.aura.chat.UserFacts
                    // "who am i" is answered in code from the saved name.
                    if (facts.isWhoAmIQuestion(cmd)) {
                        vm.appendLocal(fromUser = false, text = facts.whoAmI(this@MainActivity))
                        return
                    }
                    // "who are you" — identity from code, never the model.
                    if (facts.isWhoAreYouQuestion(cmd)) {
                        vm.appendLocal(
                            fromUser = false,
                            text = "I'm Eve, your on-device assistant. " +
                                "I run entirely on this phone's NPU."
                        )
                        return
                    }
                    // "my name is X" / "i am X" / "call me X" saves the name.
                    facts.learnUserName(this@MainActivity, cmd)?.let {
                        vm.appendLocal(fromUser = false, text = it)
                        return
                    }
                    // Other personal facts ("my girlfriend is Alisha", aliases).
                    facts.maybeLearnFrom(this@MainActivity, cmd)
                        ?.let { vm.appendLocal(fromUser = false, text = it) }
                        ?.let { return }

                    // Chat77: open settings by chat. Eve explains what each setting does,
                    // but permissions, web search key, and autonomy require your tap.
                    val settingsCmd = when {
                        Regex("^open settings|^show settings|^go to settings", RegexOption.IGNORE_CASE).containsMatchIn(cmd) -> "hub"
                        Regex("^voice settings|^microphone settings", RegexOption.IGNORE_CASE).containsMatchIn(cmd) -> "voice"
                        Regex("^memory settings|^remembered facts", RegexOption.IGNORE_CASE).containsMatchIn(cmd) -> "memory"
                        Regex("^web search|^search key|^search api", RegexOption.IGNORE_CASE).containsMatchIn(cmd) -> "websearch"
                        Regex("^autonomy|^autonomy level", RegexOption.IGNORE_CASE).containsMatchIn(cmd) -> "autonomy"
                        Regex("^permission", RegexOption.IGNORE_CASE).containsMatchIn(cmd) -> "permissions"
                        Regex("^shizuku", RegexOption.IGNORE_CASE).containsMatchIn(cmd) -> "shizuku"
                        else -> null
                    }
                    settingsCmd?.let { page ->
                        settingsPage = page
                        showSettings = true
                        vm.appendLocal(fromUser = false, text = settingsExplanation(page))
                        return
                    }

                    // Chat23 FIX 2: "what tools/skills do you have" is answered
                    // from the code-owned registry, never from the model.
                    if (Regex(
                            "^(?:what|which)\\s+(?:tools?|skills?|abilities|functions|commands)\\b",
                            RegexOption.IGNORE_CASE
                        ).containsMatchIn(cmd) ||
                        Regex("^what can you do", RegexOption.IGNORE_CASE).containsMatchIn(cmd)
                    ) {
                        vm.appendLocal(
                            fromUser = false,
                            text = com.aetheria.aura.ui.ToolRegistry.answerText(this@MainActivity)
                        )
                        return
                    }

                    // Chat32: live data is answered in code BEFORE the model —
                    // Aura must never invent a number it cannot fetch.
                    if (tryAnswerLive(this@MainActivity, vm, cmd) {
                            locationPermission.launch(
                                arrayOf(
                                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                                    android.Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }) return

                    // A pending interactive gate (message body, confirm, long-text
                    // readback, number pick) consumes the next message locally — the
                    // model never sees it. Same path as the voice/follow-up turns.
                    if (Commands.hasPendingGate()) {
                        val out = Commands.run(this@MainActivity, cmd)
                        // Never fall through to the router/model while a gate is
                        // pending — a "send" must never become a chat turn.
                        vm.appendLocal(
                            fromUser = false,
                            text = out ?: "I didn't catch that."
                        )
                        return
                    }

                    // Simple commands never reach the model: CommandRouter parses them
                    // in code and MainActivity runs them. Everything else is chat, and
                    // chat replies never trigger actions.
                    // Chat76: always show and save the user's message first, even for
                    // local commands, so the bubble and history are never lost.
                    // Chat78 FIX 1: do NOT append here — submitChat() already appends
                    // the user message at ChatViewModel.kt:100. Appending here too
                    // causes duplicate bubbles.
                    when (val routed = CommandRouter.route(cmd)) {
                        is RoutedCommand.Local -> {
                            val out = CommandRouter.run(this@MainActivity, routed)
                            // A recorded receipt means the action succeeded: the receipt
                            // card is the acknowledgement, so no chat bubble is added.
                            val receipt = com.aetheria.aura.receipts.ActionReceipts.consumeLastRecorded()
                            Log.i(GenieXInferenceEngine.TAG,
                                "local command: ${routed.kind} '${routed.target}' -> $out")
                            if (receipt == null) vm.appendLocal(fromUser = false, text = out)
                            return
                        }
                        RoutedCommand.Chat -> Unit
                    }

                    vm.submitChat(cmd)
                }

                // Hands-free voice with NO system dialog: the recognizer runs in-process,
                // the launcher stays on screen, and the orb shows the listening state
                // while the mic is open.
                val voice = remember {
                    VoiceRecognizer(this@MainActivity).also { v ->
                        v.onResult = { said -> input = said; submit() }
                        v.onPartial = { partial -> if (input.isEmpty()) input = partial }
                        v.onError = { msg -> status = msg }
                        v.onListeningChanged = { active -> recognizing = active }
                    }
                }
                val micPermission = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) voice.start() else status = "Microphone permission denied"
                }
                // First launch: ask for microphone permission so voice works out of the box.
                val firstLaunchMicPermission = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (!granted) status = "Microphone permission denied"
                }
                // First-launch permission requests happen once, on the first frame.
                LaunchedEffect(Unit) {
                    if (!AuraPrefs.permissionsRequested) {
                        AuraPrefs.permissionsRequested = true
                        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            firstLaunchMicPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                        }
                    }
                }
                DisposableEffect(Unit) {
                    val root = window.decorView
                    val r = android.graphics.Rect()
                    val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
                        root.getWindowVisibleDisplayFrame(r)
                        val screenHeight = root.height
                        val keypadHeight = screenHeight - r.bottom
                        keyboardOpen = keypadHeight > screenHeight * 0.15
                    }
                    root.viewTreeObserver.addOnGlobalLayoutListener(listener)
                    onDispose {
                        root.viewTreeObserver.removeOnGlobalLayoutListener(listener)
                        voice.destroy()
                    }
                }
                val onMicTap: () -> Unit = {
                    if (voice.listening) {
                        voice.stop()
                    } else {
                        val granted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (granted) voice.start()
                        else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                    }
                }

                // A prompt handed in by the shell is submitted once the first frame is
                // up. It goes through the same submit() path as a typed prompt, so the
                // routing and logging are identical.
                LaunchedEffect(promptTick.value) {
                    while (true) {
                        val p = promptQueue.poll()?.trim().orEmpty()
                        if (p.isEmpty()) break
                        // A shell prompt must land in a conversation: enter the
                        // most recent one, or start a fresh one when none exist.
                        if (showChats) {
                            val recent = vm.conversations().firstOrNull()
                            if (recent != null) openChat(recent.id) else startNewChat()
                        }
                        input = p
                        submit()
                    }
                }

                Surface(color = Color.Black) {
                    Box {
                    if (showSettings) {
                        BackHandler { showSettings = false }
                        SettingsHubScreen(
                            ctx = this@MainActivity,
                            onBack = { showSettings = false },
                            initialPage = settingsPage
                        )
                        settingsPage = null
                    } else if (showChats) {
                        // Chat33: the recent-chats list is the entry point.
                        if (chats.isEmpty()) chats = vm.conversations()
                        ChatsScreen(
                            conversations = chats,
                            onOpen = { openChat(it) },
                            onNew = { startNewChat() },
                            onBack = { showChats = false },
                            onDelete = {
                                vm.deleteConversation(it)
                                chats = vm.conversations()
                            }
                        )
                    } else {
                        BackHandler { backToChats() }
                        val mood = when {
                            recognizing -> AuraMood.LISTENING
                            busy -> AuraMood.THINKING
                            focused -> AuraMood.IDLE
                            else -> AuraMood.IDLE
                        }
                        AuraHomeScreen(
                            mood = mood,
                            input = input,
                            onInputChange = { input = it },
                            onSubmit = { submit() },
                            onFocusChange = { focused = it },
                            onMic = onMicTap,
                            status = status,
                            messages = messages,
                            screenContext = screenContext,
                            onScreenContextClick = onScreenContextClick,
                            onStop = { vm.stop() },
                            onGearClicked = { showSettings = true },
                            keyboardOpen = keyboardOpen,
                            chatTitle = chatTitle,
                            chatMinimized = chatMinimized,
                            onToggleMinimize = { chatMinimized = !chatMinimized },
                            onOpenChats = { backToChats() },
                            onNewChat = {
                                vm.newConversation()
                                chatTitle = ""
                                chatMinimized = false
                            }
                        )
                    }
                    }
                    // Receipt stack overlays everything on the home/chat screens.
                    com.aetheria.aura.receipts.ActionReceiptOverlay()
                }
            }
        }
    }
}

/** Chat32: the pending weather question while the location permission is asked. */
private var pendingWeatherCmd: String? = null

/**
 * Chat32: answer a live-fact question in code, before the model.
 * Returns true when [cmd] was handled here, so the model never sees it.
 * Weather needs location: when the permission is missing, [onNeedPermission]
 * is invoked and the question is remembered for the grant callback.
 */
private fun tryAnswerLive(
    activity: MainActivity,
    vm: ChatViewModel,
    cmd: String,
    onNeedPermission: () -> Unit
): Boolean {
    val w = com.aetheria.aura.weather.WeatherService
    if (w.isUnsupportedLiveFactQuestion(cmd)) {
        vm.appendLocal(fromUser = false, text = "I can't check that yet.")
        return true
    }
    if (w.isTimeQuestion(cmd)) { vm.appendLocal(false, w.timeAnswer()); return true }
    if (w.isDateQuestion(cmd)) { vm.appendLocal(false, w.dateAnswer()); return true }
    if (w.isBatteryQuestion(cmd)) {
        vm.appendLocal(false, w.batteryAnswer(activity)); return true
    }
    if (w.isWeatherQuestion(cmd)) {
        val granted =
            androidx.core.content.ContextCompat.checkSelfPermission(
                activity, android.Manifest.permission.ACCESS_FINE_LOCATION
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                androidx.core.content.ContextCompat.checkSelfPermission(
                    activity, android.Manifest.permission.ACCESS_COARSE_LOCATION
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            pendingWeatherCmd = cmd
            onNeedPermission()
            return true
        }
        activity.lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            vm.appendLocal(fromUser = false, text = w.weatherReply(activity))
        }
        return true
    }
    return false
}

@Composable
fun AuraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            // Orb-swept palette: deck glass + sweep hexes (exact, from OrbView/OrbTheme)
            primary = Color(0xFF00E5FF),
            secondary = Color(0xFF8B5CF6),
            tertiary = Color(0xFFFF4DC4),
            onPrimary = Color.Black,
            onSecondary = Color.Black,
            onTertiary = Color.Black,
            background = Color.Black,
            surface = Color(0xFF0B0F14),           // exact deck panel
            surfaceVariant = Color(0xFF14181F),      // exact Eve bubble
            surfaceContainer = Color(0xFF0B0F14),
            surfaceContainerLow = Color(0xCC0B0F14),
            surfaceContainerHigh = Color(0xFF14181F),
            surfaceContainerHighest = Color(0xFF14181F),
            outline = Color(0x80FFFFFF),             // exact orb rim 1dp 50% white
            outlineVariant = Color(0x1AFFFFFF),
            onBackground = Color.White,
            onSurface = Color.White,
            onSurfaceVariant = Color(0xB3FFFFFF),
        ),
        content = content
    )
}

/** True when a fact key or value looks like a password, card number, or secret — never store it. */
private fun isSensitive(text: String): Boolean {
    val t = text.lowercase()
    return t.contains("password") || t.contains("passwd") || t.contains("pin") ||
        t.contains("credit card") || t.contains("card number") || t.contains("cvv") ||
        t.contains("ssn") || t.contains("social security") || Regex("\\b\\d{4}\\s*\\d{4}\\s*\\d{4}\\s*\\d{4}\\b").containsMatchIn(text)
}

/** One-line explanation of each settings page, shown when Eve opens settings by chat. */
private fun settingsExplanation(page: String): String = when (page) {
    "hub" -> "Settings hub. Tap any row to open it."
    "voice" -> "Voice & Microphone — turn hands-free voice input on or off."
    "memory" -> "Memory — facts Eve remembers about you. View, edit, delete."
    "websearch" -> "Web Search Key — API key for web search lookups. Stored privately."
    "autonomy" -> "Autonomy Level — low = ask before every action, high = act on confirmed commands."
    "permissions" -> "Permissions — Microphone, Location, Camera — view and request."
    "shizuku" -> "Shizuku — privileged access via Shizuku service."
    else -> "Settings hub."
}